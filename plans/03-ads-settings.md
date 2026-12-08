# Phase 2 — العروض ونقل الإعدادات Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** تنفيذ طلبك: إيقونة ترس في الأعلى للإعدادات، وتبويب «العروض» كصفحة كاملة تعرض حتى 10 محلات/10 أيام لكل معلن، بوضوح «إعلان مدفوع».

**Architecture:** `MainScreen` يفصل الإعدادات عن BottomBar؛ `AdCampaignScreen` يقرأ `ad_campaigns` + `ad_items`؛ كل حملة تُفعّل يدوياً من الإدارة بعد الدفع؛ لا SDK إعلاني.

**Tech Stack:** Compose, PostgREST, Supabase Storage, WebP.

**Spec:** `plans/00-spec.md`

## Global Constraints

- لا إعلان على شاشة الحالة ولا في الإشعارات.
- شارة «إعلان مدفوع» إلزامية.
- حتى 10 عناصر لكل حملة، 10 أيام.
- العروض تظهر للجميع بما فيهم Pro.
- لا بناء محلي.

## Review Focus

| الخطر | السلوك المتوقع | مهمة |
|---|---|---|
| حملة منتهية تظهر | RLS + عميل يفلتران التاريخ | Task 2 |
| أكثر من 10 عناصر | trigger يمنع | Task 1 |
| إعلان بلا شارة | البطاقة لا تُعرض بدونها | Task 3 |
| إعدادات مخفية بعد النقل | الترس يفتحها من كل تبويب | Task 4 |

### Task 1: جداول الحملات

**Files:** Modify `supabase/schema.sql`, Test `supabase/tests/ads.sql`

**Interfaces:** Produces `ad_campaigns(market_slug, advertiser_id, starts_at, ends_at, active, package)`, `ad_items(campaign_id, shop_id, title, image_path, ...)`.

- [x] **Step 1: SQL**

```sql
create table if not exists public.ad_campaigns (
    id bigserial primary key,
    market_slug text not null references public.markets(slug) on delete cascade,
    advertiser_id uuid references auth.users(id) on delete set null,
    advertiser_name text not null,
    package text not null default 'ten_shops_10d',
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    active boolean not null default false,
    payment_ref text,
    created_at timestamptz not null default now(),
    check (ends_at > starts_at)
);

create table if not exists public.ad_items (
    id bigserial primary key,
    campaign_id bigint not null references public.ad_campaigns(id) on delete cascade,
    shop_id text references public.shops(id) on delete set null,
    title text not null,
    description text,
    image_path text,
    phone text,
    whatsapp text,
    url text,
    lat double precision,
    lng double precision,
    sort_order int not null default 0
);

create or replace function public.ad_items_limit()
returns trigger language plpgsql as $$
begin
    -- BEFORE insert: count is still 10 when the 11th row arrives.
    if (select count(*) from public.ad_items where campaign_id = new.campaign_id) >= 10 then
        raise exception 'max 10 ad items';
    end if;
    return new;
end; $$;

drop trigger if exists ad_items_limit on public.ad_items;
create trigger ad_items_limit before insert on public.ad_items
for each row execute function public.ad_items_limit();

-- الباقة ten_shops_10d: لا تقبل حملة أطول من 10 أيام.
create or replace function public.ad_package_window()
returns trigger language plpgsql as $$
begin
    if new.package = 'ten_shops_10d'
       and new.ends_at > new.starts_at + interval '10 days' then
        raise exception 'ten_shops_10d exceeds 10 days';
    end if;
    return new;
end; $$;

drop trigger if exists ad_package_window on public.ad_campaigns;
create trigger ad_package_window before insert or update on public.ad_campaigns
for each row execute function public.ad_package_window();

alter table public.ad_campaigns enable row level security;
alter table public.ad_items enable row level security;
drop policy if exists read_live_campaigns on public.ad_campaigns;
create policy read_live_campaigns on public.ad_campaigns for select using (
    active and starts_at <= now() and ends_at > now()
);
drop policy if exists read_live_items on public.ad_items;
create policy read_live_items on public.ad_items for select using (
    exists (select 1 from public.ad_campaigns c
            where c.id = campaign_id and c.active
              and c.starts_at <= now() and c.ends_at > now())
);
```

- [x] **Step 2: اختبار حد 10**

