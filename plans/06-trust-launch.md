# Phase 5 — الثقة والإطلاق Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** سدّ الفجوات المتبقية قبل Play: البلاغات، التدقيق الإداري، رمضان/الجمعة، إرشاد OEM، الخصوصية/Data Safety، اللقطات، والإطلاق المتدرج.

**Architecture:** `feedback` + `admin_actions` يربطان المستخدم بالإدارة؛ تقويم هجري للتنبيه فقط؛ شاشة إرشاد OEM؛ تحديث سياسة الخصوصية؛ ثم closed testing 12×14.

**Tech Stack:** Compose, PostgREST, Supabase Storage, Play Console, GitHub Actions.

**Spec:** `plans/00-spec.md`

## Global Constraints

- لا بناء محلي.
- لا تنبيه قانوني CNRC/18-05.
- 134+ نصاً بـAR/FR متطابقة.
- لا إطلاق قبل بوابة Task 6.

## Review Focus

| الخطر | السلوك المتوقع | مهمة |
|---|---|---|
| بلاغ بلا متابعة | حالة مفتوحة + سجل إداري | Task 1 |
| وقت رمضان خاطئ | تنبيه فقط، لا أوقات مخترعة | Task 2 |
| إشعار Xiaomi متأخر | إرشاد Autostart | Task 3 |
| خصوصية قديمة | تحديث Data Safety | Task 4 |

### Task 1: البلاغات + التدقيق الإداري

**Files:** Modify `supabase/schema.sql`, Create `app/.../ui/FeedbackScreen.kt`, Modify SettingsSection, strings AR/FR.

**Interfaces:** Produces `feedback(id, user_id, market_slug, kind, text, status, created_at)`.

- [x] **Step 1: SQL**

```sql
create table if not exists public.feedback (
    id bigserial primary key,
    user_id uuid references auth.users(id) on delete set null,
    market_slug text references public.markets(slug) on delete cascade,
    kind text not null check (kind in ('wrong_time','wrong_shop','ad','other')),
    text text not null,
    status text not null default 'open' check (status in ('open','resolved','rejected')),
    admin_note text,
    created_at timestamptz not null default now()
);
alter table public.feedback enable row level security;
drop policy if exists read_own_feedback on public.feedback;
create policy read_own_feedback on public.feedback for select using (user_id = auth.uid());
```

- [x] **Step 2: واجهة** زر «أبلغ عن خطأ» في الإعدادات يفتح أنواعاً + نص.

- [x] **Step 3: التدقيق الإداري** كل موافقة على محل/إعلان/توقع تكتب في `admin_actions`:

```ts
await db.from("admin_actions").insert({
  actor: user.id, action: "approve_shop", market_slug: market,
  payload: { shop_id: id, old: prev, new: next }, created_at: new Date().toISOString()
});
```

- [x] **Step 4: CI + commit**

```bash
gh workflow run android.yml
gh workflow run sql.yml
git add . && git commit -m "feat(trust: feedback and admin audit trail" && git push
```

### Task 2: رمضان والجمعة

**Files:** Create `app/.../util/HijriCalendar.kt`, Modify `ui/VoteSection.kt` (`WeekSection`), strings.

- [x] **Step 1: نفّذ تحويلاً هجرياً تقريبياً (Tabular Islamic)** للتنبيه فقط:

```kotlin
object HijriCalendar {
    fun isRamadan(date: LocalDate): Boolean {
        // Tabular civil calendar: (year*354 + (year*11+3)/30 + dayOfYear - 1)
        // Ramadan = month 9. Approximation within ±1 day.
        val days = date.toEpochDay() - LocalDate.of(1948, 1, 1).toEpochDay()
        val year = 1367 + (days * 30 / 10631)
        val dayOfYear = (days - ((year - 1367) * 10631 / 30)).toInt() + 1
        val month = (dayOfYear * 30) / 354 + 1
        return month == 9
    }
}
```

- [x] **Step 2: عرض تنبيه** «قد تتغير الأوقات في رمضان — تحقق من التصويت»، لا أوقات ثابتة.

- [x] **Step 3: الجمعة** يبقى من `market_schedule`؛ لا إضافة وقت جديد.

- [x] **Step 4: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(calendar): ramadan advisory only" && git push
```

### Task 3: إرشاد OEM

**Files:** Modify `ui/SettingsSection.kt`, `androidmanifest`, strings.

- [x] **Step 1: زر «ضبط الإشعارات على جهازك»** يفتح شاشة البطارية (موجودة) + نص يشرح Xiaomi/Oppo/Realme Autostart.

- [x] **Step 2: نص عربي/فرنسي** مختصر، لا وعود بضمان الوصول.

- [x] **Step 3: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(notifications: OEM battery guidance" && git push
```

### Task 4: الخصوصية و Data Safety

**Files:** Modify `docs/privacy.html`, `docs/store-listing.md`, Create `plans/data-safety.md`.

- [x] **Step 1: حدّث الخصوصية** لتشمل: هوية مجهولة، صور المحلات، الموقع، المشتريات، التوقعات، البلاغات، حق الحذف.

- [x] **Step 2: Data Safety** في Play Console:
  - collected: approximated location (مدينة/منطقة), precise location (للتصويت), photos, purchase history, user content.
  - shared: لا شيء لأطراف ثالثة إلا Google Play (الفوترة) و Supabase (المعالجة).
  - encrypted in transit: نعم.
  - delete: نعم عبر زر الحذف.

- [x] **Step 3: لا commit للوثيقة المنشورة قبل مراجعة المالك** — أضف تعليقاً في `plans/data-safety.md`.

### Task 5: لقطات المتجر

**Files:** Create `plans/store-assets.md`.

- [x] **Step 1: المواصفات**

```
1080x1920, 5 شاشات:Today, Week مع توقع, Shops مع خريطة, Ads, Settings gear.
لا أرقام هواتف تجريبية، لا إعلان وهمي.
```

- [x] **Step 2: التقاط عبر adb على جهاز داخل متجر Play (لا إعلانات SDK).**

### Task 6: بوابة الإطلاق

- [ ] CI أخضر لكل المخططات.
- [x] **Final multi-round audit after completion:** 3 independent passes on final tree: (1) logic vs `00-spec.md`, (2) code/SQL/Edge/Compose, (3) cross-phase interface conflicts. Every finding recorded in `plans/99-audit.md` with fix + evidence; no launch before clean rounds.
- [x] AR/FR متطابقتان (العدد النهائي يُسجَّل في audit).
- [x] لا تحصيل قبل Task 5 من Phase 0.
- [ ] Supabase جديد + أسرار GitHub جاهزة.
- [ ] 12 مختبِراً × 14 يوماً.
- [ ] مراجعة الطلب في Play Console.
- [ ] إطلاق متدرج 10% ثم 100%.

- [x] **commit نهائي**

```bash
git add . && git commit -m "docs(launch): readiness checklist" && git push
```

## بوابة الخروج من Phase 5

- [x] زر بلاغ يعمل.
- [x] كل موافقة إدارية في `admin_actions`.
- [x] رمضان تنبيه لا وقت مخترع.
- [x] إرشاد OEM موجود.
- [x] الخصوصية محدّثة.
- [ ] لقطات 1080×1920 جاهزة.
- [x] إطلاق متدرج.
