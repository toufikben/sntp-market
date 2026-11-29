import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler, type Deps } from "./index.ts";
import type { PurchaseState } from "../_shared/billing.ts";

type Row = Record<string, unknown>;

function db(profile: Row | null = { device_id: "device1" }) {
  const purchases: Row[] = [];
  const events: Row[] = [];
  return {
    purchases,
    events,
    auth: {
      getUser: (t: string) =>
        Promise.resolve({ data: { user: t === "jwt" ? { id: "u1" } : null }, error: null }),
    },
    from(table: string) {
      if (table === "profiles") {
        return {
          select: () => ({
            eq: () => ({ single: () => Promise.resolve({ data: profile, error: null }) }),
          }),
        };
      }
      if (table === "purchases") {
        return { upsert: (r: Row) => { purchases.push(r); return Promise.resolve({ error: null }); } };
      }
      if (table === "billing_events") {
        return { insert: (r: Row) => { events.push(r); return Promise.resolve({ error: null }); } };
      }
      throw new Error(`unexpected table ${table}`);
    },
  };
}

function deps(d: ReturnType<typeof db>, state: PurchaseState, sa = "{}"): Deps {
  return {
    db: d as never,
    secret: sa,
    verify: () => Promise.resolve(state),
  };
}

function req(body: unknown, token = "jwt") {
  return new Request("https://x/verify-purchase", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

Deno.test("rejects a purchase Google did not confirm", async () => {
  const d = db();
  const res = await handler(req({ token: "tok", sku: "pro_lifetime" }), deps(d, {
    active: false, expiresAtMs: null, state: "UNKNOWN",
  }));
  assertEquals(res.status, 403);
  assertEquals(d.purchases.length, 0);
});

Deno.test("grants a verified one-time product and records it server-side", async () => {
  const d = db();
  const res = await handler(req({ token: "tok123", sku: "pro_lifetime" }), deps(d, {
    active: true, expiresAtMs: null, state: "product",
  }));
  assertEquals(res.status, 200);
  assertEquals(d.purchases.length, 1);
  assertEquals(d.purchases[0]!.device_id, "device1");
  assertEquals(d.events.length, 1);
});

Deno.test("a purchase is never attributed to a device from the request body", async () => {
  const d = db();
  await handler(req({ token: "tok", sku: "pro_monthly", device_id: "forged" }), deps(d, {
    active: true, expiresAtMs: Date.now() + 1000, state: "subscription",
  }));
  assertEquals(d.purchases[0]!.device_id, "device1");
});

Deno.test("rejects bad JWT", async () => {
  const d = db();
  const res = await handler(req({ token: "tok", sku: "pro" }, "bad"), deps(d, {
    active: true, expiresAtMs: null, state: "product",
  }));
  assertEquals(res.status, 401);
});
