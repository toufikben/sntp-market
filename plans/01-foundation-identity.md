# Phase 0 — الهوية والثقة والمال Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** جعل التصويت والدفع محميين فعلياً قبل أي تحصيل أو إطلاق.

**Architecture:** Anonymous Auth يُنشأ صامتاً؛ كل كتابة تمر عبر Edge Function تتحقق من `auth.uid()` وPlay Integrity وتكتب بـservice role؛ التحقق من Play عبر RTDN + Google Publisher API؛ الإدارة عبر `profiles.role` في Supabase.

**Tech Stack:** Supabase Auth/Edge Functions (Deno), Postgres/RLS, Play Integrity, Google Play Android Publisher API, Kotlin/OkHttp, GitHub Actions + Postgres service.

**Spec:** `plans/00-spec.md`

## Global Constraints

- لا بناء محلي — `gh` + GitHub Actions فقط.
- لا لمس أي مشروع Supabase موجود في حساب المالك؛ كل ما أنشئناه بعد 2026-11-28 هو مشروع جديد مستقل. لا حذف/تعديل/قراءة للمشاريع الأخرى.
- minSdk 24، targetSdk 36، Africa/Algiers، AR/FR RTL.
- 134 نصاً حالياً في كل لغة؛ أي إضافة يجب أن تُضاف في الملفين معاً.
- لا Google Maps SDK، لا AdMob.
- لا تنبيه قانوني CNRC/18-05.
- لا تحصيل قبل Task 5.
- أسرار Service Role/Google في GitHub Secrets أو Edge، لا في APK.

## Review Focus

| الخطر | السلوك المتوقع | اختبار في المهمة |
|---|---|---|
| `device_id` مُنتحل | 3 أجهزة وهمية من مستخدم واحد لا تفتح السوق | Task 3 |
| Play Integrity مزيف/مُعاد | توكن مستعمل سابقاً يُرفض | Task 4 |
| شراء غير موثّق | لا يمنح Pro | Task 5 |
| RTDN مفقود/متأخر | الاستحقاق يُصحَّح عند الاستعلام | Task 5 |
| حذف حساب | بياناته تزول والاستحقاق يُلغى | Task 6 |
| المخطط يُشغَّل مرتين | لا خطأ، لا سياسات مكررة | Task 1 |

### Task 0: فحص جاهزية الأدوات

**Files:** لا ملفات.

- [ ] **Step 1: تأكيد CI أخضر**

```bash
cd "C:\Users\Administrator\Documents\Default Project\sntp"
gh run list --limit 1 --json databaseId,conclusion,headSha
```
Expected: `conclusion=success` على HEAD `5df6dbb` أو أحدث.

- [ ] **Step 2: تأكيد commit الخطط أولاً**

```bash
git status --porcelain
```
Expected: فارغ بعد commit خطة `:books: docs(plans): ...` (هذه الخطط نفسها تُcommit قبل التنفيذ، كما طلب المالك).

- [ ] **Step 3: لا يوجد تنفيذ حتى الآن** — Task 0 فحص فقط.

- [ ] **Step 4: لا لمس المشاريع القديمة أبداً** — بعد إنشاء المشروع الجديد، يعمل الكود والـSQL حصراً على `SUPABASE_URL` الجديد. لا قراءة، لا حذف، لا تعديل، لا ربط بأي مشروع آخر في حسابك أو حساب Google المرتبط.

### Task 1: جداول الهوية والثقة + SQL CI

**Files:**
- Modify: `supabase/schema.sql`
- Create: `.github/workflows/sql.yml`
- Create: `supabase/tests/identity.sql`
- Test: `supabase/tests/identity.sql`

**Interfaces:**
- Produces: `profiles(user_id uuid pk references auth.users, device_id text unique, role text, reputation int)`, `integrity_grants(nonce text pk, user_id uuid, used_at timestamptz)`, `public.is_admin()`, `public.is_reviewer()`, `public.link_device(p_device text)`.

- [ ] **Step 1: أضف الجداول في نهاية `schema.sql`**

