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
}

function json(status: number, message: string) {
  return new Response(JSON.stringify({ message }), { status });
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
  if (body.lat != null && (Math.abs(body.lat) > 90 || Math.abs(body.lng) > 180)) {
    return json(400, "bad coords");
  }
  if ((body.lat == null) !== (body.lng == null)) return json(400, "incomplete coords");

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