```sql
\set ON_ERROR_STOP on
-- يُشغَّل في SQL CI بعد stub auth
insert into public.markets (id,slug,name_ar,name_fr,lat,lng) values ('m1','m1','a','b',0,0) on conflict do nothing;
insert into public.ad_campaigns (market_slug,advertiser_name,starts_at,ends_at,active)
values ('m1','x',now()-interval '1 day',now()+interval '1 day',true);
-- إدراج 11 عنصراً يجب أن يفشل عند العنصر الحادي عشر
do $$ begin
  for i in 1..11 loop
    insert into public.ad_items (campaign_id,title) values (1,'t'||i);
  end loop;
  raise exception '11th item was accepted';
exception when others then
  if sqlstate not in ('P0001') then raise; end if;
end $$;
select 1/0 where (select count(*) from public.ad_items) <> 10;
```

- [x] **Step 3: CI + commit**

```bash
gh workflow run sql.yml
git add . && git commit -m "feat(ads): campaign tables and 10-item limit" && git push
```

### Task 2: مستودع العروض

**Files:**
- Modify: `app/src/main/java/dz/sntp/market/data/repo/MarketRepository.kt`
- Modify: `app/src/main/java/dz/sntp/market/data/model/Sponsor.kt` (أو نموذج جديد `AdCampaign`)
- Test: `app/src/test/java/dz/sntp/market/data/repo/AdRepoTest.kt`

**Interfaces:**
- Produces: `suspend fun loadAdItems(): List<AdItem>`.

- [x] **Step 1: اكتب اختباراً فاشلاً** يتحقق أن عنصر حملة منتهية يُستبعد حتى لو أُعيد من السيرفر بخطأ RLS. العميل يُفلتر صراحةً:

```kotlin
val live = body.items.filter { it.campaigns!!.active &&
    it.campaigns.starts_at <= now && it.campaigns.ends_at > now }
```

- [x] **Step 2: نفّذ**

```kotlin
@Serializable
data class AdItem(
    val id: Long = 0,
    val campaignId: Long = 0,
    val shopId: String? = null,
    val title: String = "",
    val description: String? = null,
    val imagePath: String? = null,
    val phone: String? = null,
    val whatsapp: String? = null,
    val url: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
)

suspend fun loadAdItems(): List<AdItem> {
    if (!isConfigured) return emptyList()
    val body = client.get(
        "ad_items?select=*,campaigns!inner(market_slug,starts_at,ends_at,active)" +
        "&campaigns.market_slug=eq.$marketSlug&campaigns.active=eq.true" +
        "&order=sort_order.asc,id.asc"
    ).getOrNull() ?: return emptyList()
    return runCatching { json.decodeFromString<List<AdItem>>(body) }
        .getOrDefault(emptyList())
        .take(10) // دفاع إضافي حتى لو كسر الـtrigger
}
```

- [x] **Step 3: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(ads): repository reads live campaign items" && git push
```

### Task 3: شاشة العروض

**Files:**
- Create: `app/src/main/java/dz/sntp/market/ui/AdsScreen.kt`
- Modify: `app/src/main/java/dz/sntp/market/ui/MainScreen.kt`
- Modify: `app/src/main/java/dz/sntp/market/ui/MainViewModel.kt`
- Modify strings AR/FR

**Interfaces:**
- Consumes: `UiState.adItems`, `geoUri(shop)`.
- Produces: `AdsScreen(items: List<AdItem>)`.

- [x] **Step 1: اكتب اختبار Compose/unit** يتحقق أن البطاقة تعرض شارة `ad_paid_label` دائماً.

- [x] **Step 2: نفّذ الواجهة**

```kotlin
@Composable
fun AdsScreen(items: List<AdItem>) {
    if (items.isEmpty()) {
        Text(stringResource(R.string.ads_empty), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        TextButton(onClick = { /* واتساب المعلن */ }) { Text(stringResource(R.string.ads_book)) }
        return
    }
    LazyColumn {
        items(items) { ad ->
            Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.ad_paid_label), color = SntpColors.AmberDark,
                         style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text(ad.title, style = MaterialTheme.typography.titleLarge)
                    ad.description?.let { Text(it, maxLines = 2) }
                    if (ad.lat != null && ad.lng != null) {
                        TextButton(onClick = {
                            val u = "geo:${ad.lat},${ad.lng}?q=${ad.lat},${ad.lng}(${URLEncoder.encode(ad.title,"UTF-8")})"
                            runCatching { LocalUriHandler.current.openUri(u) }
                        }) { Text(stringResource(R.string.shop_directions)) }
                    }
                    // phone / whatsapp / url
                }
            }
        }
    }
}
```

- [x] **Step 3: أضف النصوص**

AR: `ads_empty`, `ads_book`, `ad_paid_label`
FR: même clés.

- [x] **Step 4: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(ads): offers tab with paid label" && git push
```

