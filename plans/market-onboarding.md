# إضافة سوق جديد بلا إصدار جديد

1. أدخل صفاً في `public.markets`: `slug`, `name_ar`, `name_fr`, `area_ar/area_fr`, `lat`, `lng`, `vote_radius_m`, `far_radius_m`. الإحداثيات يجب أن يكون لها مصدر في `plans/market-sources.md`؛ لا تُخترع.
2. أدخل 7 صفوف في `market_schedule`. القيم `null` تعني «غير معروف»، لا تخميناً.
3. أدخل صفوف `shops` بمصادرها. `claim` يمر دائماً عبر `shop_claims` ومراجعة إدارية؛ لا `active=true` مباشرة.
4. شغّل `recompute_market_state(slug)` مرة للتهيئة.
5. تحقق من RLS والمنح: القراءة العامة، والكتابة عبر Edge functions فقط.
6. راجع أن الويدجج والإشعار يقرآن `prefs.selected_market` ولا يخلطان الحالة بين الأسواق.

## مراجعة طلبات المحلات

الطلب لا ينشر شيئاً عند وصوله: يُكتب في `shop_claims` بحالة `pending` فقط. النشر يحدث بقرار واحد:

```sql
-- من Supabase SQL Editor (يعمل كمالك قاعدة البيانات، بلا JWT)
select public.review_shop_claim(42, 'approved', 'تحقق هاتفي');
select public.review_shop_claim(43, 'rejected', 'بيانات ناقصة');
```

- `approved` على طلب بلا `shop_id` ← ينشئ صفاً في `shops` بـ`active=true`. المعرّف `<slug>-claim-<id>`، فريد ولا يعتمد على اسم قد يتكرر.
- `approved` على طلب بـ`shop_id` ← يحدّث المحل القائم (`verified_owner=true`, ويملأ `phone`/`whatsapp`/`lat`/`lng`/`image_path` إن كانت فارغة). لا يُنشئ نسخة ثانية.
- `rejected` ← لا يمسّ `shops` إطلاقاً، ويحفظ `review_note`.
- كل قرار يُسجَّل في `admin_actions` بـ`actor` (أو `null` عند قرار من المحرر) و`payload` يحوي `claim_id` و`shop_id` والقيم القديمة.

القرار نهائي: إعادة المراجعة تُرفض بـ`22023`. تغيير قرار سابق يعني طلباً جديداً، لا تعديلاً صامتاً على سجل قديم.

## من يوافق

- من التطبيق: `profiles.role` بقيمة `reviewer` أو `admin` — الدالة تتحقق من `is_reviewer()`.
- من SQL Editor: جلسة المالك بلا هوية مستخدم. الشرطان معاً مطلوبان (`auth.uid() is null` و`session_user` مالك)، فلا يمر طلب تطبيق يحمل JWT، ولا يمر اتصال PostgREST الذي يتصل بـ`authenticator`.

## بعد الموافقة

- صورة المحل موجودة في bucket `shop-images` تحت `<slug>/<user_id>/<file>.webp`. الصورة تُرفع عبر `submit-shop` (base64 بعد إعادة ترميز WebP بلا EXIF)، ولا سياسة كتابة مباشرة للعميل.
- حذف الحساب يحذف صور المستخدم من الـbucket مع صفوفه (`delete-account`).
