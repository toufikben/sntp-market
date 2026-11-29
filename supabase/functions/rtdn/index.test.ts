import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handleNotification } from "./index.ts";
import type { PurchaseState } from "../_shared/billing.ts";

function db() {
  const events: Record<string, unknown>[] = [];
  const purchases: Record<string, unknown>[] = [];
  return {
    events,
    purchases,
    from(table: string) {
      if (table === "billing_events") {
        return { insert: (r: Record<string, unknown>) => { events.push(r); return Promise.resolve({ error: null }); } };
      }
      if (table === "purchases") {
        return {
          select: () => ({
            eq: () => ({
              single: () => Promise.resolve({ data: { device_id: "existing-device" }, error: null }),
            }),
          }),
          upsert: (r: Record<string, unknown>) => { purchases.push(r); return Promise.resolve({ error: null }); },
        };
      }
      throw new Error(`unexpected table ${table}`);
    },
  };
}

const deps = (d: ReturnType<typeof db>, state: PurchaseState) => ({
  db: d as never,
  secret: "{}",
  verify: () => Promise.resolve(state),
});

Deno.test("ONE_TIME_PRODUCT grants after Google confirms it is active", async () => {
  const d = db();
  const result = await handleNotification({
    oneTimeProductNotification: { notificationType: 1, purchaseToken: "tok123", productId: "pro_lifetime" },
  }, deps(d, { active: true, expiresAtMs: null, state: "product" }));
  assertEquals(result.granted, true);
  assertEquals(d.purchases[0]!.device_id, "existing-device");
});

Deno.test("a refunded / inactive purchase is not granted", async () => {
  const d = db();
  const result = await handleNotification({
    subscriptionNotification: { notificationType: 13, purchaseToken: "tok1", productId: "pro_monthly" },
  }, deps(d, { active: false, expiresAtMs: null, state: "subscription" }));
  assertEquals(result.granted, false);
  assertEquals(d.purchases.length, 0);
});

Deno.test("a notification with no token never grants anything", async () => {
  const d = db();
  const result = await handleNotification({ testNotification: { version: 1 } }, deps(d, {
    active: true, expiresAtMs: null, state: "product",
  }));
  assertEquals(result.granted, false);
});
