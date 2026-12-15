export interface Deps {
  db: any;
}

function json(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

const ROLE_RANK: Record<string, number> = {
  user: 0,
  trader: 1,
  reviewer: 2,
  owner: 3,
  admin: 4,
};

/**
 * Merges an anonymous identity into the caller's email account.
 *
 * The caller is the NEW email user (Authorization = email JWT); the body
 * carries the OLD anonymous JWT. Both are verified. The merge moves every
 * user-keyed row to the email uid, keeps the highest role and the better
 * reputation, links the shared device, backfills shops.owner_id for shops
 * that device owns, and only then deletes the anonymous user (whose cascade
 * would otherwise take the rows with it).
 *
 * Device-keyed data (promo_grants, entitlements, devices) needs no move: it
 * was always tied to the device, which the trader keeps.
 *
 * Idempotent-ish by construction: a second call finds no anonymous profile
 * and answers {merged:false} instead of erroring, so a retry after a partial
 * failure is safe to make.
 */
export async function handler(req: Request, deps: Deps): Promise<Response> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return json(401, { message: "no auth" });
  const { data: { user: newUser }, error: newError } =
    await deps.db.auth.getUser(auth.slice(7));
  if (newError || !newUser) return json(401, { message: "bad jwt" });
  if (!newUser.email) return json(403, { message: "email account required" });
  // The surviving identity must be a confirmed account: merging INTO an
  // unconfirmed email JWT would crown an unverified identity with the anon
  // side's whole history (and role) before the inbox proof ever happened.
  const confirmed = (newUser as any).email_confirmed_at ?? (newUser as any).confirmed_at;
  if (!confirmed) return json(403, { message: "email not confirmed" });

  let body: Record<string, any>;
  try { body = await req.json(); } catch { return json(400, { message: "bad request" }); }
  const anonToken = typeof body.anon_token === "string" ? body.anon_token : "";
  if (!anonToken) return json(400, { message: "anon token required" });
  const { data: { user: anonUser }, error: anonError } =
    await deps.db.auth.getUser(anonToken);
  if (anonError || !anonUser) return json(401, { message: "bad anon jwt" });
  if (anonUser.id === newUser.id) return json(200, { merged: false, reason: "same user" });

  const { data: anonProfile } = await deps.db
    .from("profiles")
    .select("user_id, device_id, role, reputation")
    .eq("user_id", anonUser.id)
    .maybeSingle();
  if (!anonProfile) return json(200, { merged: false, reason: "nothing to merge" });

  const { data: newProfile } = await deps.db
    .from("profiles")
    .select("user_id, device_id, role, reputation")
    .eq("user_id", newUser.id)
    .maybeSingle();

  // Both profiles linked to DIFFERENT devices means two phones' identities
  // are being folded into one account — that is a token export, not a
  // sign-in on the same device. Refuse; the legitimate same-phone flow
  // always has at most one of them linked (link_device frees the anon side
  // before the merge runs).
  if (
    anonProfile.device_id && newProfile?.device_id &&
    anonProfile.device_id !== newProfile.device_id
  ) {
    return json(403, { message: "device mismatch" });
  }

  const deviceId = (anonProfile.device_id as string | null) ??
    (newProfile?.device_id as string | null) ??
    null;
  const bestRole =
    (ROLE_RANK[anonProfile.role as string] ?? 0) >=
      (ROLE_RANK[(newProfile?.role as string) ?? "user"] ?? 0)
      ? anonProfile.role
      : newProfile?.role ?? "user";
  const reputation = Math.max(
    Number(anonProfile.reputation ?? 100),
    Number(newProfile?.reputation ?? 100),
  );

  // Free the device from the anonymous row first (device_id is unique), so
  // the email profile can claim it without a unique violation - the same
  // ordering link_device uses.
  if (deviceId) {
    await deps.db.from("profiles")
      .update({ device_id: null })
      .eq("user_id", anonUser.id);
  }

  const profileRow = {
    user_id: newUser.id,
    device_id: deviceId,
    role: bestRole,
    reputation,
    linked_at: new Date().toISOString(),
  };
  if (newProfile) {
    await deps.db.from("profiles").update(profileRow).eq("user_id", newUser.id);
  } else {
    await deps.db.from("profiles").insert(profileRow);
  }

  // Trader votes first, with their conflict handled: the PK is
  // (user, market, day), so an anon vote for a day the email account also
  // voted on cannot be repointed. The email account's current vote wins
  // (same person, same device — the anon row is the stale copy), the rest
  // move. Deleting the anon user afterwards would cascade-delete every
  // unmoved row instead.
  const { data: anonVotes } = await deps.db
    .from("trader_votes")
    .select("market_slug, day")
    .eq("user_id", anonUser.id);
  for (const v of (anonVotes ?? []) as any[]) {
    const { data: clash } = await deps.db.from("trader_votes")
      .select("user_id")
      .eq("user_id", newUser.id)
      .eq("market_slug", v.market_slug)
      .eq("day", v.day)
      .maybeSingle();
    if (clash) {
      await deps.db.from("trader_votes").delete()
        .eq("user_id", anonUser.id)
        .eq("market_slug", v.market_slug)
        .eq("day", v.day);
    }
  }
  const { error: votesError } = await deps.db.from("trader_votes")
    .update({ user_id: newUser.id })
    .eq("user_id", anonUser.id);
  if (votesError) return json(500, { message: "merge failed: trader_votes" });

  // Every other user-keyed table follows, each with ITS owner column
  // (ad_requests keys the requester as requested_by, not user_id — updating
  // a nonexistent column errored silently for as long as nobody read the
  // result). Any failure aborts BEFORE the anon user is deleted: a retried
  // call re-runs the moves idempotently.
  const moves: Array<[string, string]> = [
    ["shop_claims", "user_id"],
    ["market_forecast", "user_id"],
    ["ad_requests", "requested_by"],
    ["integrity_grants", "user_id"],
    ["ad_purchases", "user_id"],
    ["free_boost_claims", "user_id"],
  ];
  for (const [table, column] of moves) {
    const { error: moveError } = await deps.db
      .from(table)
      .update({ [column]: newUser.id })
      .eq(column, anonUser.id);
    if (moveError) return json(500, { message: `merge failed: ${table}` });
  }

  // Shops owned from this device gain the account owner for good measure;
  // owner_device stays as the legacy device signal.
  if (deviceId) {
    await deps.db
      .from("shops")
      .update({ owner_id: newUser.id })
      .eq("owner_device", deviceId);
  }

  // Last: deleting the anonymous user cascades its (now empty) profile.
  const { error: delError } = await deps.db.auth.admin.deleteUser(anonUser.id);
  if (delError) return json(502, { message: "merge done, cleanup deferred" });

  return json(200, { merged: true, role: bestRole, reputation });
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve((req) => handler(req, { db }));
}