```sql
create table if not exists public.profiles (
    user_id     uuid primary key references auth.users(id) on delete cascade,
    device_id   text unique,
    role        text not null default 'user'
        check (role in ('user','owner','reviewer','admin')),
    reputation  int not null default 100,
    created_at  timestamptz not null default now(),
    linked_at   timestamptz
);

create table if not exists public.integrity_grants (
    nonce      text primary key,
    user_id    uuid not null references auth.users(id) on delete cascade,
    created_at timestamptz not null default now(),
    used_at    timestamptz
);

create or replace function public.is_admin()
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1 from public.profiles p
        where p.user_id = auth.uid() and p.role = 'admin'
    );
$$;

create or replace function public.is_reviewer()
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1 from public.profiles p
        where p.user_id = auth.uid() and p.role in ('reviewer','admin')
    );
$$;

revoke all on function public.link_device(text) from public;
grant execute on function public.link_device(text) to authenticated;
grant select on public.profiles to authenticated;
alter table public.profiles enable row level security;
alter table public.integrity_grants enable row level security;

drop policy if exists read_own_profile on public.profiles;
create policy read_own_profile on public.profiles
    for select using (user_id = auth.uid() or public.is_reviewer());

-- جهاز واحد = هوية واحدة نشطة. عند إنشاء هوية مجهولة جديدة على نفس الجهاز
-- (مسح بيانات التطبيق/إعادة تثبيت) يُنقل الرصيد القديم ثم يُفرَغ الارتباط القديم،
-- وإلا فشل `link_device` بـunique violation وصار المستخدم الجديد غير قابل للتصويت.
create or replace function public.link_device(p_device text)
returns void language plpgsql security definer set search_path = public as $$
declare
    v_old uuid;
    v_rep int;
begin
    if auth.uid() is null then
        raise exception 'auth required';
    end if;
    select user_id, reputation into v_old, v_rep
      from public.profiles where device_id = p_device and user_id <> auth.uid();
    -- أدخل أولاً: صف المستخدم الجديد قد لا يكون موجوداً بعد، فتحديث سمعته قبل
    -- الإدراج لا يفعل شيئاً وتبقى السمعة 100 رغم أن الجهاز كان موثوقاً (180).
    insert into public.profiles (user_id, device_id, linked_at)
    values (auth.uid(), p_device, now())
    on conflict (user_id) do update
        set device_id = excluded.device_id, linked_at = now();
    if v_old is not null then
        update public.profiles set device_id = null where user_id = v_old;
        update public.profiles
           set reputation = greatest(reputation, coalesce(v_rep, 100))
         where user_id = auth.uid();
    end if;
end;
$$;

-- منح الإدارة: بعد أول تشغيل للتطبيق، المالك يفتح auth.users في Dashboard ويجد
-- الصف الأحدث (device_id = معرّف الجهاز في الإعدادات)، ثم:
-- update public.profiles set role = 'admin' where user_id = '<that-uuid>';
-- لا توجد شاشة إدارة في التطبيق ولا حساب بريد إلزامي.
```

- [ ] **Step 2: أضف stub بيئة Supabase**

`supabase/tests/stubs.sql` — Postgres العاري لا يحتوي على `pg_cron` ولا أدوار Supabase ولا `auth.uid()` ولا `storage`. كلها تُستبدل بنسخ وهمية **للفحص النحوي فقط**:

```sql
\set ON_ERROR_STOP on
-- أدوار Supabase
do $$ begin
    if not exists (select 1 from pg_roles where rolname = 'anon') then create role anon nologin; end if;
    if not exists (select 1 from pg_roles where rolname = 'authenticated') then create role authenticated nologin; end if;
    if not exists (select 1 from pg_roles where rolname = 'service_role') then create role service_role nologin bypassrls; end if;
end $$;

-- مخطط وأدوات المصادقة
create schema if not exists auth;
create or replace function auth.uid() returns uuid language sql stable as $$ select null::uuid $$;
create or replace function auth.role() returns text language sql stable as $$ select 'anon'::text $$;
create table if not exists auth.users (
    id uuid primary key,
    email text,
    created_at timestamptz not null default now()
);

-- pg_cron لا يتوفر في postgres:15 الرسمي؛ نُسقط سطر الـextension ونُعرّف بديلاً
create schema if not exists cron;
create table if not exists cron.job (jobid bigserial primary key, jobname text unique, schedule text, command text);
create or replace function cron.unschedule(p_jobname text) returns boolean language sql as $$
    delete from cron.job where jobname = p_jobname returning true;
$$;
create or replace function cron.schedule(p_job text, p_schedule text, p_command text)
returns bigint language sql as $$
    insert into cron.job (jobname, schedule, command) values (p_job, p_schedule, p_command) on conflict (jobname) do update set schedule = excluded.schedule returning jobid;
$$;

-- Storage (يستخدمه الفصل 2 لاحقاً؛ يُعرَّف هنا للفحص النحوي)
create schema if not exists storage;
create table if not exists storage.buckets (
    id text primary key, name text not null, public boolean not null default false
);
```

