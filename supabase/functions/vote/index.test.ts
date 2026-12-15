import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";
import { verifyIntegrity, DEBUG_TOKEN } from "../_shared/integrity.ts";

type Row = Record<string, unknown>;

/** In-memory Supabase mock: insert with ignoreDuplicates mimics the real PK. */
function fakeDb(grants: Row[] = [], todays: Row[] = [], role = "trader") {
  const inserted: Row[] = [];
  return {
    grants,
    inserted,
    from(table: string) {
      if (table === "profiles") {
        return {
          select: () => ({
            eq: () => ({
              single: () =>
                Promise.resolve({ data: { device_id: "real-device", role }, error: null }),
            }),
          }),
        };
      }
      if (table === "integrity_grants") {
        return {
          insert: (row: Row, opts?: Row) => ({
            select: () => {
              const duplicate = grants.some((g) => g.nonce === row.nonce);
              if (!duplicate && !opts?.ignoreDuplicates) grants.push(row);
              if (!duplicate && opts?.ignoreDuplicates) grants.push(row);
              return Promise.resolve({
                data: duplicate && opts?.ignoreDuplicates ? [] : [row],
                error: null,
              });
            },
          }),
        };
      }
      if (table === "markets") {
        return {
          select: () => ({
            eq: () => ({
              maybeSingle: () =>
                Promise.resolve({ data: { max_voters_per_day: 40 }, error: null }),
            }),
          }),
        };
      }
      if (table === "reports") {
        return {
          insert: (row: Row) => { inserted.push(row); return Promise.resolve({ error: null }); },
          select: () => ({
            eq: () => ({
              eq: () => ({
                gte: () => ({
                  limit: () => Promise.resolve({ data: todays, error: null }),
                }),
              }),
            }),
          }),
        };
      }
      throw new Error(`unexpected table ${table}`);
    },
  };
}

function fakeAdmin(
  db: ReturnType<typeof fakeDb>,
  user: Record<string, unknown> | null = { id: "user-1", email_confirmed_at: "2026-01-01T00:00:00Z" },
) {
  return {
    auth: {
      getUser: (token: string) =>
        Promise.resolve({ data: { user: token === "goodjwt" ? user : null }, error: null }),
    },
    rpc: (_name: string, _args: Row) => ({
      single: () => Promise.resolve({ data: "2999-01-01T00:00:00Z", error: null }),
    }),
    from: (table: string) => db.from(table),
  };
}

function request(body: Row, token = "goodjwt") {
  return new Request("https://x/vote", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

const cfg = { allowUnofficial: true };
const valid = {
  market_slug: "sntp-el-hamiz",
  status: "open",
  nonce: "abc123",
  integrity_token: DEBUG_TOKEN,
  opens_at: "08:00",
  closes_at: "14:00",
  accuracy_m: 25,
  lat: 36.7,
  lng: 3.2,
  client_time: "2026-11-29T08:00:00Z",
};

Deno.test("rejects a request with no authorization header", async () => {
  const db = fakeDb();
  const res = await handler(
    new Request("https://x/vote", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify(valid),
    }),
    { admin: fakeAdmin(db) as never, verify: (n, t, h, u) => verifyIntegrity(n, t, h, u, db, cfg) },
  );
  assertEquals(res.status, 401);
});

Deno.test("rejects a vote when integrity nonce missing", async () => {
  const db = fakeDb();
  const res = await handler(request({ market_slug: "sntp-el-hamiz", status: "open" }), {
    admin: fakeAdmin(db) as never,
    verify: (n, t, h, u) => verifyIntegrity(n, t, h, u, db, cfg),
  });
  assertEquals(res.status, 400);
});

Deno.test("rejects a bad JWT", async () => {
  const db = fakeDb();
  const res = await handler(request(valid, "badjwt"), {
    admin: fakeAdmin(db, null) as never,
    verify: (n, t, h, u) => verifyIntegrity(n, t, h, u, db, cfg),
  });
  assertEquals(res.status, 401);
});

Deno.test("rejects a failed integrity check", async () => {
  const db = fakeDb();
  const res = await handler(request({ ...valid, integrity_token: "wrong-token" }), {
    admin: fakeAdmin(db) as never,
    verify: (n, t, h, u) => verifyIntegrity(n, t, h, u, db, cfg),
  });
  assertEquals(res.status, 403);
});

Deno.test("uses device_id from the profile, never from the request body", async () => {
  const db = fakeDb();
  const res = await handler(request({ ...valid, device_id: "forged" }), {
    admin: fakeAdmin(db) as never,
    verify: (n, t, h, u) => verifyIntegrity(n, t, h, u, db, cfg),
  });
  assertEquals(res.status, 200);
  assertEquals(db.inserted.length, 1);
  assertEquals(db.inserted[0]!.device_id, "real-device");
});

Deno.test("reason longer than 200 characters is cleared", async () => {
  const db = fakeDb();
  const res = await handler(request({ ...valid, nonce: "n2", reason: "x".repeat(201) }), {
    admin: fakeAdmin(db) as never,
    verify: (n, t, h, u) => verifyIntegrity(n, t, h, u, db, cfg),
  });
  assertEquals(res.status, 200);
  assertEquals(db.inserted[0]!.reason, null);
});

Deno.test("a reused nonce is refused", async () => {
  const db = fakeDb();
  const first = await verifyIntegrity("abc", DEBUG_TOKEN, "vote:x:abc", "user-1", db, cfg);
  const second = await verifyIntegrity("abc", DEBUG_TOKEN, "vote:x:abc", "user-1", db, cfg);
  assertEquals(first, true);
  assertEquals(second, false);
});

Deno.test("an unconfirmed (anonymous) caller is refused: traders only", async () => {
  const db = fakeDb();
  const res = await handler(request({ ...valid, nonce: "anon-1" }), {
    admin: fakeAdmin(db, { id: "anon-1" }) as never,
    verify: (n, t, h, u) => verifyIntegrity(n, t, h, u, db, cfg),
  });
  assertEquals(res.status, 403);
  assertEquals(db.inserted.length, 0);
});

Deno.test("a settled day refuses new devices with 409", async () => {
  const todays = Array.from({ length: 5 }, (_, i) => ({
    device_id: `dev-${i}`,
    status: "open",
    weight: 1,
  }));
  const db = fakeDb([], todays);
  const res = await handler(request({ ...valid, nonce: "settled-1" }), {
    admin: fakeAdmin(db) as never,
    verify: (n, t, h, u) => verifyIntegrity(n, t, h, u, db, cfg),
  });
  assertEquals(res.status, 409);
  assertEquals(db.inserted.length, 0);
});

Deno.test("a confirmed non-trader role is refused: traders only", async () => {
  const db = fakeDb([], [], "user");
  const res = await handler(request({ ...valid, nonce: "role-1" }), {
    admin: fakeAdmin(db) as never,
    verify: (n, t, h, u) => verifyIntegrity(n, t, h, u, db, cfg),
  });
  assertEquals(res.status, 403);
  assertEquals(db.inserted.length, 0);
});

Deno.test("a missing service account fails closed, even with a real-looking token", async () => {
  const db = fakeDb();
  const ok = await verifyIntegrity("n3", "googleish", "vote:x:n3", "user-1", db, {
    allowUnofficial: false,
    serviceAccountJson: undefined,
  });
  assertEquals(ok, false);
});
