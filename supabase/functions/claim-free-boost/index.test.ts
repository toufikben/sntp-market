import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, any>;

const SHOP: Row = {
  id: "shop-1",
  market_slug: "sntp-el-hamiz",
  name: "محل النور",
  phone: "0550123456",
  whatsapp: "+213550123456",
  description_ar: "أحذية بالجملة",
  image_path: "sntp-el-hamiz/u1/photo.webp",
  lat: 36.7246,
  lng: 3.222,
  owner_device: "dev-1",
  owner_id: "u1",
  active: true,
};

const NOW = new Date("2026-12-15T08:00:00Z"); // Algiers is UTC+1: same month.

function db(opts: {
  user?: Record<string, unknown> | null;
  device?: string | null;
  tier?: string | null;
  expiresAt?: string | null;
  shop?: Row | null;
  prior?: Row | null;
  claimError?: string | null;
} = {}) {
  const user = opts.user === undefined
    ? { id: "u1", email_confirmed_at: "2026-01-01T00:00:00Z" }
    : opts.user;
  const claims: Row[] = [];
  const campaigns: Row[] = [];
  const items: Row[] = [];
  const deletes: string[] = [];

  const claimQuery = (kind: string) => ({
    eq: (_c: string, _v: unknown) => ({
      eq: () => ({
        maybeSingle: () =>
          Promise.resolve({ data: opts.prior ?? null, error: null }),
        then: (res: (v: unknown) => void) => res({ error: null }),
      }),
      maybeSingle: () =>
        Promise.resolve({ data: opts.prior ?? null, error: null }),
      then: (res: (v: unknown) => void) => res({ error: null }),
    }),
  });

  return {
    claims,
    campaigns,
    items,
    deletes,
    auth: {
      getUser: (t: string) =>
        Promise.resolve({ data: { user: t === "jwt" ? user : null }, error: null }),
    },
    from(table: string) {
      if (table === "profiles") {
        return {
          select: () => ({
            eq: () => ({
              maybeSingle: () =>
                Promise.resolve({
                  data: opts.device === null ? null : { device_id: opts.device ?? "dev-1" },
                  error: null,
                }),
            }),
          }),
        };
      }
      if (table === "entitlements") {
        return {
          select: () => ({
            eq: () => ({
              maybeSingle: () =>
                Promise.resolve({
                  data: opts.tier === null
                    ? null
                    : { tier: opts.tier ?? "pro", expires_at: opts.expiresAt ?? null },
                  error: null,
                }),
            }),
          }),
        };
      }
      if (table === "shops") {
        const shop = opts.shop === undefined ? SHOP : opts.shop;
        return {
          select: () => ({
            eq: (_c: string, id: string) => ({
              maybeSingle: () =>
                Promise.resolve({ data: id === "shop-1" ? shop : null, error: null }),
            }),
          }),
        };
      }
      if (table === "free_boost_claims") {
        return {
          select: () => claimQuery("select"),
          insert: (r: Row) => {
            claims.push(r);
            return Promise.resolve({
              error: opts.claimError ? { message: opts.claimError } : null,
            });
          },
          update: (r: Row) => {
            claims.push({ __update: r });
            return {
              eq: () => ({ eq: () => Promise.resolve({ error: null }) }),
            };
          },
          delete: () => {
            deletes.push(table);
            return { eq: () => ({ eq: () => Promise.resolve({ error: null }) }) };
          },
        };
      }
      if (table === "ad_campaigns") {
        return {
          insert: (r: Row) => {
            const row = { id: 42, ...r };
            campaigns.push(row);
            return { select: () => ({ single: () => Promise.resolve({ data: row, error: null }) }) };
          },
          delete: () => {
            deletes.push(table);
            return { eq: () => Promise.resolve({ error: null }) };
          },
        };
      }
      if (table === "ad_items") {
        return {
          insert: (r: Row) => {
            items.push(r);
            return Promise.resolve({ error: null });
          },
        };
      }
      throw new Error(`unexpected table ${table}`);
    },
  };
}

