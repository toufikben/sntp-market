# Phase 3 — التوقعات المستقبلية Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** السماح للتجار بإعطاء وقت فتح/إغلاق لأيام قادمة مع إمكانية التعديل، وإجماع مستقل لكل يوم، ووسم صادق «متوقع لا مؤكد».

**Architecture:** `market_forecast` صف لكل (سوق، يوم، مستخدم)؛ إرسال متعدد الأيام في طلب واحد؛ Edge Function تتحقق من auth + integrity + نافذة 7 أيام؛ دالة `forecast_summary` تحسب الإجماع عند القراءة (لا cron جديد)؛ `market_announcement` إداري يتقدم.

**Tech Stack:** Postgres date/interval, Edge Function, Compose DatePicker, WorkManager flush.

**Spec:** `plans/00-spec.md`

## Global Constraints

- يوم واحد = صف واحد. لا تصويت واحد يؤكد أسبوعاً.
- 3 مستخدمين مختلفين + 60% كحد أدنى.
- الأفق 7 أيام من اليوم المحلي (Africa/Algiers).
- الوسم دائماً «توقع تجار — غير رسمي».
- `market_announcement` يتقدم على التوقع.
- لا بناء محلي.

## Review Focus

| الخطر | السلوك المتوقع | مهمة |
|---|---|---|
| يوم بعد غد يغيّر اليوم | كل يوم مستقل | Task 1 |
| تعديل مستخدم واحد يرفع النسبة وهمياً | unique(user,day) + تاريخ التعديل يُسجَّل | Task 1/2 |
| توقع قديم يبقى | انتهاء اليوم يُخفيه | Task 3 |
| إعلان إداري خاطئ | أولوية ثابتة في الاستعلام | Task 3 |
| توقع بلا هوية | Edge يرفض | Task 2 |

### Task 1: جداول التوقعات والتدقيق

**Files:** Modify `supabase/schema.sql`, Test `supabase/tests/forecasts.sql`

**Interfaces:** Produces `market_forecast`, `market_forecast_history`, `market_announcement`, `public.forecast_summary(p_slug, p_day)` (دالة عرض تُجمّع الإجماع، لا جدول مخزّن؛ cronEpoch الحالي يعيد `recompute_all_markets()` فقط).

- [x] **Step 1: SQL**

```sql
create table if not exists public.market_forecast (
    id bigserial primary key,
    market_slug text not null references public.markets(slug) on delete cascade,
    applies_on date not null,
    user_id uuid not null references auth.users(id) on delete cascade,
    device_id text not null,
    status text not null check (status in ('open','closed')),
    opens_at text,
    closes_at text,
    note text,
    client_time timestamptz,
    server_time timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (market_slug, applies_on, user_id)
);

-- فهرس الإجماع: قراءة كل توقعات يوم واحد دون مسح الجدول كاملاً.
create index if not exists forecast_market_day_idx
    on public.market_forecast (market_slug, applies_on, updated_at desc);

create table if not exists public.market_forecast_history (
    id bigserial primary key,
    forecast_id bigint not null references public.market_forecast(id) on delete cascade,
    actor uuid not null references auth.users(id),
    action text not null check (action in ('insert','update','delete')),
    old_values jsonb,
    new_values jsonb,
    created_at timestamptz not null default now()
);

create or replace function public.forecast_audit()
returns trigger language plpgsql security definer set search_path = public as $$
begin
    if tg_op = 'DELETE' then
        insert into public.market_forecast_history (forecast_id, actor, action, old_values)
        values (old.id, auth.uid(), 'delete', to_jsonb(old));
        return old;
    elsif tg_op = 'UPDATE' then
        insert into public.market_forecast_history (forecast_id, actor, action, old_values, new_values)
        values (new.id, auth.uid(), 'update', to_jsonb(old), to_jsonb(new));
        return new;
    else
        insert into public.market_forecast_history (forecast_id, actor, action, new_values)
        values (new.id, auth.uid(), 'insert', to_jsonb(new));
        return new;
    end if;
end; $$;

drop trigger if exists forecast_audit on public.market_forecast;
create trigger forecast_audit after insert or update or delete on public.market_forecast
for each row execute function public.forecast_audit();

create table if not exists public.market_announcement (
    id bigserial primary key,
    market_slug text not null references public.markets(slug) on delete cascade,
    from_date date not null,
    to_date date not null,
    status text not null check (status in ('open','closed')),
    opens_at text,
    closes_at text,
    reason_ar text,
    reason_fr text,
    active boolean not null default true,
    created_by uuid references auth.users(id),
    created_at timestamptz not null default now(),
    check (to_date >= from_date)
);

alter table public.market_forecast enable row level security;
alter table public.market_forecast_history enable row level security;
alter table public.market_announcement enable row level security;
drop policy if exists read_forecast on public.market_forecast;
create policy read_forecast on public.market_forecast for select using (applies_on >= current_date);
drop policy if exists read_own_forecast on public.market_forecast;
create policy read_own_forecast on public.market_forecast for select using (user_id = auth.uid());
drop policy if exists read_announcement on public.market_announcement;
create policy read_announcement on public.market_announcement for select using (
    active and from_date <= current_date and to_date >= current_date
);
```

