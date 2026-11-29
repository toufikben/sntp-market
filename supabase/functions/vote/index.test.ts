import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, unknown>;

class FakeQuery {
  constructor(
    private result: Row[],
    private onUpdate?: (row: Row) => void,
    private onInsert?: (row: Row) => void,
  ) {}
  eq(_col: string, _value: unknown) { return this; }
  is(_col: string, _value: unknown) { return this; }
  single() { return Promise.resolve({ data: this.result[0] ?? null, error: null }); }
  then(resolve: (v: unknown) => unknown) {
    if (this.onUpdate) this.onUpdate({});
    return Promise.resolve({ data: this.result, error: null }).then(resolve);
  }
  insert(row: Row) {
    this.onInsert?.(row);
    return Promise.resolve({ error: null });
  }
  update() { return this; }
  select() { return this; }
}

interface Deps {
  user: { id: string } | null;
  profile: Row | null;
  grants: Row[];
  integrityOk: boolean;
  inserted: Row[];
}

function deps(o: Partial<Deps> = {}) {
  const state: Deps = {
    user: { id: "user-1" },
    profile: { device_id: "real-device" },
    grants: [],
    integrityOk: true,
    inserted: [],
    ...o,
  };
  return {
    state,
    admin: {
      auth: {
        getUser: (token: string) =>
          Promise.resolve({ data: { user: token === "goodjwt" ? state.user : null }, error: null }),
      },
      from: (table: string) => {
        if (table === "profiles") {
          return {
            select: () => ({
              eq: () => ({
                single: () => Promise.resolve({ data: state.profile, error: null }),
              }),
            }),
          };
        }
        if (table === "integrity_grants") {
          return {
            select: () => ({
              eq: () => ({
                single: () => Promise.resolve({ data: state.grants[0] ?? null, error: null }),
              }),
            }),
            update: (row: Row) => ({
              eq: () => ({
                is: () => ({
                  then: (resolve: (v: unknown) => unknown) => {
                    if (state.grants.length) {
                      state.grants[0]!.used_at = row.used_at;
                    }
                    return Promise.resolve({ error: null }).then(resolve);
                  },
                }),
              }),
            }),
          };
        }
        if (table === "reports") {
          return { insert: (row: Row) => { state.inserted.push(row); return Promise.resolve({ error: null }); } };
        }
        throw new Error(`unexpected table ${table}`);
      },
    },
  };
}

function request(body: Row, token = "goodjwt") {
  return new Request("https://x/vote", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

const valid = {
  market_slug: "sntp-el-hamiz",
  status: "open",
  nonce: "abc123",
  integrity_token: "tok",
  opens_at: "08:00",
  closes_at: "14:00",
  accuracy_m: 25,
  lat: 36.7,
  lng: 3.2,
  client_time: "2026-11-29T08:00:00Z",
};

Deno.test("rejects a request with no authorization header", async () => {
  const d = deps();
  const res = await handler(
    new Request("https://x/vote", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify(valid),
    }),
    { admin: d.admin as never, verifyIntegrity: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 401);
});

Deno.test("rejects a vote when integrity nonce missing", async () => {
  const d = deps();
  const res = await handler(
    request({ market_slug: "sntp-el-hamiz", status: "open" }),
    { admin: d.admin as never, verifyIntegrity: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 400);
});

Deno.test("rejects a bad JWT", async () => {
  const d = deps();
  const res = await handler(request(valid, "badjwt"), {
    admin: d.admin as never,
    verifyIntegrity: () => Promise.resolve(true),
  });
  assertEquals(res.status, 401);
});

Deno.test("rejects a failed integrity check", async () => {
  const d = deps();
  const res = await handler(request(valid), {
    admin: d.admin as never,
    verifyIntegrity: () => Promise.resolve(false),
  });
  assertEquals(res.status, 403);
});

Deno.test("rejects a user with no linked device", async () => {
  const d = deps({ profile: null });
  const res = await handler(request(valid), {
    admin: d.admin as never,
    verifyIntegrity: () => Promise.resolve(true),
  });
  assertEquals(res.status, 403);
});

Deno.test("uses device_id from the profile, never from the request body", async () => {
  const d = deps();
  const res = await handler(request({ ...valid, device_id: "forged" }), {
    admin: d.admin as never,
    verifyIntegrity: () => Promise.resolve(true),
  });
  assertEquals(res.status, 200);
  assertEquals(d.state.inserted.length, 1);
  assertEquals(d.state.inserted[0]!.device_id, "real-device");
});

Deno.test("reason longer than 200 characters is cleared, not used in the decision", async () => {
  const d = deps();
  const res = await handler(request({ ...valid, reason: "x".repeat(201) }), {
    admin: d.admin as never,
    verifyIntegrity: () => Promise.resolve(true),
  });
  assertEquals(res.status, 200);
  assertEquals(d.state.inserted[0]!.reason, null);
});

Deno.test("a reused nonce is refused by the shared integrity check", async () => {
  const d = deps({ grants: [{ nonce: "abc", used_at: null }] });
  const ok1 = await verifyIntegrityTest("abc", "tok", "vote:x:abc", "user-1", d.admin as never);
  const ok2 = await verifyIntegrityTest("abc", "tok", "vote:x:abc", "user-1", d.admin as never);
  assertEquals(ok1, true);
  assertEquals(ok2, false);
});

// The real function is imported through the same module so the test exercises
// exactly the code the deployed function runs.
import { verifyIntegrity as verifyIntegrityTest } from "../_shared/integrity.ts";
