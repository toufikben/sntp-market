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
  active: true,
};

function db(opts: { user?: Record<string, unknown> | null; device?: string | null; pending?: boolean } = {}) {
  const user = opts.user === undefined
    ? { id: "u1", email_confirmed_at: "2026-01-01T00:00:00Z" }
    : opts.user;
  const inserts: Row[] = [];
  return {
    inserts,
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
      if (table === "shops") {
        return {
          select: () => ({
            eq: (_c: string, id: string) => ({
              maybeSingle: () => Promise.resolve({ data: id === "shop-1" ? SHOP : null, error: null }),
            }),
          }),
        };
      }
      if (table === "ad_requests") {
        return {
          select: () => ({
            eq: (_c1: string, _v1: unknown) => ({
              eq: () => ({
                maybeSingle: () =>
                  Promise.resolve({ data: opts.pending ? { id: 9 } : null, error: null }),
              }),
            }),
          }),
          insert: (r: Row) => {
            inserts.push(r);
            return Promise.resolve({ error: null });
          },
        };
      }
      throw new Error(`unexpected table ${table}`);
    },
  };
}

function req(body: Row, token = "jwt") {
  return new Request("https://x/request-ad", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

Deno.test("rejects a request with no auth", async () => {
  const res = await handler(req({ shop_id: "shop-1" }, "bad"), { db: db() as never });
  assertEquals(res.status, 401);
});

Deno.test("a caller with no linked device cannot request", async () => {
  const d = db({ device: null });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never });
  assertEquals(res.status, 403);
  assertEquals(d.inserts.length, 0);
});

Deno.test("someone else's shop is refused", async () => {
  const d = db({ device: "dev-other" });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never });
  assertEquals(res.status, 403);
  assertEquals(d.inserts.length, 0);
});

Deno.test("an unknown shop is a 404, not a queue entry", async () => {
  const d = db();
  const res = await handler(req({ shop_id: "nope" }), { db: d as never });
  assertEquals(res.status, 404);
  assertEquals(d.inserts.length, 0);
});

Deno.test("a duplicate pending request answers 409", async () => {
  const d = db({ pending: true });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never });
  assertEquals(res.status, 409);
  assertEquals(d.inserts.length, 0);
});

Deno.test("the owner's tap snapshots the shop into a pending request", async () => {
  const d = db();
  const res = await handler(req({ shop_id: "shop-1", days: 10 }), { db: d as never });
  assertEquals(res.status, 200);
  assertEquals(d.inserts.length, 1);
  const row = d.inserts[0]!;
  assertEquals(row.shop_id, "shop-1");
  assertEquals(row.advertiser_name, "محل النور");
  assertEquals(row.title, "محل النور");
  assertEquals(row.phone, "0550123456");
  assertEquals(row.image_path, "sntp-el-hamiz/u1/photo.webp");
  assertEquals(row.requested_by, "u1");
  assertEquals(row.requested_device, "dev-1");
  // The client never sets status: the DB default is pending, and a client-set
  // 'activated' would be self-approval.
  assertEquals(row.status, undefined);
});

Deno.test("days are clamped into the package window", async () => {
  const d = db();
  const res = await handler(req({ shop_id: "shop-1", days: 365 }), { db: d as never });
  assertEquals(res.status, 200);
  assertEquals(d.inserts[0]!.days, 10);
});

Deno.test("an unconfirmed (anonymous) caller cannot request ads", async () => {
  const d = db({ user: { id: "anon-1" } });
  const res = await handler(req({ shop_id: "shop-1" }), { db: d as never });
  assertEquals(res.status, 403);
  assertEquals(d.inserts.length, 0);
});