function req(body: Row, token = "jwt") {
  return new Request("https://x/claim-free-boost", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

Deno.test("no auth is a 401", async () => {
  const res = await handler(req({ shop_id: "shop-1" }, "bad"), { db: db() as never, now: () => NOW });
  assertEquals(res.status, 401);
});

Deno.test("an unconfirmed (anonymous) caller cannot claim", async () => {
  const res = await handler(req({ shop_id: "shop-1" }), {
    db: db({ user: { id: "anon-1" } }) as never,
    now: () => NOW,
  });
  assertEquals(res.status, 403);
});

Deno.test("no linked device is refused before anything is granted", async () => {
  const d = db({ device: null });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never, now: () => NOW });
  assertEquals(res.status, 403);
  assertEquals(d.claims.length, 0);
  assertEquals(d.campaigns.length, 0);
});

Deno.test("a free-tier device gets pro required, no claim reserved", async () => {
  const d = db({ tier: "free" });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never, now: () => NOW });
  assertEquals(res.status, 403);
  assertEquals(await res.json(), { message: "pro required" });
  assertEquals(d.claims.length, 0);
});

Deno.test("an expired Pro gets pro required", async () => {
  const d = db({ tier: "pro", expiresAt: "2026-12-01T00:00:00Z" });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never, now: () => NOW });
  assertEquals(res.status, 403);
  assertEquals(d.campaigns.length, 0);
});

Deno.test("this month's grant replays instead of granting twice", async () => {
  const d = db({ prior: { campaign_id: 7, shop_id: "shop-9" } });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never, now: () => NOW });
  assertEquals(res.status, 200);
  assertEquals(await res.json(), { granted: true, campaign_id: 7, replay: true });
  assertEquals(d.campaigns.length, 0);
});

Deno.test("someone else's shop is refused even for Pro", async () => {
  const d = db({ shop: { ...SHOP, owner_device: "dev-other", owner_id: "u-other" } });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never, now: () => NOW });
  assertEquals(res.status, 403);
  assertEquals(d.claims.length, 0);
});

Deno.test("an inactive shop is refused", async () => {
  const d = db({ shop: { ...SHOP, active: false } });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never, now: () => NOW });
  assertEquals(res.status, 400);
});

Deno.test("Pro claim reserves, publishes a 10-day market campaign, and links it", async () => {
  const d = db();
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never, now: () => NOW });
  assertEquals(res.status, 200);
  assertEquals(await res.json(), { granted: true, campaign_id: 42 });

  // The month was reserved first (campaign_id null), then linked to campaign 42.
  assertEquals(d.claims[0]!.period, "2026-12");
  assertEquals(d.claims[0]!.campaign_id, null);
  assertEquals(d.claims[1]!.__update.campaign_id, 42);

  assertEquals(d.campaigns.length, 1);
  const c = d.campaigns[0]!;
  assertEquals(c.market_slug, "sntp-el-hamiz");
  assertEquals(c.package, "ten_shops_10d");
  assertEquals(c.active, true);
  assertEquals(c.nationwide, false);
  assertEquals(
    new Date(c.ends_at).getTime() - new Date(c.starts_at).getTime(),
    10 * 86_400_000,
  );

  assertEquals(d.items.length, 1);
  assertEquals(d.items[0]!.shop_id, "shop-1");
  assertEquals(d.items[0]!.title, "محل النور");
});

Deno.test("a lost claim race replays the winner and publishes nothing", async () => {
  const d = db({ claimError: "duplicate key", prior: { campaign_id: 99, shop_id: "shop-2" } });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never, now: () => NOW });
  assertEquals(res.status, 200);
  assertEquals(await res.json(), { granted: true, campaign_id: 99, replay: true });
  assertEquals(d.campaigns.length, 0);
  assertEquals(d.items.length, 0);
});