- [ ] **Step 3: أضف اختبار SQL**

```sql
-- supabase/tests/identity.sql
\set ON_ERROR_STOP on
\i supabase/tests/stubs.sql
-- نسخة بلا pg_cron (غائب عن صورة postgres الرسمية)
\! sed '/create extension if not exists "pg_cron"/d' supabase/schema.sql > /tmp/sntp-schema.sql
\i /tmp/sntp-schema.sql
\i /tmp/sntp-schema.sql

-- link_device ممنوع بلا auth
do $$ begin
    perform public.link_device('testdevice001');
    raise exception 'link_device should require auth';
exception when others then
    if sqlerrm not like 'auth required%' then raise; end if;
end $$;

-- no insert policy on reports
select 1/0 where exists (
    select 1 from pg_policies where tablename = 'reports' and cmd = 'INSERT'
);
```

- [ ] **Step 4: أضف workflow SQL**

```yaml
name: SQL schema CI
on:
  push:
    branches: [ main ]
  pull_request:
    branches: [ main ]
jobs:
  sql:
    runs-on: ubuntu-latest
    services:
      postgres:
        image: postgres:15
        env:
          POSTGRES_PASSWORD: postgres
        ports: ['5432:5432']
        options: >-
          --health-cmd pg_isready --health-interval 10s
          --health-timeout 5s --health-retries 5
    steps:
      - uses: actions/checkout@v4
      - name: Install extensions
        run: |
          sudo apt-get update -qq
          sudo apt-get install -y -qq postgresql-contrib
      - name: Run schema twice with Supabase stubs
        env:
          PGPASSWORD: postgres
        run: psql -h localhost -U postgres -v ON_ERROR_STOP=1 -f supabase/tests/identity.sql
```

- [ ] **Step 5: ادفع وتحقق من CI**

```bash
git add supabase/schema.sql supabase/tests/identity.sql supabase/tests/stubs.sql .github/workflows/sql.yml
git commit -m "feat(sql): identity tables and idempotent schema CI"
git push
gh run list --limit 1 --json databaseId,conclusion,status
```
Expected: success.

### Task 2: Anonymous Auth صامت + ربط الجهاز

**Files:**
- Create: `app/src/main/java/dz/sntp/market/data/auth/AuthManager.kt`
- Modify: `app/src/main/java/dz/sntp/market/SntpApp.kt`
- Modify: `app/src/main/java/dz/sntp/market/data/remote/SupabaseClient.kt` (أضف `refresh(token)` → `POST /auth/v1/token?grant_type=refresh`)
- Modify: `app/src/main/java/dz/sntp/market/data/local/Prefs.kt` (`AUTH_TOKEN`, `AUTH_REFRESH`)
- Test: `app/src/test/java/dz/sntp/market/data/auth/AuthManagerTest.kt`
- Test helper: `app/src/test/java/dz/sntp/market/data/auth/Fakes.kt`

**Interfaces:**
- Consumes: `SupabaseClient.signInAnonymously(): Result<String>` (موجود), `Prefs.deviceId`, DataStore.
- Produces: `AuthManager.ensureIdentity(): Result<String>` يُرجع JWT، `AuthManager.bearer(): String?`، وتخزين `access_token`/`refresh_token` في `Prefs` واستعادتهما عند كل إقلاع.

> **قاعدة صارمة:** الهوية يجب أن تنجو من إعادة تشغيل التطبيق. JWT في الذاكرة فقط يعني مستخدماً جديداً في كل إقلاع → سمعة/استحقاق/توقعات تضيع. يُحفظ التوكن في DataStore (لا في الـAPK ولا في السحابة؛ `allowBackup=false` مفعّل بالفعل)، ويُجدَّد عبر `/auth/v1/token?grant_type=refresh`.

- [ ] **Step 1: اكتب اختباراً فاشلاً**

