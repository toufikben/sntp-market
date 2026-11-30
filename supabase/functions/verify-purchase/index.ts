import { verifyPurchase, type PurchaseState } from "../_shared/billing.ts";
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
  const verdict = await deps.verify(
    Deno.env.get("ANDROID_PACKAGE_NAME") ?? "dz.sntp.market",
    cleanSku,
    cleanToken,
    deps.secret ?? Deno.env.get("GOOGLE_SERVICE_ACCOUNT_JSON"),
  );
  if (!verdict.active) return json(403, { message: "purchase not verified" });

  // Resolve the device from the authenticated user; never from the request.
  const { data: profile } = await deps.db.from("profiles")
    .select("device_id").eq("user_id", user.id).single();
  if (!profile?.device_id) return json(403, { message: "device not linked" });

  // A token belongs to the device that first verified it. Letting a second
  // account overwrite device_id would let a leaked token claim someone else's
  // purchase.
  const { data: existing } = await deps.db.from("purchases")
    .select("device_id").eq("purchase_token", cleanToken).maybeSingle();
  if (existing?.device_id && existing.device_id !== profile.device_id) {
    await deps.db.from("billing_events").insert({
      purchase_token: cleanToken,
      type: "verify_conflict",
      payload: { sku: cleanSku },
    });
    return json(409, { message: "token belongs to another device" });
  }

  const { error: purchaseError } = await deps.db.from("purchases").upsert({
    purchase_token: cleanToken,
    device_id: profile.device_id,
    sku: cleanSku,
    state: "ACTIVE",
    expires_at: verdict.expiresAtMs
      ? new Date(verdict.expiresAtMs).toISOString()
      : null,
    updated_at: new Date().toISOString(),
  }, { onConflict: "purchase_token" });
  if (purchaseError) return json(500, { message: "purchase write failed" });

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
