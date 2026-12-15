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
  now?: () => Date;
}

function json(status: number, body: unknown) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

/** Calendar day in Africa/Algiers, whatever zone the server happens to run in. */
function algiersDay(d: Date): string {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Africa/Algiers",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(d);
}

/**
 * One trader, one current vote per market per day, editable until the
 * market's scheduled close (vote_cutoff), then locked.
 *
 * This complements the guest `vote` function during the transition: the
 * reports row is still inserted (the trigger validates GPS/reputation and
 * recomputes live state, and the row stays the audit trail), and the
 * trader_votes row carries the trader's current position for cutoff scoring
 * (weight by distance tier - inside / near / remote-20km - at score time).
 *
 * Gate, in order: JWT, trader-or-higher role with a confirmed email,
 * Play Integrity, linked device, cutoff. A guest or unverified trader gets
 * 403 before any write, so the client hiding the button is not the control.
 */
export async function handler(req: Request, deps: Deps): Promise<Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return json(401, { message: "no auth" });
  const { data: { user }, error } = await deps.db.auth.getUser(auth.slice(7));
  if (error || !user) return json(401, { message: "bad jwt" });

  let body: Record<string, any>;
  try { body = await req.json(); } catch { return json(400, { message: "bad request" }); }
  if (
    typeof body.nonce !== "string" || !body.nonce ||
    typeof body.market_slug !== "string" || !body.market_slug ||
    (body.status !== "open" && body.status !== "closed") ||
    typeof body.integrity_token !== "string" || !body.integrity_token
  ) {
    return json(400, { message: "bad request" });
  }

  const confirmed = (user as any).email_confirmed_at ?? (user as any).confirmed_at;
  if (!confirmed) return json(403, { message: "email not confirmed" });

  const { data: profile } = await deps.db
    .from("profiles")
    .select("device_id, role")
    .eq("user_id", user.id)
    .single();
  if (!profile?.device_id) return json(403, { message: "device not linked" });
  if (!["trader", "admin", "owner"].includes(profile.role)) {
    return json(403, { message: "trader account required" });
  }

  // Blocked devices are refused on EVERY vote, edits included: the reports
  // trigger enforces this for first votes, but edits skip the trigger, so
  // without this check a blocked trader kept a fully editable vote.
  const { data: deviceRow } = await deps.db
    .from("devices")
    .select("blocked")
    .eq("device_id", profile.device_id)
    .maybeSingle();
  if (deviceRow?.blocked) return json(403, { message: "device blocked" });

  const hash = `vote:${body.market_slug}:${body.nonce}`;
  const verify = deps.verify ?? verifyIntegrity;
  const ok = await (verify as (...args: any[]) => Promise<boolean>)(
    body.nonce,
    body.integrity_token,
    hash,
    user.id,
    deps.db,
    ...(deps.cfg ? [deps.cfg] : []),
  );
  if (!ok) return json(403, { message: "integrity failed" });

  const now = (deps.now ?? (() => new Date()))();
  const day = algiersDay(now);
  const { data: cutoff, error: cutoffError } = await deps.db
    .rpc("vote_cutoff", { p_slug: body.market_slug, p_day: day })
    .single();
  if (cutoffError || !cutoff) return json(400, { message: "bad market" });
  const cutoffDate = new Date(cutoff as string);
  if (now.getTime() >= cutoffDate.getTime()) {
    return json(409, { message: "voting closed", cutoff });
  }

  const reason = typeof body.reason === "string" && body.reason.length <= 200
    ? body.reason
    : null;
  const opensAt = typeof body.opens_at === "string" ? body.opens_at : null;
  const closesAt = typeof body.closes_at === "string" ? body.closes_at : null;
  const lat = typeof body.lat === "number" && Number.isFinite(body.lat) ? body.lat : null;
  const lng = typeof body.lng === "number" && Number.isFinite(body.lng) ? body.lng : null;
  if (lat === null || lng === null) {
    return json(400, { message: "location required" });
  }
  // Out-of-globe coordinates are not a fix: haversine periodicity would let
  // lat+360 spoof "inside the market" from anywhere on Earth at full weight.
  if (lat < -90 || lat > 90 || lng < -180 || lng > 180) {
    return json(400, { message: "location required" });
  }

  // Remote traders count, discounted - never beyond 20 km. The market centre
  // and radii come from the row, and the fix must be a plausible measurement.
  const { data: market } = await deps.db
    .from("markets")
    .select("lat, lng, vote_radius_m, far_radius_m, max_voters_per_day")
    .eq("slug", body.market_slug)
    .maybeSingle();
  if (!market) return json(400, { message: "bad market" });
  const toRad = (d: number) => (d * Math.PI) / 180;
  const dLat = toRad(lat - market.lat);
  const dLng = toRad(lng - market.lng);
  const a = Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(market.lat)) * Math.cos(toRad(lat)) * Math.sin(dLng / 2) ** 2;
  const rawDistanceM = 2 * 6371000 * Math.asin(Math.min(1, Math.sqrt(a)));
  // Worst-case distance, mirroring the reports trigger: raw fix + the
  // reported accuracy error, clamped to [0, far_radius]. A cell-tower fix
  // 3 km wide must not weigh like a GPS lock, and the stored distance_m is
  // what cutoff scoring tiers on — storing the raw fix let a trader at
  // 1.1 km with ±3 km accuracy claim the inside tier. The 20 km gate reads
  // the same worst case, so accuracy cannot buy eligibility either.
  const accuracyRaw = typeof body.accuracy_m === "number" && Number.isFinite(body.accuracy_m)
    ? body.accuracy_m
    : 0;
  const accuracyM = Math.min(Math.max(accuracyRaw, 0), Number(market.far_radius_m ?? 5000));
  const distanceM = rawDistanceM + accuracyM;
  if (distanceM > 20000) return json(403, { message: "too far" });

  const { data: existing } = await deps.db
    .from("trader_votes")
    .select("user_id")
    .eq("user_id", user.id)
    .eq("market_slug", body.market_slug)
    .eq("day", day)
    .maybeSingle();
  const edited = existing != null;

  // Settled-day cap: once today's weighted tally is overwhelming (share
  // >= 0.85 from >= 5 distinct traders) or the per-market voter ceiling is
  // reached, NEW voters are refused - the answer is already known and more
  // rows only fill the database. Existing voters keep their edit until the
  // cutoff; an edit that unsettles the tally reopens the day naturally.
  if (!edited) {
    const { data: todays } = await deps.db
      .from("trader_votes")
      .select("user_id, status, device_id, distance_m")
      .eq("market_slug", body.market_slug)
      .eq("day", day);
    const rows = (todays ?? []) as any[];
    const maxVoters = Number(market.max_voters_per_day ?? 40);
    if (rows.length >= maxVoters) {
      return json(409, { message: "day settled" });
    }
    if (rows.length >= 5) {
      const deviceIds = [...new Set(rows.map((r: any) => r.device_id as string))];
      const { data: devs } = await deps.db
        .from("devices")
        .select("device_id, reputation")
        .in("device_id", deviceIds);
      const repByDevice = new Map<string, number>(
        ((devs ?? []) as any[]).map((d: any) => [d.device_id, Number(d.reputation ?? 100)]),
      );
      const tier = (dist: number | null, rep: number) =>
        (dist == null ? 0 : dist <= market.vote_radius_m ? 1.0 : dist <= market.far_radius_m ? 0.35 : dist <= 20000 ? 0.15 : 0) *
        (rep >= 180 ? 1.8 : rep >= 140 ? 1.4 : rep >= 80 ? 1.0 : rep >= 40 ? 0.6 : 0.4);
      let openW = 0;
      let closedW = 0;
      for (const r of rows) {
        const w = tier(r.distance_m ?? null, repByDevice.get(r.device_id) ?? 100);
        if (r.status === "open") openW += w; else closedW += w;
      }
      const total = openW + closedW;
      if (total > 0 && Math.max(openW, closedW) / total >= 0.85) {
        return json(409, { message: "day settled" });
      }
    }
  }

  // First vote of the day also lands in reports, where the trigger validates
  // (device standing, GPS sanity) and recomputes live state. Edits do NOT:
  // the trigger's 20-minute same-device window would reject most of them,
  // and the current position lives in trader_votes for cutoff scoring.
  if (!edited) {
    const { error: insertError } = await deps.db.from("reports").insert({
      market_slug: body.market_slug,
      status: body.status,
      opens_at: opensAt,
      closes_at: closesAt,
      reason,
      device_id: profile.device_id,
      lat,
      lng,
      accuracy_m: typeof body.accuracy_m === "number" ? body.accuracy_m : null,
      client_time: typeof body.client_time === "string" ? body.client_time : null,
    });
    if (insertError && !/rate limited/i.test(insertError.message ?? "")) {
      return json(400, { message: insertError.message ?? "insert failed" });
    }
    // A rate-limit rejection here only means the same device voted (guest
    // path) within the trigger's ±20-minute window. The trader's current
    // position still belongs in trader_votes — refusing the whole vote
    // would punish the editable daily vote for the guest path's audit row.
  }

  const { error: upsertError } = await deps.db.from("trader_votes").upsert(
    {
      user_id: user.id,
      market_slug: body.market_slug,
      day,
      status: body.status,
      opens_at: opensAt,
      closes_at: closesAt,
      reason,
      device_id: profile.device_id,
      distance_m: Math.round(distanceM * 10) / 10,
      updated_at: now.toISOString(),
    },
    { onConflict: "user_id,market_slug,day" },
  );
  if (upsertError) return json(400, { message: upsertError.message ?? "vote failed" });

  // Edits write no reports row, so nothing else would recompute live state.
  // Best effort: a failed recompute leaves the previous card until the next
  // vote or scoring pass, never a failed vote response.
  try {
    await deps.db.rpc("recompute_market_state", { p_slug: body.market_slug });
  } catch { /* live card refreshes on next event */ }

  return json(200, {
    message: "ok",
    day,
    cutoff,
    edited,
  });
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, { db }));
}
