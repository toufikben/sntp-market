import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, unknown>;

interface Calls {
  inserts: Row[];
  updates: Array<{ table: string; patch: Row; id: number }>;
  selects: string[];
}

function db() {
  const calls: Calls = { inserts: [], updates: [], selects: [] };
  return {
    calls,
    from(table: string) {
      const t = table;
      return {
        insert: (row: Row) => {
          calls.inserts.push({ table: t, ...row });
          return {
            select: () => ({
              single: () =>
                Promise.resolve({
                  data: t === "ad_campaigns" ? { id: 7 } : { id: 42 },
                  error: null,
                }),
            }),
          };
        },
        update: (patch: Row) => {
          return { eq: (col: string, id: any) => {
            calls.updates.push({ table: t, patch, id: Number(id) });
            return Promise.resolve({ error: null });
          } };
        },
        select: () => ({
          eq: () => ({
            order: () => ({
              limit: () => { calls.selects.push(`select:${t}:limit`); return Promise.resolve({ data: [ { id: 1, advertiser_name: "x", active: false } ], error: null }); },
            }),
          }),
        }),
      };
    },
  };
}

function req(body: Row, token = "admintok") {
  return new Request("https://x/admin-offer", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

const base = { action: "create", title: "تخفيض", advertiser: "مؤسسة النور" };
const FIXED = new Date("2026-12-05T09:00:00Z");

Deno.test("rejects a missing token", async () => {
  const d = db();
  const res = await handler(new Request("https://x/admin-offer", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify(base),
  }), { db: d as never, token: "admintok" });
  assertEquals(res.status, 401);
});

Deno.test("rejects a wrong token in constant time", async () => {
  const d = db();
  const res = await handler(req(base, "wrong"), { db: d as never, token: "admintok" });
  assertEquals(res.status, 401);
  assertEquals(d.calls.inserts.length, 0);
});

Deno.test("rejects a create without a title or advertiser", async () => {
  const d = db();
  const noTitle = await handler(req({ ...base, title: "" }),
    { db: d as never, token: "admintok", now: () => FIXED });
  assertEquals(noTitle.status, 400);
  const noAdv = await handler(req({ ...base, advertiser: "  " }),
    { db: d as never, token: "admintok", now: () => FIXED });
  assertEquals(noAdv.status, 400);
  assertEquals(d.calls.inserts.length, 0);
});

Deno.test("rejects days outside 1..10", async () => {
  const d = db();
  const res = await handler(req({ ...base, days: 11 }),
    { db: d as never, token: "admintok", now: () => FIXED });
  assertEquals(res.status, 400);
});

Deno.test("rejects a lone latitude and a bad pair", async () => {
  const d = db();
  const lone = await handler(req({ ...base, lat: 36.7 }),
    { db: d as never, token: "admintok", now: () => FIXED });
  assertEquals(lone.status, 400);
  const bad = await handler(req({ ...base, lat: 190, lng: 3 }),
    { db: d as never, token: "admintok", now: () => FIXED });
  assertEquals(bad.status, 400);
  assertEquals(d.calls.inserts.length, 0);
});

Deno.test("rejects a malformed whatsapp or url", async () => {
  const d = db();
  const wa = await handler(req({ ...base, whatsapp: "+213777766681" }),
    { db: d as never, token: "admintok", now: () => FIXED });
  assertEquals(wa.status, 400);
  const ur = await handler(req({ ...base, url: "example.com" }),
    { db: d as never, token: "admintok", now: () => FIXED });
  assertEquals(ur.status, 400);
});

Deno.test("creates an inactive campaign and an item, never activating", async () => {
  const d = db();
  const res = await handler(req({
    ...base,
    description: "كل يوم",
    whatsapp: "213777766681",
    phone: "023456789",
    url: "https://example.com",
    lat: 36.75, lng: 3.06,
    days: 10,
  }), { db: d as never, token: "admintok", now: () => FIXED });
  assertEquals(res.status, 201);
  const body = await res.json();
  assertEquals(body.campaign_id, 7);
  assertEquals(body.active, false);
  const [campaign, item] = d.calls.inserts;
  assertEquals(campaign["active"], false);
  assertEquals(campaign["package"], "ten_shops_10d");
  assertEquals(campaign["starts_at"], "2026-12-05T09:00:00.000Z");
  assertEquals(campaign["ends_at"], "2026-12-15T09:00:00.000Z");
  assertEquals(item["campaign_id"], 7);
  assertEquals(item["title"], "تخفيض");
  assertEquals(item["whatsapp"], "213777766681");
  assertEquals(item["lat"], 36.75);
  assertEquals(item["lng"], 3.06);
});

Deno.test("nationwide is off unless explicitly requested, and stored when it is", async () => {
  const plain = db();
  await handler(req({ ...base, days: 10 }),
    { db: plain as never, token: "admintok", now: () => FIXED });
  assertEquals(plain.calls.inserts[0]!["nationwide"], false);

  const vip = db();
  await handler(req({ ...base, days: 10, nationwide: true }),
    { db: vip as never, token: "admintok", now: () => FIXED });
  assertEquals(vip.calls.inserts[0]!["nationwide"], true);

  // Anything other than a real boolean must never widen a campaign's reach.
  const sneaky = db();
  await handler(req({ ...base, days: 10, nationwide: "true" }),
    { db: sneaky as never, token: "admintok", now: () => FIXED });
  assertEquals(sneaky.calls.inserts[0]!["nationwide"], false);
});

Deno.test("adds to an existing campaign without touching its window or active flag", async () => {
  const d = db();
  const res = await handler(req({ ...base, campaign_id: 3, days: 5 }),
    { db: d as never, token: "admintok", now: () => FIXED });
  assertEquals(res.status, 201);
  assertEquals(d.calls.inserts.length, 1); // only the item, no new campaign
  assertEquals(d.calls.inserts[0]!["campaign_id"], 3);
});

Deno.test("activate flips only the flag and refuses without an id", async () => {
  const d = db();
  const noId = await handler(req({ action: "activate" }),
    { db: d as never, token: "admintok" });
  assertEquals(noId.status, 400);
  const res = await handler(req({ action: "activate", campaign_id: 9 }),
    { db: d as never, token: "admintok" });
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.active, true);
  assertEquals(d.calls.updates[0], { table: "ad_campaigns", patch: { active: true }, id: 9 });
});

