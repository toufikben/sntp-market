import { verifyIntegrity } from "../_shared/integrity.ts";

export interface Deps {
  db: any;
  verify?: (
    nonce: string,
    token: string,
    hash: string,
    userId: string,
    db: any,
  ) => Promise<boolean>;
  cfg?: Record<string, unknown>;
}

function json(status: number, message: string) {
  return new Response(JSON.stringify({ message }), { status });
}

/** Writes to the moderation queue only. Never publishes a shop directly. */
export async function handler(req: Request, deps: Deps): Promise<Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return json(401, "no auth");
  const { data: { user }, error } = await deps.db.auth.getUser(auth.slice(7));
  if (error || !user) return json(401, "bad jwt");

  let body: Record<string, any>;
  try { body = await req.json(); } catch { return json(400, "bad request"); }
  if (!body.nonce || !body.integrity_token || typeof body.market !== "string") {
    return json(400, "bad request");
  }
  const hash = `submit_shop:${body.market}:${body.nonce}`;
  const verify = deps.verify ?? verifyIntegrity;
  const ok = await (verify as (...args: any[]) => Promise<boolean>)(
    body.nonce,
    body.integrity_token,
    hash,
    user.id,
    deps.db,
    ...(deps.cfg ? [deps.cfg] : []),
  );
  if (!ok) return json(403, "integrity failed");

  const name = typeof body.name === "string" ? body.name.trim() : "";
  if (!name || name.length > 120) return json(400, "bad name");
  if (body.lat != null && (Math.abs(body.lat) > 90 || Math.abs(body.lng) > 180)) {
    return json(400, "bad coords");
  }
  if ((body.lat == null) !== (body.lng == null)) return json(400, "incomplete coords");

  const { error: insertError } = await deps.db.from("shop_claims").insert({
    user_id: user.id,
    market_slug: body.market,
    shop_id: body.shopId ?? null,
    name,
    category: body.category ?? null,
    phone: body.phone ?? null,
    whatsapp: body.whatsapp ?? null,
    shop_number: body.shopNumber ?? null,
    description: body.description ?? null,
    image_path: body.imagePath ?? null,
    lat: body.lat ?? null,
    lng: body.lng ?? null,
  });
  if (insertError) return json(400, insertError.message ?? "insert failed");
  return json(200, "pending review");
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, { db }));
}
