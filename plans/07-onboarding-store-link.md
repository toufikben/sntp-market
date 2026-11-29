# 07 — صفحات البداية + رابط المتجر + تشغيل الخدمات

> تُكتب قبل التنفيذ، كما تشترط `plans/README.md`. آخر ملف خطة، ويُضاف بعد `06-trust-launch.md` وقبل أي تعديل كودي.

## 1. الهدف

ثلاثة أشياء طلبها المستخدم صراحةً:

1. **صفحات بداية** تشرح التطبيق باختصار عند أول فتح (سوق سانتيبي → إجماع التجار → سوق باب الزوار) بالعربية والفرنسية، مع RTL، وتُعرض مرة واحدة ثم تُخزّن في `Prefs`.
2. **بطاقة المتجر في الإعدادات**: رابط التطبيق القابل للنسخ + صورة QR + زر فتح، دون تبعية QR وقت التشغيل (مولّد محلياً وملف vector في `res/drawable`).
3. **خدمات خارجية**: Supabase جديد (تم فعلياً)، ثم Google Cloud / Play Integrity / RTDN / منتجات الفوترة — ما يمكن أتمتته يُ automatisé، وما يحتاج حساب/دفع/موافقة بشرية يُوثّق كبوابة.

## 2. Supabase (تم)

| العنصر | القيمة |
|---|---|
| منظمة جديدة | `SNTP Market` (Free) على حساب `www.toufik.bendjeddah@gmail.com` — لم تُمسّ المشاريع القديمة |
| مشروع جديد | `sntp-market` / ref `achhfcaxesujgglcjqdk` / `eu-west-1` |
| المخطط | `supabase/schema.sql` مُطبّق عبر Management API (بعد تفعيل `pg_cron`) → 24 جدولاً، 2 سوق، 7 محلات، 14 صف جدول، 3 cron jobs، bucket `shop-images` |
| المصادقة | Anonymous Auth مفعّل (`external_anonymous_users_enabled=true`)؛ إغلاق الاشتراك العادي (`external_email_enabled=false`) مع إبقاء `disable_signup=false` لأن Supabase يرفض Anonymous عند إغلاقه |
| تحقق | تسجيل anonymous حقيقي نجح (HTTP 200 + access_token) |
| الأسرار | `SUPABASE_URL`، `SUPABASE_ANON_KEY`، `SUPABASE_SERVICE_ROLE_KEY` تُضاف إلى GitHub Secrets |

## 3. التطبيق — التفاصيل

### 3.1 صفحات البداية

- ملف جديد `ui/Onboarding.kt`: `OnboardingScreen(pages, onDone)` بثلاث صفحات، `HorizontalPager`؟ لا — لتفادي تبعية `accompanist` نستخدم `AnimatedContent` أو ببساطة `Column` مع زر «التالي» و`indicator`؛ الأبسط والأمتن: صفحة واحدة متغيرة `page: Int` مع زرين (التالي/ابدأ).
- النصوص في `values/strings.xml` و`values-fr/strings.xml` فقط (لا `values-en` جديد؛ الإعدادات的语言 AR/FR).
- مفتاح جديد `ONBOARDED` في `Prefs`، و`UiState.onboarded: Boolean` و`vm.markOnboarded()`.
- `MainScreen` يعرض `OnboardingScreen` قبل `MainContent` عندما `!ui.onboarded`.
- لا إعلانات، لا CNRC/18-05، لا Google Maps.

### 3.2 بطاقة المتجر

- ملف جديد `ui/StoreLinkCard.kt` مع `PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=dz.sntp.market"`.
- أُضيفت إلى `SettingsSection` بعد قسم الخصوصية.
- QR: مولّد محلياً من الرابط باستخدام مكتبة `qrcode` في بايثون → `vector_drawable`؟ الأبسط: ملف PNG عالي الدقة في `res/drawable-nodpi/store_qr.png` مولّد offline؛ لا يحتاج dependency وقت التشغيل. (خطة سابقة في مشروع آخر استخدمت vector؛ هنا PNG مقبول ويبقى حاداً بكثافة كافية 1024px).
- البطاقة: عنوان، وصف، صورة QR، زر «نسخ الرابط» (يستخدم `ClipboardManager` + `Toast`)، زر «فتح المتجر» (`ACTION_VIEW`). كل النصوص AR/FR.

## 4. Google Cloud / Play

### 4.1 ما يُنجز آلياً

- إضافة أسرار Supabase الثلاثة إلى `gh secret set`.
- إضافة أسرار Google/Play إلى `gh secret set` فور توفّرها من المستخدم.

### 4.2 بوابات بشرية (لا يمكن تجاوزها)

| البوابة | السبب |
|---|---|
| Google Cloud Project + رقم المشروع | إنشاء مشروع يتطلب حساب Google مسجّل ودفعاً محتملاً |
| تفعيل Play Integrity API | يتطلب موافقة في Google Cloud Console |
|/service account + Play Console API access | يتطلب Play Console + موافقة ربط Cloud project |
| منتجات الفوترة (SKU) + RTDN topic | تتطلب إنشاء في Play Console + Cloud Pub/Sub |
| 12 مختبِر × 14 يوماً | اختبار مغلق حقيقي |
| رفع AAB موقّع + مراجعة Play + إطلاق 10% ثم 100% |不可逆 actions |

لا تحصيل ولا منح Pro قبل `RTDN` + تحقق الخادم (`verify-purchase`).

## 5. التسلسل والدليل

1. كتابة هذه الخطة + commit.
2. تعديلات Kotlin/XML + الدوال الجديدة + اختبارات وحدة إن أمكن.
3. `gh workflow run android.yml` → انتظار نتيجة CI.
4. تحديث `plans/99-audit.md` بالعيوب الجديدة إن وُجدت.
5. بعد الفحص المحلي الكلي → رفع internal test (بوابة بشرية).

## 6. الحكم

هذه الخطة تغلق طلب المستخدم الحالي: صفحات البداية، رابط المتجر، Supabase، وتهيئة ما يمكن من خدمات Google/Play مع تسجيل ما لا يمكن أتمتته صراحةً.
