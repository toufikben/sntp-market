import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, any>;

function db(opts: {
  role?: string;
  confirmed?: boolean;
  cutoff?: string;
  existingVote?: Row | null;
  reportError?: string | null;
  todays?: Row[];
  blocked?: boolean;
} = {}) {
  const reports: Row[] = [];
  const upserts: Row[] = [];
  const user = {
    id: "trader-1",
    email: "trader@example.dz",
    email_confirmed_at: opts.confirmed === false ? null : "2026-12-01T00:00:00Z",
  };
  return {
    reports,
    upserts,
    auth: {
      getUser: (t: string) =>
        Promise.resolve({ data: { user: t === "jwt" ? user : null }, error: null }),
    },
    rpc: (_name: string, _args: Row) => ({
      single: () =>
        Promise.resolve({
          data: opts.cutoff ?? "2026-12-10T12:00:00+00:00",
          error: null,
        }),
    }),
    from(table: string) {
      if (table === "profiles") {
        return {
          select: () => ({
            eq: () => ({
              single: () =>
                Promise.resolve({
                  data: { device_id: "dev-1", role: opts.role ?? "trader" },
                  error: null,
                }),
            }),
          }),
        };
      }
      if (table === "markets") {
        return {
          select: () => ({
            eq: () => ({
              maybeSingle: () =>
                Promise.resolve({
                  data: { lat: 36.7246, lng: 3.222, vote_radius_m: 1200, far_radius_m: 5000, max_voters_per_day: 40 },
                  error: null,
                }),
            }),
          }),
        };
      }
      if (table === "devices") {
        return {
          select: () => ({
            eq: () => ({
              maybeSingle: () =>
                Promise.resolve({ data: { blocked: opts.blocked ?? false }, error: null }),
            }),
            in: (_c: string, ids: string[]) =>
              Promise.resolve({
                data: ids.map((id) => ({ device_id: id, reputation: 100 })),
                error: null,
              }),
          }),
        };
      }
      if (table === "reports") {
        return {
          insert: (r: Row) => {
            reports.push(r);
            return Promise.resolve({
              error: opts.reportError ? { message: opts.reportError } : null,
            });
          },
        };
      }
      if (table === "trader_votes") {
        return {
          select: () => ({
            eq: () => ({
              eq: () => {
                const chain: any = {
                  eq: () => ({
                    maybeSingle: () =>
                      Promise.resolve({ data: opts.existingVote ?? null, error: null }),
                  }),
                  then: (resolve: any) => resolve({ data: opts.todays ?? [], error: null }),
                };
                return chain;
              },
            }),
          }),
          upsert: (r: Row, _o?: Row) => {
            upserts.push(r);
            return Promise.resolve({ error: null });
          },
        };
      }
      throw new Error(`unexpected table ${table}`);
    },
  };
}

function req(body: Row = {}, token = "jwt") {
  return new Request("https://x/trader-vote", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify({
      nonce: "n1",
      market_slug: "sntp-el-hamiz",
      status: "open",
      integrity_token: "tok",
      lat: 36.7246,
      lng: 3.222,
      ...body,
    }),
  });
}

const verifyOk = () => Promise.resolve(true);
const BEFORE = () => new Date("2026-12-10T06:00:00Z");

Deno.test("unconfirmed email is refused before any write", async () => {
  const d = db({ confirmed: false });
  const res = await handler(req(), { db: d as never, verify: verifyOk as never, now: BEFORE });
  assertEquals(res.status, 403);
  assertEquals(d.reports.length, 0);
});

Deno.test("a plain user (not trader) is refused", async () => {
  const d = db({ role: "user" });
  const res = await handler(req(), { db: d as never, verify: verifyOk as never, now: BEFORE });
  assertEquals(res.status, 403);
  assertEquals(d.reports.length, 0);
});

