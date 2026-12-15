import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handleNotification } from "./index.ts";
import type { PurchaseState } from "../_shared/billing.ts";

function db() {
  const events: Record<string, unknown>[] = [];
  const purchases: Record<string, unknown>[] = [];
  const entitlements: Record<string, unknown>[] = [];
  const adPurchases: Record<string, unknown>[] = [];
  const campaigns: Record<string, unknown>[] = [{ id: 42, active: true }];
  const products = [{ sku: "pro_monthly", tier: "pro", active: true }];

  const purchaseQuery = () => ({
    select: () => purchaseQuery(),
    eq: (_col: string, token: string) => ({
      maybeSingle: () => Promise.resolve({
        data: purchases.find((p) => p.purchase_token === token) ?? null,
        error: null,
      }),
      // Used by revokePlayPurchase to check for other live purchases.
      neq: (_col: string, otherToken: string) => ({
        then: (resolve: (v: unknown) => unknown) =>
          Promise.resolve({ data: purchases.filter((p) => p.purchase_token !== otherToken) }).then(resolve),
      }),
    }),
    upsert: (r: Record<string, unknown>) => {
      const i = purchases.findIndex((p) => p.purchase_token === r.purchase_token);
      if (i >= 0) purchases[i] = { ...purchases[i], ...r };
      else purchases.push(r);
      return Promise.resolve({ error: null });
    },
  });

  return {
    events,
    purchases,
    entitlements,
    adPurchases,
    campaigns,
    from(table: string) {
      if (table === "billing_events") {
        return { insert: (r: Record<string, unknown>) => { events.push(r); return Promise.resolve({ error: null }); } };
      }
      if (table === "purchases") return purchaseQuery();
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
          upsert: (r: Record<string, unknown>) => {
            entitlements.push(r);
            return Promise.resolve({ error: null });
          },
          update: (r: Record<string, unknown>) => ({
            eq: (_c: string, device: string) => ({
              eq: (_c2: string, source: string) => {
                const row = entitlements.find((e) => e.device_id === device && e.source === source);
                if (row) Object.assign(row, r);
                return Promise.resolve({ error: null });
              },
            }),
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
          update: (r: Record<string, unknown>) => ({
            eq: (_c: string, token: string) => {
              const row = adPurchases.find((p) => p.purchase_token === token);
              if (row) Object.assign(row, r);
              return Promise.resolve({ error: null });
            },
          }),
        };
      }
      if (table === "ad_campaigns") {
        return {
          update: (r: Record<string, unknown>) => ({
            eq: (_c: string, id: number) => {
              const row = campaigns.find((c) => c.id === id);
              if (row) Object.assign(row, r);
              return Promise.resolve({ error: null });
            },
          }),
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

Deno.test("an active purchase grants a Play entitlement", async () => {
  const d = db();
  d.purchases.push({
    purchase_token: "tok123",
    device_id: "existing-device",
    state: "ACTIVE",
    sku: "pro_monthly",
  });
  const result = await handleNotification({
    oneTimeProductNotification: { notificationType: 1, purchaseToken: "tok123", productId: "pro_monthly" },
  }, deps(d, { active: true, expiresAtMs: null, state: "product" }));
  assertEquals(result.granted, true);
  assertEquals(d.entitlements.length, 1);
  assertEquals(d.entitlements[0]!.tier, "pro");
  assertEquals(d.entitlements[0]!.source, "play");
});

Deno.test("a refunded / inactive purchase revokes the Play entitlement", async () => {
  const d = db();
  d.purchases.push({
    purchase_token: "tok1",
    device_id: "existing-device",
    state: "ACTIVE",
    sku: "pro_monthly",
  });
  d.entitlements.push({ device_id: "existing-device", tier: "pro", source: "play" });
  const result = await handleNotification({
    subscriptionNotification: { notificationType: 13, purchaseToken: "tok1", productId: "pro_monthly" },
  }, deps(d, { active: false, expiresAtMs: null, state: "subscription" }));
  assertEquals(result.granted, false);
  assertEquals(d.entitlements[0]!.tier, "free");
});

Deno.test("a refunded one-time boost takes its campaign down", async () => {
  const d = db();
  d.adPurchases.push({ purchase_token: "boost-tok", campaign_id: 42, revoked_at: null });
  const result = await handleNotification({
    oneTimeProductNotification: { notificationType: 12, purchaseToken: "boost-tok", productId: "ad_market_7d" },
  }, deps(d, { active: false, expiresAtMs: null, state: "product" }));
  assertEquals(result.granted, false);
  assertEquals(d.campaigns[0]!.active, false);
  assertEquals(d.adPurchases[0]!.revoked_at !== null, true);
});

Deno.test("an active one-time notification grants nothing twice", async () => {
  const d = db();
  d.adPurchases.push({ purchase_token: "boost-tok", campaign_id: 42, revoked_at: null });
  const result = await handleNotification({
    oneTimeProductNotification: { notificationType: 1, purchaseToken: "boost-tok", productId: "ad_market_7d" },
  }, deps(d, { active: true, expiresAtMs: null, state: "product" }));
  assertEquals(result.granted, false);
  assertEquals(d.campaigns[0]!.active, true);
});

Deno.test("an unverifiable verdict revokes nothing and asks for retry", async () => {
  const d = db();
  d.purchases.push({
    purchase_token: "tok1",
    device_id: "existing-device",
    state: "ACTIVE",
    sku: "pro_monthly",
  });
  d.entitlements.push({ device_id: "existing-device", tier: "pro", source: "play" });
  const result = await handleNotification({
    subscriptionNotification: { notificationType: 13, purchaseToken: "tok1", productId: "pro_monthly" },
  }, deps(d, { active: false, expiresAtMs: null, state: "subscription", unverifiable: true }));
  assertEquals(result.granted, false);
  assertEquals(result.reason, "unverifiable");
  // The paying subscriber keeps Pro: unreachable Google is not a refund.
  assertEquals(d.entitlements[0]!.tier, "pro");
});

Deno.test("a notification with no token never grants anything", async () => {
  const d = db();
  const result = await handleNotification({ testNotification: { version: 1 } }, deps(d, {
    active: true, expiresAtMs: null, state: "product",
  }));
  assertEquals(result.granted, false);
});
