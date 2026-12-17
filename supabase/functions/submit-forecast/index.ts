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
  /** Injectable clock so the horizon test does not depend on the wall clock. */
  now?: () => Date;
}

interface DayInput {
  date?: unknown;
  status?: unknown;
  opens_at?: unknown;
  closes_at?: unknown;
  note?: unknown;
  client_time?: unknown;
}

function json(status: number, message: string) {
  return new Response(JSON.stringify({ message }), { status });
}

/** "HH:mm" in local market time; anything else is a typo we must not store. */
const TIME = /^([01]\d|2[0-3]):[0-5]\d$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;

function marketDay(d: Date, timeZone = "Africa/Algiers"): string {
  // The client sends dates in market-local time. Comparing them with a UTC day
  // rejected "today" during 23:00–00:00 Algiers (UTC+1) and admitted tomorrow's
  // cell an hour early.
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(d);
  const part = (type: string) => parts.find((p) => p.type === type)?.value ?? "";
  return `${part("year")}-${part("month")}-${part("day")}`;
}

function addDays(day: string, offset: number): string {
  const d = new Date(`${day}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + offset);
  return d.toISOString().slice(0, 10);
}

/**
 * Forecasts are one row per (market, day, user). The upsert key means an edit
 * replaces the caller's own row and can never inflate the voter count.
 */
export async function handler(req: Request, deps: Deps): Promise<Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return json(401, "no auth");
  const { data: { user }, error } = await deps.db.auth.getUser(auth.slice(7));
  if (error || !user) return json(401, "bad jwt");

  // Forecasts feed the trader consensus the week screen shows: confirmed
  // trader accounts only, like every other write that shapes the market's
  // public claim. An anonymous caller with a device link and an integrity
  // token could otherwise stuff the tally.
  const confirmed = (user as any).email_confirmed_at ?? (user as any).confirmed_at;
  if (!confirmed) return json(403, "trader account required");

  let body: Record<string, any>;
  try { body = await req.json(); } catch { return json(400, "bad request"); }

  if (typeof body.market !== "string" || !body.market) return json(400, "bad market");
  if (!body.nonce || !body.integrity_token) return json(400, "bad request");
  const days: DayInput[] = Array.isArray(body.days) ? body.days : [];
  if (days.length === 0 || days.length > 7) return json(400, "1..7 days");

  const now = deps.now ? deps.now() : new Date();
  const today = marketDay(now);
  const lastDay = addDays(today, 7);

  for (const d of days) {
    if (typeof d.date !== "string" || !DATE.test(d.date)) return json(400, "bad date");
    if (d.date < today || d.date > lastDay) return json(400, "date outside horizon");
    if (d.status !== "open" && d.status !== "closed") return json(400, "bad status");
    if (d.opens_at != null && (typeof d.opens_at !== "string" || !TIME.test(d.opens_at))) {
      return json(400, "bad time");
    }
    if (d.closes_at != null && (typeof d.closes_at !== "string" || !TIME.test(d.closes_at))) {
      return json(400, "bad time");
    }
  }

  // The device label comes from the server's own profile row, never the body.
  //
  // The role check runs BEFORE integrity, as this comment always claimed: a
  // nonce is single-use, so verifying first meant a demoted or not-yet-promoted
  // account had its nonce consumed by a refusal and could not retry until the
  // app minted another. Cheaper to refuse the role than to pay for a Play
  // Integrity round-trip on a caller that cannot write anyway.
  const { data: profile } = await deps.db.from("profiles")
    .select("device_id, role").eq("user_id", user.id).single();
  if (!profile?.device_id) return json(400, "link a device first");
  // Confirmed email alone is not a trader (pre-promotion window, demoted
  // role): forecasts shape the public claim, so they clear the same role
  // bar as voter writes.
  if (!["trader", "admin", "owner"].includes(profile.role)) {
    return json(403, "trader account required");
  }

  const hash = `submit_forecast:${body.market}:${body.nonce}`;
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

  const { data: market } = await deps.db.from("markets")
    .select("slug").eq("slug", body.market).maybeSingle();
  if (!market) return json(400, "bad market");

  const rows = days.map((d) => ({
    market_slug: body.market,
    applies_on: d.date,
    user_id: user.id,
    device_id: profile.device_id,
    status: d.status,
    opens_at: d.status === "open" ? (d.opens_at ?? null) : null,
    closes_at: d.status === "open" ? (d.closes_at ?? null) : null,
    note: typeof d.note === "string" ? d.note.slice(0, 500) : null,
    client_time: typeof d.client_time === "string" ? d.client_time : null,
  }));

  const { error: upsertError } = await deps.db.from("market_forecast")
    .upsert(rows, { onConflict: "market_slug,applies_on,user_id" });
  // Raw DB errors (constraint names, column lists) are reconnaissance, not
  // feedback: the client already maps any failure to its generic message.
  if (upsertError) return json(400, "upsert failed");
  return json(200, "ok");
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, { db }));
}