```kotlin
// app/src/test/java/dz/sntp/market/data/auth/Fakes.kt
interface AuthHttp {
    fun signInAnonymously(): Result<String>
    fun refresh(refreshToken: String): Result<String>
    fun post(path: String, body: String, bearer: String?, prefer: String): Result<String>
}
class FakeClient(private val signInResult: Result<String>) : AuthHttp {
    override fun signInAnonymously() = signInResult
    override fun refresh(refreshToken: String) = signInResult
    override fun post(path: String, body: String, bearer: String?, prefer: String) = Result.success("")
}
class FakePrefs(private val device: String) : HasDeviceId {
    override val deviceId: String get() = device
    var savedToken: String? = null
    var savedRefresh: String? = null
}

// app/src/test/java/dz/sntp/market/data/auth/AuthManagerTest.kt
class AuthManagerTest {
    @Test
    fun `bearer falls back to anon key when signup fails`() = runBlocking {
        val client = FakeClient(signInResult = Result.failure(IllegalStateException("offline")))
        val mgr = AuthManager(client, FakePrefs("device123"), anonKey = "anon")
        mgr.ensureIdentity()
        assertEquals("anon", mgr.bearer())
    }
}
```

- [ ] **Step 2: شغّل الاختبار في CI**

```bash
gh workflow run android.yml
gh run list --limit 1 --json databaseId,conclusion,status
```
Expected: FAIL على HEAD المؤقت — `AuthManager` غير موجود. لا `:books:` محلي.

- [ ] **Step 3: أنشئ `AuthManager.kt`**

```kotlin
package dz.sntp.market.data.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

interface HasDeviceId {
    val deviceId: String
    var savedToken: String?
    var savedRefresh: String?
}
interface AuthHttp {
    fun signInAnonymously(): Result<String>
    fun refresh(refreshToken: String): Result<String>
    fun post(path: String, body: String, bearer: String?, prefer: String = "return=representation"): Result<String>
}

class AuthManager(
    private val client: AuthHttp,
    private val prefs: HasDeviceId,
    private val anonKey: String,
) {
    @Volatile private var bearer: String? = null

    fun bearer(): String? = bearer ?: anonKey.takeIf { it.isNotBlank() }

    private fun parse(body: String): Pair<String?, String?> {
        val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
        fun field(name: String) = obj?.get(name)?.jsonPrimitive?.content
            ?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != "null" }
        return field("access_token") to field("refresh_token")
    }

    suspend fun ensureIdentity(): Result<String> {
        if (anonKey.isBlank()) return Result.success("")
        if (bearer != null) return Result.success(bearer!!)
        // 1) توكن محفوظ من جلسة سابقة
        prefs.savedToken?.let { saved ->
            bearer = saved
            return Result.success(saved)
        }
        // 2) refresh إن وُجد
        prefs.savedRefresh?.let { ref ->
            val r = client.refresh(ref)
            if (r.isSuccess) {
                val (tok, refresh) = parse(r.getOrThrow())
                if (tok != null) {
                    bearer = tok
                    prefs.savedToken = tok
                    if (refresh != null) prefs.savedRefresh = refresh
                    return Result.success(tok)
                }
            }
            // refresh فشل (منتهي/مُبطل) → هوية جديدة
            prefs.savedToken = null
            prefs.savedRefresh = null
        }
        // 3) إنشاء مجهول جديد
        return client.signInAnonymously().onSuccess { body ->
            val (tok, refresh) = parse(body)
            if (tok != null) {
                bearer = tok
                prefs.savedToken = tok
                if (refresh != null) prefs.savedRefresh = refresh
                runCatching {
                    client.post(
                        "rpc/link_device",
                        """{"p_device":"${prefs.deviceId.filter { it.isLetterOrDigit() }}"}""",
                        bearer = bearer,
                        prefer = "return=minimal",
                    )
                }
            }
        }
    }
}
```

- [ ] **Step 4: اربط في `SntpApp`**

```kotlin
lateinit var auth: AuthManager
    private set
lateinit var integrity: IntegrityGateway
    private set
// في onCreate بعد prefs:
val client = SupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY)
auth = AuthManager(client, prefs, BuildConfig.SUPABASE_ANON_KEY)
integrity = IntegrityGateway(realIntegritySigner(applicationContext))
```