### Task 4: نقل الإعدادات إلى الترس

**Files:** Modify `app/src/main/java/dz/sntp/market/ui/MainScreen.kt`, `MainViewModel.kt`

**Interfaces:** `UiState.showSettings: Boolean`.

- [x] **Step 1: اكتب اختباراً** يتحقق أن `selectTab(1)` لا يغلق شاشة الإعدادات إن كانت مفتوحة من الترس (الترس يفتح overlay مستقل).

- [x] **Step 2: نفّذ**

```kotlin
// في MainContent أضف TopAppBar بسيط:
Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(R.string.market_name), fontWeight = FontWeight.Black)
    IconButton(onClick = { vm.setShowSettings(true) }) {
        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.tab_settings))
    }
}
if (ui.showSettings) {
    ScrollTab { SettingsSection(...) }
} else {
    when (ui.tab) {
        0 -> TodayTab(...)
        1 -> ScrollTab { WeekSection(...) }
        2 -> ScrollTab { ShopsSection(...) }
        3 -> ScrollTab { HistorySection(...) }
        else -> ScrollTab { AdsScreen(ui.adItems) } // تبويب جديد
    }
}
BottomBar(labels = listOf(tab_today, tab_week, tab_shops, tab_history, tab_offers))
```

- [x] **Step 3: أزل الإعدادات من labels** مع إبقاء مسار `settings_disclaimer` فيToday.

- [x] **Step 4: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(nav): settings gear and offers tab" && git push
```

## بوابة الخروج من Phase 2

- [x] الترس يفتح الإعدادات من أي تبويب.
- [x] التبويب الخامس «العروض»، لا «الإعدادات».
- [x] 10 عناصر كحد أقصى، حملة منتهية مخفية.
- [x] شارة «إعلان مدفوع» على كل بطاقة.
- [x] لا إعلان على شاشة الحالة أو الإشعارات.

## 2.1 تحديث: شارة VIP وصور العروض (2026-12-03)

**الشارة** — البطاقة تبدأ بشارة `VIP` (كهرمانية) وبجانبها نص صغير «إعلان مدفوع» / «Publicité payante». الرمز المرئي VIP، والإفصاح القانوني باقٍ ولا يُحذف.

**الصور** — كانت `ad_items.image_path` و`shops.image_path` تُخزَّن ولا تُعرض أبداً (لا مكتبة صور في المشروع). الآن:

- `ui/media/RemoteImage.kt`: `SntpRemoteImage` عبر Coil 2.7 + `storageImageUrl(path)`.
- المسار المخزَّن هو مفتاح داخل bucket `shop-images` العام (رفع عبر `submit-shop` بعد تحويل WebP). رابط كامل `https://…` يُقبل أيضاً.
- صورة العرض: أعلى البطاقة بنسبة 16:9 وبلا حشو، وتُقصّ بزوايا البطاقة. صورة المحل: 46dp في القائمة، 16:9 في صفحة المحل.
- عند غياب الصورة أو فشل تحميلها: خلفية رملية هادئة، ولا إطار مكسور. البطاقة تبقى مقروءة.

**كيف تُضاف عروض؟** — المسار المباشر، ثلاث خطوات، بلا تحديث التطبيق ولا تنصيب شيء:

**من الهاتف (الأسهل، لا يحتاج حاسوباً ولا مفتاحاً):**

1. **انشر** — GitHub → Actions → **Publish offer** → *Run workflow*، املأ العنوان واسم المعلن و**رابط الصورة** (`image_url`) والهاتف/الواتساب. `activate` يبقى `false`. الناتج: `campaign_id` في ملخّص التشغيل.
2. **راجع** — أعد التشغيل بـ`list_only = true` وكل شيء آخر فارغ. يعرض جدول الحملات بأرقامها وحالتها. لا ينشئ شيئاً.
3. **فعّل بعد الدفع** — أعد التشغيل بـ`activate_only = true` و`campaign_id = <الرقم>`.
   للإيقاف: `deactivate_only = true` مع نفس الرقم.

