import {
  consumeOneTimePurchase,
  ONE_TIME_AD_SKUS,
  verifyPurchase,
  type PurchaseState,
} from "../_shared/billing.ts";
import { grantPlayPurchase } from "../_shared/entitlements.ts";

export interface Deps {
  db: any;
  verify: (
    packageName: string,
    sku: string,
    token: string,
    sa: string | undefined,
  ) => Promise<PurchaseState>;
  secret?: string;
  fetchImpl?: typeof fetch;
  consume?: (
    packageName: string,
    sku: string,
    token: string,
    sa: string | undefined,
  ) => Promise<boolean>;
}

function json(status: number, body: unknown) {
  return new Response(JSON.stringify(body), { status });
}

export async function handler(req: Request, deps: Deps): Promise<Response> {
  const authHeader = req.headers.get("authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) return json(401, { message: "no auth" });
  const { data: { user }, error } = await deps.db.auth.getUser(authHeader.slice(7));
  if (error || !user) return json(401, { message: "bad jwt" });

  let body: Record<string, unknown>;
  try { body = await req.json(); } catch { return json(400, { message: "bad request" }); }
  const token = typeof body.token === "string" ? body.token : "";
  const sku = typeof body.sku === "string" ? body.sku : "";
  if (!token || !sku) return json(400, { message: "missing token or sku" });

  // Play purchase tokens are URL-safe base64 and may contain `.` and `~`.
  // Stripping those characters produced a 404 at Google for a valid token.
  const cleanToken = token.trim();
  if (!/^[A-Za-z0-9._~-]{10,4096}$/.test(cleanToken)) {
    return json(400, { message: "bad token" });
  }
  const cleanSku = sku.replace(/[^A-Za-z0-9._-]/g, "");
  const packageName = Deno.env.get("ANDROID_PACKAGE_NAME") ?? "dz.sntp.market";
  const serviceAccount = deps.secret ?? Deno.env.get("GOOGLE_SERVICE_ACCOUNT_JSON");

  // One-time ad boost. Order is the safety property:
  //   replay-from-ledger -> verify at Google -> reserve the token -> build
  //   campaign+item -> link ledger -> consume LAST.
  // Consuming before the ledger existed stranded paid purchases on any
  // later failure (token spent, no campaign, no record); consuming last
  // means every failure above it can clean up and the buyer's restore()
  // simply retries with the still-owned token.
  const adSku = ONE_TIME_AD_SKUS[cleanSku];
  if (adSku) {
    const shopId = typeof body.shop_id === "string" ? body.shop_id.trim() : "";
    if (!shopId) return json(400, { message: "shop_id required" });

    const { data: prior } = await deps.db.from("ad_purchases")
      .select("campaign_id, created_at").eq("purchase_token", cleanToken).maybeSingle();
    if (prior?.campaign_id) {
      return json(200, { granted: true, campaign_id: prior.campaign_id, replay: true });
    }
    if (prior) {
      // A reservation with no campaign: either a concurrent first attempt is
      // still building (answer 500, the client's restore retries), or a
      // crashed attempt left it behind. Only the stale one is reclaimable —
      // consumption happens last, so a reservation this old never spent the
      // token and deleting it cannot double-grant.
      const ageMs = Date.now() - new Date(prior.created_at as string).getTime();
      if (ageMs > 10 * 60_000) {
        await deps.db.from("ad_purchases").delete()
          .eq("purchase_token", cleanToken);
      } else {
        return json(500, { message: "grant in progress" });
      }
    }

    const verdict = await deps.verify(packageName, cleanSku, cleanToken, serviceAccount);
    if (verdict.unverifiable) return json(502, { message: "verification unavailable" });
    if (!verdict.active) return json(403, { message: "purchase not verified" });

    // Resolve the device from the authenticated user; never from the request.
    const { data: profile } = await deps.db.from("profiles")
      .select("device_id").eq("user_id", user.id).single();
    if (!profile?.device_id) return json(403, { message: "device not linked" });

    const { data: shop } = await deps.db
      .from("shops")
      .select(
        "id, market_slug, name, phone, whatsapp, description_ar, image_path, lat, lng, owner_device, owner_id, active",
      )
      .eq("id", shopId)
      .maybeSingle();
    if (!shop) return json(404, { message: "shop not found" });
    if (!shop.active) return json(400, { message: "shop inactive" });
    const owned = shop.owner_id === user.id || shop.owner_device === profile.device_id;
    if (!owned) return json(403, { message: "not your shop" });

    // Reserve the token before creating anything visible. The unique token
    // is the one-grant lock: a concurrent duplicate fails here and replays.
    const { error: reserveError } = await deps.db.from("ad_purchases").insert({
      purchase_token: cleanToken,
      user_id: user.id,
      shop_id: shop.id,
      product_id: cleanSku,
      campaign_id: null,
    });
    if (reserveError) {
      const { data: winner } = await deps.db.from("ad_purchases")
        .select("campaign_id").eq("purchase_token", cleanToken).maybeSingle();
      if (winner?.campaign_id) {
        return json(200, { granted: true, campaign_id: winner.campaign_id, replay: true });
      }
      return json(500, { message: "reservation failed" });
    }
    const releaseReservation = async () => {
      await deps.db.from("ad_purchases").delete()
        .eq("purchase_token", cleanToken);
    };

    const now = new Date();
    const ends = new Date(now.getTime() + adSku.days * 86_400_000);
    const { data: campaign, error: campError } = await deps.db
      .from("ad_campaigns")
      .insert({
        market_slug: shop.market_slug,
        advertiser_name: shop.name,
        package: "ten_shops_10d",
        starts_at: now.toISOString(),
        ends_at: ends.toISOString(),
        active: true,
        nationwide: adSku.nationwide,
      })
      .select("id")
      .single();
    if (campError || !campaign) {
      await releaseReservation();
      return json(500, { message: campError?.message ?? "campaign failed" });
    }

    const { error: itemError } = await deps.db.from("ad_items").insert({
      campaign_id: campaign.id,
      shop_id: shop.id,
      title: shop.name,
      description: shop.description_ar ?? null,
      image_path: shop.image_path ?? null,
      phone: shop.phone ?? null,
      whatsapp: shop.whatsapp ?? null,
      lat: shop.lat ?? null,
      lng: shop.lng ?? null,
      sort_order: 0,
    });
    if (itemError) {
      await deps.db.from("ad_campaigns").delete().eq("id", campaign.id);
      await releaseReservation();
      return json(500, { message: itemError.message ?? "item failed" });
    }

    const { error: linkError } = await deps.db.from("ad_purchases")
      .update({ campaign_id: campaign.id })
      .eq("purchase_token", cleanToken);
    if (linkError) {
      await deps.db.from("ad_items")
        .delete().eq("campaign_id", campaign.id);
      await deps.db.from("ad_campaigns").delete().eq("id", campaign.id);
      await releaseReservation();
      return json(500, { message: "purchase ledger failed" });
    }

    const consume = deps.consume ??
      ((p: string, s: string, t: string, sa: string | undefined) =>
        consumeOneTimePurchase(p, s, t, sa, deps.fetchImpl));
    const consumed = await consume(packageName, cleanSku, cleanToken, serviceAccount);
    if (!consumed) {
      await deps.db.from("ad_items").delete().eq("campaign_id", campaign.id);
      await deps.db.from("ad_campaigns").delete().eq("id", campaign.id);
      await releaseReservation();
      return json(502, { message: "consume failed" });
    }

    await deps.db.from("billing_events").insert({
      purchase_token: cleanToken,
      type: "ad_verify",
      payload: { sku: cleanSku, shop_id: shop.id, campaign_id: campaign.id },
    });

    return json(200, { granted: true, campaign_id: campaign.id });
  }

  const verdict = await deps.verify(packageName, cleanSku, cleanToken, serviceAccount);
  if (verdict.unverifiable) return json(502, { message: "verification unavailable" });
  if (!verdict.active) return json(403, { message: "purchase not verified" });

  const { data: profile } = await deps.db.from("profiles")
    .select("device_id").eq("user_id", user.id).single();
  if (!profile?.device_id) return json(403, { message: "device not linked" });

  // A token belongs to the device that first verified it. RTDN may have
  // recorded the purchase first with device_id "pending" (Google notified
  // before the client verified): that placeholder is unclaimed and this
  // verified device attaches it — conditionally, so two racing devices
  // cannot both claim it.
  const { data: existing } = await deps.db.from("purchases")
    .select("device_id").eq("purchase_token", cleanToken).maybeSingle();
  if (
    existing?.device_id && existing.device_id !== "pending" &&
    existing.device_id !== profile.device_id
  ) {
    await deps.db.from("billing_events").insert({
      purchase_token: cleanToken,
      type: "verify_conflict",
      payload: { sku: cleanSku },
    });
    return json(409, { message: "token belongs to another device" });
  }

  const fields = {
    device_id: profile.device_id,
    sku: cleanSku,
    state: "ACTIVE",
    expires_at: verdict.expiresAtMs
      ? new Date(verdict.expiresAtMs).toISOString()
      : null,
    updated_at: new Date().toISOString(),
  };
  if (existing?.device_id === "pending") {
    const { data: attached, error: attachError } = await deps.db.from("purchases")
      .update(fields)
      .eq("purchase_token", cleanToken)
      .eq("device_id", "pending")
      .select("purchase_token");
    if (attachError || !attached || attached.length === 0) {
      return json(409, { message: "token belongs to another device" });
    }
  } else {
    const { error: purchaseError } = await deps.db.from("purchases").upsert({
      purchase_token: cleanToken,
      ...fields,
    }, { onConflict: "purchase_token" });
    if (purchaseError) return json(500, { message: "purchase write failed" });
  }

  const grant = await grantPlayPurchase(
    deps.db,
    profile.device_id,
    cleanSku,
    verdict.expiresAtMs,
  );
  if (!grant.granted) return json(500, { message: grant.reason ?? "grant failed" });

  const { error: eventError } = await deps.db.from("billing_events").insert({
    purchase_token: cleanToken,
    type: "verify",
    payload: { sku: cleanSku, state: verdict.state, tier: grant.tier },
  });
  if (eventError) return json(500, { message: "billing event write failed" });

  return json(200, {
    granted: true,
    tier: grant.tier,
    expires_at: verdict.expiresAtMs,
  });
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, {
    db,
    verify: (p, s, t, sa) => verifyPurchase(p, s, t, sa),
  }));
}