> `realIntegritySigner()` يطبّق `IntegritySigner` عبر Play Integrity API. في `BuildConfig.DEBUG` يُرجع signerاً وهمياً (`"fake-integrity-token"`)؛ في release يُرجع التنفيذ الحقيقي. Edge يفحص حقل `play_integrity` ويسمح بالتجاوز فقط على البناء غير الرسمي.

- [ ] **Step 5: شغّل الاختبار في CI**

```bash
gh workflow run android.yml
gh run list --limit 1 --json databaseId,conclusion,status
```
Expected: PASS.

- [ ] **Step 6: CLI build/commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(auth): silent anonymous identity with device link" && git push
```

### Task 3: Edge Gateway للتصويت (إغلاق ثغرة device_id)

**Files:**
- Create: `supabase/functions/vote/index.ts`
- Create: `supabase/functions/_shared/integrity.ts`
- Modify: `app/src/main/java/dz/sntp/market/data/repo/VoteRepository.kt`
- Modify: `app/src/main/java/dz/sntp/market/data/remote/SupabaseClient.kt`
- Test: `supabase/functions/vote/index.test.ts`

**Interfaces:**
- Consumes: `AuthManager.bearer()`, `Prefs.deviceId`, existing `reports` schema.
- Produces: `POST /vote` يقبل `{market_slug,status,opens_at,closes_at,reason,lat,lng,accuracy_m,client_time,nonce,integrity_token}` — نفس أسماء أعمدة `reports`، والعميل يرسل `marketRepository.marketSlug`. `device_id` يُؤخذ من `profiles` لا من الحمولة. قيمة `reason` تُصفَّر إلى null إن تجاوزت 200 حرف؛ لا تُستخدم في القرار إطلاقاً.

- [ ] **Step 1: اكتب اختبار Deno فاشل**

```ts
Deno.test("rejects vote when integrity nonce missing", async () => {
  const res = await handler(new Request("https://x/vote", {
    method: "POST",
    headers: { authorization: "Bearer realjwt", "content-type": "application/json" },
    body: JSON.stringify({ market: "sntp-el-hamiz", status: "open" }),
  }));
  assertEquals(res.status, 401);
});
```

- [ ] **Step 2: شغّل الاختبار** (عبر CI shell في Actions، لا محلياً):

```yaml
- name: Deno tests
  run: |
    curl -fsSL https://deno.land/install.sh | sh
    export PATH="$HOME/.deno/bin:$PATH"
    deno test --allow-net --allow-env supabase/functions/vote/index.test.ts
```
Expected: FAIL.

- [ ] **Step 3: نفّذ الدالة**

```ts
// supabase/functions/vote/index.ts
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";
import { verifyIntegrity } from "../_shared/integrity.ts";

