import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { deleteAccount } from "./index.ts";

function db(deviceId: string | null = "device1") {
  const calls: string[] = [];
  const removed: string[] = [];
  const table = (name: string) => ({
    // `markets` is listed to find every folder this user's photos could be in.
    // It is awaited directly, with no `.eq`, so it must resolve, not chain.
    select: () => {
      if (name === "markets") {
        return Promise.resolve({
          data: [{ slug: "sntp-el-hamiz" }, { slug: "bab-ezzouar-chinese-shoes" }],
          error: null,
        });
      }
      return {
        eq: (col: string, value: unknown) => ({
          single: () => {
            calls.push(`${name}.single(${col}=${value})`);
            return Promise.resolve({
              data: deviceId ? { device_id: deviceId } : null,
              error: null,
            });
          },
          then: (resolve: (v: unknown) => unknown) => {
            calls.push(`${name}.select(${col})`);
            return Promise.resolve({
              data: name === "market_forecast" ? [{ id: "f1" }, { id: "f2" }] : [],
              error: null,
            }).then(resolve);
          },
        }),
      };
    },
    delete: () => ({
      eq: (col: string, value: unknown) => {
        calls.push(`${name}.delete(${col}=${value})`);
        return Promise.resolve({ error: null });
      },
      in: (col: string, values: unknown[]) => {
        calls.push(`${name}.delete(${col}=${values.length})`);
        return Promise.resolve({ error: null });
      },
    }),
    update: (_row: unknown) => ({
      eq: (col: string, value: unknown) => {
        calls.push(`${name}.update(${col}=${value})`);
        return Promise.resolve({ error: null });
      },
    }),
  });
  return {
    calls,
    removed,
    from: table,
    storage: {
      from(bucket: string) {
        if (bucket !== "shop-images") throw new Error(`unexpected bucket ${bucket}`);
        return {
          // One photo in the first market only: the second must be a no-op.
          list: (folder: string) =>
            Promise.resolve({
              data: folder === "sntp-el-hamiz/user-123" ? [{ name: "1-a.webp" }] : [],
              error: null,
            }),
          remove: (keys: string[]) => {
            removed.push(...keys);
            return Promise.resolve({ error: null });
          },
        };
      },
    },
  };
}

Deno.test("deletes profile, grants, forecasts, reports and purchases", async () => {
  const d = db();
  let deletedUser = "";
  const result = await deleteAccount("user-123", {
    db: d as never,
    deleteUser: (id) => { deletedUser = id; return Promise.resolve(); },
  });
  assertEquals(result.deleted, true);
  assertEquals(deletedUser, "user-123");
  assertEquals(d.calls.includes("profiles.delete(user_id=user-123)"), true);
  assertEquals(d.calls.includes("integrity_grants.delete(user_id=user-123)"), true);
  assertEquals(d.calls.includes("market_forecast.delete(user_id=user-123)"), true);
  assertEquals(d.calls.includes("market_forecast_history.delete(forecast_id=2)"), true);
  assertEquals(d.calls.includes("shop_claims.delete(user_id=user-123)"), true);
  assertEquals(d.calls.includes("feedback.delete(user_id=user-123)"), true);
  assertEquals(d.calls.includes("reports.delete(device_id=device1)"), true);
});

Deno.test("an account with no profile still deletes the auth user", async () => {
  const d = db(null);
  let deletedUser = "";
  const result = await deleteAccount("user-123", {
    db: d as never,
    deleteUser: (id) => { deletedUser = id; return Promise.resolve(); },
  });
  assertEquals(result.deleted, true);
  assertEquals(deletedUser, "user-123");
  // No device label means no device-keyed rows to sweep.
  assertEquals(d.calls.includes("reports.delete(device_id=null)"), false);
});

Deno.test("deleting the account deletes the shop photos it uploaded", async () => {
  const d = db();
  await deleteAccount("user-123", {
    db: d as never,
    deleteUser: () => Promise.resolve(),
  });
  // The privacy page promises this, and no client policy allows the bucket to be
  // written or cleaned directly, so the edge function is the only place it happens.
  assertEquals(d.removed, ["sntp-el-hamiz/user-123/1-a.webp"]);
});

Deno.test("a storage failure does not block the account deletion", async () => {
  const d = db();
  (d as any).storage = {
    from: () => ({
      list: () => Promise.reject(new Error("storage down")),
      remove: () => Promise.resolve({ error: null }),
    }),
  };
  let deletedUser = "";
  const result = await deleteAccount("user-123", {
    db: d as never,
    deleteUser: (id) => { deletedUser = id; return Promise.resolve(); },
  });
  assertEquals(result.deleted, true);
  assertEquals(deletedUser, "user-123");
});
