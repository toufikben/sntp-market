export interface Deps {
  db: any;
}

function json(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

/**
 * An advertiser asks for an ad for a shop they own. One tap in the app sends
 * only the shop id; everything the ad will say is copied here from the shop
 * row itself, so the advertiser never re-types (or re-uploads) what the app
 * already holds, and a shop edited later cannot silently rewrite a live ad.
 *
 * Ownership is decided server-side: the caller's profile device must be the
 * device recorded as the shop's owner. No Play Integrity on this path on
 * purpose - the request publishes nothing. The owner's manual activation is
 * the gate a spammer cannot pass, and integrity would only tax the honest
 * shop owner who happens to be on a device Play cannot attest.
 *
 * The row lands `pending`. Activation (after the owner confirms payment) is
 * admin-ads; the DB's per-shop unique partial index is the duplicate guard.
 */
export async function handler(req: Request, deps: Deps): Promise<Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return json(401, { message: "no auth" });
  const { data: { user }, error } = await deps.db.auth.getUser(auth.slice(7));
  if (error || !user) return json(401, { message: "bad jwt" });

  // Phase B gating: ad requests are a trader action (confirmed email).
  const confirmed = (user as any).email_confirmed_at ?? (user as any).confirmed_at;
  if (!confirmed) return json(403, { message: "trader account required" });

  let body: Record<string, any>;
  try { body = await req.json(); } catch { return json(400, { message: "bad request" }); }
  const shopId = typeof body.shop_id === "string" ? body.shop_id.trim() : "";
  if (!shopId) return json(400, { message: "bad shop" });

  const days = Number.isInteger(body.days) ? Math.min(10, Math.max(1, body.days)) : 10;
  const nationwide = body.nationwide === true;

  const { data: profile } = await deps.db
    .from("profiles")
    .select("device_id")
    .eq("user_id", user.id)
    .maybeSingle();
  const callerDevice = profile?.device_id as string | null | undefined;
  if (!callerDevice) return json(403, { message: "no device linked" });

  const { data: shop } = await deps.db
    .from("shops")
    .select(
      "id, market_slug, name, phone, whatsapp, description_ar, image_path, lat, lng, owner_device, owner_id, active",
    )
    .eq("id", shopId)
    .maybeSingle();
  if (!shop) return json(404, { message: "shop not found" });
  if (!shop.active) return json(400, { message: "shop inactive" });
  // Ownership is account OR device — the same rule verify-purchase,
  // claim-free-boost and delete_my_shop apply. Device-only here refused
  // legitimate trader accounts whose shops carry owner_id (the normal
  // post-0004 shape) whenever the device label differed.
  const owned = shop.owner_id === user.id || shop.owner_device === callerDevice;
  if (!owned) {
    return json(403, { message: "not your shop" });
  }

  // One pending request per shop is enforced by the unique index; surface it
  // as a friendly answer instead of a raw constraint violation.
  const { data: existing } = await deps.db
    .from("ad_requests")
    .select("id")
    .eq("shop_id", shopId)
    .eq("status", "pending")
    .maybeSingle();
  if (existing) return json(409, { message: "already pending" });

  const { error: insertError } = await deps.db.from("ad_requests").insert({
    shop_id: shop.id,
    market_slug: shop.market_slug,
    advertiser_name: shop.name,
    title: shop.name,
    description: shop.description_ar ?? null,
    image_path: shop.image_path ?? null,
    phone: shop.phone ?? null,
    whatsapp: shop.whatsapp ?? null,
    url: null,
    lat: shop.lat ?? null,
    lng: shop.lng ?? null,
    nationwide,
    days,
    requested_by: user.id,
    requested_device: callerDevice,
  });
  if (insertError) {
    if (/duplicate|unique/i.test(insertError.message ?? "")) {
      return json(409, { message: "already pending" });
    }
    return json(400, { message: insertError.message ?? "insert failed" });
  }
  return json(200, { message: "pending review" });
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, { db }));
}