- [x] **Step 2: اختبار SQL**

```sql
\set ON_ERROR_STOP on
-- user A,B,C forecast same day: consensus reachable
-- user A twice same day: unique violation
insert into public.markets (id,slug,name_ar,name_fr,lat,lng) values ('m1','m1','a','b',0,0) on conflict do nothing;
insert into public.market_forecast (market_slug,applies_on,user_id,device_id,status)
values ('m1', current_date+1, '00000000-0000-0000-0000-000000000001','d1','open');
do $$ begin
  insert into public.market_forecast (market_slug,applies_on,user_id,device_id,status)
  values ('m1', current_date+1, '00000000-0000-0000-0000-000000000001','d1','closed');
  raise exception 'unique not enforced';
exception when unique_violation then null; end $$;
```

- [x] **Step 3: CI + commit**

```bash
gh workflow run sql.yml
git add . && git commit -m "feat(forecast): tables, history, and admin announcement" && git push
```

### Task 2: Edge Function `submit-forecast`

**Files:** Create `supabase/functions/submit-forecast/index.ts`, Modify `VoteRepository`/new `ForecastRepository` client.

**Interfaces:** Produces `POST /submit-forecast` with `{market, days:[{date,status,opens_at,closes_at,note}], nonce}`.

- [x] **Step 1: نفّذ**

```ts
Deno.serve(async (req) => {
  const jwt = (req.headers.get("authorization") ?? "").replace("Bearer ", "");
  const b = await req.json();
  const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
  const { data: { user } } = await db.auth.getUser(jwt);
  if (!user) return json(401, "auth");
  if (!Array.isArray(b.days) || b.days.length > 7) return json(400, "max 7 days");
  const now = new Date();
  for (const d of b.days) {
    const day = new Date(d.date + "T00:00:00Z");
    const diff = Math.round((day.getTime() - Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate())) / 86400000);
    if (diff < 0 || diff > 7) return json(400, "date outside horizon");
    if (!["open","closed"].includes(d.status)) return json(400, "bad status");
    if (d.opens_at && !/^([01]\d|2[0-3]):[0-5]\d$/.test(d.opens_at)) return json(400, "bad time");
  }
  const { data: p } = await db.from("profiles").select("device_id").eq("user_id", user.id).single();
  const rows = b.days.map((d: any) => ({
    market_slug: b.market, applies_on: d.date, user_id: user.id,
    device_id: p?.device_id ?? "unknown",
    status: d.status, opens_at: d.opens_at ?? null, closes_at: d.closes_at ?? null,
    note: d.note ?? null, client_time: d.client_time ?? null,
  }));
  const { error } = await db.from("market_forecast").upsert(rows,
      { onConflict: "market_slug,applies_on,user_id" });
  if (error) return json(400, error.message);
  return json(200, "ok");
});
```

- [x] **Step 2: العميل**