Deno.test("deactivate flips only the flag", async () => {
  const d = db();
  const res = await handler(req({ action: "deactivate", campaign_id: 9 }),
    { db: d as never, token: "admintok" });
  assertEquals(res.status, 200);
  assertEquals(d.calls.updates[0], { table: "ad_campaigns", patch: { active: false }, id: 9 });
});

Deno.test("list returns the recent campaigns", async () => {
  const d = db();
  const res = await handler(req({ action: "list" }),
    { db: d as never, token: "admintok" });
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.campaigns.length, 1);
  assertEquals(d.calls.selects.length, 1);
});

Deno.test("accepts a signed-in admin resolved by is_admin()", async () => {
  const d = db();
  const seen: string[] = [];
  const res = await handler(req(base, "user-jwt"), {
    db: d as never,
    token: "admintok",
    isAdmin: (jwt) => { seen.push(jwt); return Promise.resolve(jwt === "user-jwt"); },
    now: () => FIXED,
  });
  assertEquals(res.status, 201);
  assertEquals(seen, ["user-jwt"]);
});

Deno.test("refuses a signed-in non-admin", async () => {
  const d = db();
  const res = await handler(req(base, "someone-else"), {
    db: d as never,
    token: "admintok",
    isAdmin: () => Promise.resolve(false),
    now: () => FIXED,
  });
  assertEquals(res.status, 401);
  assertEquals(d.calls.inserts.length, 0);
});

Deno.test("the token still works when is_admin() is unavailable", async () => {
  const d = db();
  const res = await handler(req(base, "admintok"), {
    db: d as never,
    token: "admintok",
    isAdmin: () => Promise.reject(new Error("rpc missing")),
    now: () => FIXED,
  });
  assertEquals(res.status, 201);
});

Deno.test("an unknown action is refused", async () => {
  const d = db();
  const res = await handler(req({ action: "drop" }),
    { db: d as never, token: "admintok" });
  assertEquals(res.status, 400);
});