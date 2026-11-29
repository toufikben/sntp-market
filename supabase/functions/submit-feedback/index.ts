export interface Deps {
  db: any;
}

const KINDS = new Set(["wrong_time", "wrong_shop", "ad", "other"]);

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
