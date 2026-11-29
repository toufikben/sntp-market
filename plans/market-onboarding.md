# إضافة سوق جديد بلا إصدار جديد

1. أدخل صفاً في `public.markets`: `slug`, `name_ar`, `name_fr`, `area_ar/area_fr`, `lat`, `lng`, `vote_radius_m`, `far_radius_m`. الإحداثيات يجب أن يكون لها مصدر في `plans/market-sources.md`؛ لا تُخترع.
2. أدخل 7 صفوف في `market_schedule`. القيم `null` تعني «غير معروف»، لا تخميناً.
3. أدخل صفوف `shops` بمصادرها. `claim` يمر دائماً عبر `shop_claims` ومراجعة إدارية؛ لا `active=true` مباشرة.
4. شغّل `recompute_market_state(slug)` مرة للتهيئة.
5. تحقق من RLS والمنح: القراءة العامة، والكتابة عبر Edge functions فقط.
6. راجع أن الويدجج والإشعار يقرآن `prefs.selected_market` ولا يخلطان الحالة بين الأسواق.
