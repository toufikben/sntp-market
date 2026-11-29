import { verifyPurchase, type PurchaseState } from "../_shared/billing.ts";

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
  if (!verdict.active) return { granted: false, reason: "not active" };

  const existing = await deps.db.from("purchases")
    .select("device_id").eq("purchase_token", token).single();
  const deviceId = existing?.data?.device_id ?? "pending";
  await deps.db.from("purchases").upsert({
    purchase_token: token,
    device_id: deviceId,
    sku,
    state: verdict.state.toUpperCase(),
    expires_at: verdict.expiresAtMs ? new Date(verdict.expiresAtMs).toISOString() : null,
    updated_at: new Date().toISOString(),
  }, { onConflict: "purchase_token" });
  return { granted: true };
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve(async (req) => {
    const auth = req.headers.get("authorization") ?? "";
    if (auth !== `Bearer ${Deno.env.get("RTDN_WEBHOOK_SECRET") ?? "__unset__"}`) {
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
    return new Response(JSON.stringify(result), { status: result.granted ? 200 : 202 });
  });
}
