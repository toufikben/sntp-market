import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, any>;

const ANON = { id: "anon-1" };
const EMAIL = {
  id: "email-1",
  email: "trader@example.dz",
  email_confirmed_at: "2026-01-01T00:00:00Z",
};

function db(opts: {
  anonProfile?: Row | null;
  emailProfile?: Row | null;
  anonVotes?: Row[];
  newVotes?: Row[];
} = {}) {
  const updates: { table: string; row: Row; where: string }[] = [];
  const inserts: { table: string; row: Row }[] = [];
  const deleted: string[] = [];
  const profiles: Row[] = [
    ...(opts.anonProfile === null ? [] : [opts.anonProfile ?? {
      user_id: "anon-1", device_id: "dev-1", role: "user", reputation: 150,
    }]),
    ...(opts.emailProfile === null ? [] : [opts.emailProfile ?? {
      user_id: "email-1", device_id: null, role: "user", reputation: 100,
    }]),
  ];
  const byTable = (table: string) => ({
    select: () => ({
      eq: (_c: string, v: string) => ({
        maybeSingle: () =>
          Promise.resolve({
            data: profiles.find((p) => p.user_id === v) ?? null,
            error: null,
          }),
      }),
    }),
    update: (row: Row) => ({
      eq: (col: string, v: string) => {
        updates.push({ table, row, where: `${col}=${v}` });
        const target = profiles.find((p) => p[col] === v);
        if (target) Object.assign(target, row);
        return Promise.resolve({ error: null });
      },
    }),
    insert: (row: Row) => {
      inserts.push({ table, row });
      profiles.push(row);
      return Promise.resolve({ error: null });
    },
  });
  return {
    updates,
    inserts,
    deleted,
    profiles,
    auth: {
      getUser: (t: string) =>
        Promise.resolve({
          data: { user: t === "anon-jwt" ? ANON : t === "email-jwt" ? EMAIL : null },
          error: null,
        }),
      admin: {
        deleteUser: (id: string) => {
          deleted.push(id);
          return Promise.resolve({ error: null });
        },
      },
    },
    from: (table: string) => {
      if (table === "profiles") return byTable(table);
      if (table === "trader_votes" || table === "market_forecast" || table === "free_boost_claims") {
        const key2 = table === "market_forecast" ? "applies_on" : table === "free_boost_claims" ? "period" : "day";
        const rowsFor = (uid: string) => uid === "anon-1" ? (opts.anonVotes ?? []) : (opts.newVotes ?? []);
        return {
          select: () => ({
            eq: (_c1: string, v1: string) => {
              const rows = rowsFor(v1);
              const chain: any = {
                eq: (_c2: string, market: string) => ({
                  eq: (_c3: string, day: string) => ({
                    maybeSingle: () =>
                      Promise.resolve({
                        data: rows.find((r) => (r.market_slug ?? r.period) === market && r[key2] === day) ?? null,
                        error: null,
                      }),
                    then: (resolve: any) => resolve({ data: rows, error: null }),
                  }),
                  then: (resolve: any) => resolve({ data: rows, error: null }),
                }),
                range: (_from: number, _to: number) =>
                  Promise.resolve({ data: rows, error: null }),
                then: (resolve: any) => resolve({ data: rows, error: null }),
              };
              return chain;
            },
          }),
          update: (row: Row) => ({
            eq: (col: string, v: string) => {
              updates.push({ table, row, where: `${col}=${v}` });
              return Promise.resolve({ error: null });
            },
          }),
          delete: () => ({
            eq: () => ({
              eq: () => ({
                eq: () => Promise.resolve({ error: null }),
              }),
            }),
          }),
          insert: (row: Row) => {
            inserts.push({ table, row });
            return Promise.resolve({ error: null });
          },
        };
      }
      return {
        update: (row: Row) => ({
          eq: (col: string, v: string) => {
            updates.push({ table, row, where: `${col}=${v}` });
            return Promise.resolve({ error: null });
          },
        }),
      };
    },
  };
}

function req(token = "email-jwt", body: Row = { anon_token: "anon-jwt" }) {
  return new Request("https://x/link-email", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

Deno.test("no auth is refused", async () => {
  const res = await handler(req("bad"), { db: db() as never });
  assertEquals(res.status, 401);
});

Deno.test("nothing to merge is a friendly no-op", async () => {
  const d = db({ anonProfile: null });
  const res = await handler(req(), { db: d as never });
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.merged, false);
  assertEquals(d.deleted.length, 0);
});

Deno.test("merge carries role, best reputation and the device", async () => {
  const d = db({
    anonProfile: { user_id: "anon-1", device_id: "dev-1", role: "trader", reputation: 150 },
  });
  const res = await handler(req(), { db: d as never });
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.merged, true);
  assertEquals(body.role, "trader");
  assertEquals(body.reputation, 150);
  const emailRow = d.profiles.find((p) => p.user_id === "email-1")!;
  assertEquals(emailRow.device_id, "dev-1");
  assertEquals(emailRow.role, "trader");
  assertEquals(emailRow.reputation, 150);
  // History tables were pointed at the email uid.
  const tables = d.updates.map((u) => u.table);
  for (const t of ["shop_claims", "market_forecast", "ad_requests", "integrity_grants", "shops", "trader_votes", "ad_purchases", "free_boost_claims", "feedback"]) {
    assertEquals(tables.includes(t), true, `expected update on ${t}`);
  }
  assertEquals(d.deleted, ["anon-1"]);
});

Deno.test("higher existing role wins over the anonymous one", async () => {
  const d = db({
    anonProfile: { user_id: "anon-1", device_id: "dev-1", role: "user", reputation: 90 },
    emailProfile: { user_id: "email-1", device_id: null, role: "admin", reputation: 100 },
  });
  const res = await handler(req(), { db: d as never });
  assertEquals(res.status, 200);
  const emailRow = d.profiles.find((p) => p.user_id === "email-1")!;
  assertEquals(emailRow.role, "admin");
});
