# Phase 1 — المحلات والخريطة والمسارات Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** تحويل المحلات من أسماء فقط إلى ملفات كاملة بموقع واتجاهات، مع السماح للتاجر بإضافة محله وادعاء محل موجود، وتحت مراجعة إدارية صارمة.

**Architecture:** إبقاء `lat/lng` في نموذج `Shop`؛ صفحة تفاصيل محل Compose؛ فتح الخريطة عبر `geo:` intent ثم OsmAnd/OSM كبديل؛ كتابة عبر Edge Function تتحقق من auth + integrity؛ جدول `shop_claims` وStorage للصور مع `active=false` افتراضياً.

**Tech Stack:** Compose, OkHttp, Supabase Storage, osmdroid (اختياري للدبوس), Android intents, WebP.

**Spec:** `plans/00-spec.md`

## Global Constraints

- لا بناء محلي؛ لا Google Maps SDK؛ لا نشر بلا موافقة إدارية.
- كل نص جديد يُضاف بـAR وFR معاً.
- `marketSlug` هو مصدر القراءة/الكتابة الوحيد (لا `SntpSeed.MARKET_ID`).
- الصور: WebP بعرض ≤1200px، بلا EXIF، bucket `shop-images`.

## Review Focus

| الخطر | السلوك المتوقع | مهمة |
|---|---|---|
| محل بلا إحداثيات | لا زر اتجاهات، لا خريطة وهمية | Task 1 |
| محل جديد يظهر فوراً | يبقى `active=false` حتى الموافقة | Task 3 |
| صورة تحتوي EXIF | تُجرّد قبل الرفع | Task 4 |
| تجاهل slug | المحل يُضاف للسوق الحالي لا سوق ثابت | Task 3 |
| فتح خريطة غير مثبتة | OsmAnd/متصفح كبديل | Task 2 |

### Task 1: إبقاء الإحداثيات في النموذج

**Files:**
- Modify: `app/src/main/java/dz/sntp/market/data/model/Shop.kt`
- Modify: `app/src/main/java/dz/sntp/market/data/repo/MarketRepository.kt`
- Test: `app/src/test/java/dz/sntp/market/data/model/ShopMappingTest.kt`

**Interfaces:**
- Consumes: `ShopDto(lat, lng)` موجود؛ SQL الحالي `shops` فيه `lat/lng` لكن **لا** أعمدة `description/description_fr/image_path/category/tags`.
- Produces: `Shop(lat: Double?, lng: Double?, descriptionAr/Fr, imagePath, category, tags)`, `val hasLocation`. تُضاف الأعمدة الخمسة إلى `shops` في Task 3 أدناه قبل أن يقرأها `ShopDto`؛ وإلا ستُسقطها الطبقة بأمان لكن الواجهة ستبقيها فارغة.

- [ ] **Step 1: اكتب اختباراً فاشلاً**

```kotlin
@Test
fun `dto lat lng survive mapping`() {
    val dto = ShopDto(id="1", name="x", lat=36.7, lng=3.2)
    val s = dto.toDomain()
    assertEquals(36.7, s.lat!!, 0.0)
    assertEquals(3.2, s.lng!!, 0.0)
    assertTrue(s.hasLocation)
}
```

- [ ] **Step 2: شغّل الاختبار** — FAIL.

- [ ] **Step 3: عدّل `Shop.kt`**

```kotlin
data class Shop(
    val id: String,
    val name: String,
    val category: String?,
    val phone: String?,
    val whatsapp: String?,
    val isVerified: Boolean,
    val shopNumber: String?,
    val lat: Double? = null,
    val lng: Double? = null,
    val descriptionAr: String? = null,
    val descriptionFr: String? = null,
    val imagePath: String? = null,
    val tags: List<String> = emptyList(),
) {
    val hasPhone: Boolean get() = !phone.isNullOrBlank()
    val hasLocation: Boolean get() = lat != null && lng != null
}
```

- [ ] **Step 4: عدّل `ShopDto.toDomain()` في `MarketRepository`** لتمرير `lat/lng/description/image/tags`. أضف في نفس الخطوة الأعمدة إلى SQL حتى لا تُقرأ حقول غير موجودة:

```sql
alter table public.shops
  add column if not exists description_ar text,
  add column if not exists description_fr text,
  add column if not exists image_path text,
  add column if not exists tags text[] not null default '{}';
-- `category` موجود بالفعل في shops؛ لا تُعد إضافته.
update public.shops set image_path = null where image_path is not null and image_path = '';
```

- [ ] **Step 5: شغّل الاختبار** — PASS.

