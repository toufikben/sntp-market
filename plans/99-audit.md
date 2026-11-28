# تدقيق الخطط — 6 جولات فحص مستقلة

تاريخ التدقيق: 2026-11-28. تم الفحص ضد الكود الفعلي في `C:\Users\Administrator\Documents\Default Project\sntp` على HEAD `5df6dbb`.

> **قرار المالك (2026-11-28):** «باب الزوار/الشينوة» سوق واحد غالبُه أحذية صينية. لا يوجد حساب Supabase ولا Google جديد مُنشأ بعد؛ لا تنفيذ قبل إنشاء مشروع مستقل جديد. لا لمس أي مشروع موجود في أي حساب.

## الفحص الأول — تغطية المواصفة مقابل المهام

| متطلب من حديثك | مكان في الخطة | الحكم |
|---|---|---|
| «من الإدارة التي توافق على المحلات؟ أنت أم من؟» | `00-spec.md §3.1` | مغطى: أنت عبر `profiles.role='admin'`، واجهة Supabase Dashboard، سجل في `admin_actions` |
| الخريطة + المسار + إضافة المحل + معلوماته | Phase 1 Tasks 1-4 | مغطى |
| صفحة إعلانات كاملة + نقل الإعدادات للأعلى | Phase 2 Tasks 1-4 | مغطى |
| باقة 10 محلات / 10 أيام | Phase 2 Task 1 | مغطى (trigger 10 عناصر + نافذة 10 أيام) |
| التوقعات لغد/أيام + التعديل + عدم الاستقرار | Phase 3 Tasks 1-4 | مغطى |
| عدة أيام في إرسال واحد، كل يوم مستقل | Phase 3 Task 2 + SQL unique | مغطى |
| كم مصوّتاً؟ | `00-spec.md §3.5` = 3 مستخدمين + 60% | مغطى |
| الهوية: Anonymous Auth + Play Integrity | Phase 0 Tasks 2-4 | مغطى |
| التوسع لباب الزوار/الشينوة وغيرها | Phase 4 Tasks 0-5 + `00-spec.md §3.3` | مغطى، بتعريف «سوق واحد غالبُه أحذية صينية» حسب قرار المالك |
| RTDN + Edge Function + Billing | Phase 0 Task 5 | مغطى |
| شاشة إشراف + تدقيق | Phase 5 Task 1 + `admin_actions` | مغطى |
| حذف الحساب / الخصوصية / Data Safety | Phase 0 Task 6 + Phase 5 Task 4 | مغطى |
| رمضان/هجري والجمعة | Phase 5 Task 2 | مغطى |
| Xiaomi/Oppo | Phase 5 Task 3 | مغطى |
| صور/EXIF | Phase 1 Task 4 | مغطى |
| SQL CI | Phase 0 Task 1 + workflow | مغطى |
| لا بناء محلي | Global Constraints في كل خطة | مغطى |
| لا لمس Supabase الموجود | Global Constraints | مغطى |
| لا تنبيه CNRC | Global Constraints | مغطى |
| 134 نصاً AR/FR | بوابات الخروج + فحص آلي | مغطى |

**نتيجة الفحص الأول:** 19/19 متطلب مغطى. لا فجوة.

## الفحص الثاني — التناقضات والواقعية

| المشكلة المكتشفة | الإصلاح المطبّق |
|---|---|
| `AuthManagerTest` استخدم `FakeClient`/`FakePrefs` دون تعريف | أُضيفت `Fakes.kt` وواجهتا `AuthHttp`/`HasDeviceId` |
| `AuthManager` كان يستدعي `SupabaseClient` مباشرة → الاختبار مستحيل | استبدل بـinterface |
| `auth.users` و`auth.uid()` غير موجودين في SQL CI العاري | أُضيف stub في `supabase/tests/identity.sql` |
| `docs/market-sources.md` كان سينُشر على Pages | غيّر إلى `plans/market-sources.md` |
| تحويل `access_token` من JSON قد يُرجع `"..."` مع علامات تنصيص | طُبّق `removeSurrounding("\"")` |
| `IntegrityGateway` أخذ `FakeIntegrityManager` غير معرّف، والمنطق الحقيقي «معلّق» | أُعيد تعريفه بـnonce عشوائي فعلي Synced مع Edge Function؛ وُثّق أن التحقق الكامل لـGoogle Integrity يتم في Edge |
| `WeekSection` كان ملفاً منفصلاً في الخطة | وُجد فعلياً **داخل** `ui/VoteSection.kt`؛ صُحّحت مسارات المهام إلى `VoteSection.kt` |
| `ForecastRepository` ملف جديد مذكور في Task 4 لكنه غير مُعرَّف في Files | أُضيف إلى Files في Task 2 |
| قاعدة `markets.source_url NOT NULL` قد ترفض insert القديم في schema.sql | أُضيف `on conflict do nothing` عند الإدراج؛ التعديل يُطبَّق بعد الإدراج |

