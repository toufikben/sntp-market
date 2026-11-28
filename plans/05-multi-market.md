# Phase 4 — دعم أسواق متعددة Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** السماح بإضافة باب الزوار (الشينوة محلياً) وأسواق أخرى في الضاحية دون إصدار تطبيق جديد، مع عزل كامل للبيانات والتصويت.

**Architecture:** `RepoConfig` يحمل كل معاملات السوق من `markets`؛ `MarketDirectory` يجلب الأسواق النشطة؛ مستودع لكل slug؛ مفاتيح كاش بـslug؛ `VoteRepository` يستخدم إحداثيات السوق الحالي؛ الويدجت والإشعارات تحمل slug.

**Tech Stack:** Kotlin coroutines, DataStore, PostgREST, Compose.

**Spec:** `plans/00-spec.md`

## Global Constraints

- لا تخترع إحداثيات أو أوقات. كل سوق يحتاج مصدراً موثّقاً.
- SNTP يبقى السوق الافتراضي في الإصدار القادم.
- لا بناء محلي.
- أسماء الأسواق بـAR/FR.

## Review Focus

| الخطر | السلوك المتوقع | مهمة |
|---|---|---|
| تصويت براقي يغيّر حميز | إحداثيات السوق الحالي | Task 3 |
| كاش مشترك | مفاتيح بـslug | Task 2 |
| ويدجت سوق خاطئ | معرّف slug في المخزن | Task 4 |
| سوق بلا مصدر | يُرفض إدراجه | Task 1 |

### Task 0: توثيق سوق باب الزوار = الشينوة (سوق واحد)

**Files:** Create `plans/market-sources.md` (ليس `docs/` المنشور).

- [ ] **Step 1: سجّل المصادر المتاحة**

```
plans/market-sources.md:
- SNTP El Hamiz: 36.724663, 3.222052 (موجود في الكود/Maps).
- باب الزوار/الشينوة = سوق واحد غالبُه الأحذية الصينية (قرار المالك 2026-11-28).
  مصدر academic: Jean-Pierre Taing, "L'immigration chinoise à Alger:
  l'émergence d'une place marchande à Bab Ezzouar?", EMAM 26, 2015,
  doi:10.4000/emam.934 — 47 محل أحذية، 40 محل منسوجات منزلية،
  15 محل جلود نسائية، 7 ملابس،+town grossiste محلي يعيد التوزيع إقليمياً.
  مصدر الاسم: Wikipedia FR "Boukashi ... (quartier résidentiel et commercial
  de la communauté chinoise d'Alger) [CHINATOWN D'ALGER]".
- متاجر داعمة (Google Maps 2026-11-04، أوقات محلات لا أوقات سوق):
  - أمين لبيع الأحذية بالجملة: 36.7238342, 3.1758442
  - stivan chaussures en gros: 36.7246981, 3.1752799
  - Chaussures de sport & football vente en gros: 36.7246215, 3.1742462
- لا يُدرج كسوق ثالث منفصل: «سوق قطع الغيار الصومام» و«السوق البلدي»
  جيران ضمن نفس الضاحية، وليسا ضمن نطاق هذا التطبيق الآن.
```

- [ ] **Step 2: إحداثيات السوق النهائية ونافذته الزمنية تحتاج معاينة ميدانية من المالك** قبل الإدراج. لا تُستبدل بأوقات المحلات أعلاه.

- [ ] **Step 3: الاسم المعتمد للصف**
```
slug: bab-ezzouar-chinese-shoes
name_ar: سوق الأحذية بالجملة باب الزوار (الشينوة)
name_fr: Marché de chaussures en gros de Bab Ezzouar (Chinoua)
area_ar: باب الزوار — حي Boukashi
```

- [ ] **Step 4: لا commit برمجي** — هذه وثيقة قرار فقط.

### Task 1: جلب دليل الأسواق

**Files:**
- Modify `app/src/main/java/dz/sntp/market/data/repo/MarketRepository.kt`
- Create `app/src/main/java/dz/sntp/market/data/model/MarketInfo.kt`

**Interfaces:** Produces `suspend fun loadMarkets(): List<MarketInfo>`.

- [ ] **Step 1: النموذج**

```kotlin
@Serializable
data class MarketInfo(
    val slug: String,
    val nameAr: String,
    val nameFr: String,
    val areaAr: String? = null,
    val areaFr: String? = null,
    val lat: Double,
    val lng: Double,
    val voteRadiusM: Double = 1200.0,
    val farRadiusM: Double = 5000.0,
)
```

- [ ] **Step 2: الاستعلام**

```kotlin
suspend fun loadMarkets(): List<MarketInfo> = withContext(Dispatchers.IO) {
    if (!isConfigured) return@withContext listOf(
        MarketInfo(slug = marketSlug, nameAr = "سوق SNTP بالحميز",
            nameFr = "Marché SNTP", lat = SntpSeed.LAT, lng = SntpSeed.LNG)
    )
    val body = client.get("markets?select=slug,name_ar,name_fr,area_ar,area_fr,lat,lng,vote_radius_m,far_radius_m&active=eq.true&order=slug.asc").getOrNull()
        ?: return@withContext emptyList()
    json.decodeFromString<List<MarketInfo>>(body)
}
```

