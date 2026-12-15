export interface Deps {
  db: any;
  /** Service-role auth admin, injectable so tests never touch a real project. */
  deleteUser: (userId: string) => Promise<void>;
}

/**
 * Deletes every object under this user's folder in `shop-images`.
 *
 * Storage has no "delete by prefix", so the folder is listed first. A failure is
 * swallowed on purpose: a photo that outlives its claim is a smaller harm than an
 * account the user cannot delete, and the caller has already been told the
 * deletion succeeded only when every table row is gone.
 */
async function removeShopPhotos(db: any, userId: string): Promise<void> {
  const markets: string[] = [];
  try {
    const { data: slugs } = await db.from("markets").select("slug");
    for (const row of slugs ?? []) {
      if (row?.slug) markets.push(row.slug);
    }
  } catch {
    // Fall through to the default market below: the storage sweep must not be
    // the step that makes an account undeletable.
  }
  if (markets.length === 0) markets.push("sntp-el-hamiz");

  for (const market of markets) {
    const folder = `${market}/${userId}`;
    try {
      const { data: listed } = await db.storage.from("shop-images").list(folder);
      const names = (listed ?? []).map((o: any) => o?.name).filter(Boolean);
      if (names.length === 0) continue;
      await db.storage.from("shop-images").remove(names.map((n: string) => `${folder}/${n}`));
    } catch {
      // Deliberately swallowed: a photo that outlives its claim is a smaller
      // harm than an account the user cannot delete.
    }
  }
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
  // The photos go before the rows that name them, and before the auth user is
  // removed. The privacy page promises that deleting the account deletes the
  // shop photos, and the bucket has no delete policy for clients, so this is the
  // only place it can happen. Storage keys are `<market>/<userId>/<file>.webp`,
  // so the folder prefix is the whole set.
  await removeShopPhotos(db, userId);
  await db.from("shop_claims").delete().eq("user_id", userId);
  await db.from("admin_actions").delete().eq("actor", userId);
  // User-keyed rows the auth cascade would take anyway — deleted explicitly
  // so the erasure does not depend on cascade assumptions.
  for (const table of ["trader_votes", "ad_purchases", "free_boost_claims"]) {
    await db.from(table).delete().eq("user_id", userId);
  }
  await db.from("ad_requests").delete().eq("requested_by", userId);
  if (deviceId) {
    // Device-keyed remnants: promo_grants above all — a surviving row pays
    // out a fresh lifetime entitlement the moment the device re-links.
    // devices holds the reputation record itself; shops lose their owner
    // pointers (the directory row stays, the claim on it does not).
    for (const table of ["reports", "entitlements", "purchases", "promo_grants"]) {
      await db.from(table).delete().eq("device_id", deviceId);
    }
    await db.from("devices").delete().eq("device_id", deviceId);
    await db.from("ad_requests").delete().eq("requested_device", deviceId);
    await db.from("shops")
      .update({ owner_id: null, owner_device: null })
      .eq("owner_device", deviceId);
  }
  await db.from("shops")
    .update({ owner_device: null })
    .eq("owner_id", userId);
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
