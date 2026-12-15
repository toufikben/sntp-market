import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, any>;

const REQUEST: Row = {
  id: 7,
  shop_id: "shop-1",
  market_slug: "sntp-el-hamiz",
  advertiser_name: "محل النور",
  title: "محل النور",
  description: "أحذية بالجملة",
  image_path: "sntp-el-hamiz/u1/photo.webp",
  phone: "0550123456",
  whatsapp: "+213550123456",
  url: null,
  lat: 36.7246,
  lng: 3.222,
  nationwide: false,
  days: 10,
  status: "pending",
};

function db(opts: { role?: string | null; request?: Row | null } = {}) {
  const campaigns: Row[] = [];
  const items: Row[] = [];
  const updates: Row[] = [];
  return {
    campaigns,
    items,
    updates,
    auth: {
      getUser: (t: string) =>
        Promise.resolve({ data: { user: t === "jwt" ? { id: "admin-1" } : null }, error: null }),
    },
    from(table: string) {
      if (table === "profiles") {
        return {
          select: () => ({
            eq: () => ({
              maybeSingle: () =>
                Promise.resolve({
                  data: opts.role === null ? null : { role: opts.role ?? "admin" },
                  error: null,
                }),
            }),
          }),
        };
      }
      if (table === "ad_requests") {
        return {
          select: (_cols: string) => ({
            eq: (_c: string, _v: unknown) => ({
              order: () => ({
                limit: () => Promise.resolve({ data: [REQUEST], error: null }),
              }),
              maybeSingle: () =>
                Promise.resolve({ data: opts.request === undefined ? REQUEST : opts.request, error: null }),
            }),
          }),
          // Guarded claim: update(...).eq(id).eq(status,"pending").select()
          update: (r: Row) => ({
            eq: () => ({
              eq: () => {
                updates.push(r);
                return {
                  select: () => Promise.resolve({ data: [{ id: 7 }], error: null }),
                };
              },
            }),
          }),
        };
      }
      if (table === "ad_campaigns") {
        return {
          insert: (r: Row) => {
            campaigns.push(r);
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
          insert: (r: Row) => {
            items.push(r);
            return Promise.resolve({ error: null });
          },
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
      throw new Error(`unexpected table ${table}`);
    },
  };
}

const NOW = () => new Date("2026-12-09T06:00:00.000Z");

function req(body: Row, token = "jwt") {
  return new Request("https://x/admin-ads", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

Deno.test("a non-admin caller is refused before any action", async () => {
  const d = db({ role: "user" });
  const res = await handler(req({ action: "activate", id: 7 }), { db: d as never, now: NOW });
  assertEquals(res.status, 403);
  assertEquals(d.campaigns.length, 0);
});

Deno.test("list returns the pending queue", async () => {
  const d = db();
  const res = await handler(req({ action: "list" }), { db: d as never, now: NOW });
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.length, 1);
  assertEquals(body[0].shop_id, "shop-1");
});

Deno.test("activate creates an active campaign + item from the snapshot", async () => {
  const d = db();
  const res = await handler(req({ action: "activate", id: 7 }), { db: d as never, now: NOW });
  assertEquals(res.status, 200);
  assertEquals(d.campaigns.length, 1);
  assertEquals(d.campaigns[0]!.active, true);
  assertEquals(d.campaigns[0]!.package, "ten_shops_10d");
  assertEquals(d.campaigns[0]!.starts_at, "2026-12-09T06:00:00.000Z");
  assertEquals(d.campaigns[0]!.ends_at, "2026-12-19T06:00:00.000Z");
  assertEquals(d.items.length, 1);
  assertEquals(d.items[0]!.campaign_id, 42);
  assertEquals(d.items[0]!.title, "محل النور");
  assertEquals(d.updates.length, 1);
  assertEquals(d.updates[0]!.status, "activated");
  assertEquals(d.updates[0]!.campaign_id, 42);
});

Deno.test("an already-reviewed request cannot be activated twice", async () => {
  const d = db({ request: { ...REQUEST, status: "activated" } });
  const res = await handler(req({ action: "activate", id: 7 }), { db: d as never, now: NOW });
  assertEquals(res.status, 409);
  assertEquals(d.campaigns.length, 0);
});

Deno.test("reject marks the request without creating anything", async () => {
  const d = db();
  const res = await handler(req({ action: "reject", id: 7, note: "صورة غير واضحة" }), {
    db: d as never,
    now: NOW,
  });
  assertEquals(res.status, 200);
  assertEquals(d.campaigns.length, 0);
  assertEquals(d.updates[0]!.status, "rejected");
  assertEquals(d.updates[0]!.reviewed_by, "admin-1");
});
