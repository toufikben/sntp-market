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

  // User-keyed history follows the account. Each move is independent: a
  // conflict on one table (e.g. a forecast slug already present under the new
  // uid) must not strand the whole merge.
  for (const table of ["shop_claims", "market_forecast", "ad_requests", "integrity_grants"]) {
    await deps.db
      .from(table)
      .update({ user_id: newUser.id })
      .eq("user_id", anonUser.id);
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
