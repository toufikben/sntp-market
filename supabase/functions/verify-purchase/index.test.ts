import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler, type Deps } from "./index.ts";
import type { PurchaseState } from "../_shared/billing.ts";

type Row = Record<string, unknown>;

function db(profile: Row | null = { device_id: "device1" }) {
  const purchases: Row[] = [];
  const events: Row[] = [];
  const entitlements: Row[] = [];
  const campaigns: Row[] = [];
  const items: Row[] = [];
  const adPurchases: Row[] = [];
  const shop: Row = {
    id: "shop-1",
    market_slug: "sntp-el-hamiz",
    name: "محل النور",
    phone: "0550123456",
    whatsapp: null,
    description_ar: "أحذية بالجملة",
    image_path: null,
    lat: 36.7246,
    lng: 3.222,
    owner_device: "device1",
    owner_id: null,
    active: true,
  };
  const products = [
    { sku: "pro_lifetime", tier: "pro", active: true },
    { sku: "pro_monthly", tier: "pro", active: true },
  ];
  return {
    purchases,
    events,
    entitlements,
    campaigns,
    items,
    adPurchases,
    shop,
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
          // Conditional pending-attach: update ... eq(token).eq(device_id, "pending").select()
          update: (r: Row) => ({
            eq: (_c: string, token: string) => ({
              eq: (_c2: string, device: string) => ({
                select: () => {
                  const row = purchases.find((p) =>
                    p.purchase_token === token && p.device_id === device
                  );
                  if (row) Object.assign(row, r);
                  return Promise.resolve({ data: row ? [row] : [], error: null });
                },
              }),
            }),
          }),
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
      if (table === "shops") {
        return {
          select: () => ({
            eq: (_c: string, id: string) => ({
              maybeSingle: () =>
                Promise.resolve({ data: id === shop.id ? shop : null, error: null }),
            }),
          }),
        };
      }
      if (table === "ad_campaigns") {
        return {
          insert: (r: Row) => {
            campaigns.push({ id: 42, ...r });
            return {
              select: () => ({
                single: () => Promise.resolve({ data: { id: 42 }, error: null }),
              }),
            };
          },
          delete: () => ({
            eq: (_c: string, id: number) => {
              const i = campaigns.findIndex((c) => c.id === id);
              if (i >= 0) campaigns.splice(i, 1);
              return Promise.resolve({ error: null });
            },
          }),
        };
      }
      if (table === "ad_items") {
        return {
          insert: (r: Row) => { items.push(r); return Promise.resolve({ error: null }); },
          delete: () => ({
            eq: (_c: string, campaignId: number) => {
              for (let i = items.length - 1; i >= 0; i--) {
                if (items[i]!.campaign_id === campaignId) items.splice(i, 1);
              }
              return Promise.resolve({ error: null });
            },
          }),
        };
      }
      if (table === "ad_purchases") {
        return {
          select: () => ({
            eq: (_c: string, token: string) => ({
              maybeSingle: () =>
                Promise.resolve({
                  data: adPurchases.find((p) => p.purchase_token === token) ?? null,
                  error: null,
                }),
            }),
          }),
          insert: (r: Row) => { adPurchases.push(r); return Promise.resolve({ error: null }); },
          update: (r: Row) => ({
            eq: (_c: string, token: string) => {
              const row = adPurchases.find((p) => p.purchase_token === token);
              if (row) Object.assign(row, r);
              return Promise.resolve({ error: null });
            },
          }),
          delete: () => ({
            eq: (_c: string, token: string) => {
              const i = adPurchases.findIndex((p) => p.purchase_token === token);
              if (i >= 0) adPurchases.splice(i, 1);
              return Promise.resolve({ error: null });
            },
          }),
        };
      }
      throw new Error(`unexpected table ${table}`);
    },
  };
}

function deps(
  d: ReturnType<typeof db>,
  state: PurchaseState,
  sa = "{}",
  consumeOk = true,
): Deps {
  return {
    db: d as never,
    secret: sa,
    verify: () => Promise.resolve(state),
    consume: () => Promise.resolve(consumeOk),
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

const adActive: PurchaseState = { active: true, expiresAtMs: null, state: "product" };

Deno.test("a one-time ad boost consumes and grants a live campaign", async () => {
  const d = db();
  const res = await handler(
    req({ token: "boost-token-1", sku: "ad_market_7d", shop_id: "shop-1" }),
    deps(d, adActive),
  );
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.campaign_id, 42);
  assertEquals(d.campaigns.length, 1);
  assertEquals(d.campaigns[0]!.active, true);
  assertEquals(d.campaigns[0]!.nationwide, false);
  assertEquals(d.items.length, 1);
  assertEquals(d.items[0]!.title, "محل النور");
  assertEquals(d.adPurchases.length, 1);
  assertEquals(d.adPurchases[0]!.campaign_id, 42);
  // No subscription entitlement is written for a one-time ad.
  assertEquals(d.entitlements.length, 0);
});

Deno.test("a replayed boost token answers from the ledger, no second campaign", async () => {
  const d = db();
  d.adPurchases.push({ purchase_token: "boost-token-2", campaign_id: 7 });
  const res = await handler(
    req({ token: "boost-token-2", sku: "ad_national_7d", shop_id: "shop-1" }),
    deps(d, adActive),
  );
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.campaign_id, 7);
  assertEquals(d.campaigns.length, 0);
});

Deno.test("a boost for someone else's shop is refused before consuming", async () => {
  const d = db({ device_id: "other-device" });
  const res = await handler(
    req({ token: "boost-token-3", sku: "ad_market_7d", shop_id: "shop-1" }),
    deps(d, adActive),
  );
  assertEquals(res.status, 403);
  assertEquals(d.campaigns.length, 0);
});

Deno.test("a failed consume grants nothing", async () => {
  const d = db();
  const res = await handler(
    req({ token: "boost-token-4", sku: "ad_market_7d", shop_id: "shop-1" }),
    deps(d, adActive, "{}", false),
  );
  assertEquals(res.status, 502);
  assertEquals(d.campaigns.length, 0);
  assertEquals(d.adPurchases.length, 0);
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

Deno.test("an RTDN-first pending row attaches to the verified device", async () => {
  const d = db();
  d.purchases.push({ purchase_token: "token12345", device_id: "pending", sku: "pro_monthly" });
  const res = await handler(req({ token: "token12345", sku: "pro_monthly" }), deps(d, {
    active: true, expiresAtMs: Date.now() + 1000, state: "subscription",
  }));
  assertEquals(res.status, 200);
  assertEquals(d.purchases[0]!.device_id, "device1");
  assertEquals(d.entitlements.length, 1);
});

Deno.test("an unverifiable verdict answers 502 and writes nothing", async () => {
  const d = db();
  const res = await handler(req({ token: "token12345", sku: "pro_monthly" }), deps(d, {
    active: false, expiresAtMs: null, state: "UNKNOWN", unverifiable: true,
  }));
  assertEquals(res.status, 502);
  assertEquals(d.purchases.length, 0);
  assertEquals(d.entitlements.length, 0);
});

Deno.test("rejects bad JWT", async () => {
  const d = db();
  const res = await handler(req({ token: "token12345", sku: "pro" }, "bad"), deps(d, {
    active: true, expiresAtMs: null, state: "product",
  }));
  assertEquals(res.status, 401);
});