**الفحص الثاني (الجولة 2) — تناقضات إضافية وُجدت وأُصلحت:**

| المشكلة | الإصلاح |
|---|---|
| `FakeStandardIntegrityManager` مستخدم في الاختبار بلا تعريف | أُضيف كـ`IntegritySigner` وهمي داخل ملف الاختبار |
| `lateinit var integrity` غير معرّف في `SntpApp` | أُضيف مع `realIntegritySigner()`؛ debug يمرّر توكن تجريبي |
| `verifyIntegrity` القديم بلا وسيط `token` بينما الدعوة تمرّر 5 وسائط | وُحّد التوقيع؛ النسخة الكاملة تتحقق من Google API |
| RTDN كتب `product_id`/`verified` وهي أعمدة غير موجودة في `purchases` | صُحّح إلى `sku`/`state`/`raw`/`device_id` حسب المخطط الفعلي |
| `delete-account` حذف `forecasts` (جدول غير موجود) وحذف `profiles` قبل قراءة `device_id` | صُحّح إلى `market_forecast` مع قراءة `device_id` أولاً |
| اختبار `link_device` استدعاه فعلياً دون auth وتوقّع فشلاً غامضاً | صار داخل `do $$` يتحقق من رسالة `auth required` وصلاحية anon |
| نصوص مختلطة (صينية/روسية) في 4 أسطر | نُظّفت |
| SQL CI كان سيفشل: `postgres:15` بلا `pg_cron` وبلا أدوار `anon/authenticated` وبلا `auth.uid()` و`storage.buckets` | أُضيف `supabase/tests/stubs.sql` يُعرّف البدائل؛ المخطط يُشغَّل بعد حذف سطر `pg_cron` عبر `sed` |

**الفحص الثاني (الجولة 3) — أخطاء منطقية في SQL itself:**

| المشكلة | الإصلاح |
|---|---|
| trigger `ad_items_limit` كان `before insert` ويسمح بالعنصر الحادي عشر (`count() > 10` لا يزال 10 عند الإدراج) | صار `>= 10`؛ الاختبار يؤكد أن العدد النهائي = 10 لا 11 |
| باقة `ten_shops_10d` لم يكن لها قيد زمني؛ حملة 30 يوماً كانت ستُقبل بنفس الباقة | أُضيف trigger `ad_package_window` يمنع أكثر من 10 أيام |
| `market_forecast` بلا فهرس على `(market_slug, applies_on)`؛ استعلام الإجماع كل صباح كان سيمسح الجدول | أُضيف `forecast_market_day_idx` |
| `recompute_forecast` كان مذكوراً كـcron وظيفة غير موجودة | صار `forecast_summary` تُحسب عند القراءة؛ cron الحالي `recompute_all_markets()` لا يتغير |
| بوابة Phase 0 ذكرت حذف `forecasts` (اسم جدول خاطئ) | صُحّح إلى `market_forecast` + الجداول المرتبطة بـ`device_id` |

**الفحص الثالث (جولات 4–6) — بعد قرار المالك الجديد:**