- [ ] **Step 6: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(shops): keep coordinates in domain model" && git push
```

### Task 2: صفحة المحل + الاتجاهات

**Files:**
- Create: `app/src/main/java/dz/sntp/market/ui/ShopDetailScreen.kt`
- Modify: `app/src/main/java/dz/sntp/market/ui/ShopsSection.kt`
- Modify: `app/src/main/java/dz/sntp/market/ui/MainScreen.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/res/values-fr/strings.xml`
- Test: `app/src/test/java/dz/sntp/market/ui/ShopDirectionsTest.kt`

**Interfaces:**
- Consumes: `Shop.hasLocation`, `Shop.lat/lng`, `LocalUriHandler`.
- Produces: `fun geoUri(shop: Shop): String?`, `ShopDetailScreen(shop, onBack)`.

- [ ] **Step 1: اكتب اختباراً فاشلاً**

```kotlin
@Test
fun `geo uri uses latin digits and encoded label`() {
    val s = Shop(id="1", name="محل SNTP", category=null, phone=null, whatsapp=null,
        isVerified=false, shopNumber=null, lat=36.724663, lng=3.222052)
    assertEquals("geo:36.724663,3.222052?q=36.724663,3.222052(%D9%85%D8%AD%D9%84%20SNTP)", geoUri(s))
}
```

- [ ] **Step 2: شغّل** — FAIL.

- [ ] **Step 3: نفّذ**

```kotlin
fun geoUri(shop: Shop): String? {
    val la = shop.lat ?: return null
    val lo = shop.lng ?: return null
    val label = java.net.URLEncoder.encode(shop.name, "UTF-8").replace("+", "%20")
    return "geo:$la,$lo?q=$la,$lo($label)"
}
```

```kotlin
@Composable
fun ShopDetailScreen(shop: Shop, onBack: () -> Unit) {
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
        Text(shop.name, style = MaterialTheme.typography.headlineSmall)
        shop.category?.let { Text(it) }
        if (shop.hasLocation) {
            TextButton(onClick = {
                runCatching { uri.openUri(geoUri(shop)!!) }.onFailure {
                    val osm = "https://www.openstreetmap.org/?mlat=${shop.lat}&mlon=${shop.lng}#map=17/${shop.lat}/${shop.lng}"
                    runCatching { uri.openUri(osm) }
                }
            }) { Text(stringResource(R.string.shop_directions)) }
        }
        // phone / whatsapp / description as before
    }
}
```

- [ ] **Step 4: أضف النصوص**

AR: `<string name="shop_directions">الاتجاهات</string>`, `<string name="back">رجوع</string>`
FR: `<string name="shop_directions">Itinéraire</string>`, `<string name="back">Retour</string>`

- [ ] **Step 5: اربط في `ShopsSection`**: كل عنصر في القائمة يصبح قابلاً للنقر لفتح `ShopDetailScreen` عبر `showDetail` state في `MainScreen`.

- [ ] **Step 6: شغّل الاختبار + CI + commit**

```bash
gh workflow run android.yml
gh run list --limit 1 --json databaseId,conclusion,status
git add . && git commit -m "feat(shops): detail page with geo directions" && git push
```

### Task 3: إضافة محل + ادعاء ملكية

**Files:**
- Modify: `supabase/schema.sql`
- Create: `supabase/functions/submit-shop/index.ts`
- Create: `app/src/main/java/dz/sntp/market/ui/AddShopScreen.kt`
- Modify: `app/src/main/java/dz/sntp/market/ui/ShopsSection.kt`
- Test: `app/src/test/java/dz/sntp/market/ui/AddShopValidationTest.kt`

**Interfaces:**
- Consumes: `AuthManager.bearer()`, `marketRepository.marketSlug`, `profiles.user_id`.
- Produces: `shop_claims` table, `POST /submit-shop`, `validateShopInput(name, lat, lng, phone): String?`.

- [ ] **Step 1: SQL**

```sql
create table if not exists public.shop_claims (
    id bigserial primary key,
    shop_id text references public.shops(id) on delete cascade,
    market_slug text not null references public.markets(slug) on delete cascade,
    user_id uuid not null references auth.users(id) on delete cascade,
    name text,
    category text,
    phone text,
    whatsapp text,
    shop_number text,
    description text,
    image_path text,
    lat double precision,
    lng double precision,
    status text not null default 'pending' check (status in ('pending','approved','rejected')),
    review_note text,
    created_at timestamptz not null default now(),
    reviewed_at timestamptz,
    reviewed_by uuid
);
alter table public.shop_claims enable row level security;
drop policy if exists read_own_claims on public.shop_claims;
create policy read_own_claims on public.shop_claims for select using (user_id = auth.uid());
```

- [ ] **Step 2: Edge Function** — يستدعي نفس `verifyIntegrity(nonce, token, hash, userId, db)` من `01-foundation-identity.md` Task 4؛ لا يكتب مباشرة إلى `shops`، بل إلى `shop_claims` فقط.

```ts
import { verifyIntegrity } from "../_shared/integrity.ts";

