import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { deleteAccount } from "./index.ts";

function db(deviceId: string | null = "device1") {
  const calls: string[] = [];
  const table = (name: string) => ({
    select: () => ({
      eq: (col: string, value: unknown) => ({
        single: () => {
          calls.push(`${name}.single(${col}=${value})`);
          return Promise.resolve({ data: deviceId ? { device_id: deviceId } : null, error: null });
        },
        then: (resolve: (v: unknown) => unknown) => {
          calls.push(`${name}.select(${col})`);
          return Promise.resolve({
            data: name === "market_forecast" ? [{ id: "f1" }, { id: "f2" }] : [],
            error: null,
          }).then(resolve);
        },
      }),
    }),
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
  });
  return { calls, from: table };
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
  assertEquals(d.calls.includes("market_forecast_history.delete(forecast_id=2)"), true);
  assertEquals(d.calls.includes("integrity_grants.delete(user_id=user-123)"), true);
  assertEquals(d.calls.includes("reports.delete(device_id=device1)"), true);
  assertEquals(d.calls.includes("purchases.delete(device_id=device1)"), true);
  assertEquals(d.calls.includes("profiles.delete(user_id=user-123)"), true);
});

Deno.test("an empty userId deletes nothing", async () => {
  const d = db();
  let deleted = false;
  const result = await deleteAccount("", {
    db: d as never,
    deleteUser: () => { deleted = true; return Promise.resolve(); },
  });
  assertEquals(result.deleted, false);
  assertEquals(deleted, false);
  assertEquals(d.calls.length, 0);
});