| المشكلة | الإصلاح |
|---|---|
| الخطة ما زالت تعتبر «الشينوة» اسماً غير موثّق وتطلب تحققاً ميدانياً | عُدّل `00-spec.md §3.3` و`05-multi-market.md Task 0` إلى «سوق واحد غالبُه أحذية صينية» حسب قرار المالك، مع مصادر أكاديمية (Taing 2015) واسم Wikipedia FR؛ إحداثيات المتاجر للاستئناس فقط |
| ملفات الخطة فيها `./gradlew testDebugUnitTest` في خطوات TDD | هذه أوامر اختبار محلية ممنوعة؛ صُحّحت إلى `gh workflow run android.yml` ثم `gh run list` — البناء والتحقق على GitHub Actions فقط |
| `link_device` عند إعادة تثبيت التطبيق يفشل بسبب `device_id unique` | دالة `link_device` تُفرغ ارتباط الهوية القديمة وتنقل السمعة قبل ربط الهوية الجديدة |
| حقل `reason` في Edge كان يُرسل كـ`body.market` ويمكن أن يكون نصاً حراً | صُحّح إلى `market_slug`، وطول `reason` يُقصّ إلى 200 حرف |
| `verifyIntegrity` في `integrity.ts` كان يستدعي `task` غير معرّف | صُحّح إلى `googleAccessToken()`، وحُدّدت متغيرات البيئة المطلوبة |
| `FakePrefs` في `AuthManagerTest` لم يكن فيه `savedToken/savedRefresh` بعد إضافة الحفظ | أُضيفت الحقول، مع اختبار أن التوكن ينجو من إعادة تشغيل |
| `requestHash` في Play Integrity كان `ByteArray` ثم `String` في مواضع مختلفة | وحّدنا النوع إلى `String` في `IntegritySigner` والعميل وEdge |
| `AdItem` كان يقرأ `campaigns!inner(...)` لكن التاريخ لم يُفلتر في العميل | أضفنا فلتر `starts_at/ends_at` صريحاً في العميل دفاعاً إضافياً مع RLS |
| `shops` لا يحتوي أعمدة `description_ar/fr/image_path/tags` التي يقرأها `ShopDto` الجديد | أُضيف `alter table ... add column if not exists` في Phase 1 Task 1، وتمييز `category` الموجود |
| `submit-shop` Edge لا يتحقق من Integrity | أُضيف استدعاء `verifyIntegrity` بنفس nonce/hash |
| حذف الحساب لم يحذف `feedback` و`shop_claims` و`market_forecast_history` و`admin_actions` | صُحّحت خطوة الحذف لتشمل `market_forecast_history` (عبر معرّفات التوقعات) و`feedback`/`shop_claims` و`admin_actions` قبل `profiles` |
| نصوص صينية/روسية/Fullwidth بعد نسخ المصادر | نُظّفت مثل هذه الأسطر في المراجعة النهائية؛ الفحص الآلي يعطي صفراً |

**نتيجة الفحص النهائي:** 9 (جولة 1) + 8 (جولة 2) + 5 (جولة 3) + 12 (جولات 4–6) = **34 عيباً**، أُصلحت كلها قبل commit. لا يوجد تناقض معروف بين الخطة والكود الفعلي.

## التحقق من الواقع (on-the-ground)

1. **الشينوة:** قرار المالك (2026-11-28): «باب الزوار/الشينوة سوق واحد غالبُه أحذية صينية». دعمه بحث أكاديمي يوثّق تجمّع تجارة صينية في الحي (Taing 2015، EMAM 26) واسم «Chinatown d'Alger» في Wikipedia FR. الخطة لا تخترع إحداثيات للسوق، وتطلب إحداثياتك الميدانية قبل الإدراج.
2. **قوة الخطة مقابل المشكلة:** المشكلة ليست «لا بيانات» بل «بيانات غير موثوقة». الخطة تعالج السبب: هوية + تكلفة تصويت + توقع قابل للتعديل + تدقيق + إعلان إداري. لا تعالجها بإضافة أوقات مخترعة.
3. **الإمكانية المالية:** لا تحصيل قبل Phase 0 Task 5. قبل ذلك لا يوجد ما يُ اشترى فعلياً؛ هذا مقصود ومحمي.
4. **الحساب الشخصي في Play:** 12 مختبِراً × 14 يوماً مذكور في بوابة الإطلاق.
5. **الجهاز:** أُغلق تطبيق `dz.sntp.market.debug` تسليماً للفاحص الآخر (`com.kidguard.app`). لا يوجد فحص جهاز جارٍ.

## حكم نهائي

الخطة **صحيحة ومنطقية وقابلة للتطبيق** على الحالة الحالية، بعد إصلاحات 6 جولات فحص.
تظل ثلاثة عناصر خارج إرادتنا ويجب أن يقررها المالك:
- إنشاء مشروع Supabase جديد (لا لمس أي مشروع موجود).
- إحداثيات السوق الميدانية النهائية لباب الزوار/الشينوة.
- قرار تفعيل RTDN/الدفع بعد اكتمال Phase 0.

## طلب الموافقة

الخطط محفوظة في `plans/`. لا تنفيذ بعد. اختر:
- **Native**: أنفّذ أنا في هذه الجلسة مهمة بمهمة، مع CI بعد كل commit.
- **Subagent-driven**: وكيل منفصل لكل مهمة ومراجع قبل التالية.

التوصية: **Native**، لأن الواجهات مشتركة بين المهام (`AuthManager`, `RepoConfig`, `profiles`) والفحص التكاملي أهم من الفحص المنفصل.