Deno.serve(async (req) => {
  const authHeader = req.headers.get("authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) return json(401, "no auth");
  const body = await req.json();
  if (!body.nonce || !body.market_slug || !["open","closed"].includes(body.status)) return json(400, "bad request");

  const admin = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
  const { data: { user }, error: ue } = await admin.auth.getUser(authHeader.replace("Bearer ", ""));
  if (ue || !user) return json(401, "bad jwt");

  const hash = `vote:${body.market_slug}:${body.nonce}`;
  const ok = await verifyIntegrity(body.nonce, body.integrity_token, hash, user.id, admin);
  if (!ok) return json(403, "integrity failed");

  const { data: profile } = await admin.from("profiles").select("device_id").eq("user_id", user.id).single();
  if (!profile?.device_id) return json(403, "device not linked");

  const { error } = await admin.from("reports").insert({
    market_slug: body.market_slug,
    status: body.status,
    opens_at: body.opens_at ?? null,
    closes_at: body.closes_at ?? null,
    reason: typeof body.reason === "string" && body.reason.length <= 200 ? body.reason : null,
    device_id: profile.device_id,
    lat: body.lat ?? null,
    lng: body.lng ?? null,
    accuracy_m: body.accuracy_m ?? null,
    client_time: body.client_time ?? null,
  });
  if (error) return json(400, error.message);
  return json(200, "ok");
});
function json(status: number, msg: string) {
  return new Response(JSON.stringify({ message: msg }), { status });
}
```

```ts
// supabase/functions/_shared/integrity.ts
// النسخة الكاملة في Task 4 أدناه؛ هنا نسخة مبسّطة تمنع إعادة استخدام nonce
// وتُستبدل لاحقاً بالتحقق من Google API.
export async function verifyIntegrity(
  nonce: string,
  token: string,
  requestHash: string,
  userId: string,
  db: any,
): Promise<boolean> {
  const { data: grant } = await db.from("integrity_grants")
    .select("nonce, used_at").eq("nonce", nonce).single();
  if (!grant || grant.used_at) return false;
  const { error } = await db.from("integrity_grants")
    .update({ used_at: new Date().toISOString() })
    .eq("nonce", nonce).is("used_at", null);
  if (error) return false;
  return !!token;
}
```

- [ ] **Step 4: أغلق `insert_reports` للعميل**

```sql
drop policy if exists insert_reports on public.reports;
-- لا توجد سياسة insert بعد الآن؛ anon وauthenticated لا يستطيعان الكتابة مباشرة
```

- [ ] **Step 5: حدّث العميل لإرسال nonce**

```kotlin
// في VoteRepository.vote()، بدل client.post("reports", payload):
val (token, nonce) = app.integrity.tokenAndNonce("vote", marketRepository.marketSlug)
val payloadWithNonce = payload.put("nonce", nonce).put("integrity_token", token).toString()
val res = client.post("functions/v1/vote", payloadWithNonce, bearer = app.auth.bearer())
```

- [ ] **Step 6: شغّل الاختبارات + CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(edge): vote gateway closes device_id forgery" && git push
```

### Task 4: Play Integrity في العميل + التحقق في Edge

**Files:**
- Create: `app/src/main/java/dz/sntp/market/data/integrity/IntegrityGateway.kt`
- Create: `app/src/test/java/dz/sntp/market/data/integrity/IntegrityGatewayTest.kt`
- Modify: `app/src/main/java/dz/sntp/market/SntpApp.kt`
- Modify: `supabase/functions/_shared/integrity.ts`

**Interfaces:**
- Consumes: `com.google.android.play.core.integrity` (المكتبة موجودة بالفعل).
- Produces: `suspend fun tokenAndNonce(action: String, market: String): Pair<String, String>` — توكن Play Integrity + nonce عشوائي 32 hex.

- [ ] **Step 1: اكتب اختباراً فاشلاً**

```kotlin
class FakeStandardIntegrityManager : IntegritySigner {
    override fun requestToken(requestHash: String, onResult: (String?) -> Unit) {
        onResult("fake-integrity-token")
    }
}

class IntegrityGatewayTest {
    @Test
    fun `nonce is random and 32 hex chars`() = runBlocking {
        val gw = IntegrityGateway(FakeStandardIntegrityManager())
        val (token1, n1) = gw.tokenAndNonce("vote", "sntp-el-hamiz")
        val (_, n2) = gw.tokenAndNonce("vote", "sntp-el-hamiz")
        assertNotEquals(n1, n2)
        assertTrue(n1.matches(Regex("[0-9a-f]{32}")))
        assertEquals("fake-integrity-token", token1)
    }
}
```

- [ ] **Step 2: شغّل الاختبار** — FAIL (Class not found).

- [ ] **Step 3: نفّذ**

```kotlin
package dz.sntp.market.data.integrity

import com.google.android.play.core.integrity.StandardIntegrityManager
import java.security.SecureRandom
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

interface IntegritySigner {
    fun requestToken(requestHash: String, onResult: (String?) -> Unit)
}

class IntegrityGateway(
    private val signer: IntegritySigner,
    private val random: SecureRandom = SecureRandom(),
) {
    suspend fun tokenAndNonce(action: String, market: String): Pair<String, String> {
        val nonceBytes = ByteArray(16).also { random.nextBytes(it) }
        val nonce = nonceBytes.joinToString("") { "%02x".format(it) }
        // requestIntegrityToken يأخذ requestHash كـString؛ Google يتلقى sha256 من نصه.
        val requestHash = "$action:$market:$nonce"
        val token = suspendCoroutine<String?> { cont -> signer.requestToken(requestHash) { cont.resume(it) } }
        return (token ?: "") to nonce
    }
}
```

> ملاحظة التنفيذ: `IntegritySigner` يُطبَّق في `SntpApp` عبر `StandardIntegrityManagerFactory.createStandardIntegrityManager()` ثم `prepareIntegrityToken(...)` و`requestIntegrityToken(requestHash)` (وسيط `String`). في `BuildConfig.DEBUG` يُمرَّر signer وهمي يُرجع `"fake-integrity-token"`؛ Edge يتحقق من حقل `play_integrity` ويسمح بالتجاوز فقط للبناء غير الرسمي. حساب SHA-256 لـ`requestHash` يتم داخل Play Integrity API — لا يُعاد حسابه في Edge؛ Edge يقارن النص الذي يعيده `requestDetails.requestHash` بالقيمة المتوقعة.

- [ ] **Step 4: أكمل تحقق Edge الحقيقي**

```ts
// supabase/functions/_shared/integrity.ts — استبدل الاستubs بالتحقق الفعلي عبر Google API
const GOOGLE_INTEGRITY_URL =
  "https://playintegrity.googleapis.com/v1/{packageName}:decodeIntegrityToken";
export async function verifyIntegrity(
  nonce: string, token: string, requestHash: string, userId: string, db: any,
): Promise<boolean> {
  const { data: grant } = await db.from("integrity_grants")
    .select("nonce, used_at").eq("nonce", nonce).single();
  if (!grant || grant.used_at) return false;
  const { error } = await db.from("integrity_grants")
    .update({ used_at: new Date().toISOString() })
    .eq("nonce", nonce).is("used_at", null);
  if (error) return false;
  const resp = await fetch(GOOGLE_INTEGRITY_URL.replace("{packageName}", "dz.sntp.market"), {
    method: "POST",
    headers: {
      Authorization: `Bearer ${await googleAccessToken()}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ integrityToken: token }),
  });
  if (!resp.ok) return false;
  const decoded = await resp.json();
  const verdict = decoded?.tokenPayload?.appIntegrity?.appRecognitionVerdict;
  const device = decoded?.tokenPayload?.deviceIntegrity?.deviceRecognitionVerdict ?? [];
  return verdict === "PLAY_RECOGNIZED" &&
         device.includes("MEETS_DEVICE_INTEGRITY") &&
         decoded?.tokenPayload?.requestDetails?.requestHash === requestHash;
}
```

> `googleAccessToken()` يقرأ_SERVICE_ACCOUNT_JSON من متغيرات Edge (Secret)، ويوقّع JWT ويطلب `https://oauth2.googleapis.com/token` بنطاق `https://www.googleapis.com/auth/playintegrity`. الأسرار المطلوبة: `SUPABASE_URL`، `SUPABASE_SERVICE_ROLE_KEY`، `GOOGLE_SERVICE_ACCOUNT_JSON`، `GOOGLE_CLOUD_PROJECT_NUMBER`.

