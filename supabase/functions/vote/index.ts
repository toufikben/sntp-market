import { verifyIntegrity } from "../_shared/integrity.ts";

/** Shape the deployed Deno function needs; kept injectable for the tests. */
export interface VoteDeps {
  admin: any;
  verify: (
    nonce: string,
    token: string,
    requestHash: string,
    userId: string,
  ) => Promise<boolean>;
}

function json(status: number, message: string) {
  return new Response(JSON.stringify({ message }), { status });
}

export async function handler(req: Request, deps: VoteDeps): Promise<Response> {
  const authHeader = req.headers.get("authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) return json(401, "no auth");

  let body: Record<string, unknown>;
  try {
    body = await req.json();
  } catch {
    return json(400, "bad request");
  }
  if (
    typeof body.nonce !== "string" || !body.nonce ||
    typeof body.market_slug !== "string" || !body.market_slug ||
    (body.status !== "open" && body.status !== "closed") ||
    typeof body.integrity_token !== "string" || !body.integrity_token
  ) {
    return json(400, "bad request");
  }

  const { admin, verify } = deps;
  const { data: { user }, error } = await admin.auth.getUser(authHeader.slice(7));
  if (error || !user) return json(401, "bad jwt");

  const requestHash = `vote:${body.market_slug}:${body.nonce}`;
  const ok = await verify(body.nonce, body.integrity_token, requestHash, user.id, admin);
  if (!ok) return json(403, "integrity failed");

  const { data: profile } = await admin.from("profiles")
    .select("device_id").eq("user_id", user.id).single();
  if (!profile?.device_id) return json(403, "device not linked");

  const reason = typeof body.reason === "string" && body.reason.length <= 200
    ? body.reason
    : null;
  const { error: insertError } = await admin.from("reports").insert({
    market_slug: body.market_slug,
    status: body.status,
    opens_at: typeof body.opens_at === "string" ? body.opens_at : null,
    closes_at: typeof body.closes_at === "string" ? body.closes_at : null,
    reason,
    device_id: profile.device_id,
    lat: typeof body.lat === "number" ? body.lat : null,
    lng: typeof body.lng === "number" ? body.lng : null,
    accuracy_m: typeof body.accuracy_m === "number" ? body.accuracy_m : null,
    client_time: typeof body.client_time === "string" ? body.client_time : null,
  });
  if (insertError) return json(400, insertError.message ?? "insert failed");
  return json(200, "ok");
}

// Production entrypoint: real Supabase client and the real integrity check.
if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const admin = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, {
    admin,
    verify: (nonce, token, hash, userId) =>
      verifyIntegrity(nonce, token, hash, userId, admin),
  }));
}
