export interface Deps {
  db: any;
  /** Injectable clock so the campaign window test does not depend on the wall clock. */
  now?: () => Date;
}

function json(status: number, body: unknown) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

/**
 * The owner's in-app review queue for advertiser-requested ads.
 *
 * Actions: `list` (pending requests), `activate` (create the campaign and its
 * single item, active, from the request snapshot), `reject`.
 *
 * Admin is decided here, not in the app: the caller's profile role read with
 * the service role must be 'admin'. The app hides this surface from everyone
 * else, but hiding is not authorization - a modified client can call the
 * endpoint, so the check lives where it cannot be patched out.
 *
 * Activation mirrors scripts/offer.ps1 exactly (package ten_shops_10d, window
 * from the requested days capped by the DB triggers) except that the campaign
 * is created already active: pressing activate IS the payment-confirmed step
 * the manual path splits into a second run.
 */
export async function handler(req: Request, deps: Deps): Promise<Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return json(401, { message: "no auth" });
  const { data: { user }, error } = await deps.db.auth.getUser(auth.slice(7));
  if (error || !user) return json(401, { message: "bad jwt" });

  const { data: profile } = await deps.db
    .from("profiles")
    .select("role")
    .eq("user_id", user.id)
    .maybeSingle();
  if (!profile || profile.role !== "admin") return json(403, { message: "not admin" });

  let body: Record<string, any>;
  try { body = await req.json(); } catch { return json(400, { message: "bad request" }); }
  const action = body.action;

  if (action === "list") {
    const { data, error: listError } = await deps.db
      .from("ad_requests")
      .select("*")
      .eq("status", "pending")
      .order("created_at", { ascending: true })
      .limit(50);
    if (listError) return json(400, { message: listError.message ?? "list failed" });
    return json(200, data ?? []);
  }

  if (action !== "activate" && action !== "reject") {
    return json(400, { message: "bad action" });
  }
  const id = Number(body.id);
  if (!Number.isInteger(id) || id <= 0) return json(400, { message: "bad id" });

  const { data: request } = await deps.db
    .from("ad_requests")
    .select("*")
    .eq("id", id)
    .maybeSingle();
  if (!request) return json(404, { message: "request not found" });
  if (request.status !== "pending") return json(409, { message: "already reviewed" });

  const now = (deps.now ?? (() => new Date()))();
  const reviewedAt = now.toISOString();

  if (action === "reject") {
    // Guarded on status='pending': two reviewers (or a double-tap) must not
    // both "win" — the second write affects zero rows and answers 409.
    const { data: claimed, error: updError } = await deps.db
      .from("ad_requests")
      .update({
        status: "rejected",
        review_note: typeof body.note === "string" ? body.note.slice(0, 280) : null,
        reviewed_at: reviewedAt,
        reviewed_by: user.id,
      })
      .eq("id", id)
      .eq("status", "pending")
      .select("id");
    if (updError) return json(400, { message: updError.message ?? "reject failed" });
    if (!claimed || claimed.length === 0) {
      return json(409, { message: "already reviewed" });
    }
    return json(200, { message: "rejected" });
  }

  // activate
  const days = Math.min(10, Math.max(1, Number(request.days) || 10));
  const ends = new Date(now.getTime() + days * 86_400_000);
  const { data: campaign, error: campError } = await deps.db
    .from("ad_campaigns")
    .insert({
      market_slug: request.market_slug,
      advertiser_name: request.advertiser_name,
      package: "ten_shops_10d",
      starts_at: now.toISOString(),
      ends_at: ends.toISOString(),
      active: true,
      nationwide: request.nationwide === true,
    })
    .select("id")
    .single();
  if (campError || !campaign) {
    return json(400, { message: campError?.message ?? "campaign failed" });
  }

  const { error: itemError } = await deps.db.from("ad_items").insert({
    campaign_id: campaign.id,
    title: request.title,
    description: request.description ?? null,
    image_path: request.image_path ?? null,
    phone: request.phone ?? null,
    whatsapp: request.whatsapp ?? null,
    url: request.url ?? null,
    lat: request.lat ?? null,
    lng: request.lng ?? null,
    sort_order: 0,
  });
  if (itemError) {
    // No orphan live campaigns: an item-less active campaign is paid space
    // showing nothing, with no request pointing at it.
    await deps.db.from("ad_campaigns").delete().eq("id", campaign.id);
    return json(400, { message: itemError.message ?? "item failed" });
  }

  // Claim the row LAST but atomically: only the reviewer whose guarded
  // update lands owns the activation. A concurrent reviewer who loses the
  // race gets 409 and the campaign just built for them is torn down, so
  // exactly one live campaign per request can exist.
  const { data: claimed, error: updError } = await deps.db
    .from("ad_requests")
    .update({
      status: "activated",
      campaign_id: campaign.id,
      reviewed_at: reviewedAt,
      reviewed_by: user.id,
    })
    .eq("id", id)
    .eq("status", "pending")
    .select("id");
  if (updError || !claimed || claimed.length === 0) {
    await deps.db.from("ad_items").delete().eq("campaign_id", campaign.id);
    await deps.db.from("ad_campaigns").delete().eq("id", campaign.id);
    if (updError) return json(400, { message: updError.message ?? "update failed" });
    return json(409, { message: "already reviewed" });
  }

  return json(200, { message: "activated", campaign_id: campaign.id });
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, { db }));
}
