import { assertEquals } from "https://deno.land/std@0.224.0/assert/mod.ts";
import { handler } from "./index.ts";

type Row = Record<string, unknown>;

function db(user: Record<string, unknown> | null = { id: "u1", email_confirmed_at: "2026-01-01T00:00:00Z" }, existing = 0) {
  const claims: Row[] = [];
  const uploads: { key: string; bytes: Uint8Array; contentType: string }[] = [];
  const removed: string[] = [];
  let insertFails = false;
  return {
    claims,
    uploads,
    removed,
    failInsert: () => { insertFails = true; },
    auth: {
      getUser: (t: string) =>
        Promise.resolve({ data: { user: t === "jwt" ? user : null }, error: null }),
    },
    from(table: string) {
      if (table === "shop_claims") {
        return {
          // The hourly window read: `existing` claims already sit in it.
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
          insert: (r: Row) => { claims.push(r); return Promise.resolve({ error: insertFails ? { message: "nope" } : null }); },
        };
      }
      if (table === "markets") {
        return {
          select: () => ({
            eq: () => ({
              maybeSingle: () => Promise.resolve({
                data: { lat: 36.7238342, lng: 3.1758442, far_radius_m: 5000 },
                error: null,
              }),
            }),
          }),
        };
      }
      if (table === "shops") {
        // Only the shop the test names exists, and only in the base market.
        return {
          select: () => ({
            eq: (_col: string, id: string) => ({
              maybeSingle: () =>
                Promise.resolve({
                  data: id === "shop-1"
                    ? { id: "shop-1", market_slug: "sntp-el-hamiz" }
                    : null,
                  error: null,
                }),
            }),
          }),
        };
      }
      throw new Error(`unexpected table ${table}`);
    },
    storage: {
      from(bucket: string) {
        if (bucket !== "shop-images") throw new Error(`unexpected bucket ${bucket}`);
        return {
          upload: (key: string, bytes: Uint8Array, opts: { contentType: string }) => {
            uploads.push({ key, bytes, contentType: opts.contentType });
            return Promise.resolve({ error: null });
          },
          remove: (keys: string[]) => {
            removed.push(...keys);
            return Promise.resolve({ error: null });
          },
        };
      },
    },
  };
}

/** Minimal but real WebP header: RIFF + 4 size bytes + WEBP. */
function webpBytes(payload = "x"): Uint8Array {
  const head = new Uint8Array([82, 73, 70, 70, 4, 0, 0, 0, 87, 69, 66, 80]);
  const body = new TextEncoder().encode(payload);
  const out = new Uint8Array(head.length + body.length);
  out.set(head);
  out.set(body, head.length);
  return out;
}

function b64(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes));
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

Deno.test("a WebP photo is uploaded and its key stored on the claim", async () => {
  const d = db();
  const res = await handler(
    req({ ...base, image_base64: b64(webpBytes()) }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 200);
  assertEquals(d.uploads.length, 1);
  assertEquals(d.uploads[0]!.contentType, "image/webp");
  // Keyed by market and user, so one claim's photo can never overwrite another's.
  assertEquals(d.uploads[0]!.key.startsWith("sntp-el-hamiz/u1/"), true);
  assertEquals(d.uploads[0]!.key.endsWith(".webp"), true);
  assertEquals(d.claims[0]!.image_path, d.uploads[0]!.key);
});

Deno.test("a file that is not WebP is refused before anything is stored", async () => {
  const d = db();
  const png = new Uint8Array([137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13]);
  const res = await handler(
    req({ ...base, image_base64: b64(png) }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 400);
  assertEquals(d.uploads.length, 0);
  assertEquals(d.claims.length, 0);
});

Deno.test("a claim without a photo is still queued, with no image path", async () => {
  const d = db();
  const res = await handler(req(base), { db: d as never, verify: () => Promise.resolve(true) });
  assertEquals(res.status, 200);
  assertEquals(d.uploads.length, 0);
  assertEquals(d.claims[0]!.image_path, null);
});

Deno.test("an oversized payload is refused without decoding it", async () => {
  const d = db();
  const res = await handler(
    req({ ...base, image_base64: "A".repeat(4_200_001) }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 413);
  assertEquals(d.uploads.length, 0);
  assertEquals(d.claims.length, 0);
});

Deno.test("a claim on a shop that does not exist is refused before any upload", async () => {
  const d = db();
  const res = await handler(
    req({ ...base, shopId: "no-such-shop", image_base64: b64(webpBytes()) }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 400);
  assertEquals(d.uploads.length, 0);
  assertEquals(d.claims.length, 0);
});

Deno.test("a claim cannot attach to a shop in another market", async () => {
  const d = db();
  const res = await handler(
    req({ ...base, market: "bab-ezzouar-chinese-shoes", shopId: "shop-1" }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 400);
  assertEquals(d.claims.length, 0);
});

Deno.test("a valid claim on an existing shop is queued with that shop id", async () => {
  const d = db();
  const res = await handler(
    req({ ...base, shopId: "shop-1" }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 200);
  assertEquals(d.claims[0]!.shop_id, "shop-1");
});

Deno.test("a photo whose claim fails to insert is deleted again", async () => {
  const d = db();
  d.failInsert();
  const res = await handler(
    req({ ...base, image_base64: b64(webpBytes()) }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 400);
  assertEquals(d.uploads.length, 1);
  // Otherwise every rejected claim leaves a public file nothing points at.
  assertEquals(d.removed, [d.uploads[0]!.key]);
});

Deno.test("a sixth claim inside the hour is refused and uploads nothing", async () => {
  const d = db(undefined, 5);
  const res = await handler(
    req({ ...base, image_base64: b64(webpBytes()) }),
    { db: d as never, verify: () => Promise.resolve(true) },
  );
  assertEquals(res.status, 429);
  // The whole point: a refused attempt must not leave 3 MB in the public bucket.
  assertEquals(d.uploads.length, 0);
  assertEquals(d.claims.length, 0);
});

Deno.test("the fifth claim inside the hour still goes through", async () => {
  const d = db(undefined, 4);
  const res = await handler(req(base), { db: d as never, verify: () => Promise.resolve(true) });
  assertEquals(res.status, 200);
  assertEquals(d.claims.length, 1);
});

Deno.test("an unconfirmed (anonymous) caller cannot add shops", async () => {  const d = db({ id: "anon-1" });
  const res = await handler(req({ ...base, lat: 36.7, lng: 3.2 }), {
    db: d as never,
    verify: () => Promise.resolve(true),
  });
  assertEquals(res.status, 403);
  assertEquals(d.claims.length, 0);
});
