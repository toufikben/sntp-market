import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler, type Deps } from "./index.ts";
import type { PurchaseState } from "../_shared/billing.ts";

type Row = Record<string, unknown>;

function db(profile: Row | null = { device_id: "device1" }) {
  const purchases: Row[] = [];
  const events: Row[] = [];
  const entitlements: Row[] = [];
  const products = [
    { sku: "pro_lifetime", tier: "pro", active: true },
    { sku: "pro_monthly", tier: "pro", active: true },
  ];
  return {
    purchases,
    events,
    entitlements,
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
        return {
          select: () => ({
            eq: (_c: string, token: string) => ({
              maybeSingle: () => Promise.resolve({
                data: purchases.find((p) => p.purchase_token === token) ?? null,
                error: null,
              }),
            }),
          }),
          upsert: (r: Row) => {
            const i = purchases.findIndex((p) => p.purchase_token === r.purchase_token);
            if (i >= 0) purchases[i] = { ...purchases[i], ...r };
            else purchases.push(r);
            return Promise.resolve({ error: null });
          },
        };
      }
      if (table === "products") {
        return {
          select: () => ({
            eq: (_c: string, sku: string) => ({
              eq: (_c2: string, active: boolean) => ({
                maybeSingle: () => Promise.resolve({
                  data: products.find((p) => p.sku === sku && p.active === active) ?? null,
                  error: null,
                }),
              }),
            }),
          }),
        };
      }
      if (table === "entitlements") {
        return {
          select: () => ({
            eq: (_c: string, device: string) => ({
              maybeSingle: () => Promise.resolve({
                data: entitlements.find((e) => e.device_id === device) ?? null,
                error: null,
              }),
            }),
          }),
          upsert: (r: Row) => {
            entitlements.push(r);
            return Promise.resolve({ error: null });
          },
        };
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
  const res = await handler(req({ token: "token12345", sku: "pro_lifetime" }), deps(d, {
    active: false, expiresAtMs: null, state: "UNKNOWN",
  }));
  assertEquals(res.status, 403);
  assertEquals(d.purchases.length, 0);
});

Deno.test("grants a verified purchase server-side, not just a purchases row", async () => {
  const d = db();
  const res = await handler(req({ token: "token12345", sku: "pro_lifetime" }), deps(d, {
    active: true, expiresAtMs: null, state: "product",
  }));
  assertEquals(res.status, 200);
  assertEquals(d.purchases.length, 1);
  assertEquals(d.purchases[0]!.device_id, "device1");
  assertEquals(d.entitlements.length, 1);
  assertEquals(d.entitlements[0]!.tier, "pro");
  assertEquals(d.entitlements[0]!.source, "play");
  assertEquals(d.events.length, 1);
});

Deno.test("a purchase is never attributed to a device from the request body", async () => {
  const d = db();
  await handler(req({ token: "token12345", sku: "pro_monthly", device_id: "forged" }), deps(d, {
    active: true, expiresAtMs: Date.now() + 1000, state: "subscription",
  }));
  assertEquals(d.purchases[0]!.device_id, "device1");
});

Deno.test("a token already bound to another device is refused", async () => {
  const d = db();
  d.purchases.push({ purchase_token: "token12345", device_id: "other-device" });
  const res = await handler(req({ token: "token12345", sku: "pro_monthly" }), deps(d, {
    active: true, expiresAtMs: Date.now() + 1000, state: "subscription",
  }));
  assertEquals(res.status, 409);
  assertEquals(d.entitlements.length, 0);
});

Deno.test("rejects bad JWT", async () => {
  const d = db();
  const res = await handler(req({ token: "token12345", sku: "pro" }, "bad"), deps(d, {
    active: true, expiresAtMs: null, state: "product",
  }));
  assertEquals(res.status, 401);
});
