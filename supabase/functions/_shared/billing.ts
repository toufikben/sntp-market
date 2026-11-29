import { googleAccessToken } from "./google.ts";

const PUBLISHER_URL =
  "https://androidpublisher.googleapis.com/androidpublisher/v3/applications";

export interface PurchaseState {
  active: boolean;
  expiresAtMs: number | null;
  state: string;
}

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
): Promise<PurchaseState> {
  const empty: PurchaseState = { active: false, expiresAtMs: null, state: "UNKNOWN" };
  if (!sku || !token || !serviceAccountJson) return empty;

  const access = await googleAccessToken(
    serviceAccountJson,
    "https://www.googleapis.com/auth/androidpublisher",
    fetchFn,
  );
  if (!access) return empty;

  // Subscription and one-time products live at different paths. Try both.
  const base = `${PUBLISHER_URL}/${packageName}/purchases`;
  const candidates = [
    { url: `${base}/subscriptions/${sku}/tokens/${token}`, kind: "subscription" },
    { url: `${base}/products/${sku}/tokens/${token}`, kind: "product" },
  ];
  for (const c of candidates) {
    const resp = await fetchFn(c.url, { headers: { Authorization: `Bearer ${access}` } });
    if (!resp.ok) continue;
    const data = await resp.json();
    const ms = Number(data.expiryTimeMillis ?? data.expirationTimeMillis ?? 0);
    const active = data.purchaseState === 1 || c.kind === "product";
    return {
      active,
      expiresAtMs: ms > 0 ? ms : null,
      state: c.kind,
    };
  }
  return empty;
}