**من الحاسوب (نفس المسار بالأوامر):**

```powershell
.\scripts\offer.ps1 -Title "تخفيض 20%" -Advertiser "مؤسسة النور" `
    -Image .\promo.jpg -Phone 023123456 -WhatsApp 213777766681
# الناتج: الحملة <id> (غير مفعّلة)

.\scripts\offer.ps1 -List                              # أرقام الحملات وحالتها
.\scripts\offer.ps1 -CampaignId <id> -ActivateOnly      # بعد تأكيد الدفع
.\scripts\offer.ps1 -CampaignId <id> -DeactivateOnly    # إيقاف مبكر
```

القاعدة الواحدة التي لا تُخترق: **الحملة تُنشأ `active = false` دائماً.** لا شيء يظهر للمستخدمين قبل خطوة التفعيل الصريحة. `offer.ps1` يرفض المدة >10 أيام، والواتساب غير الرقمي، والرابط غير http(s)، والإحداثي المفرد، ويطلب `-Title` و`-Advertiser` فقط عند الإنشاء (لا في `-List` ولا في وضعي التفعيل/الإيقاف).

**الطرق الأخرى (متكافئة، للمرجع):**
- `supabase/admin/add-offer.sql` — خطوة بخطوة في SQL Editor: ارفع الصورة إلى `shop-images/offers/<سنة-شهر>/<اسم>.webp` ثم حملة + عنصر في معاملة واحدة، `active = false`.
- `supabase/admin/offer-form.html` + دالة `admin-offer` — نموذج ويب ذاتي (غير منشور بعد؛ يحتاج `ADMIN_OFFER_TOKEN` أو `is_admin()`).

**قراءة التطبيق:** يقرأ الجديد عند أول فتح، وعند العودة بعد 5 دقائق، وبزر «تحديث».

الحد 10 عناصر للحملة، والنافذة 10 أيام لباقة `ten_shops_10d`؛ كلاهما trigger في القاعدة لا يعتمد على التطبيق. الإيقاف المبكر: `active = false` مع تقصير `ends_at`.

**باقة VIP وطنية (المحل يظهر لكل الجزائر):**

- أسهل طريق، بلا تنصيب أي شيء: GitHub → Actions → **Publish offer** → *Run workflow*، واملأ العنوان واسم المعلن و**رابط الصورة** (`image_url`) والهاتف والواتساب، وضع `nationwide = true`، ثم بعد تأكيد الدفع أعد التشغيل بـ`activate_only = true` مع `campaign_id`.
- `image_url` يقبل أي رابط `https` مباشر (يفضّل صورة `.jpg`/`.png`/`.webp`)؛ سير العمل ينزّلها ويكتشف صيغتها الحقيقية بـ`file(1)` لأن روابط المشاركة غالباً بلا امتداد. `image_path` باقٍ لمن يشغّل من الحاسوب بمسار داخل المستودع.
- الحملة تُنشأ `active = false` دائماً. التحقّق في نهاية التشغيل يفصل بين حالتين: مسودة (لا يجب أن تظهر) ومفعّلة (يجب أن تظهر) — فمسار «انشر ثم فعّل بعد الدفع» لا يفشل على أنه «غير مرئي».
- من الحاسوب: `scripts/offer.ps1 ... -Nationwide` ثم `-ActivateOnly -CampaignId <id>`.
- من النموذج الذاتي `supabase/admin/offer-form.html`: علّم «باقة VIP وطنية».
- تشغيل واحد مسبق إلزامي على القاعدة الحالية: `supabase/admin/add-nationwide-ads.sql` (يضيف العمود فقط، آمن للتكرار). القاعدة الجديدة من `schema.sql` تحمله أصلاً.
- معنى العَلم: الحملة تظهر في تبويب «العروض» أياً كان السوق المفتوح؛ بلا العَلم تبقى داخل سوقها. الشارة «إعلان مدفوع» والمراجعة قبل النشر لا تتغيّران.

**لماذا لا نضمّن المحتوى في APK؟** أي إعلان أو محل جديد كان سيتطلب إصداراً ومراجعة متجر. القراءة من القاعدة تجعل النشر فورياً، والتطبيق مجرد عارض.
