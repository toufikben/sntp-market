import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, unknown>;

function db(deviceId: string | null = "dev-1", role = "trader") {
  const upserts: Row[][] = [];
  return {
    upserts,
    auth: {
      getUser: (t: string) =>
        Promise.resolve({
          data: {
            user: t === "jwt"
              ? { id: "u1", email_confirmed_at: "2026-01-01T00:00:00Z" }
              : null,
          },
          error: null,
        }),
    },
    from(table: string) {
      if (table === "markets") {
        return {
          select: () => ({
            eq: (_c: string, slug: string) => ({
              maybeSingle: () =>
                Promise.resolve({
                  data: slug === "sntp-el-hamiz" ? { slug } : null,
                  error: null,
                }),
            }),
          }),
        };
      }
      if (table === "profiles") {
        return {
          select: () => ({
            eq: () => ({
              single: () =>
                Promise.resolve({
                  data: deviceId ? { device_id: deviceId, role } : null,
                  error: null,
                }),
            }),
          }),
        };
      }
      if (table === "market_forecast") {
        return {
          upsert: (rows: Row[]) => {
            upserts.push(rows);
            return Promise.resolve({ error: null });
          },
        };
      }
      throw new Error(`unexpected table ${table}`);
    },
  };
}

function req(body: Row, token = "jwt") {
  return new Request("https://x/submit-forecast", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

function isoDay(offset: number): string {
  // Match the server: the app sends Africa/Algiers dates, not UTC dates.
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Africa/Algiers",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(new Date());
  const part = (t: string) => parts.find((p) => p.type === t)?.value ?? "";
  const d = new Date(`${part("year")}-${part("month")}-${part("day")}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() + offset);
  return d.toISOString().slice(0, 10);
}

const base = { market: "sntp-el-hamiz", nonce: "n1", integrity_token: "tok" };

Deno.test("rejects an anonymous request", async () => {
  const d = db();
  const res = await handler(req({ ...base, days: [] }, "bad"), { db: d as never });
  assertEquals(res.status, 401);
});

Deno.test("rejects eight days before any write", async () => {
  const d = db();
  const days = Array.from({ length: 8 }, (_, i) => ({
    date: isoDay(i),
    status: "open",
  }));
  const res = await handler(req({ ...base, days }), {
    db: d as never,
    verify: () => Promise.resolve(true),
  });
  assertEquals(res.status, 400);
  assertEquals(d.upserts.length, 0);
});

Deno.test("rejects a date beyond the seven-day horizon", async () => {
  const d = db();
  const res = await handler(
    req({ ...base, days: [{ date: isoDay(9), status: "open" }] }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 400);
  assertEquals(d.upserts.length, 0);
});

Deno.test("rejects a past date", async () => {
  const d = db();
  const res = await handler(
    req({ ...base, days: [{ date: isoDay(-1), status: "open" }] }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 400);
  assertEquals(d.upserts.length, 0);
});

Deno.test("rejects an invalid status and an invalid time", async () => {
  const d = db();
  const badStatus = await handler(
    req({ ...base, days: [{ date: isoDay(1), status: "maybe" }] }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(badStatus.status, 400);
  const badTime = await handler(
    req({
      ...base,
      days: [{ date: isoDay(1), status: "open", opens_at: "25:00" }],
    }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(badTime.status, 400);
  assertEquals(d.upserts.length, 0);
});

Deno.test("rejects a failed integrity check", async () => {
  const d = db();
  const res = await handler(
    req({ ...base, days: [{ date: isoDay(1), status: "open" }] }),
    { db: d as never, verify: () => Promise.resolve(false) },
  );
  assertEquals(res.status, 403);
  assertEquals(d.upserts.length, 0);
});

Deno.test("a non-trader is refused without spending an integrity nonce", async () => {
  // The role gate must run BEFORE Play Integrity: a nonce is single-use, so
  // verifying first burned the caller's only retry on a refusal it could
  // never have passed.
  const d = db("dev-1", "user");
  let verified = 0;
  const res = await handler(
    req({ ...base, days: [{ date: isoDay(1), status: "open" }] }),
    {
      db: d as never,
      verify: () => {
        verified++;
        return Promise.resolve(true);
      },
    },
  );
  assertEquals(res.status, 403);
  assertEquals(verified, 0);
  assertEquals(d.upserts.length, 0);
});

Deno.test("upserts one row per day keyed on user and day", async () => {
  const d = db("dev-1");
  const res = await handler(
    req({
      ...base,
      days: [
        { date: isoDay(1), status: "open", opens_at: "06:00", closes_at: "14:00" },
        { date: isoDay(2), status: "closed" },
      ],
    }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 200);
  assertEquals(d.upserts.length, 1);
  const rows = d.upserts[0]!;
  assertEquals(rows.length, 2);
  assertEquals(rows[0]!.user_id, "u1");
  assertEquals(rows[0]!.device_id, "dev-1");
  assertEquals(rows[0]!.status, "open");
  assertEquals(rows[1]!.status, "closed");
  assertEquals(rows[1]!.opens_at, null);
});

Deno.test("a request without a profile device is refused, not labelled unknown", async () => {
  const d = db(null);
  const res = await handler(
    req({ ...base, days: [{ date: isoDay(1), status: "open" }] }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 400);
  assertEquals(d.upserts.length, 0);
});