```kotlin
// ForecastRepository.kt
suspend fun submit(days: List<ForecastDay>): Result<String> {
    val body = buildJsonObject {
        put("market", marketSlug)
        putJsonArray("days") { days.forEach { add(it.toJson()) } }
        put("nonce", UUID.randomUUID().toString().replace("-",""))
    }.toString()
    return api.post("functions/v1/submit-forecast", body, bearer = auth.bearer())
}
```

- [x] **Step 3: اختبار فاشل أولاً** يتحقق أن 8 أيام تُرفض قبل الإرسال.

- [x] **Step 4: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(forecast): submit endpoint with 7-day horizon" && git push
```

### Task 3: عرض التوقعات في الأسبوع

**Files:** Modify `MarketRepository.kt`, `ui/VoteSection.kt` (`WeekSection` معرّف داخل هذا الملف، لا ملف مستقل), strings AR/FR.

**Interfaces:** Produces `suspend fun loadForecasts(days: Int = 7): Map<LocalDate, ForecastSummary>`.

- [x] **Step 1: نفّذ الاستعلام**

```kotlin
suspend fun loadForecasts(): Map<LocalDate, ForecastSummary> {
    if (!isConfigured) return emptyMap()
    val from = MarketTime.today().toString()
    val to = MarketTime.today().plusDays(7).toString()
    val body = client.get(
        "market_forecast?market_slug=eq.$marketSlug&applies_on=gte.$from&applies_on=lte.$to&select=applies_on,status,opens_at,closes_at,user_id,updated_at"
    ).getOrNull() ?: return emptyMap()
    val rows = json.decodeFromString<List<ForecastDto>>(body)
    return rows.groupBy { it.appliesOn }.mapValues { (_, rs) ->
        val devices = rs.map { it.userId }.distinct().size
        val open = rs.count { it.status == "open" }
        val conf = if (rs.isEmpty()) 0.0 else open.toDouble() / rs.size
        ForecastSummary(
            voters = devices,
            status = if (devices >= 3 && (conf >= 0.6 || (1 - conf) >= 0.6))
                if (conf >= 0.6) "open" else "closed" else "unknown",
            confidence = conf,
        )
    }
}
```

- [x] **Step 2: العرض**

```kotlin
// WeekSection: لكل يوم، سطر إضافي إن وُجد توقع
Text(stringResource(R.string.forecast_label))
Text(stringResource(R.string.forecast_summary, voters, percent, time))
```

AR: `forecast_label="توقع تجار — غير رسمي"`, `forecast_add="أضف توقعاً"`, `forecast_edit="عدّل توقعك"`.
FR: `forecast_label="Prévision des commerçants — non officielle"`, ...

- [x] **Step 3: أولوية الإعلان الإداري**

```kotlin
val announcement = loadAnnouncement()
val summary = announcement[date] ?: forecast[date]
```

- [x] **Step 4: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(forecast): week display with admin override" && git push
```

### Task 4: التعديل وإشعار التغيير

**Files:** Modify `ForecastRepository.kt`, `ui/VoteSection.kt` (`WeekSection`), `notify/Notifier.kt`, `Prefs.kt`.

- [x] **Step 1: زر «عدّل توقعك»** يفتح نفس النموذج مع القيم الحالية؛ الإرسال عبر `upsert` يستبدل صف المستخدم.

- [x] **Step 2: إشعار اختياري** مفتوح افتراضياً = false؛ مفتاح `FORECAST_NOTIFY` في `Prefs`، ولا يُرسل أي إشعار قبل موافقة صريحة.

- [x] **Step 3: اختبار** يتحقق أن تغيير توقع مستخدم واحد لا يرفع العدد إلى 4 إذا كان 3 مستخدمين فقط.

- [x] **Step 4: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(forecast): edit own forecast and opt-in change notice" && git push
```

## بوابة الخروج من Phase 3

- [x] 3 مستخدمين + 60% فقط => «متوقع».
- [x] تعديل صف لا يضيف مستخدماً جديداً.
- [x] كل يوم مستقل.
- [x] الإعلان الإداري يتقدم.
- [x] الوسم «توقع تجار — غير رسمي» ظاهر دائماً.