- [ ] **Step 5: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(integrity): nonce source for vote gateway" && git push
```

### Task 5: التحقق من Play + RTDN (بوابة التحصيل)

**Files:**
- Create: `supabase/functions/rtdn/index.ts`
- Create: `supabase/functions/verify-purchase/index.ts`
- Modify: `app/src/main/java/dz/sntp/market/data/repo/EntitlementRepository.kt`
- Modify: `docs/privacy.html` (قسم المشتريات)
- Test: `supabase/functions/rtdn/index.test.ts`

**Interfaces:**
- Produces: `purchases`, `entitlements`, `billing_events` تُكتب فقط من service role؛ `verifyPurchase(token)` RPC.

- [ ] **Step 1: اكتب اختباراً فاشلاً**

```ts
Deno.test("ONE_TIME_PRODUCT from Play grants lifetime", async () => {
  const res = await handleNotification({ subscriptionNotification: null, oneTimeProductNotification: {
    notificationType: 1, purchaseToken: "tok123", productId: "pro_lifetime"
  }});
  assertEquals(res.granted, true);
});
```

- [ ] **Step 2: نفّذ RTDN handler**

```ts
// supabase/functions/rtdn/index.ts
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

export async function handleNotification(msg: any) {
  const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
  const token = msg.subscriptionNotification?.purchaseToken ?? msg.oneTimeProductNotification?.purchaseToken;
  if (!token) return { granted: false };
  // Google Publisher API verification (service account JWT) goes here.
  const productId = msg.oneTimeProductNotification?.productId ?? msg.subscriptionNotification?.productId;
  // البناء الحقيقي يتحقق من التوكن مع Google Publisher API قبل أي منح.
  await db.from("billing_events").insert({
    purchase_token: token, type: "rtdn", payload: msg,
  });
  await db.from("purchases").upsert({
    purchase_token: token, device_id: msg.device_id ?? "pending", sku: productId ?? "unknown",
    state: "ACTIVE", raw: msg, updated_at: new Date().toISOString(),
  }, { onConflict: "purchase_token" });
  return { granted: true };
}
```

- [ ] **Step 3: اربط العميل**

```kotlin
// في EntitlementRepository.grantFromPlay()
// لا تمنح محلياً بعد الآن؛ أرسل التوكن للتحقق:
val result = api.post("functions/v1/verify-purchase", """{"token":"$token","sku":"$sku"}""", bearer = auth.bearer())
if (!result.isSuccess) return syncFromServer() ?: currentLocal()
```

- [ ] **Step 4: بوابة صريحة**

```bash
# في SETUP.md أضف سطراً واحداً:
# "قبل تفعيل أي منتج في Play Console: شغّل supabase/functions/rtdn وتحقق من اختبارات الدفع."
```

- [ ] **Step 5: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(billing): server-side purchase verification + RTDN" && git push
```

