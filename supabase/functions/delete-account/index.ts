export interface Deps {
  db: any;
  /** Service-role auth admin, injectable so tests never touch a real project. */
  deleteUser: (userId: string) => Promise<void>;
}

/**
 * Erases every row tied to an anonymous identity, including the votes and
 * purchases recorded under its device label, then removes the auth user.
 * Order matters: forecast history points at forecasts by FK, and profiles hold
 * the device_id the other tables are keyed by, so both are read or removed
 * before their parents.
 */
export async function deleteAccount(userId: string, deps: Deps): Promise<{ deleted: boolean }> {
  if (!userId) return { deleted: false };
  const { db } = deps;

  const { data: profile } = await db.from("profiles")
    .select("device_id").eq("user_id", userId).single();
  const deviceId = profile?.device_id ?? null;

  const { data: forecasts } = await db.from("market_forecast")
    .select("id").eq("user_id", userId);
  const ids = (forecasts ?? []).map((f: any) => f.id);
  if (ids.length) {
    await db.from("market_forecast_history").delete().in("forecast_id", ids);
  }
  await db.from("market_forecast").delete().eq("user_id", userId);
  await db.from("integrity_grants").delete().eq("user_id", userId);
  await db.from("feedback").delete().eq("user_id", userId);
  await db.from("shop_claims").delete().eq("user_id", userId);
  await db.from("admin_actions").delete().eq("actor", userId);
  if (deviceId) {
    for (const table of ["reports", "entitlements", "purchases"]) {
      await db.from(table).delete().eq("device_id", deviceId);
    }
  }
  await db.from("profiles").delete().eq("user_id", userId);
  await deps.deleteUser(userId);
  return { deleted: true };
}

if (import.meta.main) {
  const { createClient } = await import("https://esm.sh/@supabase/supabase-js@2");
  const db = createClient(
    Deno.env.get("SUPABASE_URL")!,
    Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
  );
  Deno.serve(async (req) => {
    const auth = req.headers.get("authorization") ?? "";
    const { data: { user }, error } = await db.auth.getUser(auth.replace("Bearer ", ""));
    if (error || !user) return new Response("unauthorized", { status: 401 });
    const result = await deleteAccount(user.id, {
      db,
      deleteUser: async (id) => {
        const { error: e } = await db.auth.admin.deleteUser(id);
        if (e) throw e;
      },
    });
    return new Response(JSON.stringify(result), { status: 200 });
  });
}