- [ ] **Step 3: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(markets): load market directory" && git push
```

### Task 2: تقسيم الكاش

**Files:** Modify `app/src/main/java/dz/sntp/market/data/local/Prefs.kt`, `MarketRepository.kt`.

**Interfaces:** `fun cachedState(slug: String): Pair<String?, Long>`.

- [ ] **Step 1: مفاتيح ديناميكية**

```kotlin
private fun key(base: String, slug: String) =
    androidx.datastore.preferences.core.stringPreferencesKey("$base:$slug")

suspend fun cachedState(slug: String): Pair<String?, Long> {
    val d = context.dataStore.data.first()
    return d[stringPreferencesKey("cached_state_json:$slug")] to
           (d[longPreferencesKey("cached_state_at:$slug")] ?: 0L)
}
```

 repetitions: طبّق نفس النمط على week/shops/history. احتفظ بالتوابع القديمة كـ wrappers تمرر `marketSlug` الافتراضي.

- [ ] **Step 2: اختبار** يتحقق أن كتابة سوق لا تقرأ سوقاً آخر.

- [ ] **Step 3: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(markets): per-market cache keys" && git push
```

### Task 3: إحداثيات التصويت حسب السوق

**Files:** Modify `app/src/main/java/dz/sntp/market/data/repo/VoteRepository.kt`, `SntpApp.kt`, `MainViewModel.kt`.

**Interfaces:** `fun proximityTo(location: Location?, market: MarketInfo): Proximity`.

- [ ] **Step 1: غيّر التوقيع**

```kotlin
fun proximityTo(location: Location?, market: MarketInfo): Proximity {
    val loc = location ?: return Proximity.UNKNOWN
    val d = Geo.distanceMeters(loc.latitude, loc.longitude, market.lat, market.lng) +
        loc.accuracy.toDouble()
    return when {
        d <= market.voteRadiusM -> Proximity.INSIDE
        d <= market.farRadiusM -> Proximity.NEAR
        else -> Proximity.FAR
    }
}
```

- [ ] **Step 2: `MainViewModel` يمرر السوق المختار** من `UiState.currentMarket`.

- [ ] **Step 3: اختبار** يتحقق أن موقعاً قريباً من Bab Ezzouar يُصنَّف FAR بالنسبة لـSNTP وINSIDE بالنسبة لباب الزوار.

- [ ] **Step 4: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(markets): vote proximity uses selected market" && git push
```

### Task 4: منتقي الأسواق + الويدجت والإشعارات

**Files:** Modify `ui/MainScreen.kt`, `ui/MainViewModel.kt`, `widget/StatusWidgetProvider.kt`, `notify/Notifier.kt`, `Prefs.kt`.

- [ ] **Step 1: منتقي في الأعلى** يظهر فقط إن `markets.size > 1`.

- [ ] **Step 2: مفتاح `SELECTED_MARKET` في Prefs.**

- [ ] **Step 3: الويدجت يقرأ slug من Prefs** ويمرره إلى `MarketRepository.cachedStateOnly(slug)`.

- [ ] **Step 4: الإشعار يقرأ slug ويمنع خلط الحالة**.

- [ ] **Step 5: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(markets): selector, widget and notifications scoped" && git push
```

### Task 5: إضافة سوق جديد بلا إصدار

**Files:** Modify `supabase/schema.sql` (فقط إن لزم), Create `plans/market-onboarding.md`.

- [ ] **Step 1: وثيقة خطوات**

```
1. أدخل صفاً في markets (slug, names, coords, radii, source_url).
2. أدخل market_schedule (7 أيام، قيم null حيث لا مصدر).
3. أدخل shops بمصادر (لا اختراع أرقام).
4. شغّل recompute_market_state(slug) مرة.
5. تحقق من RLS والرعاة.
```

- [ ] **Step 2: قيد SQL** يمنع إدراج سوق بلا `source_url`:

```sql
alter table public.markets add column if not exists source_url text;
do $$ begin
  if not exists (select 1 from pg_constraint where conname='markets_source_required') then
    alter table public.markets add constraint markets_source_required check (source_url is not null and length(source_url) > 8);
  end if;
end $$;
```

- [ ] **Step 3: CI + commit**

```bash
gh workflow run sql.yml
git add . && git commit -m "feat(markets): onboarding doc and source requirement" && git push
```

## بوابة الخروج من Phase 4

- [ ] تصويت في سوق لا يغيّر آخر.
- [ ] كاش منفصل.
- [ ] الويدجت والإشعار يعرضان السوق المختار.
- [ ] «الشينوة» غير مُدرجة كموقع مستقل قبل التحقق الميداني.
- [ ] إضافة سوق = صفوف SQL فقط.
