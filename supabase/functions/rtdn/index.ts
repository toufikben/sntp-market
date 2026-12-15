import {
  ONE_TIME_AD_SKUS,
  verifyPurchase,
  type PurchaseState,
} from "../_shared/billing.ts";
import { grantPlayPurchase, revokePlayPurchase } from "../_shared/entitlements.ts";

export interface Deps {
  db: any;
  verify: (
    packageName: string,
    sku: string,
    token: string,
    sa: string | undefined,
  ) => Promise<PurchaseState>;
  secret?: string;
}

/**
 * Real-time developer notification. Notification alone is only a hint: a
 * cancelled/refunded token can still arrive, and anyone who can post to the
 * endpoint could invent one. Google is queried for the current state before
 * anything is granted.
 */
export async function handleNotification(
  msg: Record<string, any>,
  deps: Deps,
): Promise<{ granted: boolean; reason?: string }> {
  const notification =
    msg.subscriptionNotification ?? msg.oneTimeProductNotification ?? msg.testNotification;
  const token = notification?.purchaseToken;
  const sku = notification?.productId ?? msg.productId;
  if (!token || !sku) return { granted: false, reason: "no token" };

  await deps.db.from("billing_events").insert({
    purchase_token: token,
    type: "rtdn",
    payload: msg,
  });

  const verdict = await deps.verify(
    Deno.env.get("ANDROID_PACKAGE_NAME") ?? "dz.sntp.market",
    sku,
    token,
    deps.secret ?? Deno.env.get("GOOGLE_SERVICE_ACCOUNT_JSON"),
  );

  // Unverifiable is not inactive: a Google outage or missing service account
  // must neither grant nor revoke. The caller answers 500 so Pub/Sub retries
  // instead of treating the notification as handled.
  if (verdict.unverifiable) {
    return { granted: false, reason: "unverifiable" };
  }

  // One-time ad boosts: the grant already happened at verify time (consumed
  // there); RTDN's only job is the refund path - take that campaign down.
  if (ONE_TIME_AD_SKUS[sku]) {
    if (verdict.active) {
      return { granted: false, reason: "one-time already granted at verify" };
    }
    const { data: adPurchase } = await deps.db.from("ad_purchases")
      .select("campaign_id").eq("purchase_token", token).maybeSingle();
    if (adPurchase?.campaign_id) {
      await deps.db.from("ad_purchases")
        .update({ revoked_at: new Date().toISOString() })
        .eq("purchase_token", token);
      await deps.db.from("ad_campaigns")
        .update({ active: false })
        .eq("id", adPurchase.campaign_id);
    }
    return { granted: false, reason: "ad revoked" };
  }

  const existing = await deps.db.from("purchases")
    .select("device_id").eq("purchase_token", token).maybeSingle();
  // `existing` is the full PostgREST response here (not destructured), so
  // the row lives under .data — verified against the working tests.
  const deviceId = existing?.data?.device_id ?? "pending";

  await deps.db.from("purchases").upsert({
    purchase_token: token,
    device_id: deviceId,
    sku,
    state: verdict.active ? "ACTIVE" : "EXPIRED",
    expires_at: verdict.expiresAtMs ? new Date(verdict.expiresAtMs).toISOString() : null,
    updated_at: new Date().toISOString(),
  }, { onConflict: "purchase_token" });

  if (!verdict.active) {
    // Refund, cancellation, expiry, hold: remove only a Play grant, and only if
    // this device has no other live purchase. The previous code recorded the
    // event but left the entitlement in place forever.
    if (deviceId !== "pending") await revokePlayPurchase(deps.db, deviceId, token);
    return { granted: false, reason: "not active" };
  }

  if (deviceId === "pending") {
    // Google notified before the client verified. Keep the row so the later
    // verify-purchase call can attach it; grant nothing yet.
    return { granted: false, reason: "device not linked yet" };
  }

  const grant = await grantPlayPurchase(deps.db, deviceId, sku, verdict.expiresAtMs);
  return { granted: grant.granted, reason: grant.reason };
}

/** Constant-time comparison so the secret cannot be recovered byte by byte. */
function timingSafeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve(async (req) => {
    const auth = req.headers.get("authorization") ?? "";
    const secret = Deno.env.get("RTDN_WEBHOOK_SECRET") ?? "";
    // Fail closed: a missing secret must stop the function, not accept a
    // guessable literal. Pub/Sub should be configured with this exact value.
    if (secret.length < 16) return new Response("not configured", { status: 500 });
    const given = auth.startsWith("Bearer ") ? auth.slice(7) : "";
    if (!timingSafeEqual(given, secret)) {
      return new Response("unauthorized", { status: 401 });
    }
    const envelope = await req.json();
    const msg = envelope.message?.data
      ? JSON.parse(atob(envelope.message.data.replace(/-/g, "+").replace(/_/g, "/")))
      : envelope;
    const result = await handleNotification(msg, {
      db,
      verify: (p, s, t, sa) => verifyPurchase(p, s, t, sa),
    });
    // 500 asks Pub/Sub to redeliver: only for the unverifiable case, where
    // nothing was decided and a retry may succeed. Everything else is a
    // handled notification (202) — redelivering a settled revoke loops.
    const status = result.granted ? 200 : result.reason === "unverifiable" ? 500 : 202;
    return new Response(JSON.stringify(result), { status });
  });
}
