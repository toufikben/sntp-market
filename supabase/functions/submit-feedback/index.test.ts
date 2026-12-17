import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

function db(authed = true, existing = 0) {
  const rows: Record<string, unknown>[] = [];
  return {
    rows,
    auth: {
      getUser: (t: string) => Promise.resolve({
        data: { user: authed && t === "jwt" ? { id: "u1" } : null },
        error: null,
      }),
    },
    from(table: string) {
      if (table !== "feedback") throw new Error(`unexpected ${table}`);
      return {
        // The hourly window read: `existing` rows already sit in it.
        select: (_cols: string) => {
          const chain: any = {
            eq: () => chain,
            gte: () => chain,
            limit: () =>
              Promise.resolve({
                data: Array.from({ length: existing }, (_, i) => ({ id: i })),
                error: null,
              }),
          };
          return chain;
        },
        insert: (row: Record<string, unknown>) => {
          rows.push(row);
          return Promise.resolve({ error: null });
        },
      };
    },
  };
}

function req(body: unknown, token = "jwt") {
  return new Request("https://x/submit-feedback", {
    method: "POST",
    headers: { authorization: `Bearer ${token}`, "content-type": "application/json" },
    body: JSON.stringify(body),
  });
}

const good = { market: "sntp-el-hamiz", kind: "wrong_time", text: "Gate hours are wrong" };

Deno.test("rejects anonymous report", async () => {
  const d = db();
  const res = await handler(req(good, "bad"), { db: d as never });
  assertEquals(res.status, 401);
  assertEquals(d.rows.length, 0);
});

Deno.test("rejects unknown kind", async () => {
  const d = db();
  const res = await handler(req({ ...good, kind: "spam" }), { db: d as never });
  assertEquals(res.status, 400);
  assertEquals(d.rows.length, 0);
});

Deno.test("rejects empty text", async () => {
  const d = db();
  const res = await handler(req({ ...good, text: "  " }), { db: d as never });
  assertEquals(res.status, 400);
  assertEquals(d.rows.length, 0);
});

Deno.test("writes an open report attributed to the JWT user", async () => {
  const d = db();
  const res = await handler(req(good), { db: d as never });
  assertEquals(res.status, 200);
  assertEquals(d.rows.length, 1);
  assertEquals(d.rows[0]!.user_id, "u1");
  assertEquals(d.rows[0]!.kind, "wrong_time");
  assertEquals(d.rows[0]!.status, "open");
});

Deno.test("refuses an 11th report inside the hour", async () => {
  const d = db(true, 10);
  const res = await handler(req(good), { db: d as never });
  assertEquals(res.status, 429);
  // Nothing written: the refusal must not be the row that pushes the queue over.
  assertEquals(d.rows.length, 0);
});

Deno.test("still writes the 10th report inside the hour", async () => {
  const d = db(true, 9);
  const res = await handler(req(good), { db: d as never });
  assertEquals(res.status, 200);
  assertEquals(d.rows.length, 1);
});
