/**
 * The single place where a verified Play purchase becomes an entitlement.
 *
 * Before this existed `verify-purchase` wrote `purchases` and returned
 * `granted: true`, but nothing ever wrote `entitlements`, so `my_entitlement()`
 * stayed empty and a paying user remained on the free tier.
 */

const RANK: Record<string, number> = { free: 0, pro: 1, boutique: 2 };

export interface GrantResult {
  granted: boolean;
  tier?: string;
  reason?: string;
}

export async function grantPlayPurchase(
  db: any,
  deviceId: string,
  sku: string,
  expiresAtMs: number | null,
): Promise<GrantResult> {
  const { data: product, error: productError } = await db
    .from("products")
    .select("tier")
    .eq("sku", sku)
    .eq("active", true)
    .maybeSingle();
  if (productError) return { granted: false, reason: "product lookup failed" };
  if (!product?.tier) return { granted: false, reason: "unknown sku" };

  const { data: current } = await db
    .from("entitlements")
    .select("tier, source, expires_at")
    .eq("device_id", deviceId)
    .maybeSingle();

  const currentLive = current &&
    (current.expires_at === null || new Date(current.expires_at).getTime() > Date.now());
  const currentRank = currentLive ? (RANK[current.tier] ?? 0) : 0;
  const purchasedRank = RANK[product.tier] ?? 0;

  // An admin or lifetime promo grant must not be silently replaced by a smaller
  // paid plan. A paid row always wins over another paid row (renewal/upgrade).
  if (currentLive && current.source !== "play" && currentRank >= purchasedRank) {
    return { granted: true, tier: current.tier, reason: "existing grant kept" };
  }

  const { error } = await db.from("entitlements").upsert({
    device_id: deviceId,
    tier: product.tier,
    source: "play",
    expires_at: expiresAtMs ? new Date(expiresAtMs).toISOString() : null,
    updated_at: new Date().toISOString(),
  }, { onConflict: "device_id" });
  if (error) return { granted: false, reason: "entitlement write failed" };

  return { granted: true, tier: product.tier };
}

/**
 * Revokes only a Play-sourced entitlement, and only when no other active
 * purchase remains for the device. A refund for one SKU must not cancel a second
 * live subscription, and must never erase an admin/promo grant.
 */
export async function revokePlayPurchase(
  db: any,
  deviceId: string,
  token: string,
): Promise<boolean> {
  const { data: others } = await db
    .from("purchases")
    .select("purchase_token, expires_at, state")
    .eq("device_id", deviceId)
    .neq("purchase_token", token);

  const now = Date.now();
  const stillActive = (others ?? []).some((p: any) =>
    p.state === "ACTIVE" &&
    (p.expires_at === null || new Date(p.expires_at).getTime() > now)
  );
  if (stillActive) return false;

  const { error } = await db.from("entitlements")
    .update({
      tier: "free",
      source: "play",
      expires_at: null,
      updated_at: new Date().toISOString(),
    })
    .eq("device_id", deviceId)
    .eq("source", "play");
  return !error;
}
