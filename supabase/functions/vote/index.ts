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

  // Phase B gating: voting is traders-only. Guests keep reading everything;
  // the client prompts registration instead of casting an anonymous vote.
  const confirmed = (user as any).email_confirmed_at ?? (user as any).confirmed_at;
  if (!confirmed) return json(403, "trader account required");

  const { data: profile } = await admin.from("profiles")
    .select("device_id, role").eq("user_id", user.id).single();
  if (!profile?.device_id) return json(403, "device not linked");
  // A confirmed email alone is not a trader: this path inserts straight
  // into reports (which recompute and count), so it must clear the same
  // role bar as trader-vote, or any registered email bypasses both the
  // trader gate and the editable-vote model.
  if (!["trader", "admin", "owner"].includes(profile.role)) {
    return json(403, "trader account required");
  }

  const requestHash = `vote:${body.market_slug}:${body.nonce}`;
  const ok = await verify(body.nonce, body.integrity_token, requestHash, user.id);
  if (!ok) return json(403, "integrity failed");

  // Same cutoff as trader-vote: after the scheduled close the day is
  // settled history, and a late reports row must not rewrite it.
  const day = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Africa/Algiers", year: "numeric", month: "2-digit", day: "2-digit",
  }).format(new Date());
  const { data: cutoff, error: cutoffError } = await admin
    .rpc("vote_cutoff", { p_slug: body.market_slug, p_day: day })
    .single();
  if (cutoffError || !cutoff) return json(400, "bad market");
  if (Date.now() >= new Date(cutoff as string).getTime()) {
    return json(409, "voting closed");
  }

  const reason = typeof body.reason === "string" && body.reason.length <= 200
    ? body.reason
    : null;

  // Settled-day cap (guest path): once today's counted tally is overwhelming
  // or the per-market voter ceiling is reached, further votes only fill the
  // database. The reports trigger still validates and recomputes as before;
  // this is the same early-stop rule trader-vote applies to trader rows.
  if (profile.device_id) {
    const nowDate = new Date();
    const parts = new Intl.DateTimeFormat("en-CA", {
      timeZone: "Africa/Algiers", year: "numeric", month: "2-digit", day: "2-digit",
    }).format(nowDate).split("-").map(Number);
    const dayStartUtc = new Date(Date.UTC(parts[0], parts[1] - 1, parts[2]) - 3_600_000);
    const { data: todays } = await admin.from("reports")
      .select("device_id, status, weight")
      .eq("market_slug", body.market_slug)
      .eq("counted", true)
      .gte("server_time", dayStartUtc.toISOString())
      .limit(500);
    const rows = (todays ?? []) as any[];
    const alreadyVoted = rows.some((r: any) => r.device_id === profile.device_id);
    if (!alreadyVoted) {
      const { data: market } = await admin.from("markets")
        .select("max_voters_per_day")
        .eq("slug", body.market_slug)
        .maybeSingle();
      const maxVoters = Number((market as any)?.max_voters_per_day ?? 40);
      const byDevice = new Map<string, any>();
      for (const r of rows) byDevice.set(r.device_id, r);
      const distinct = byDevice.size;
      let openW = 0;
      let closedW = 0;
      for (const r of byDevice.values()) {
        const w = Number(r.weight ?? 0);
        if (r.status === "open") openW += w; else closedW += w;
      }
      const total = openW + closedW;
      const settled = distinct >= maxVoters ||
        (distinct >= 5 && total > 0 && Math.max(openW, closedW) / total >= 0.85);
      if (settled) return json(409, "day settled");
    }
  }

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
