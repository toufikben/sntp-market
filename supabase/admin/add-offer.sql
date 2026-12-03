-- ============================================================================
--  إضافة عرض «VIP» إلى تبويب العروض.
--
--  يُشغَّل من Supabase → SQL Editor (صلاحية service role)، أو بـ psql.
--  الخطوات: 1) ارفع الصورة (أدناه) 2) عدّل القيم بين << >> 3) نفّذ.
--  الحملة تُنشأ غير مفعّلة، ثم تُفعّل في الخطوة الأخيرة بعد تأكيد الدفع.
-- ============================================================================

-- 1) ارفع الصورة إلى bucket «shop-images» (public read) من لوحة Supabase:
--    Storage → shop-images → New folder «offers» → Upload
--    الاسم المقترح: offers/2026-12/nom-boutique.webp
--    من الطرفية:
--      curl -X POST "$SUPABASE_URL/storage/v1/object/shop-images/offers/2026-12/promo.webp" \
--        -H "Authorization: Bearer $SUPABASE_SERVICE_ROLE_KEY" \
--        -H "Content-Type: image/webp" --data-binary @promo.webp
--    ثم استعمل المسار نفسه في image_path (بلا شرطة أولى ولا رابط كامل).
--    WebP أفضل حجماً؛ JPG/PNG يعملان أيضاً، وCoil في التطبيق يقرأ الثلاثة.

-- 2) أنشئ الحملة والعنصر (معاملة واحدة: لا يبقى عنصر بلا حملة).
begin;

with campaign as (
    insert into public.ad_campaigns
        (market_slug, advertiser_name, package, starts_at, ends_at, active, payment_ref)
    values
        ('sntp-el-hamiz',            -- <<market_slug>>
         'مؤسسة النور',               -- <<advertiser_name>> (يظهر للإدارة فقط)
         'ten_shops_10d',
         now(),
         now() + interval '10 days', -- الباقة ten_shops_10d لا تتجاوز 10 أيام
         false,                      -- لا تُفعّل قبل الدفع
         '<<receipt / CCP ref>>')
    returning id
)
insert into public.ad_items
    (campaign_id, shop_id, title, description, image_path,
     phone, whatsapp, url, lat, lng, sort_order)
select id,
       null,                          -- <<shop_id>> إن كان العرض لمحل موجود
       'تخفيض 20% على الأحذية',        -- <<title>>
       'كل يوم حتى 18:00 — الكمية محدودة.', -- <<description>> أو null
       'offers/2026-12/promo.webp',   -- <<image_path>> أو null
       '0777776668',                  -- <<phone>> أو null
       '213777766681',                -- <<whatsapp>> بصيغة دولية بلا +
       null,                          -- <<url>> أو null
       null, null,                    -- <<lat>>, <<lng>> أو null
       0                              -- ترتيب الظهور داخل الحملة
from campaign;

commit;

-- 3) راجع النتيجة قبل النشر:
select c.id, c.advertiser_name, c.active, c.starts_at, c.ends_at, i.title, i.image_path
from public.ad_campaigns c
join public.ad_items i on i.campaign_id = c.id
order by c.id desc
limit 10;

-- 4) بعد تأكيد الدفع فقط:
-- update public.ad_campaigns set active = true where id = <<campaign id>>;

-- إيقاف مبكر (استرجاع أو شكوى):
-- update public.ad_campaigns set active = false, ends_at = least(ends_at, now())
-- where id = <<campaign id>>;

-- ملاحظات:
-- * RLS لا يسمح للمستخدم بالكتابة؛ القراءة فقط للحملات المفعلّة داخل نافذتها.
-- * الحد 10 عناصر لكل حملة يفرضه trigger ad_items_limit.
-- * لا حاجة لتحديث التطبيق: كل فتح أو زر «تحديث» يقرأ الجديد من القاعدة.
