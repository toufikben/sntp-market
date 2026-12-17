export interface Deps {
  db: any;
  /** Injectable clock so the window can be tested without waiting an hour. */
  now?: () => Date;
}

const KINDS = new Set(["wrong_time", "wrong_shop", "ad", "other"]);

/**
 * Reports one trader may file per hour.
 *
 * This is the only write in the project with nothing bounding it: votes hit a
 * settled-day cap, forecasts and free boosts are upserts on a unique key, ad
 * requests are stopped by the per-shop partial index. A report row has no key,
 * so any confirmed session could post them as fast as the network allows and
 * bury the owner's review queue — the one place real complaints are read —
 * under rows nobody will ever open. Ten an hour is far above what an honest
 * session needs (the dialog shows a "sent" screen and must be reopened for
 * each one) and far below what a script produces.
 */
const MAX_PER_HOUR = 10;

export async function handler(req: Request, deps: Deps): Promise<Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) {
    return new Response(JSON.stringify({ message: "no auth" }), { status: 401 });
  }
  const { data: { user }, error } = await deps.db.auth.getUser(auth.slice(7));
  if (error || !user) {
    return new Response(JSON.stringify({ message: "bad jwt" }), { status: 401 });
  }

  let body: Record<string, unknown>;
  try { body = await req.json(); } catch {
    return new Response(JSON.stringify({ message: "bad request" }), { status: 400 });
  }
  const kind = body.kind;
  const text = typeof body.text === "string" ? body.text.trim() : "";
  const market = typeof body.market === "string" ? body.market : "";
  if (typeof kind !== "string" || !KINDS.has(kind)) {
    return new Response(JSON.stringify({ message: "bad kind" }), { status: 400 });
  }
  if (text.length === 0 || text.length > 2000 || !market) {
    return new Response(JSON.stringify({ message: "bad text" }), { status: 400 });
  }

  // Coarse per-user window, checked before the insert. Not a security boundary
  // (a second account gets its own allowance) but the only thing standing
  // between a script and an unbounded review queue.
  const since = new Date((deps.now?.() ?? new Date()).getTime() - 3_600_000).toISOString();
  const { data: recent, error: countError } = await deps.db.from("feedback")
    .select("id")
    .eq("user_id", user.id)
    .gte("created_at", since)
    .limit(MAX_PER_HOUR);
  if (countError) {
    return new Response(JSON.stringify({ message: "insert failed" }), { status: 400 });
  }
  if ((recent ?? []).length >= MAX_PER_HOUR) {
    return new Response(JSON.stringify({ message: "too many reports" }), { status: 429 });
  }

  const { error: insertError } = await deps.db.from("feedback").insert({
    user_id: user.id,
    market_slug: market,
    kind,
    text: text.slice(0, 2000),
    status: "open",
  });
  if (insertError) {
    return new Response(JSON.stringify({ message: "insert failed" }), { status: 400 });
  }
  return new Response(JSON.stringify({ message: "ok" }), { status: 200 });
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, { db }));
}