Deno.serve(async (req) => {
  const jwt = (req.headers.get("authorization") ?? "").replace("Bearer ", "");
  const body = await req.json();
  const db = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
  const { data: { user } } = await db.auth.getUser(jwt);
  if (!user) return json(401, "auth required");
  const hash = `submit_shop:${body.market}:${body.nonce}`;
  if (!body.nonce || !(await verifyIntegrity(body.nonce, body.integrity_token, hash, user.id, db)))
    return json(403, "integrity failed");
  if (!body.name?.trim() || body.name.length > 120) return json(400, "bad name");
  if (body.lat != null && (Math.abs(body.lat) > 90 || Math.abs(body.lng) > 180)) return json(400, "bad coords");
  await db.from("shop_claims").insert({
    user_id: user.id,
    market_slug: body.market,
    shop_id: body.shopId ?? null,
    name: body.name.trim(),
    category: body.category ?? null,
    phone: body.phone ?? null,
    whatsapp: body.whatsapp ?? null,
    shop_number: body.shopNumber ?? null,
    description: body.description ?? null,
    image_path: body.imagePath ?? null,
    lat: body.lat ?? null,
    lng: body.lng ?? null,
  });
  return json(200, "pending review");
});
```

- [ ] **Step 3: تحقق العميل**

```kotlin
fun validateShopInput(name: String, lat: Double?, lng: Double?, phone: String?): String? = when {
    name.isBlank() || name.length > 120 -> "invalid_name"
    (lat == null) != (lng == null) -> "incomplete_location"
    lat != null && (lat !in -90.0..90.0 || lng!! !in -180.0..180.0) -> "bad_location"
    phone != null && phone.length > 32 -> "bad_phone"
    else -> null
}
```

- [ ] **Step 4: واجهة `AddShopScreen`** بنفس نمط `OutlinedTextField` المستخدم في `SettingsSection`، وتختار الموقع عبر زر «استخدم موقعي» (من `VoteRepository.currentLocation`) أو إدخال يدوي.

- [ ] **Step 5: رسالة نجاح** «قيد المراجعة» ولا يظهر المحل في القائمة.

- [ ] **Step 6: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(shops): submit and claim with moderation queue" && git push
```

### Task 4: رفع الصور بلا EXIF

**Files:**
- Create: `app/src/main/java/dz/sntp/market/data/media/ImageCompressor.kt`
- Modify: `supabase/functions/submit-shop/index.ts`
- Test: `app/src/test/java/dz/sntp/market/data/media/ImageCompressorTest.kt`

- [ ] **Step 1: اكتب اختباراً فاشلاً** يتحقق أن دالة `stripExif` تُزيل `Exif` من Bitmap قبل التشفير (اختبار وحدة مع fake metadata).

- [ ] **Step 2: نفّذ**

```kotlin
object ImageCompressor {
    fun prepare(bytes: ByteArray): ByteArray {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val scaled = if (bmp.width > 1200) {
            val h = bmp.height * 1200 / bmp.width
            Bitmap.createScaledBitmap(bmp, 1200, h, true)
        } else bmp
        val out = java.io.ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.WEBP, 82, out)
        return out.toByteArray() // WEBP لا يحمل EXIF
    }
}
```

- [ ] **Step 3: أضف سياسة Storage**

```sql
insert into storage.buckets (id, name, public) values ('shop-images','shop-images',true)
on conflict (id) do nothing;
-- لا سياسة رفع للعميل؛ الرفع عبر Edge service role فقط
```

- [ ] **Step 4: CI + commit**

```bash
gh workflow run android.yml
git add . && git commit -m "feat(media): exif-free webp uploads" && git push
```

## بوابة الخروج من Phase 1

- [ ] `Shop.hasLocation` صحيحة بعد التحويل.
- [ ] زر الاتجاهات يفتح `geo:` ويعمل fallback إلى OSM.
- [ ] المحل الجديد يبقى مخفياً حتى الموافقة.
- [ ] لا EXIF في الصور المرفوعة.
- [ ] كل الكتابة تمر عبر `marketSlug` لا ثابت.
- [ ] AR/FR متطابقتان.
