export interface Deps {
  db: any;
  now?: () => Date;
}

function json(status: number, body: unknown) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

/**
 * Claims the monthly free market ad boost for an active Pro subscriber.
 *
 * Automatic by design: eligibility is the entitlement row itself (tier
 * pro/boutique, not expired - Play subscription, first-500 promo and admin
 * grants all count), checked at claim time against the caller's linked
 * device. One grant per user per Africa/Algiers calendar month, enforced by
 * the free_boost_claims primary key: a second tap (same or another shop)
 * answers with the campaign already granted that month.
 *
 * The campaign is the usual ten_shops_10d package with a 10-day window,
 * market-scoped, created active from the shop snapshot - the same shape a
 * paid ad_market_7d purchase produces, minus the payment.
 */
export async function handler(req: Request, deps: Deps): Promise<Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return json(401, { message: "no auth" });
  const { data: { user }, error } = await deps.db.auth.getUser(auth.slice(7));
  if (error || !user) return json(401, { message: "bad jwt" });

  const confirmed = (user as any).email_confirmed_at ?? (user as any).confirmed_at;
  if (!confirmed) return json(403, { message: "trader account required" });

  let body: Record<string, any>;
  try { body = await req.json(); } catch { return json(400, { message: "bad request" }); }
  const shopId = typeof body.shop_id === "string" ? body.shop_id.trim() : "";
  if (!shopId) return json(400, { message: "shop_id required" });

  const { data: profile } = await deps.db
    .from("profiles")
    .select("device_id")
    .eq("user_id", user.id)
    .maybeSingle();
  const deviceId = profile?.device_id as string | null | undefined;
  if (!deviceId) return json(403, { message: "device not linked" });

  const now = (deps.now ?? (() => new Date()))();
  const period = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Africa/Algiers",
    year: "numeric",
    month: "2-digit",
  }).format(now);

  // Replay first: one grant per month, whatever shop it was spent on.
  const { data: prior } = await deps.db
    .from("free_boost_claims")
    .select("campaign_id, shop_id")
    .eq("user_id", user.id)
    .eq("period", period)
    .maybeSingle();
  if (prior) {
    return json(200, { granted: true, campaign_id: prior.campaign_id, replay: true });
  }

  const { data: entitlement } = await deps.db
    .from("entitlements")
    .select("tier, expires_at")
    .eq("device_id", deviceId)
    .maybeSingle();
  const tier = entitlement?.tier as string | undefined;
  const expires = entitlement?.expires_at ? new Date(entitlement.expires_at as string) : null;
  const isPro = (tier === "pro" || tier === "boutique") &&
    (expires === null || expires.getTime() > now.getTime());
  if (!isPro) return json(403, { message: "pro required" });

  const { data: shop } = await deps.db
    .from("shops")
    .select(
      "id, market_slug, name, phone, whatsapp, description_ar, image_path, lat, lng, owner_device, owner_id, active",
    )
    .eq("id", shopId)
    .maybeSingle();
  if (!shop) return json(404, { message: "shop not found" });
  const owned = shop.owner_id === user.id || shop.owner_device === deviceId;
  if (!owned) return json(403, { message: "not your shop" });
  if (!shop.active) return json(400, { message: "shop inactive" });

  // Reserve the month's grant BEFORE creating anything visible. The primary
  // key is the one-grant-per-month lock: if two taps race, the loser hits
  // this insert first and replays the winner - instead of leaving an active
  // campaign behind with no claim to account for it.
  const { error: claimError } = await deps.db.from("free_boost_claims").insert({
    user_id: user.id,
    period,
    shop_id: shop.id,
    campaign_id: null,
  });
  if (claimError) {
    const { data: winner } = await deps.db
      .from("free_boost_claims")
      .select("campaign_id")
      .eq("user_id", user.id)
      .eq("period", period)
      .maybeSingle();
    if (winner) return json(200, { granted: true, campaign_id: winner.campaign_id, replay: true });
    return json(500, { message: "claim failed" });
  }

  const releaseClaim = async () => {
    await deps.db
      .from("free_boost_claims")
      .delete()
      .eq("user_id", user.id)
      .eq("period", period);
  };

  // 10 days, not 7: Pro's free boost was extended to match the ceiling the
  // ten_shops_10d package already allows (owner decision, 18 Dec 2026). The
  // window is still checked by ad_package_window, so the ceiling is not a
  // promise this line can break on its own.
  const ends = new Date(now.getTime() + 10 * 86_400_000);
  const { data: campaign, error: campError } = await deps.db
    .from("ad_campaigns")
    .insert({
      market_slug: shop.market_slug,
      advertiser_name: shop.name,
      package: "ten_shops_10d",
      starts_at: now.toISOString(),
      ends_at: ends.toISOString(),
      active: true,
      nationwide: false,
    })
    .select("id")
    .single();
  if (campError || !campaign) {
    await releaseClaim();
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
    await releaseClaim();
    return json(500, { message: itemError.message ?? "item failed" });
  }

  const { error: linkError } = await deps.db
    .from("free_boost_claims")
    .update({ campaign_id: campaign.id })
    .eq("user_id", user.id)
    .eq("period", period);
  if (linkError) {
    await deps.db.from("ad_campaigns").delete().eq("id", campaign.id);
    await releaseClaim();
    return json(500, { message: "claim link failed" });
  }

  return json(200, { granted: true, campaign_id: campaign.id });
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, { db }));
}
