import { verifyIntegrity } from "../_shared/integrity.ts";

export interface Deps {
  db: any;
  verify?: (
    nonce: string,
    token: string,
    hash: string,
    userId: string,
    db: any,
  ) => Promise<boolean>;
  cfg?: Record<string, unknown>;
  /** Injectable clock so the hourly window can be tested without waiting. */
  now?: () => Date;
}

/**
 * Claims one trader may queue per hour.
 *
 * A claim row is the only write here with no natural key: votes are capped per
 * settled day, forecasts and boosts are upserts. Worse, every attempt may also
 * carry up to 3 MB of photo into the public bucket, so a script did not just
 * bury the moderation queue - it filled Storage. Five an hour is more than an
 * honest trader needs (each claim has to clear Play Integrity first) and far
 * below what a loop produces.
 */
const MAX_PER_HOUR = 5;

function json(status: number, message: string) {
  return new Response(JSON.stringify({ message }), { status });
}

/** Great-circle distance between a claim's GPS fix and the market centre. */
function distanceMeters(
  lat1: number,
  lng1: number,
  lat2: number,
  lng2: number,
): number {
  const r = 6371000;
  const p = (v: number) => (v * Math.PI) / 180;
  const dLat = p(lat2 - lat1);
  const dLng = p(lng2 - lng1);
  const a = Math.sin(dLat / 2) ** 2 +
    Math.cos(p(lat1)) * Math.cos(p(lat2)) * Math.sin(dLng / 2) ** 2;
  return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

/** RIFF....WEBP: the only container this endpoint accepts. */
function isWebp(bytes: Uint8Array): boolean {
  if (bytes.length < 12) return false;
  const ascii = (from: number, to: number) =>
    String.fromCharCode(...bytes.subarray(from, to));
  return ascii(0, 4) === "RIFF" && ascii(8, 12) === "WEBP";
}

function decodeBase64(value: string): Uint8Array | null {
  try {
    const binary = atob(value);
    const out = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) out[i] = binary.charCodeAt(i);
    return out;
  } catch {
    return null;
  }
}

/** Writes to the moderation queue only. Never publishes a shop directly. */
export async function handler(req: Request, deps: Deps): Promise<Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return json(401, "no auth");
  const { data: { user }, error } = await deps.db.auth.getUser(auth.slice(7));
  if (error || !user) return json(401, "bad jwt");

  // Phase B gating: adding/claiming shops is traders-only (confirmed email).
  const confirmed = (user as any).email_confirmed_at ?? (user as any).confirmed_at;
  if (!confirmed) return json(403, "trader account required");

  let body: Record<string, any>;
  try { body = await req.json(); } catch { return json(400, "bad request"); }
  if (!body.nonce || !body.integrity_token || typeof body.market !== "string") {
    return json(400, "bad request");
  }
  const hash = `submit_shop:${body.market}:${body.nonce}`;
  const verify = deps.verify ?? verifyIntegrity;
  const ok = await (verify as (...args: any[]) => Promise<boolean>)(
    body.nonce,
    body.integrity_token,
    hash,
    user.id,
    deps.db,
    ...(deps.cfg ? [deps.cfg] : []),
  );
  if (!ok) return json(403, "integrity failed");

  const name = typeof body.name === "string" ? body.name.trim() : "";
  if (!name || name.length > 120) return json(400, "bad name");

  // A claim names the shop it is about. Checking it here rather than only at
  // review time means a typo'd or foreign id is refused while the trader is still
  // on the dialog, instead of sitting in the queue until a moderator finds it —
  // and it stops a claim on a shop in another market from ever being written.
  const shopId = typeof body.shopId === "string" && body.shopId.trim().length > 0
    ? body.shopId.trim()
    : null;
  if (shopId) {
    const { data: shop } = await deps.db
      .from("shops")
      .select("id, market_slug")
      .eq("id", shopId)
      .maybeSingle();
    if (!shop || shop.market_slug !== body.market) return json(400, "bad shop");
  }
  if ((body.lat == null) !== (body.lng == null)) return json(400, "incomplete coords");
  if (body.lat != null) {
    // A string "3.17" made Math.abs(NaN) > 180 false, so a typo reached the
    // insert and failed there with no useful message to the trader.
    if (typeof body.lat !== "number" || typeof body.lng !== "number" ||
        !Number.isFinite(body.lat) || !Number.isFinite(body.lng) ||
        Math.abs(body.lat) > 90 || Math.abs(body.lng) > 180) {
      return json(400, "bad coords");
    }
    const { data: market } = await deps.db.from("markets")
      .select("lat,lng,far_radius_m")
      .eq("slug", body.market)
      .maybeSingle();
    if (!market) return json(400, "bad market");
    if (distanceMeters(body.lat, body.lng, market.lat, market.lng) >
        Number(market.far_radius_m ?? 5000)) {
      return json(400, "bad location");
    }
  }

  // Before the upload, not after: the point of the cap is that the refused
  // attempt never wrote bytes into the public bucket. Each claim clears Play
  // Integrity first, so an honest trader cannot reach this by tapping.
  const since = new Date((deps.now?.() ?? new Date()).getTime() - 3_600_000).toISOString();
  const { data: recent, error: countError } = await deps.db
    .from("shop_claims")
    .select("id")
    .eq("user_id", user.id)
    .gte("created_at", since)
    .limit(MAX_PER_HOUR);
  if (countError) return json(400, "insert failed");
  if ((recent ?? []).length >= MAX_PER_HOUR) return json(429, "too many claims");

  // The photo arrives as base64 rather than as a direct Storage upload. There is
  // no insert policy on the bucket on purpose: a client that could write into it
  // could publish a photo, and every shop photo must be seen by a moderator
  // first. So the bytes come through here, after the app has already re-encoded
  // them to WebP (which drops the EXIF GPS fix), and the service role stores them.
  let imagePath: string | null = null;
  if (typeof body.image_base64 === "string" && body.image_base64.length > 0) {
    // 4/3 of a 3 MB cap, with room for the base64 alphabet itself.
    if (body.image_base64.length > 4_200_000) return json(413, "image too large");
    const bytes = decodeBase64(body.image_base64);
    if (!bytes) return json(400, "bad image");
    // Sniff the real container: a claim that names a JPEG and carries something
    // else must not become a public file under a name the browser will trust.
    if (!isWebp(bytes)) return json(400, "bad image");
    const key = `${body.market}/${user.id}/${Date.now()}-${crypto.randomUUID()}.webp`;
    const { error: uploadError } = await deps.db.storage
      .from("shop-images")
      .upload(key, bytes, { contentType: "image/webp", upsert: false });
    if (uploadError) return json(400, "upload failed");
    imagePath = key;
  }

  const { error: insertError } = await deps.db.from("shop_claims").insert({
    user_id: user.id,
    market_slug: body.market,
    shop_id: shopId,
    name,
    category: body.category ?? null,
    phone: body.phone ?? null,
    whatsapp: body.whatsapp ?? null,
    shop_number: body.shopNumber ?? null,
    description: body.description ?? null,
    image_path: imagePath,
    lat: body.lat ?? null,
    lng: body.lng ?? null,
  });
  if (insertError) {
    // The photo is already in the bucket, and nothing points at it: without this
    // every rejected claim would leave an unreferenced public file behind, and the
    // account-deletion sweep only removes what it can list under the user folder —
    // which it would, but the file should never have been orphaned at all.
    if (imagePath) {
      await deps.db.storage.from("shop-images").remove([imagePath]);
    }
    return json(400, insertError.message ?? "insert failed");
  }
  return json(200, "pending review");
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, { db }));
}
