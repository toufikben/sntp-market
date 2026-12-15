import { googleAccessToken } from "./google.ts";

const PUBLISHER_URL =
  "https://androidpublisher.googleapis.com/androidpublisher/v3/applications";

export interface PurchaseState {
  active: boolean;
  expiresAtMs: number | null;
  state: string;
  /**
   * True when Google could not be asked at all (no service account, no
   * access token, network/5xx failure). Distinct from a definitive
   * inactive verdict: callers must not revoke anything on "unverifiable" —
   * a transient Google outage once turned every paying subscriber's
   * entitlement off because inactive and unreachable looked identical.
   */
  unverifiable?: boolean;
}

/**
 * One-time ad products: consumable in Play, so each purchase grants a fresh
 * 7-day campaign and the same SKU can be bought again afterwards. The
 * nationwide flag mirrors the campaign's own reach (one market vs every
 * market). Keep in sync with BillingManager.ONE_TIME_SKUS on the client.
 */
export const ONE_TIME_AD_SKUS: Record<string, { nationwide: boolean; days: number }> = {
  ad_market_7d: { nationwide: false, days: 7 },
  ad_national_7d: { nationwide: true, days: 7 },
};

/**
 * Verifies a purchase token against Google Play before any entitlement is
 * granted. A missing service account fails closed; nothing here trusts a token
 * supplied by the client as evidence of payment.
 */
export async function verifyPurchase(
  packageName: string,
  sku: string,
  token: string,
  serviceAccountJson: string | undefined,
  fetchFn: typeof fetch = fetch,
  nowMs: number = Date.now(),
): Promise<PurchaseState> {
  const empty: PurchaseState = { active: false, expiresAtMs: null, state: "UNKNOWN" };
  const unverifiable: PurchaseState = { ...empty, unverifiable: true };
  if (!sku || !token || !serviceAccountJson) return unverifiable;

  const access = await googleAccessToken(
    serviceAccountJson,
    "https://www.googleapis.com/auth/androidpublisher",
    fetchFn,
  );
  if (!access) return unverifiable;

  // Subscription and one-time products live at different paths. Try both.
  const base = `${PUBLISHER_URL}/${packageName}/purchases`;
  const candidates = [
    { url: `${base}/subscriptions/${sku}/tokens/${token}`, kind: "subscription" },
    { url: `${base}/products/${sku}/tokens/${token}`, kind: "product" },
  ];
  let sawServerError = false;
  for (const c of candidates) {
    let resp: Response;
    try {
      resp = await fetchFn(c.url, { headers: { Authorization: `Bearer ${access}` } });
    } catch {
      sawServerError = true;
      continue;
    }
    if (!resp.ok) {
      // 404 on both paths is a definitive "not a purchase", but a 5xx (or a
      // thrown fetch) proves nothing about the token.
      if (resp.status >= 500) sawServerError = true;
      continue;
    }
    const data = await resp.json();
    const ms = Number(data.expiryTimeMillis ?? data.expirationTimeMillis ?? 0);
    // Play Billing v3: purchaseState 0 = purchased, 1 = canceled, 2 = pending.
    // The previous check treated 1 as active, so a canceled purchase verified as
    // paid while a real one did not. Never infer activity from the endpoint kind:
    // a one-time product is not active merely because its row exists.
    const purchaseState = Number(data.purchaseState ?? -1);
    const paymentState = data.paymentState === undefined || data.paymentState === null
      ? null
      : Number(data.paymentState);
    // Subscriptions: 0 pending, 1 received, 2 free trial, 3 deferred. Pending and
    // deferred must not grant anything yet.
    const paymentOk = paymentState === null || paymentState === 1 || paymentState === 2;
    const notExpired = !(ms > 0) || ms > nowMs;
    // A consumed one-time purchase is spent: its token must never verify as
    // payable again (the ledger replay in verify-purchase answers first for
    // tokens we granted). Consumption is authoritative over purchaseState.
    const alreadyConsumed = c.kind === "product" && data.consumptionState === 1;
    const active = purchaseState === 0 && paymentOk && notExpired && !alreadyConsumed;
    return {
      active,
      expiresAtMs: ms > 0 ? ms : null,
      state: c.kind,
    };
  }
  return sawServerError ? unverifiable : empty;
}

/**
 * Consumes a one-time purchase server-side. Consumption is what makes the
 * same product buyable again, and it also acknowledges the purchase, so the
 * client must not acknowledge separately (BillingManager skips its ack for
 * one-time SKUs). Returns false on any failure; the caller treats an
 * unconsumed purchase as not granted, and Play refunds unacknowledged
 * purchases after three days - failing closed is the safe side.
 */
export async function consumeOneTimePurchase(
  packageName: string,
  sku: string,
  token: string,
  serviceAccountJson: string | undefined,
  fetchFn: typeof fetch = fetch,
): Promise<boolean> {
  if (!sku || !token || !serviceAccountJson) return false;
  const access = await googleAccessToken(
    serviceAccountJson,
    "https://www.googleapis.com/auth/androidpublisher",
    fetchFn,
  );
  if (!access) return false;
  const url = `${PUBLISHER_URL}/${packageName}/purchases/products/${sku}/tokens/${token}:consume`;
  const resp = await fetchFn(url, {
    method: "POST",
    headers: { Authorization: `Bearer ${access}` },
  });
  return resp.ok;
}
