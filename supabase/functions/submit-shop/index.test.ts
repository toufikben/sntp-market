import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, unknown>;

function db(user: { id: string } | null = { id: "u1" }) {
  const claims: Row[] = [];
  return {
    claims,
    auth: {
      getUser: (t: string) =>
        Promise.resolve({ data: { user: t === "jwt" ? user : null }, error: null }),
    },
    from(table: string) {
      if (table === "shop_claims") {
        return { insert: (r: Row) => { claims.push(r); return Promise.resolve({ error: null }); } };
      }
      throw new Error(`unexpected table ${table}`);
    },
  };
}

function req(body: Row, token = "jwt") {
  return new Request("https://x/submit-shop", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

const base = {
  market: "sntp-el-hamiz",
  nonce: "n1",
  integrity_token: "tok",
  name: "محل_test",
};

Deno.test("rejects a request with no auth", async () => {
  const d = db();
  const res = await handler(req(base, "bad"), { db: d as never });
  assertEquals(res.status, 401);
});

Deno.test("rejects failed integrity", async () => {
  const d = db();
  const res = await handler(req(base), {
    db: d as never,
    verify: () => Promise.resolve(false),
  });
  assertEquals(res.status, 403);
});

Deno.test("bad coordinates never reach the queue", async () => {
  const d = db();
  const res = await handler(req({ ...base, lat: 91, lng: 3 }), {
    db: d as never,
    verify: () => Promise.resolve(true),
  });
  assertEquals(res.status, 400);
  assertEquals(d.claims.length, 0);
});

Deno.test("a valid claim is queued with the user id and market slug", async () => {
  const d = db();
  const res = await handler(req({ ...base, lat: 36.7, lng: 3.2, shopId: null }), {
    db: d as never,
    verify: () => Promise.resolve(true),
  });
  assertEquals(res.status, 200);
  assertEquals(d.claims.length, 1);
  assertEquals(d.claims[0]!.user_id, "u1");
  assertEquals(d.claims[0]!.market_slug, "sntp-el-hamiz");
  assertEquals(d.claims[0]!.status, undefined); // DB default: pending; client never sets it
});

Deno.test("bad JWT cannot queue anything", async () => {
  const d = db(null);
  const res = await handler(req(base), {
    db: d as never,
    verify: () => Promise.resolve(true),
  });
  assertEquals(res.status, 401);
  assertEquals(d.claims.length, 0);
});
