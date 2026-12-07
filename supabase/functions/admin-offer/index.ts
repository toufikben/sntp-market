import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

export interface Deps {
  db: any;
  /** Injectable clock so the day-span test does not depend on the wall clock. */
  now?: () => Date;
  /** Admin bearer token kept in env. */
  token?: string;
  /** Set when the project ships `public.is_admin()`; resolves the caller's JWT. */
  isAdmin?: (jwt: string) => Promise<boolean>;
}

function json(status: number, body: Record<string, unknown>) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8" },
  });
}

/** Constant-time token compare: the admin token is a secret shared with the
 * form, not a JWT, so length leaks a little and equality must not. */
function tokEq(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

const PHONE_WA = /^\d{8,15}$/;
const URL_SCHEME = /^https?:\/\//;
const ISO = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}/;

function addDays(d: Date, n: number): string {
  const x = new Date(d.getTime());
  x.setUTCDate(x.getUTCDate() + n);
  return x.toISOString();
}

/**
 * Admin offer publishing: one endpoint the owner's simple form can call.
 * Mirrors scripts/offer.ps1 and the Publish offer workflow, with the same
 * guards — and the same hard rule: a campaign is created `active=false` and
 * nothing in this function ever activates it except the explicit `activate`
 * action, which is the step to run after payment is confirmed.
 *
 * The DB still owns the hard limits (ad_items_limit, RLS for reading clients);
 * this function is the write path with the service role, gated by a bearer
 * token no client has.
 */
/**
 * Resolve who is calling. Two accepted identities, in this order:
 *
 *   1. A signed-in admin: the JWT is passed to `public.is_admin()` with the
 *      caller's own credentials, so Postgres — not this function — decides.
 *      This is the preferred path: no shared secret to rotate, and revoking
 *      `profiles.role` revokes publishing immediately.
 *   2. The legacy `ADMIN_OFFER_TOKEN`, kept as a fallback for the case where
 *      nobody is signed in (a script, a cron, the first day before the role is
 *      granted). Compared in constant time.
 */