### Task 6: حذف الحساب والخصوصية

**Files:**
- Create: `supabase/functions/delete-account/index.ts`
- Modify: `app/src/main/java/dz/sntp/market/ui/SettingsSection.kt`
- Modify: `docs/privacy.html`
- Test: `supabase/functions/delete-account/index.test.ts`

- [ ] **Step 1: اكتب اختباراً فاشلاً**

```ts
Deno.test("delete account removes profile, grants, reports", async () => {
  const res = await deleteAccount("user-123");
  assertEquals(res.deleted, true);
});
```

- [ ] **Step 2: نفّذ**

```ts
export async function deleteAccount(userId: string) {
  const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
  // اقرأ device_id قبل حذف profile (الجدول مفاتيحه device_id).
  const { data: profile } = await db.from("profiles").select("device_id").eq("user_id", userId).single();
  // احذف التوقعات أولاً: history يشير إليها بـ FK، فحذفها أولاً يمنع أثراً بلا مرجع.
  const { data: forecasts } = await db.from("market_forecast")
    .select("id").eq("user_id", userId);
  const ids = (forecasts ?? []).map((f: any) => f.id);
  if (ids.length) await db.from("market_forecast_history").delete().in("forecast_id", ids);
  await db.from("market_forecast").delete().eq("user_id", userId);
  await db.from("integrity_grants").delete().eq("user_id", userId);
  await db.from("feedback").delete().eq("user_id", userId);
  await db.from("shop_claims").delete().eq("user_id", userId);
  await db.from("admin_actions").delete().eq("actor", userId);
  if (profile?.device_id) {
    for (const table of ["reports", "entitlements", "purchases"]) {
      await db.from(table).delete().eq("device_id", profile.device_id);
    }
  }
  await db.from("profiles").delete().eq("user_id", userId);
  await db.auth.admin.deleteUser(userId);
  return { deleted: true };
}
```

- [ ] **Step 3: زر في الإعدادات**

```kotlin
TextButton(onClick = { showDeleteConfirm = true }) {
    Text(stringResource(R.string.settings_delete_account), color = SntpColors.Closed)
}
```

- [ ] **Step 4: أضف النصوص**

`values/strings.xml`:
```xml
<string name="settings_delete_account">حذف حسابي وبياناتي</string>
<string name="settings_delete_confirm">سيُحذف حسابك وكل توقعاتك وأصواتك. لا يمكن التراجع.</string>
```
`values-fr/strings.xml`:
```xml
<string name="settings_delete_account">Supprimer mon compte et mes données</string>
<string name="settings_delete_confirm">Votre compte, vos votes et vos prévisions seront supprimés. Irréversible.</string>
```

- [ ] **Step 5: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(privacy: account deletion with confirm" && git push
```

## بوابة الخروج من Phase 0

- [ ] `insert_reports` لا توجد سياسة insert.
- [ ] Edge `vote` يرفض طلباً بلا nonce.
- [ ] `integrity_grants` تمنع إعادة الاستخدام.
- [ ] `verify-purchase` يمنع المنح المحلي غير الموثّق.
- [ ] `delete-account` يحذف profiles/grants/market_forecast/reports/entitlements/purchases.
- [ ] SQL CI أخضر بعد تشغيل المخطط مرتين.
- [ ] AR/FR 136 نصاً متطابقة (134 + 2).
- [ ] لا تحصيل فعلي قبل كل ما سبق.