Deno.test("after cutoff the vote is locked", async () => {
  const d = db({ cutoff: "2026-12-10T05:00:00+00:00" });
  const res = await handler(req(), { db: d as never, verify: verifyOk as never, now: BEFORE });
  assertEquals(res.status, 409);
  assertEquals(d.reports.length, 0);
  assertEquals(d.upserts.length, 0);
});

Deno.test("first vote writes the audit row and the current vote", async () => {
  const d = db();
  const res = await handler(req(), { db: d as never, verify: verifyOk as never, now: BEFORE });
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.edited, false);
  assertEquals(body.day, "2026-12-10");
  assertEquals(d.reports.length, 1);
  assertEquals(d.upserts.length, 1);
  assertEquals(d.upserts[0]!.user_id, "trader-1");
  assertEquals(d.upserts[0]!.status, "open");
});

Deno.test("a second tap edits the same row instead of stacking", async () => {
  const d = db({ existingVote: { user_id: "trader-1" } });
  const res = await handler(req({ status: "closed" }), {
    db: d as never,
    verify: verifyOk as never,
    now: BEFORE,
  });
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.edited, true);
  assertEquals(d.upserts[0]!.status, "closed");
  // Edits skip reports: the trigger's 20-minute window would reject them.
  assertEquals(d.reports.length, 0);
});

Deno.test("a fix beyond the 20 km remote tier is refused", async () => {
  const d = db();
  const res = await handler(req({ lat: 37.4, lng: 3.9 }), {
    db: d as never,
    verify: verifyOk as never,
    now: BEFORE,
  });
  assertEquals(res.status, 403);
  assertEquals(d.reports.length, 0);
  assertEquals(d.upserts.length, 0);
});

Deno.test("a settled day refuses new traders with 409", async () => {
  const todays = Array.from({ length: 5 }, (_, i) => ({
    user_id: `u${i}`,
    status: "open",
    device_id: `dev-${i}`,
    distance_m: 100,
  }));
  const d = db({ todays });
  const res = await handler(req(), { db: d as never, verify: verifyOk as never, now: BEFORE });
  assertEquals(res.status, 409);
  assertEquals(d.reports.length, 0);
  assertEquals(d.upserts.length, 0);
});

Deno.test("a rate-limited audit row does not block the trader vote", async () => {
  const d = db({ reportError: "rate limited" });
  const res = await handler(req(), { db: d as never, verify: verifyOk as never, now: BEFORE });
  assertEquals(res.status, 200);
  assertEquals(d.upserts.length, 1);
});

Deno.test("a non-rate-limit report rejection still writes no trader vote", async () => {
  const d = db({ reportError: "unknown market" });
  const res = await handler(req(), { db: d as never, verify: verifyOk as never, now: BEFORE });
  assertEquals(res.status, 400);
  assertEquals(d.upserts.length, 0);
});

Deno.test("out-of-globe coordinates are refused, not wrapped by haversine", async () => {
  const d = db();
  const res = await handler(req({ lat: 446.7246, lng: 3.222 }), {
    db: d as never,
    verify: verifyOk as never,
    now: BEFORE,
  });
  assertEquals(res.status, 400);
  assertEquals(d.upserts.length, 0);
});

Deno.test("a blocked device is refused even when editing", async () => {
  const d = db({ blocked: true, existingVote: { user_id: "trader-1" } });
  const res = await handler(req({ status: "closed" }), {
    db: d as never,
    verify: verifyOk as never,
    now: BEFORE,
  });
  assertEquals(res.status, 403);
  assertEquals(d.upserts.length, 0);
});

Deno.test("accuracy margin is stored in the weighted distance", async () => {
  const d = db();
  const res = await handler(req({ accuracy_m: 50_000 }), {
    db: d as never,
    verify: verifyOk as never,
    now: BEFORE,
  });
  assertEquals(res.status, 200);
  // Clamped to far_radius (5000): the tier at scoring reads the worst case.
  assertEquals(d.upserts[0]!.distance_m > 4900, true);
});
