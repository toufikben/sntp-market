import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, any>;

const ANON = { id: "anon-1" };
const EMAIL = { id: "email-1", email: "trader@example.dz" };

function db(opts: {
  anonProfile?: Row | null;
  emailProfile?: Row | null;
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
  for (const t of ["shop_claims", "market_forecast", "ad_requests", "integrity_grants", "shops"]) {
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