async function authorised(req: Request, deps: Deps): Promise<boolean> {
  const auth = req.headers.get("authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return false;
  const bearer = auth.slice(7);

  const token = deps.token ?? "";
  if (token && tokEq(bearer, token)) return true;

  if (deps.isAdmin) {
    try {
      return await deps.isAdmin(bearer);
    } catch {
      return false;
    }
  }
  return false;
}

export async function handler(req: Request, deps: Deps): Promise<Response> {
  if (!(await authorised(req, deps))) {
    return json(401, { error: "المرور مرفوض — سجّل الدخول كمدير أو تحقّق من رمز الإدارة." });
  }

  let body: Record<string, any>;
  try { body = await req.json(); } catch { return json(400, { error: "محتوى غير صالح." }); }

  const action = typeof body.action === "string" ? body.action : "";
  const market = typeof body.market_slug === "string" && body.market_slug
    ? body.market_slug
    : "sntp-el-hamiz";

  if (action === "list") {
    const { data: campaigns, error } = await deps.db.from("ad_campaigns")
      .select("id, advertiser_name, active, starts_at, ends_at, package, nationwide")
      .eq("market_slug", market)
      .order("id", { ascending: false })
      .limit(10);
    if (error) return json(400, { error: error.message ?? "list failed" });
    return json(200, { campaigns });
  }

  if (action === "activate" || action === "deactivate") {
    const id = Number(body.campaign_id);
    if (!Number.isInteger(id) || id <= 0) return json(400, { error: "campaign_id مطلوب." });
    const { error } = await deps.db.from("ad_campaigns")
      .update({ active: action === "activate" })
      .eq("id", id);
    if (error) return json(400, { error: error.message ?? "update failed" });
    return json(200, { ok: true, campaign_id: id, active: action === "activate" });
  }

  if (action !== "create") return json(400, { error: "action غير معروف." });

  const title = String(body.title ?? "").trim();
  const advertiser = String(body.advertiser ?? "").trim();
  if (!title) return json(400, { error: "العنوان إلزامي." });
  if (!advertiser) return json(400, { error: "اسم المعلن إلزامي." });

  const days = body.days == null ? 10 : Number(body.days);
  if (!Number.isInteger(days) || days < 1 || days > 10) {
    return json(400, { error: "المدة بين 1 و10 أيام (باقة ten_shops_10d)." });
  }

  const lat = body.lat ?? null;
  const lng = body.lng ?? null;
  if ((lat == null) !== (lng == null)) {
    return json(400, { error: "مرّر الإحداثيين معاً أو اتركهما فارغين." });
  }
  if (lat != null && (typeof lat !== "number" || typeof lng !== "number" ||
      lat < -90 || lat > 90 || lng < -180 || lng > 180)) {
    return json(400, { error: "إحداثيات خارج النطاق." });
  }

  const whatsapp = body.whatsapp ? String(body.whatsapp).trim() : "";
  if (whatsapp && !PHONE_WA.test(whatsapp)) {
    return json(400, { error: "واتساب: أرقام فقط بأرقام دولية بلا +، مثال 213777766681." });
  }
  const url = body.url ? String(body.url).trim() : "";
  if (url && !URL_SCHEME.test(url)) {
    return json(400, { error: "الرابط يجب أن يبدأ بـ http:// أو https://" });
  }
  const description = body.description ? String(body.description).slice(0, 500) : null;
  const image_path = body.image_path ? String(body.image_path).trim() : null;
  const phone = body.phone ? String(body.phone).trim() : null;
  const shop_id = body.shop_id ? String(body.shop_id).trim() : null;

  const now = deps.now ? deps.now() : new Date();

  let campaignId = body.campaign_id == null ? 0 : Number(body.campaign_id);
  if (campaignId !== 0 && (!Number.isInteger(campaignId) || campaignId <= 0)) {
    return json(400, { error: "campaign_id غير صالح." });
  }

  if (campaignId === 0) {
    const startsAt = now.toISOString().slice(0, 23) + "Z";
    const endsAt = addDays(now, days).slice(0, 23) + "Z";
    if (!ISO.test(startsAt) || !ISO.test(endsAt)) {
      return json(400, { error: "خطأ داخلي في حساب نافذة الحملة." });
    }
    const { data: created, error } = await deps.db.from("ad_campaigns")
      .insert({ market_slug: market, advertiser_name: advertiser, package: "ten_shops_10d",
                starts_at: startsAt, ends_at: endsAt, active: false,
                nationwide: body.nationwide === true })
      .select("id").single();
    if (error || !created) {
      return json(400, { error: error?.message ?? "فشل إنشاء الحملة." });
    }
    campaignId = created.id as number;
  }

  const item: Record<string, unknown> = {
    campaign_id: campaignId,
    title,
    sort_order: 0,
  };
  if (description) item.description = description;
  if (image_path) item.image_path = image_path;
  if (phone) item.phone = phone;
  if (whatsapp) item.whatsapp = whatsapp;
  if (url) item.url = url;
  if (shop_id) item.shop_id = shop_id;
  if (lat != null) { item.lat = lat; item.lng = lng; }

  const { error: itemErr, data: itemRow } = await deps.db.from("ad_items")
    .insert(item).select("id").single();
  if (itemErr) {
    // The 10-item cap and the join integrity are DB triggers; surface their
    // message verbatim so the form can show why.
    return json(409, { error: itemErr.message ?? "فشل إضافة العنصر." });
  }

  return json(201, {
    ok: true,
    campaign_id: campaignId,
    item_id: itemRow ? itemRow.id : null,
    active: false, // never automatic — confirmation of payment is a separate step
    note: "لم تُفعّل الحملة. بعد تأكيد الدفع استعمل action=activate.",
  });
}

if (import.meta.main) {
  const url = Deno.env.get("SUPABASE_URL")!;
  const anon = Deno.env.get("SUPABASE_ANON_KEY")!;
  const db = createClient(url, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
  const token = Deno.env.get("ADMIN_OFFER_TOKEN") ?? "";

  // Ask Postgres with the caller's own JWT: `is_admin()` reads auth.uid(), so
  // the service role must not be the one asking.
  const isAdmin = async (jwt: string): Promise<boolean> => {
    const asCaller = createClient(url, anon, {
      global: { headers: { Authorization: `Bearer ${jwt}` } },
      auth: { persistSession: false },
    });
    const { data, error } = await asCaller.rpc("is_admin");
    return !error && data === true;
  };

  Deno.serve((req) => handler(req, { db, token, isAdmin }));
}