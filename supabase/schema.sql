-- =============================================================================
--  SNTP — سوق سانتيبي · مخطط قاعدة البيانات
--  Supabase / Postgres 15+
--  شغّل هذا الملف مرة واحدة في SQL Editor.
-- =============================================================================

create extension if not exists "pgcrypto";
create extension if not exists "pg_cron";
-- Needed for the sponsors exclusion constraint below: an equality test on `slot`
-- (an int) has no gist operator class without this extension.
create extension if not exists "btree_gist";

-- -----------------------------------------------------------------------------
-- 1. الأسواق
-- -----------------------------------------------------------------------------
create table if not exists public.markets (
    id            text primary key,
    slug          text unique not null,
    name_ar       text not null,
    name_fr       text not null,
    area_ar       text,
    area_fr       text,
    lat           double precision not null,
    lng           double precision not null,
    timezone      text not null default 'Africa/Algiers',
    vote_radius_m double precision not null default 1200,
    far_radius_m  double precision not null default 5000,
    active        boolean not null default true,
    created_at    timestamptz not null default now()
);

insert into public.markets (id, slug, name_ar, name_fr, area_ar, area_fr, lat, lng)
values (
    'sntp-el-hamiz',
    'sntp-el-hamiz',
    'سوق سانتيبي SNTP',
    'Marché SNTP',
    'الحميز · الدار البيضاء · الجزائر العاصمة',
    'El Hamiz · Dar El Beïda · Alger',
    36.724663,
    3.222052
)
on conflict (id) do nothing;

-- Bab Ezzouar / Chinoua: one market, mostly Chinese shoes. Coordinates come
-- from three published shops in the same block; exact market hours need a
-- field visit and are deliberately left null in market_schedule below.
insert into public.markets (id, slug, name_ar, name_fr, area_ar, area_fr, lat, lng, vote_radius_m, far_radius_m)
values (
    'bab-ezzouar-chinese-shoes',
    'bab-ezzouar-chinese-shoes',
    'سوق الأحذية بالجملة باب الزوار (الشينوة)',
    'Marché de chaussures en gros de Bab Ezzouar (Chinoua)',
    'باب الزوار — حي Boukashi',
    'Bab Ezzouar — quartier Boukashi',
    36.7244,
    3.1751,
    900,
    4000
)
on conflict (id) do nothing;

-- -----------------------------------------------------------------------------
-- 2. الجدول الأسبوعي المعتاد
-- -----------------------------------------------------------------------------
create table if not exists public.market_schedule (
    market_slug text not null references public.markets(slug) on delete cascade,
    day         int  not null check (day between 1 and 7),   -- 1 = الاثنين … 7 = الأحد
    open        text,                                        -- 'HH24:MI' أو null = مغلق
    close       text,
    note_ar     text,
    note_fr     text,
    primary key (market_slug, day)
);

insert into public.market_schedule (market_slug, day, open, close, note_ar, note_fr) values
    ('sntp-el-hamiz', 1, null,  null,  'معتاد الإغلاق — بعض المحلات تفتح صباحاً', 'Fermeture habituelle — certains ouvrent le matin'),
    ('sntp-el-hamiz', 2, '07:00', '13:00', null, null),
    ('sntp-el-hamiz', 3, '06:00', '17:00', 'أكثر الأيام ازدحاماً', 'Jour le plus chargé'),
    ('sntp-el-hamiz', 4, '07:00', '12:00', 'التوقيت يتغيّر كثيراً', 'Horaire très variable'),
    ('sntp-el-hamiz', 5, null,  null,  'إغلاق شبه كامل', 'Fermeture quasi totale'),
    ('sntp-el-hamiz', 6, '06:00', '13:00', null, null),
    ('sntp-el-hamiz', 7, '06:00', '13:00', null, null)
on conflict (market_slug, day) do nothing;

-- No published timetable for Bab Ezzouar/Chinoua. Null hours mean "unknown",
-- never a guess: the shops found in the block are not the market's opening times.
insert into public.market_schedule (market_slug, day, open, close, note_ar, note_fr) values
    ('bab-ezzouar-chinese-shoes', 1, null, null, 'لا أوقات موثقة بعد', 'Horaires non documentés'),
    ('bab-ezzouar-chinese-shoes', 2, null, null, 'لا أوقات موثقة بعد', 'Horaires non documentés'),
    ('bab-ezzouar-chinese-shoes', 3, null, null, 'لا أوقات موثقة بعد', 'Horaires non documentés'),
    ('bab-ezzouar-chinese-shoes', 4, null, null, 'لا أوقات موثقة بعد', 'Horaires non documentés'),
    ('bab-ezzouar-chinese-shoes', 5, null, null, 'لا أوقات موثقة بعد', 'Horaires non documentés'),
    ('bab-ezzouar-chinese-shoes', 6, null, null, 'لا أوقات موثقة بعد', 'Horaires non documentés'),
    ('bab-ezzouar-chinese-shoes', 7, null, null, 'لا أوقات موثقة بعد', 'Horaires non documentés')
on conflict (market_slug, day) do nothing;

-- -----------------------------------------------------------------------------
-- 3. المحلات
-- -----------------------------------------------------------------------------
create table if not exists public.shops (
    id             text primary key,
    market_slug    text not null references public.markets(slug) on delete cascade,
    name           text not null,
    category       text,
    phone          text,
    whatsapp       text,
    shop_number    text,
    lat            double precision,
    lng            double precision,
    is_verified    boolean not null default false,   -- تحقّقنا من المعلومة
    verified_owner boolean not null default false,   -- المالك تبنّى المحل
    owner_device   text,
    claim_code     text,
    claim_verified boolean not null default false,
    active         boolean not null default true,
    created_at     timestamptz not null default now()
);

create index if not exists shops_market_idx on public.shops (market_slug) where active;

-- Detail-page fields. Added as alters so an existing project keeps its rows.
alter table public.shops
  add column if not exists description_ar text,
  add column if not exists description_fr text,
  add column if not exists image_path text,
  add column if not exists tags text[] not null default '{}';
update public.shops set image_path = null where image_path = '';

-- shop_number stays null: the P6GC+… codes in the public listings are Google
-- Plus Codes (short coordinates), not the numbering the market uses, and two of
-- them (P6GC+R, P6GC+Q) are truncated and do not resolve at all. Showing them as
-- a shop number would send a trader to a number no shop answers to.
insert into public.shops (id, market_slug, name, category, phone, whatsapp, shop_number) values
    ('sntp-001', 'sntp-el-hamiz', 'محلات SNTP للملابس الرجالية',            'ملابس رجالية', '+213658980632', '+213658980632', null),
    ('sntp-002', 'sntp-el-hamiz', 'بيع ملابس بالجملة عند السعيد',           'ملابس بالجملة', null,           null,            null),
    ('sntp-003', 'sntp-el-hamiz', 'SK 13 SNTP',                              'ملابس',        '+213777766681', '+213777766681', null),
    ('sntp-004', 'sntp-el-hamiz', 'Market Dz KK',                            'ملابس',        '+213772644553', '+213772644553', null),
    ('sntp-005', 'sntp-el-hamiz', 'Tamim SNTP',                              'ملابس',        '+213550142552', '+213550142552', null),
    ('sntp-006', 'sntp-el-hamiz', 'Ab Mode SNTP',                            'ملابس رجالية', null,           null,            null),
    ('sntp-007', 'sntp-el-hamiz', 'شلبي للتسوق — أقمصة وهدايا الحج والعمرة', 'أقمصة وهدايا', '+213552508621', '+213552508621', null)
on conflict (id) do nothing;

-- -----------------------------------------------------------------------------
-- 4. الأجهزة والسمعة
-- -----------------------------------------------------------------------------


-- -----------------------------------------------------------------------------
-- User reports: a trader can flag bad data; the row stays open until an admin
-- resolves it. The user can read his own reports but never edit their status.
-- -----------------------------------------------------------------------------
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
grant select on public.feedback to authenticated;

-- -----------------------------------------------------------------------------
-- Trader forecasts: one row per (market, day, user). A single vote never
-- confirms a week; each day is counted on its own.
-- -----------------------------------------------------------------------------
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

create index if not exists forecast_market_day_idx
    on public.market_forecast (market_slug, applies_on, updated_at desc);

create table if not exists public.market_forecast_history (
    id bigserial primary key,
    forecast_id bigint not null references public.market_forecast(id) on delete cascade,
    actor uuid references auth.users(id) on delete set null,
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
grant select on public.market_forecast to authenticated;
grant select on public.market_announcement to authenticated;

-- -----------------------------------------------------------------------------
-- Paid offers: moderator activates a campaign only after payment is confirmed.
-- No ad SDK, nothing on the status screen or in notifications.
-- -----------------------------------------------------------------------------
create table if not exists public.ad_campaigns (
    id bigserial primary key,
    market_slug text not null references public.markets(slug) on delete cascade,
    advertiser_id uuid references auth.users(id) on delete set null,
    advertiser_name text not null,
    package text not null default 'ten_shops_10d',
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    active boolean not null default false,
    -- VIP national reach: shown in every market, not only market_slug.
    nationwide boolean not null default false,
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
    if (select count(*) from public.ad_items where campaign_id = new.campaign_id) >= 10 then
        raise exception 'max 10 ad items';
    end if;
    return new;
end; $$;

drop trigger if exists ad_items_limit on public.ad_items;
create trigger ad_items_limit before insert on public.ad_items
for each row execute function public.ad_items_limit();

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
grant select on public.ad_campaigns to authenticated;
drop policy if exists read_live_items on public.ad_items;
create policy read_live_items on public.ad_items for select using (
    exists (select 1 from public.ad_campaigns c
            where c.id = campaign_id and c.active
              and c.starts_at <= now() and c.ends_at > now())
);
grant select on public.ad_items to authenticated;

-- -----------------------------------------------------------------------------
-- Shop submissions and ownership claims. Nothing here publishes directly:
-- a moderator approves in Dashboard and writes to `shops`.
-- -----------------------------------------------------------------------------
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
create policy read_own_claims on public.shop_claims
    for select using (user_id = auth.uid());
grant select on public.shop_claims to authenticated;

-- -----------------------------------------------------------------------------
-- Storage for shop photos. The bucket is public for *reading* (a shop front is
-- not private) but there is deliberately no insert policy for the anon or
-- authenticated role: uploads go through the `submit-shop` Edge function with the
-- service role, after the image has been re-encoded without EXIF. A client that
-- could write straight into the bucket could publish a photo, and the moderation
-- queue exists precisely so that nothing reaches a user unread.
-- -----------------------------------------------------------------------------
insert into storage.buckets (id, name, public)
values ('shop-images', 'shop-images', true)
on conflict (id) do nothing;

create table if not exists public.devices (
    device_id     text primary key,
    reputation    int  not null default 100,   -- 100 = عادي، 180 = موثوق جداً، 40 = مشكوك فيه
    votes_total   int  not null default 0,
    votes_agreed  int  not null default 0,     -- وافق الإجماع اللاحق
    votes_dissented int not null default 0,
    blocked       boolean not null default false,
    recovery_hash text,
    created_at    timestamptz not null default now(),
    last_seen     timestamptz not null default now()
);

-- -----------------------------------------------------------------------------
-- 5. التصويتات
-- -----------------------------------------------------------------------------
create table if not exists public.reports (
    id          bigserial primary key,
    market_slug text not null references public.markets(slug) on delete cascade,
    status      text not null check (status in ('open','closed')),
    opens_at    text,
    closes_at   text,
    reason      text,
    device_id   text not null,
    lat         double precision,
    lng         double precision,
    accuracy_m  double precision,
    client_time timestamptz,
    server_time timestamptz not null default now(),
    distance_m  double precision,
    weight      double precision,
    counted     boolean not null default true,
    -- Scored once, ever. Without this the same vote is rewarded again each time
    -- the state flips back (votes age out, the state returns to unknown, a new
    -- confirmation arrives) and a patient trader farms reputation for free.
    scored_at   timestamptz
);

create index if not exists reports_market_time_idx on public.reports (market_slug, server_time desc);
create index if not exists reports_device_idx on public.reports (device_id, server_time desc);

-- Re-running this file must not fail on a project that already ran an older
-- version: `create table if not exists` silently skips the new column, and every
-- function below would then break at runtime instead of here.
alter table public.reports add column if not exists scored_at timestamptz;

-- -----------------------------------------------------------------------------
-- 6. حالة السوق (الإجماع) + تجاوز الإدارة
-- -----------------------------------------------------------------------------
create table if not exists public.market_state (
    market_slug     text primary key references public.markets(slug) on delete cascade,
    status          text not null default 'unknown' check (status in ('open','closed','unknown')),
    opens_at        text,
    closes_at       text,
    reason_ar       text,
    reason_fr       text,
    confidence      double precision not null default 0,
    reporters_count int not null default 0,
    source          text not null default 'seed' check (source in ('admin','traders','seed')),
    -- Nullable on purpose: it means "no vote has ever been counted for this
    -- market". The client reads it to tell «لا بيانات اليوم» from «غير مؤكد», and
    -- a `default now()` stamped a row nobody had reported on as though evidence
    -- had just arrived, so the card claimed the traders had disagreed.
    updated_at      timestamptz
);

insert into public.market_state (market_slug) values ('sntp-el-hamiz')
on conflict (market_slug) do nothing;

-- Every market gets a state row, not only the one that shipped. A market added to
-- `markets` without this insert used to have nowhere for the consensus to land,
-- and the client read an empty set for it forever.
insert into public.market_state (market_slug)
select m.slug from public.markets m
on conflict (market_slug) do nothing;

-- Re-running this file must not fail on a project created by an older version,
-- where the column was `not null default now()`.
alter table public.market_state alter column updated_at drop not null;
alter table public.market_state alter column updated_at drop default;

-- And a project that already ran the old version carries a stamp it never earned.
-- Cleared only where the market has no counted report at all, so a market that was
-- reported earlier today and has since aged out of the consensus keeps its
-- evidence — that stamp is what stops the card from calling a reported day empty.
update public.market_state ms
   set updated_at = null
 where ms.updated_at is not null
   and not exists (
       select 1 from public.reports r
        where r.market_slug = ms.market_slug and r.counted
   );

create table if not exists public.market_override (
    market_slug text primary key references public.markets(slug) on delete cascade,
    status      text not null check (status in ('open','closed')),
    opens_at    text,
    closes_at   text,
    reason_ar   text,
    reason_fr   text,
    expires_at  timestamptz not null,
    set_by      text,
    updated_at  timestamptz not null default now()
);

-- -----------------------------------------------------------------------------
-- 7. سجل الأيام (للتقويم الشهري)
-- -----------------------------------------------------------------------------
create table if not exists public.state_history (
    market_slug text not null references public.markets(slug) on delete cascade,
    day         date not null,
    status      text not null,
    opens_at    text,
    closes_at   text,
    confidence  double precision,
    source      text,
    updated_at  timestamptz not null default now(),
    primary key (market_slug, day)
);

-- -----------------------------------------------------------------------------
-- 8. الاشتراكات والاستحقاقات
-- -----------------------------------------------------------------------------
create table if not exists public.products (
    sku        text primary key,
    tier       text not null check (tier in ('pro','boutique')),
    period     text not null check (period in ('monthly','yearly')),
    price_dzd  int not null,
    active     boolean not null default true
);

insert into public.products (sku, tier, period, price_dzd) values
    ('pro_monthly',     'pro',      'monthly', 1000),
    ('pro_yearly',      'pro',      'yearly',  9000),
    ('boutique_monthly','boutique', 'monthly', 2500)
on conflict (sku) do nothing;

create table if not exists public.purchases (
    id             bigserial primary key,
    device_id      text not null,
    sku            text not null,
    purchase_token text unique not null,
    order_id       text,
    state          text not null,             -- ACTIVE / GRACE / ON_HOLD / PAUSED / EXPIRED
    expires_at     timestamptz,
    raw            jsonb,
    created_at     timestamptz not null default now(),
    updated_at     timestamptz not null default now()
);

create table if not exists public.entitlements (
    device_id  text primary key,
    tier       text not null check (tier in ('free','pro','boutique')),
    source     text not null check (source in ('play','promo','admin')),
    expires_at timestamptz,
    updated_at timestamptz not null default now()
);

create table if not exists public.promo_grants (
    id         bigserial primary key,
    device_id  text not null unique,
    tier       text not null default 'pro',
    reason     text,
    granted_at timestamptz not null default now()
);

create table if not exists public.billing_events (
    id             bigserial primary key,
    purchase_token text,
    type           text,
    received_at    timestamptz not null default now(),
    payload        jsonb
);

-- -----------------------------------------------------------------------------
-- 9. الرعاة وسجل الإدارة
-- -----------------------------------------------------------------------------
create table if not exists public.sponsors (
    id         bigserial primary key,
    slot       int not null,
    name       text not null,
    phone      text,
    url        text,
    starts_at  timestamptz not null default now(),
    ends_at    timestamptz not null,
    active     boolean not null default true
);

-- A slot is sold as exclusive, and nothing enforced it. Two live rows in slot 1
-- both pass the read policy, and the app renders whichever comes back first
-- (`firstOrNull { it.slot == 1 }`), so a sponsor who paid for the only placement
-- in that slot is replaced — or shares it — with no warning and no refund. The
-- second row is also invisible to the person who sold it, because nothing in the
-- console flags the overlap.
--
-- Enforced in the database rather than in the admin tooling: the rows are written
-- from the SQL editor, from a script, or by hand, and every one of those paths has
-- to hit the same wall. `[]` makes the range closed at both ends, so a placement
-- that starts the exact second another one ends is still a conflict — the app
-- shows one row per slot, and the boundary second is not a meaningful exception.
--
-- `where (active)` on purpose: cancelling a placement and reselling the same slot
-- for the same dates is the ordinary case, and a constraint that counted the dead
-- row would make the second sale impossible.
-- Idempotent: this file is meant to be run more than once (it uses
-- `create table if not exists` and `drop ... if exists` throughout), and a bare
-- ADD CONSTRAINT would abort the whole script the second time.
do $$
begin
    if not exists (
        select 1 from pg_constraint where conname = 'sponsors_dates_ordered'
    ) then
        alter table public.sponsors
            add constraint sponsors_dates_ordered check (ends_at > starts_at);
    end if;
end $$;

do $$
begin
    if not exists (
        select 1 from pg_constraint where conname = 'sponsors_slot_no_overlap'
    ) then
        alter table public.sponsors
            add constraint sponsors_slot_no_overlap
            exclude using gist (
                slot with =,
                tstzrange(starts_at, ends_at, '[]') with &&
            ) where (active);
    end if;
end $$;

create table if not exists public.admin_actions (
    id         bigserial primary key,
    actor      text,
    action     text not null,
    market_slug text,
    payload    jsonb,
    created_at timestamptz not null default now()
);

-- -----------------------------------------------------------------------------
-- مراجعة طلبات المحلات.
--
-- بدون هذه الدالة كان الطلب يدخل الطابور ولا يخرج منه أبداً: `shop_claims` يُكتب
-- فقط، و`shops` لا يُكتب إلا من Dashboard. أي أن «الإضافة تحت المراجعة» كانت
-- وعداً بلا طريق تنفيذ. الدالة هنا هي الطريق: المراجع (reviewer أو admin) يوافق
-- أو يرفض، والموافقة وحدها هي التي تنشر.
--
-- `security definer` لأن RLS على `shops` تمنع الكتابة من التطبيق، و`is_reviewer()`
-- هي البوابة. كل قرار يُسجَّل في `admin_actions` بـactor وpayload، لأن الموافقة
-- على محل ليست حدثاً بلا شاهد.
-- -----------------------------------------------------------------------------
create or replace function public.review_shop_claim(
    p_claim_id bigint,
    p_decision text,
    p_note     text default null
) returns text
language plpgsql security definer set search_path = public as $$
declare
    c          public.shop_claims;
    v_device   text;
    v_shop_id  text;
    v_old      jsonb;
    v_system   boolean;
begin
    -- Two doors, one of them deliberate.
    --
    -- The documented way to moderate is the Supabase SQL Editor, which runs as
    -- `postgres` with no JWT at all: `is_reviewer()` is false there because there
    -- is no `auth.uid()`, so gating only on it would have left the queue with no
    -- usable executor while still looking implemented.
    --
    -- The system door therefore requires BOTH: no user identity on the request,
    -- and a session that is actually the database owner. Neither half is enough
    -- on its own — `session_user`, not `current_user`, because inside a security
    -- definer function `current_user` is this function's owner and would make
    -- every caller look like an owner. An app request always carries a JWT, so
    -- the first half already excludes it, and PostgREST connects as
    -- `authenticator`, which the second half excludes.
    --
    -- Every decision is written to `admin_actions` with the actor, so "who
    -- approved this" is answerable for a system approval too (actor null).
    v_system := auth.uid() is null and coalesce(
        (select rolsuper or rolbypassrls from pg_roles where rolname = session_user),
        false
    );
    if not (public.is_reviewer() or v_system) then
        raise exception 'not a reviewer' using errcode = '42501';
    end if;
    if p_decision not in ('approved','rejected') then
        raise exception 'bad decision %', p_decision using errcode = '22023';
    end if;

    select * into c from public.shop_claims where id = p_claim_id for update;
    if not found then
        raise exception 'no such claim' using errcode = 'P0002';
    end if;
    -- القرار نهائي: إعادة المراجعة تعني طلباً جديداً، لا تعديلاً صامتاً على قرار
    -- سابق. وإلا صار ممكناً نشر محل ثم إخفاؤه بلا أثر واضح في السجل.
    if c.status <> 'pending' then
        raise exception 'claim already %', c.status using errcode = '22023';
    end if;

    if p_decision = 'approved' then
        if c.shop_id is not null then
            -- ادعاء ملكية: نحدّث المحل القائم، ولا ننشئ نسخة ثانية منه.
            select to_jsonb(s) into v_old from public.shops s where s.id = c.shop_id;
            if v_old is null then
                raise exception 'claimed shop no longer exists' using errcode = 'P0002';
            end if;
            if (v_old->>'market_slug') <> c.market_slug then
                raise exception 'claim market does not match the shop' using errcode = '22023';
            end if;

            select p.device_id into v_device from public.profiles p where p.user_id = c.user_id;

            update public.shops s set
                verified_owner = true,
                owner_device   = coalesce(s.owner_device, v_device),
                phone          = coalesce(s.phone, c.phone),
                whatsapp       = coalesce(s.whatsapp, c.whatsapp),
                lat            = coalesce(s.lat, c.lat),
                lng            = coalesce(s.lng, c.lng),
                image_path     = coalesce(s.image_path, c.image_path)
             where s.id = c.shop_id;
            v_shop_id := c.shop_id;
        else
            -- محل جديد. المعرّف من رقم الطلب: فريد، ولا يعتمد على اسم قد يتكرر.
            v_shop_id := c.market_slug || '-claim-' || c.id::text;
            insert into public.shops (
                id, market_slug, name, category, phone, whatsapp, shop_number,
                lat, lng, image_path, active
            ) values (
                v_shop_id, c.market_slug, coalesce(nullif(c.name,''), 'محل'), c.category,
                c.phone, c.whatsapp, c.shop_number, c.lat, c.lng, c.image_path,
                -- الموافقة هي النشر. الطلب نفسه لا يصل إلى `shops` قبلها.
                true
            )
            on conflict (id) do nothing;
            v_old := null;
        end if;
    end if;

    update public.shop_claims set
        status      = p_decision,
        review_note = p_note,
        reviewed_at = now(),
        reviewed_by = auth.uid()
     where id = p_claim_id;

    insert into public.admin_actions (actor, action, market_slug, payload)
    values (
        auth.uid()::text,
        case when c.shop_id is null then 'add_shop' else 'claim_shop' end,
        c.market_slug,
        jsonb_build_object(
            'claim_id', c.id,
            'decision', p_decision,
            'shop_id',  v_shop_id,
            'old',      v_old,
            'note',     p_note
        )
    );

    return v_shop_id;
end $$;

revoke all on function public.review_shop_claim(bigint, text, text) from public;
grant execute on function public.review_shop_claim(bigint, text, text) to authenticated;

-- =============================================================================
--  المحرّك: وزن كل تصويت + الإجماع
-- =============================================================================

-- وقت الملاحظة الفعلي لتصويت: ما رآه التاجر، لا متى وصل الخبر.
--
-- التصويتات المكتوبة داخل السوق تصل كلها عند عودة الشبكة، فـ server_time هو
-- وقت الإرسال وقد يكون بعد الملاحظة بساعة أو ساعتين. حد الـ20 دقيقة كان
-- يقارن client_time بالفعل، لكن كل ما بعده — نافذة الثلاث ساعات، تحلّل الحداثة،
-- و updated_at — كان يقارن server_time. النتيجة: تصويت عمره 90 دقيقة يصل متأخراً
-- كان يأخذ وزناً كاملاً ويُوسم كأنه حصل الآن، وهو بالضبط نوع الكذب الذي يمنعه
-- التطبيق. دالة واحدة كي لا تختلف النسخ.
--
-- client_time في المستقبل (ساعة هاتف مظبوطة خطأً) يُقصّ إلى وقت الوصول: لا يمنح
-- أحداً أفضلية. وغيابه يعني أننا لا نعرف إلا وقت الوصول، وهو أفضل ما لدينا.
--
-- القصّ إلى p_server_time وليس إلى now()، وهذا هو الفرق كله. `now()` تُقرأ من
-- جديد عند كل نداء، وobserved_at تُنادى من cron كل خمس دقائق: فتصويت واحد بساعة
-- متقدّمة عشر ساعات كان يُقصّ إلى «الآن» في كل مرة، أي أنه يبقى دائماً داخل نافذة
-- الثلاث ساعات، وبوزن الحداثة الكامل، ويثبّت updated_at على «قبل ثوانٍ» — تصويت
-- واحد يجمّد حالة السوق إلى الأبد ولا يتقادم أبداً. والأسوأ: شرط الحذف بعد ثلاثين
-- يوماً يقارن observed_at نفسها، فإحداثيات ذلك الجهاز لا تُحذف أبداً — وعدٌ في
-- سياسة الخصوصية ينقضه سطر واحد.
--
-- p_server_time ثابت في الصف (ضبطه المُشغّل عند الإدخال)، فالقصّ إليه يعني: «لا
-- يمكن أن تكون الملاحظة أحدث من وصولها»، ثم تتقادم كأي تصويت آخر وتُحذف في موعدها.
create or replace function public.observed_at(
    p_client_time timestamptz,
    p_server_time timestamptz
) returns timestamptz
language sql immutable as $$
    select least(coalesce(p_client_time, p_server_time), p_server_time);
$$;

-- الوزن: القرب × السمعة × الحداثة. صفر خارج نطاق 5 كم.
create or replace function public.report_weight(
    p_distance double precision,
    p_reputation int,
    p_age_min double precision,
    p_vote_radius double precision,
    p_far_radius double precision
) returns double precision
language sql immutable as $$
    select
        (case
            when p_distance is null then 0.0
            when p_distance <= p_vote_radius then 1.0
            when p_distance <= p_far_radius then 0.35
            else 0.0
         end)
        *
        (case
            when p_reputation >= 180 then 1.8
            when p_reputation >= 140 then 1.4
            when p_reputation >= 80  then 1.0
            when p_reputation >= 40  then 0.6
            else 0.4
         end)
        *
        (case
            when p_age_min <= 45 then 1.0
            when p_age_min <= 90 then 0.7
            when p_age_min <= 180 then 0.4
            else 0.0
         end);
$$;

-- المسافة بالأمتار (haversine)
create or replace function public.distance_m(
    lat1 double precision, lng1 double precision,
    lat2 double precision, lng2 double precision
) returns double precision
language sql immutable as $$
    select 2 * 6371000 * asin(sqrt(
        power(sin(radians(lat2 - lat1) / 2), 2) +
        cos(radians(lat1)) * cos(radians(lat2)) *
        power(sin(radians(lng2 - lng1) / 2), 2)
    ));
$$;

-- -----------------------------------------------------------------------------
--  لقطة اليوم
--
--  آخر حساب للسوق ليس بالضرورة ما حدث اليوم. تصويت «مفتوح» الساعة الثامنة
--  تنتهي صلاحيته بعد ثلاث ساعات، فيصير الحساب «غير مؤكد» ظهراً — ولو كتبنا
--  ذلك في السجل لمحونا الحقيقة التي رآها التجار صباحاً. لذلك:
--    · لا يُكتب في السجل إلا ما تأكّد فعلاً (مفتوح/مغلق).
--    · «غير مؤكد» يُكتب فقط إذا لم يكن لليوم أي صف بعد.
--    · تجاوز الإدارة يُسجّل أيضاً، وكان يُهمَل سابقاً لأنه يعود قبل اللقطة.
--
--  تُعرَّف قبل recompute_market_state لأن plpgsql يتحقق من وجود الدوال
--  المستدعاة عند الإنشاء (check_function_bodies).
--
--  واليوم الذي تُكتب فيه اللقطة هو يوم *الدليل*، لا يوم تشغيل cron.
--  `now() at time zone tz` كتب تصويتاً رآه التجار الساعة 23:50 على يوم الغد،
--  لأن أول إعادة حساب بعده وقعت 00:05. و«مفتوح» صفة لاصقة في السجل (حتى لا
--  يمحوها إغلاق المساء)، فخلية يوم لم يفتح فيه السوق بقيت «مفتوح» في التقويم
--  إلى الأبد — والفرق بين «فتح اليوم» و«فتح أمس» هو بالضبط السؤال الذي يفتح
--  التاجر هذا التبويب ليطرحه. p_evidence هو وقت أحدث تصويت مُحتسب (أو وقت
--  قرار الإدارة)؛ غيابه يعني «لا دليل»، ويبقى اليوم هو اليوم.
-- -----------------------------------------------------------------------------
-- The signature gains a parameter, so the old one must go: `create or replace`
-- with an extra defaulted argument creates an *overload*, and every 6-argument
-- call then fails with "function is not unique".
drop function if exists public.snapshot_day(text, text, text, text, double precision, text);

create or replace function public.snapshot_day(
    p_slug     text,
    p_status   text,
    p_opens    text,
    p_closes   text,
    p_conf     double precision,
    p_source   text,
    p_evidence timestamptz
) returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    m public.markets%rowtype;
    d date;
begin
    select * into m from public.markets where slug = p_slug;
    if not found then return; end if;

    d := (coalesce(p_evidence, now()) at time zone m.timezone)::date;

    if p_status in ('open','closed') then
        insert into public.state_history
            (market_slug, day, status, opens_at, closes_at, confidence, source)
        values (p_slug, d, p_status, p_opens, p_closes, round(p_conf::numeric, 3), p_source)
        on conflict (market_slug, day) do update set
            -- The calendar answers one question: did the market operate that day?
            -- A day that opened at 06:00 and shut at 14:00 was overwritten with
            -- 'closed' by the evening recompute, so the history denied the market
            -- had ever opened. 'open' is sticky; the closing time is still kept.
            status     = case
                when excluded.source = 'admin' then excluded.status
                when public.state_history.status = 'open' then 'open'
                else excluded.status
            end,
            opens_at   = coalesce(public.state_history.opens_at, excluded.opens_at),
            -- coalesce on this side too, and it was the side that lost data. The
            -- comment above says the closing time is kept, and the code dropped it:
            -- a later verdict that carried no hour (a "closed" vote normally has
            -- none) wrote null over the closing time an earlier vote had reported,
            -- so the calendar kept the opening hour and forgot the closing one —
            -- half a day, in the archive the trader opens to see how long the
            -- market actually stayed open. A newer hour still wins when it exists;
            -- only the null stops erasing.
            closes_at  = coalesce(excluded.closes_at, public.state_history.closes_at),
            -- Confidence must describe the status stored beside it. Taking the
            -- greatest of the two kept the *previous* status's confidence when the
            -- day flipped (a 0.8 "open" followed by a 0.6 "closed" was recorded as
            -- closed 0.8), so a weak verdict borrowed a strong one's certainty.
            confidence = case
                when public.state_history.status = excluded.status
                    then greatest(public.state_history.confidence, excluded.confidence)
                else excluded.confidence
            end,
            source     = excluded.source,
            updated_at = now();
    else
        insert into public.state_history (market_slug, day, status, confidence, source)
        values (p_slug, d, 'unknown', 0, p_source)
        on conflict (market_slug, day) do nothing;
    end if;
end;
$$;

revoke all on function public.snapshot_day(text, text, text, text, double precision, text, timestamptz) from public;

-- إعادة حساب حالة سوق واحد. تُستدعى من cron ومن الـ trigger.
create or replace function public.recompute_market_state(p_slug text)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    m            public.markets%rowtype;
    ov           public.market_override%rowtype;
    v_open_w     double precision := 0;
    v_closed_w   double precision := 0;
    v_total_w    double precision := 0;
    v_devices    int := 0;
    v_conf       double precision := 0;
    v_status     text := 'unknown';
    v_opens      text := null;
    v_closes     text := null;
    v_prev_status text;
    v_evidence   timestamptz;
    v_snapshot   timestamptz;
    v_evidence_trader timestamptz;
begin
    select * into m from public.markets where slug = p_slug and active;
    if not found then return; end if;

    -- What the screen says right now. Reputation must only move when this
    -- actually changes, not on every cron pass.
    select status into v_prev_status
      from public.market_state where market_slug = p_slug;
    -- A brand-new market has no row yet; coalesce so the comparison below works.
    v_prev_status := coalesce(v_prev_status, 'unknown');

    -- 1) تجاوز الإدارة يتقدّم دائماً
    select * into ov from public.market_override
     where market_slug = p_slug and expires_at > now();

    if found then
        -- An upsert, not an update. `update ... where market_slug = p_slug` wrote
        -- nothing at all when the row did not exist — a market added to `markets`
        -- without the matching `market_state` insert (any second market, or a
        -- project where that one line was skipped) accepted votes, computed a
        -- consensus, and then discarded it: the client's query returned an empty
        -- set, `fetchState` fell back to the seed, and the traders' reports never
        -- reached the screen. The single shipped market happens to have its row,
        -- which is why this never showed.
        insert into public.market_state as ms (
            market_slug, status, opens_at, closes_at, reason_ar, reason_fr,
            confidence, reporters_count, source, updated_at
        ) values (
            p_slug, ov.status, ov.opens_at, ov.closes_at, ov.reason_ar, ov.reason_fr,
            1.0, 0, 'admin', ov.updated_at
        )
        on conflict (market_slug) do update set
            status = excluded.status,
            opens_at = excluded.opens_at,
            closes_at = excluded.closes_at,
            reason_ar = excluded.reason_ar,
            reason_fr = excluded.reason_fr,
            confidence = excluded.confidence,
            reporters_count = excluded.reporters_count,
            source = excluded.source,
            -- The age of the decision, not of this cron pass. Stamping now() here
            -- made an official closure issued six hours ago look like it had been
            -- confirmed seconds ago, on the one card people trust most.
            updated_at = excluded.updated_at;

        -- An official closure is the most important row in the history; it used
        -- to be lost because this branch returned before writing it.
        -- NULL on purpose, unlike the traders' branch: an override is a standing
        -- instruction that covers every day it is valid for, so each pass has to
        -- stamp the day it is covering. Passing `ov.updated_at` would mark only the
        -- day the closure was announced and leave the rest of a three-day shutdown
        -- looking like nobody knew.
        perform public.snapshot_day(p_slug, ov.status, ov.opens_at, ov.closes_at, 1.0, 'admin', null);
        return;
    end if;

    -- 2) التصويتات: أحدث تصويت لكل جهاز داخل آخر 3 ساعات
    --
    --  الوثائق تقول إن الوزن = القرب × السمعة × الحداثة، لكن الحداثة كانت
    --  تُحسب صفراً عند الإدخال ثم تُهمَل هنا، فتصويت عمره ساعتان ونصف كان
    --  يزن مثل تصويت عمره دقيقة. تُطبَّق هنا على وزن التصويت المخزّن.
    with latest as (
        select distinct on (device_id)
            device_id, status, opens_at, closes_at,
            server_time, distance_m, weight,
            public.observed_at(client_time, server_time) as seen_at
        from public.reports
        where market_slug = p_slug
          and counted
          -- A trader's current vote supersedes their reports rows today;
          -- counting both would double-count the same person.
          and not exists (select 1 from public.trader_votes tv
                where tv.device_id = reports.device_id
                  and tv.market_slug = p_slug
                  and tv.day = (now() at time zone m.timezone)::date)
          -- The window is on when the trader saw it, not on when the vote
          -- reached us: a queue flushed at noon must not resurrect last night.
          and public.observed_at(client_time, server_time) > now() - interval '3 hours'
        -- Newest by observation. Ordering by arrival let an old queued vote
        -- outrank a newer live one and become "the latest vote from this device".
        order by device_id, seen_at desc
    ), aged as (
        select
            status, opens_at, closes_at,
            coalesce(weight, 0) * (case
                when extract(epoch from (now() - seen_at)) / 60.0 <= 45  then 1.0
                when extract(epoch from (now() - seen_at)) / 60.0 <= 90  then 0.7
                when extract(epoch from (now() - seen_at)) / 60.0 <= 180 then 0.4
                else 0.0
            end) as w
        from latest
        union all
        -- Trader votes: one current row per trader, weighted by distance
        -- tier (inside / near / remote-20km) x reputation, recency on update.
        select
            tv.status, tv.opens_at, tv.closes_at,
            public.trader_vote_weight(tv.distance_m, coalesce(d.reputation, 100), m.vote_radius_m, m.far_radius_m)
            * (case
                when extract(epoch from (now() - tv.updated_at)) / 60.0 <= 45  then 1.0
                when extract(epoch from (now() - tv.updated_at)) / 60.0 <= 90  then 0.7
                when extract(epoch from (now() - tv.updated_at)) / 60.0 <= 180 then 0.4
                else 0.0
            end) as w
        from public.trader_votes tv
        left join public.devices d on d.device_id = tv.device_id
        where tv.market_slug = p_slug
          and tv.day = (now() at time zone m.timezone)::date
          and tv.updated_at > now() - interval '3 hours'
    )
    select
        coalesce(sum(case when status = 'open'   then w else 0 end), 0),
        coalesce(sum(case when status = 'closed' then w else 0 end), 0),
        coalesce(sum(w), 0),
        count(*) filter (where w > 0)
    into v_open_w, v_closed_w, v_total_w, v_devices
    from aged;

    if v_total_w > 0 then
        -- الفائز يجب أن يحقق 60% من الوزن
        if v_open_w >= 0.6 * v_total_w then
            v_status := 'open';
            v_conf   := v_open_w / v_total_w;
        elsif v_closed_w >= 0.6 * v_total_w then
            v_status := 'closed';
            v_conf   := v_closed_w / v_total_w;
        else
            v_status := 'unknown';
            v_conf   := greatest(v_open_w, v_closed_w) / v_total_w;
        end if;

        -- لا نعتمد إلا بإجماع 3 أجهزة مختلفة على الأقل
        if v_devices < 3 then
            v_status := 'unknown';
            v_conf   := v_conf * (v_devices::double precision / 3.0);
        end if;

        -- وقت الفتح/الإغلاق من أحدث تصويت في الجهة الفائزة
        if v_status in ('open','closed') then
            -- Per column, and the newest row that actually carries a value — not the
            -- newest row.
            --
            -- The hours must come from the most recently *observed* vote, not the
            -- most recently delivered one: a queued vote from 06:00 arriving at
            -- noon would otherwise overwrite the hours a trader reported at 11:45.
            -- But `limit 1` took that newest row whole, nulls included, and a
            -- "closed" vote normally carries no hour at all: one trader tapping
            -- «مغلق» at 14:05 erased the closing time another trader reported at
            -- 14:00 — the card dropped from «يغلق 14:00» back to a bare «مغلق», and
            -- the calendar lost it too. Each column keeps its own newest non-null
            -- value; a vote that knows only one hour still contributes that one.
            -- Two scalar subqueries, not one row and not a CTE: plpgsql substitutes
            -- `into` only in a plain SELECT, and each column needs its own "newest
            -- non-null" anyway.
            select
                (select r.opens_at from public.reports r
                  where r.market_slug = p_slug
                    and r.counted
                    and r.status = v_status
                    and r.opens_at is not null
                    and public.observed_at(r.client_time, r.server_time) > now() - interval '3 hours'
                  order by public.observed_at(r.client_time, r.server_time) desc
                  limit 1),
                (select r.closes_at from public.reports r
                  where r.market_slug = p_slug
                    and r.counted
                    and r.status = v_status
                    and r.closes_at is not null
                    and public.observed_at(r.client_time, r.server_time) > now() - interval '3 hours'
                  order by public.observed_at(r.client_time, r.server_time) desc
                  limit 1)
            into v_opens, v_closes;
        end if;
    end if;

    -- updated_at is the evidence timestamp the screen prints ("آخر تحديث") and the
    -- client uses to decide whether to show the stale warning. Two wrong versions
    -- came before this one: now() on every cron pass made a state built from a
    -- three-hour-old vote look seconds old, and tying it to the moment the status
    -- last changed made a market confirmed again ten minutes ago look stale
    -- because the status had not flipped. The honest value is when the newest
    -- counted vote was *observed*: that is the age of the information on screen.
    -- It used to read server_time, so a vote flushed an hour after the trader
    -- tapped it arrived looking brand new.
    select max(public.observed_at(client_time, server_time)) into v_evidence
      from public.reports
     where market_slug = p_slug
       and counted
       and public.observed_at(client_time, server_time) > now() - interval '3 hours';

    select max(updated_at) into v_evidence_trader
      from public.trader_votes
     where market_slug = p_slug
       and day = (now() at time zone m.timezone)::date
       and updated_at > now() - interval '3 hours';
    v_evidence := greatest(v_evidence, v_evidence_trader);

    -- The day written into the archive is the day of the evidence that *won*, not
    -- the newest vote of any side. Three traders seeing «open» at 23:50 and one
    -- dissenter at 00:02 still produce «open», but v_evidence would be 00:02 and
    -- that verdict would land on tomorrow's cell — a day nobody confirmed as open.
    -- For an unconfirmed verdict there is no winning side, so the newest vote is
    -- the evidence: it is what made the answer uncertain.
    v_snapshot := v_evidence;
    if v_status in ('open','closed') then
        select max(public.observed_at(client_time, server_time)) into v_snapshot
          from public.reports
         where market_slug = p_slug
           and counted
           and status = v_status
           and public.observed_at(client_time, server_time) > now() - interval '3 hours';

        select max(updated_at) into v_evidence_trader
          from public.trader_votes
         where market_slug = p_slug
           and day = (now() at time zone m.timezone)::date
           and status = v_status
           and updated_at > now() - interval '3 hours';
        v_snapshot := greatest(v_snapshot, v_evidence_trader);
    end if;

    -- Same upsert, same reason: the traders' verdict must survive a market whose
    -- `market_state` row was never created.
    insert into public.market_state as ms (
        market_slug, status, opens_at, closes_at, reason_ar, reason_fr,
        confidence, reporters_count, source, updated_at
    ) values (
        p_slug, v_status, v_opens, v_closes, null, null,
        round(v_conf::numeric, 3), v_devices,
        case when v_devices > 0 then 'traders' else 'seed' end,
        v_evidence
    )
    on conflict (market_slug) do update set
        status          = excluded.status,
        opens_at        = excluded.opens_at,
        closes_at       = excluded.closes_at,
        reason_ar       = excluded.reason_ar,
        reason_fr       = excluded.reason_fr,
        confidence      = excluded.confidence,
        reporters_count = excluded.reporters_count,
        -- Provenance has to describe what is actually behind the row. This used to
        -- be hardcoded 'traders', so a market nobody had voted on since it was
        -- created still claimed its source was the traders' votes: the card printed
        -- "لا بيانات اليوم" and, two lines under it, "المصدر: تصويت التجار" —
        -- attribution for votes that do not exist, on the one screen built to be
        -- trusted at a glance. With no counted devices the answer is the seed.
        source          = excluded.source,
        -- coalesce, not a plain assignment: a row that has evidence keeps it when a
        -- quiet pass finds nothing. Losing it turned a day the traders reported into
        -- «لا بيانات اليوم» the moment the votes aged out of the window, on a day
        -- the calendar one tap away still recorded as open.
        updated_at      = coalesce(excluded.updated_at, ms.updated_at);

    -- A day nobody reported on is not a day the traders disagreed about. This
    -- function runs from cron every five minutes, so with no reports v_status is
    -- 'unknown' and snapshot_day's unknown branch still wrote a row for today:
    -- the calendar then showed "unconfirmed" for days the app had simply never
    -- heard about, and the honest "لا سجل بعد" state became unreachable.
    -- An unknown verdict is only worth recording when someone actually voted.
    if v_status <> 'unknown' or v_total_w > 0 then
        perform public.snapshot_day(p_slug, v_status, v_opens, v_closes, v_conf, 'traders', v_snapshot);
    end if;

    -- Reputation: a vote that matched the consensus raises the device; a lone
    -- dissent lowers it. Until now this column kept its default forever while the
    -- app told users their score comes from agreeing with later consensus.
    --
    -- It must move only on a real *change* of state. This function runs every five
    -- minutes from cron and after every insert; rewarding on each run would push
    -- every trader to 180 within an hour and make the weight meaningless.
    -- Scores stay in 40..180: one bad day must not make a trader worthless, and
    -- one good day must not make a stranger authoritative.
    if v_status in ('open','closed') and v_prev_status is distinct from v_status then
        -- One vote per device is judged: the same one the consensus above was built
        -- from. Scoring *every* report was the opposite of what the screen promises,
        -- and it punished the best reporters. A trader who reports "open" at 08:00
        -- and then "closed" at 08:25, because he watched it shut, agreed with the
        -- consensus on his newest observation and was still docked 3 for the one he
        -- had correctly superseded — so diligence cost him score, and the more
        -- often a trader updated his answer the lower his weight fell.
        --
        -- Each report is still scored at most once (scored_at), so a state that
        -- flips back and forth cannot be farmed. The marking and the reward happen
        -- in the same statement, which is what makes that guarantee hold.
        with latest as (
            select distinct on (r.device_id)
                r.id, r.device_id, r.status, r.scored_at,
                -- Observed time, not arrival: a vote queued inside the market and
                -- flushed at noon must not be scored as if it were cast then.
                public.observed_at(r.client_time, r.server_time) as seen_at
            from public.reports r
            where r.market_slug = p_slug
              and r.counted
              and public.observed_at(r.client_time, r.server_time) > now() - interval '3 hours'
            -- `id desc` breaks a tie between two votes observed in the same
            -- second; without it the choice is arbitrary and a device could be
            -- judged on the older of the two.
            order by r.device_id, seen_at desc, r.id desc
        ), judged as (
            update public.reports r
               set scored_at = now()
              from latest l
             where r.id = l.id
               -- The newest observation is the one under judgement, and it is
               -- judged once. Filtering on scored_at *inside* the DISTINCT ON
               -- above would have made an older, already-superseded vote the
               -- "latest" the moment the real one was scored.
               and l.scored_at is null
               -- Trader devices are judged once at cutoff scoring instead;
               -- scoring their reports row here too would double-adjust.
               and not exists (select 1 from public.trader_votes tv
                     where tv.device_id = l.device_id
                       and tv.market_slug = p_slug
                       and tv.day = (now() at time zone m.timezone)::date)
               -- Only a *fresh* contradiction is judged at all. A trader who
               -- reported "open" at 12:30 was right at the time; when the market
               -- closes at 14:00 his vote is still inside the 3-hour window but
               -- must not be scored as a dissent, or the honest early reporter is
               -- punished by hindsight alone. Left unmarked on purpose: if the
               -- consensus later reaches his answer, that same vote is rewarded
               -- then, which is the outcome he earned.
               and (l.status = v_status or l.seen_at > now() - interval '45 minutes')
            returning l.device_id, l.status, l.seen_at
        )
        update public.devices d set
            votes_agreed    = d.votes_agreed
                              + case when j.status = v_status then 1 else 0 end,
            votes_dissented = d.votes_dissented
                              + case when j.status <> v_status then 1 else 0 end,
            reputation = least(180, greatest(40,
                d.reputation
                + case when j.status = v_status then 4 else -3 end
            ))
        from judged j
        where d.device_id = j.device_id;
    end if;
end;
$$;

create or replace function public.recompute_all_markets()
returns void language plpgsql security definer set search_path = public as $$
declare s text;
begin
    for s in select slug from public.markets where active loop
        perform public.recompute_market_state(s);
    end loop;
end;
$$;

-- =============================================================================
--  الحماية: فحص كل تصويت عند الإدخال
-- =============================================================================
create or replace function public.reports_before_insert()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    m       public.markets%rowtype;
    v_dev   public.devices%rowtype;
    v_dist  double precision;
    v_age   double precision;
    v_last_eff timestamptz;
    v_eff   timestamptz;
begin
    select * into m from public.markets where slug = new.market_slug;
    if not found then
        raise exception 'unknown market';
    end if;

    -- الجهاز
    insert into public.devices (device_id) values (new.device_id)
    on conflict (device_id) do nothing;
    select * into v_dev from public.devices where device_id = new.device_id;

    if v_dev.blocked then
        raise exception 'device blocked';
    end if;

    -- الساعة تُنسخ كما هي إلى market_state.opens_at ثم تُطبع على البطاقة حرفياً،
    -- فهي ليست نصاً حراً: أي عميل (والـ anon key داخل التطبيق) يستطيع أن يرسل
    -- «06:00 — السوق مفتوح، اتصل 0555…» فتُعرض في السطر الذي يقرأه التاجر قبل أن
    -- يخرج من بيته. تُقبل HH24:MI فقط، وnull يعني «لا أعرف». القيمة غير الصالحة
    -- تُصفَّر بدل رفض التصويت كله: الحالة التي رآها التاجر هي المعلومة المهمة،
    -- والساعة التالفة ليست سبباً لإسقاطها.
    if new.opens_at is not null and new.opens_at !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' then
        new.opens_at := null;
    end if;
    if new.closes_at is not null and new.closes_at !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' then
        new.closes_at := null;
    end if;

    -- حد أدنى بين تصويتين من نفس الجهاز: 20 دقيقة بين الملاحظتين.
    --
    -- المشكلة: التصويتات المكتوبة داخل السوق بلا شبكة تصل كلها دفعة واحدة عند
    -- عودة الاتصال. لو قارنّا بـ server_time (وقت الإدخال) لرُفض كل ما بعد الأول
    -- بـ 'rate limited' وضاع — والتطبيق كان قد وعد التاجر أنها محفوظة.
    --
    -- لذلك نقارن بوقت الملاحظة (client_time) إن وُجد، وهو ما يعبّر عن الواقع:
    -- تصويتان بفارق 30 دقيقة داخل السوق ليسا تكراراً حتى لو وصلا في نفس الثانية.
    -- ولا نحسب وقتاً من المستقبل: ساعة الهاتف لا تمنح أحداً أفضلية.
    --
    -- النافذة متماثلة (±20 دقيقة): تصويت قديم يعود من الطابور بعد أن صوّت التاجر
    -- مرة أخرى ليس تكراراً، ولو قارنّاه بالأحدث وحده لاعتُبر كذلك وضاع.
    --
    -- الحدّان مفتوحان (>) و(<) لا مغلقان: العميل يسمح بالتصويت عند 20 دقيقة
    -- تماماً، و«between» يشمل الطرفين، فكان التاجر الذي ينتظر عشرين دقيقة بدقة
    -- يُرفض من السيرفر بعد أن سمح له التطبيق — رفض لا يستطيع فهمه ولا تجنّبه.
    v_eff := public.observed_at(new.client_time, now());

    select max(public.observed_at(client_time, server_time)) into v_last_eff
      from public.reports
     where device_id = new.device_id and market_slug = new.market_slug
       and public.observed_at(client_time, server_time)
           > v_eff - interval '20 minutes'
       and public.observed_at(client_time, server_time)
           < v_eff + interval '20 minutes';

    if v_last_eff is not null then
        raise exception 'rate limited';
    end if;

    -- وقّت التصويت: لا نثق بساعة الهاتف
    new.server_time := now();
    if new.client_time is not null then
        v_age := extract(epoch from (now() - new.client_time)) / 60.0;
        if v_age > 180 then
            -- تصويت من طابور قديم: يُحفظ لكن لا يُحتسب
            new.counted := false;
        end if;
        -- الساعة في المستقبل لم تكن تُقصّ بل تُسقط التصويت (counted := false عند
        -- تجاوز 10 دقائق). والساعة التي تسبق الحقيقة بأحد عشر دقيقة ليست هجوماً:
        -- هي هاتف ضُبط يدوياً بلا شبكة تصحيح، أو منطقة زمنية اختارها صاحبها خطأً.
        -- صاحبها يرى «تم إرسال تصويتك» ولا يُحتسب له تصويت أبداً — عطل دائم لا
        -- يستطيع تشخيصه ولا إصلاحه، ويصمت التطبيق عنه.
        --
        -- والقصّ هو الحل الصحيح، لا الإسقاط: observed_at() تقصّ كل وقت مستقبلي
        -- إلى وقت الوصول، فالتصويت يُحتسب بوزن لحظة وصوله — وهو أقصى ما يمكن أن
        -- يدّعيه، ولا يمنح الساعة المتقدّمة أي أفضلية على من صوّت في اللحظة نفسها.
        -- إسقاطه كان يضيع تصويتاً صحيحاً بلا مقابل.
    end if;

    -- المسافة
    --
    -- الوزن يستخدم المسافة *الأسوأ حالة*: مسافة الجهاز + هامش الخطأ الذي أبلغ عنه
    -- نظام الموقع. `accuracy_m` كان يُحفظ ولا يُقرأ أبداً، فتصويت من برج شبكة خطؤه
    -- ثلاثة كيلومترات داخل نطاق 1200 م أخذ وزناً كاملاً كأنه قياس دقيق — وهو
    -- بالضبط ما يمنعه التطبيق: من لا يعرف أين هو لا يعرف هل السوق مفتوح.
    -- المسافة الخام تبقى محفوظة للتشخيص.
    --
    -- وهو رقم يرسله العميل، ومفتاح anon موجود داخل التطبيق: أي طلب مباشر إلى
    -- PostgREST يستطيع أن يرسل accuracy_m = -100000 فيصير (المسافة + الهامش)
    -- سالباً، ومن ثم أقل من نصف قطر التصويت — تصويت من أي مكان في العالم بوزن
    -- كامل. الهامش لا معنى له إلا إذا كان مسافة موجبة، ويُقصّ عند سقف يعادل ما
    -- يقوله نظام الموقع فعلاً (برج شبكة سيئ: بضعة كيلومترات). الحدّ الأعلى يمنع
    -- أيضاً accuracy_m = 1e12 من تحويل كل تصويت إلى صفر بصمت.
    if new.accuracy_m is not null then
        new.accuracy_m := least(greatest(new.accuracy_m, 0), m.far_radius_m);
    end if;

    -- إحداثيات خارج نطاق الكوكب ليست قياساً، هي خطأ في الإرسال. تُحفظ بلا إحداثيات
    -- بدل أن تدخل distance_m بحساب لا معنى له (أو ترمي خطأً يمنع التصويت كله).
    if new.lat is not null and new.lng is not null
       and (new.lat not between -90 and 90 or new.lng not between -180 and 180) then
        new.lat := null;
        new.lng := null;
    end if;

    if new.lat is not null and new.lng is not null then
        v_dist := public.distance_m(new.lat, new.lng, m.lat, m.lng);
        new.distance_m := round(v_dist::numeric, 1);
    else
        new.distance_m := null;
    end if;

    new.weight := public.report_weight(
        case
            when new.distance_m is null then null
            else new.distance_m + coalesce(new.accuracy_m, 0)
        end,
        v_dev.reputation,
        0,
        m.vote_radius_m,
        m.far_radius_m
    );

    -- خارج النطاق: يُحفظ للتشخيص لكن لا يُحتسب
    if coalesce(new.weight, 0) <= 0 then
        new.counted := false;
    end if;

    update public.devices set
        votes_total = votes_total + 1,
        last_seen = now()
    where device_id = new.device_id;

    return new;
end;
$$;

drop trigger if exists reports_before_insert on public.reports;
create trigger reports_before_insert
before insert on public.reports
for each row execute function public.reports_before_insert();

-- بعد كل تصويت: أعِد الحساب فوراً (السوق صغير، والعدد قليل)
create or replace function public.reports_after_insert()
returns trigger language plpgsql security definer set search_path = public as $$
begin
    perform public.recompute_market_state(new.market_slug);
    return new;
end;
$$;

drop trigger if exists reports_after_insert on public.reports;
create trigger reports_after_insert
after insert on public.reports
for each row execute function public.reports_after_insert();

-- =============================================================================
--  الصلاحيات (RLS)
-- =============================================================================
alter table public.markets         enable row level security;
alter table public.market_schedule enable row level security;
alter table public.market_state    enable row level security;
alter table public.state_history   enable row level security;
alter table public.shops           enable row level security;
alter table public.reports         enable row level security;
alter table public.sponsors        enable row level security;
alter table public.products        enable row level security;
alter table public.devices         enable row level security;
alter table public.entitlements    enable row level security;

-- قراءة عامة
drop policy if exists read_markets  on public.markets;
create policy read_markets  on public.markets         for select using (active);

drop policy if exists read_schedule on public.market_schedule;
create policy read_schedule on public.market_schedule for select using (true);

drop policy if exists read_state    on public.market_state;
create policy read_state    on public.market_state    for select using (true);

drop policy if exists read_history  on public.state_history;
create policy read_history  on public.state_history   for select using (true);

drop policy if exists read_shops    on public.shops;
create policy read_shops    on public.shops           for select using (active);

drop policy if exists read_sponsors on public.sponsors;
-- A placement is live only between the dates that were sold. `starts_at` was
-- missing from this check, so a sponsor booked for next month appeared on the
-- screen today: the client pays for one month and gets two, and the row that
-- replaced him is shown alongside his own — on a slot sold as exclusive.
create policy read_sponsors on public.sponsors        for select using (
    active and starts_at <= now() and ends_at > now()
);

drop policy if exists read_products on public.products;
create policy read_products on public.products        for select using (active);

-- التصويت: إدخال فقط، بلا قراءة (حتى لا يستخرج أحدٌ سجلات الآخرين)
-- الكتابة تتم حصراً عبر Edge Function يتحقق من auth.uid() وPlay Integrity
-- ويكتب بصلاحية service role. أي `with check (true)` تسمح لمستخدم واحد بانتحال
-- 3 أجهزة وفتح السوق وحده، لذلك لا توجد سياسة INSERT للعميل.
drop policy if exists insert_reports on public.reports;

-- الاستحقاقات: لا تُقرأ كجدول. الدالة أدناه تُرجع صف الجهاز نفسه فقط،
-- حتى لا يستطيع أحدٌ سرد اشتراكات كل الأجهزة بالـ anon key.
drop policy if exists read_own_entitlement on public.entitlements;

create or replace function public.my_entitlement(p_device_id text)
returns table (tier text, source text, expires_at timestamptz)
language plpgsql
security definer
set search_path = public
as $$
begin
    -- The argument is ignored on purpose. It used to let any holder of the anon
    -- key enumerate another device's subscription. The device is taken from the
    -- authenticated profile, the same identity the vote path relies on.
    -- plpgsql parses the body at call time: profiles is created later in this
    -- script, so a `language sql` function failed to install on a fresh project.
    return query
    select e.tier, e.source, e.expires_at
    from public.entitlements e
    where e.device_id = (
              select pr.device_id from public.profiles pr where pr.user_id = auth.uid()
          )
      and (e.expires_at is null or e.expires_at > now())
    order by
        case e.source when 'play' then 0 when 'admin' then 1 else 2 end,
        case e.tier when 'boutique' then 0 when 'pro' then 1 else 2 end
    limit 1;
end;
$$;

-- ---------------------------------------------------------------- promo
-- أول 20 صاحب محل: Pro مدى الحياة. عدّاد داخل قفل استشاري حتى لا يمنح
-- طلبان متزامنان المقعد 20 و21 معاً. المقعد لصاحب محلّ، لا لأي زائر ثبّت
-- التطبيق: العرض موجَّه لأصحاب المحلات وحدهم.
--
-- The ownership test lives in its own function because three call sites need
-- the exact same answer: the gate below, the counter branch, and the client
-- (`owns_shop`). plpgsql on purpose: `shops.owner_id` is added further down
-- this script, and a `language sql` body would be validated before the column
-- exists on a fresh project (the same reason my_entitlement is plpgsql).
create or replace function public.owns_shop(p_device_id text)
returns boolean language plpgsql stable security definer set search_path = public as $$
begin
    if auth.uid() is null and (p_device_id is null or p_device_id = '') then
        return false;
    end if;
    return exists (
        select 1 from public.shops s
         where s.active
           and (s.owner_id = auth.uid()
                or (s.owner_device is not null
                    and s.owner_device = p_device_id))
    );
end $$;

create or replace function public.claim_promo(p_device_id text)
returns table (tier text, source text, expires_at timestamptz)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_granted int;
    v_source  text;
    v_expires timestamptz;
    v_device  text;
begin
    -- The client still sends its device label for compatibility, but the seat
    -- belongs to the signed-in anonymous identity, never to a string the caller
    -- invented. Without this, one person could mint hundreds of device ids and
    -- drain all 500 lifetime seats.
    if auth.uid() is null then
        raise exception 'auth required' using errcode = '42501';
    end if;
    select pr.device_id into v_device
      from public.profiles pr where pr.user_id = auth.uid();
    if v_device is null or v_device <> p_device_id then
        raise exception 'device does not belong to this identity' using errcode = '42501';
    end if;

    perform pg_advisory_xact_lock(500500);

    select e.source, e.expires_at into v_source, v_expires
      from public.entitlements e where e.device_id = v_device;

    -- A device that already pays through Play keeps paying. Overwriting it with a
    -- lifetime promo would silently end the subscription relationship: no
    -- renewal, no cancellation handling, no revenue. An *expired* Play row is a
    -- different thing and may be replaced. Neither case consumes a promo seat.
    if v_source = 'play' and (v_expires is null or v_expires > now()) then
        return query
            select e.tier, e.source, e.expires_at
            from public.entitlements e
            where e.device_id = v_device
            limit 1;
        return;
    end if;

    -- A live admin grant is not a promo seat to consume or overwrite: the
    -- upsert below used to accept source='admin' in its WHERE, flipping an
    -- admin grant's provenance to 'promo' the first time the owner opened
    -- the app. Live admin rows return unchanged, like live Play rows.
    if v_source = 'admin' and (v_expires is null or v_expires > now()) then
        return query
            select e.tier, e.source, e.expires_at
            from public.entitlements e
            where e.device_id = v_device
            limit 1;
        return;
    end if;

    -- Eligibility is ownership, decided here rather than by the caller. The
    -- client-side gate is only a courtesy: builds already installed call this
    -- unconditionally at first launch, and a guest must not take one of the 20
    -- seats. No shop on file means no grant and no seat consumed, so the same
    -- device can claim the day its shop is approved.
    if not public.owns_shop(v_device) then
        return;
    end if;

    -- Only the 100 owner seats count. The counter used to be a plain COUNT(*),
    -- and the retired offer had already pushed it to 90: 90 installs held
    -- lifetime Pro, so the cap compared against that total instead of against
    -- the owner offer's own budget. Existing grants are left untouched (that
    -- decision is the owner's); the reason filter keeps them from consuming a
    -- budget they were never part of. Readback on 18 Dec 2026 confirmed those
    -- 90 are 90 distinct devices, none orphaned, granted over ten days from
    -- 30 Nov — real seats, not seeded rows.
    select count(*) into v_granted
      from public.promo_grants
     where reason = 'first-100-owners';

    if v_granted < 100 then
        insert into public.promo_grants (device_id, tier, reason)
        values (v_device, 'pro', 'first-100-owners')
        on conflict (device_id) do nothing;

        insert into public.entitlements (device_id, tier, source, expires_at)
        values (v_device, 'pro', 'promo', null)
        on conflict (device_id) do update set
            tier = excluded.tier,
            source = excluded.source,
            expires_at = excluded.expires_at,
            updated_at = now()
        where entitlements.source in ('promo', 'admin')
           or entitlements.expires_at <= now();
    end if;

    return query
        select e.tier, e.source, e.expires_at
        from public.entitlements e
        where e.device_id = v_device
          and (e.expires_at is null or e.expires_at > now())
        limit 1;
end;
$$;

revoke all on function public.my_entitlement(text) from public;
revoke all on function public.claim_promo(text) from public;
grant execute on function public.my_entitlement(text) to authenticated;
grant execute on function public.claim_promo(text) to authenticated;

-- The score the settings screen shows. It is computed server-side from votes that
-- matched the consensus, so the client must read it rather than keep its own
-- counter — which is what it did before, leaving every device at 100 forever.
create or replace function public.my_reputation(p_device_id text)
returns table (reputation int, votes_total int, votes_agreed int, votes_dissented int)
language sql
security definer
set search_path = public
as $$
    select d.reputation, d.votes_total, d.votes_agreed, d.votes_dissented
    from public.devices d
    where d.device_id = p_device_id
    limit 1;
$$;

revoke all on function public.my_reputation(text) from public;
grant execute on function public.my_reputation(text) to anon, authenticated;

-- جداول لا يلمسها العميل إطلاقاً. بدون سياسة = منع كامل، لكن يجب تفعيل RLS
-- صراحةً وإلا صارت مفتوحة للقراءة والكتابة بمفتاح anon.
alter table public.purchases       enable row level security;
alter table public.promo_grants    enable row level security;
alter table public.billing_events  enable row level security;
alter table public.admin_actions   enable row level security;
alter table public.market_override enable row level security;

-- =============================================================================
--  المهام الدورية
-- =============================================================================
select cron.unschedule('sntp-recompute') where exists (select 1 from cron.job where jobname = 'sntp-recompute');
select cron.schedule('sntp-recompute', '*/5 * * * *', $$select public.recompute_all_markets()$$);

-- لقطة نهائية كل يوم عند 23:50 بتوقيت الجزائر
select cron.unschedule('sntp-daily-snapshot') where exists (select 1 from cron.job where jobname = 'sntp-daily-snapshot');
select cron.schedule('sntp-daily-snapshot', '50 22 * * *', $$select public.recompute_all_markets()$$);

-- =============================================================================
--  تنظيف: حذف التصويتات الأقدم من 30 يوماً (خصوصية وحجم)
-- =============================================================================
select cron.unschedule('sntp-prune') where exists (select 1 from cron.job where jobname = 'sntp-prune');
select cron.schedule('sntp-prune', '30 2 * * *', $$
    -- Measured from the observation, not from arrival: the promise made to users
    -- and in the privacy policy is that raw votes are deleted 30 days after they
    -- were recorded. Pruning on server_time kept a vote's coordinates longer
    -- whenever the phone had been offline.
    delete from public.reports
     where public.observed_at(client_time, server_time) < now() - interval '30 days';
$$);


-- =============================================================================
--  الهوية والثقة — Phase 0
-- =============================================================================
-- Anonymous Auth makes every app install a distinct Supabase user. `device_id`
-- is only a label on top of that identity; it must never be the authority for a
-- vote. The previous `insert_reports ... with check (true)` let any caller forge
-- three "devices" from one phone and open the market alone, so that policy was
-- removed above: all writes go through Edge Functions using auth.uid() + Play
-- Integrity with the service role.
create table if not exists public.profiles (
    user_id     uuid primary key references auth.users(id) on delete cascade,
    device_id   text unique,
    role        text not null default 'user'
        check (role in ('user','owner','reviewer','admin')),
    reputation  int not null default 100,
    created_at  timestamptz not null default now(),
    linked_at   timestamptz
);

create table if not exists public.integrity_grants (
    nonce      text primary key,
    user_id    uuid not null references auth.users(id) on delete cascade,
    created_at timestamptz not null default now(),
    used_at    timestamptz
);

create or replace function public.is_admin()
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1 from public.profiles p
        where p.user_id = auth.uid() and p.role = 'admin'
    );
$$;

create or replace function public.is_reviewer()
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1 from public.profiles p
        where p.user_id = auth.uid() and p.role in ('reviewer','admin')
    );
$$;

revoke all on function public.is_admin() from public;
revoke all on function public.is_reviewer() from public;
grant execute on function public.is_admin() to authenticated;
grant execute on function public.is_reviewer() to authenticated;

alter table public.profiles enable row level security;
alter table public.integrity_grants enable row level security;

drop policy if exists read_own_profile on public.profiles;
create policy read_own_profile on public.profiles
    for select using (user_id = auth.uid() or public.is_reviewer());

grant select on public.profiles to authenticated;

-- جهاز واحد = هوية واحدة نشطة. عند إنشاء هوية مجهولة جديدة على نفس الجهاز
-- (مسح بيانات التطبيق/إعادة تثبيت) يُنقل الرصيد القديم ثم يُفرَغ الارتباط القديم،
-- وإلا فشل `link_device` بـunique violation وصار المستخدم الجديد غير قابل للتصويت.
create or replace function public.link_device(p_device text)
returns void language plpgsql security definer set search_path = public as $$
declare
    v_old uuid;
begin
    if auth.uid() is null then
        raise exception 'auth required';
    end if;
    select user_id into v_old
      from public.profiles where device_id = p_device and user_id <> auth.uid();
    -- Free the old identity's link BEFORE inserting: device_id is unique, so
    -- inserting first raises a unique violation and the new identity can never
    -- vote after a reinstall.
    if v_old is not null then
        update public.profiles set device_id = null where user_id = v_old;
    end if;
    -- The new identity starts at the default reputation. Copying the old score
    -- across identities let an attacker move a trusted label to a fresh account,
    -- and made a stolen device label worth more than the vote itself.
    insert into public.profiles (user_id, device_id, linked_at)
    values (auth.uid(), p_device, now())
    on conflict (user_id) do update
        set device_id = excluded.device_id, linked_at = now();
end;
$$;

revoke all on function public.link_device(text) from public;
grant execute on function public.link_device(text) to authenticated;

-- منح الإدارة: بعد أول تشغيل للتطبيق، المالك يفتح auth.users في Dashboard ويجد
-- الصف الأحدث (device_id = معرّف الجهاز في الإعدادات)، ثم:
-- update public.profiles set role = 'admin' where user_id = '<that-uuid>';
-- لا توجد شاشة إدارة في التطبيق ولا حساب بريد إلزامي.


-- Edge Functions use the service_role key. Without explicit grants (the new
-- project was created from a Management API session, not the SQL editor's
-- default-privilege path) writes to purchases/billing_events failed silently
-- and RTDN left no evidence at all.
grant usage on schema public to service_role;
grant all on all tables in schema public to service_role;
grant all on all sequences in schema public to service_role;
grant usage on schema public to anon, authenticated;

-- Public/client read grants. RLS policies gate row visibility; without these
-- GRANTs PostgREST returns 401/403 before RLS is evaluated. Added 2026-12-01
-- after live QA found app falling back to seed because anon/authenticated had
-- no SELECT on read tables.
grant select on public.markets to anon, authenticated;
grant select on public.market_state to anon, authenticated;
grant select on public.state_history to anon, authenticated;
grant select on public.market_schedule to anon, authenticated;
grant select on public.shops to anon, authenticated;
grant select on public.sponsors to anon, authenticated;
grant select on public.products to anon, authenticated;
grant select on public.ad_campaigns to anon, authenticated;
grant select on public.ad_items to anon, authenticated;
grant select on public.market_announcement to anon, authenticated;
grant select on public.market_forecast to anon, authenticated;

-- -----------------------------------------------------------------------------
-- 0003: advertiser ad requests (see supabase/migrations/0003-ad-requests.sql)
-- -----------------------------------------------------------------------------

-- 0003-ad-requests.sql — advertiser-requested ads, owner-activated in-app.
--
-- Flow: a shop owner taps "request an ad for this shop" in the app; the
-- request-ad edge function verifies ownership server-side and snapshots the
-- shop's public fields into a pending row here. The owner (profiles.role =
-- 'admin', marked once by hand) sees pending rows inside the app and presses
-- activate; the admin-ads edge function then creates the campaign + item
-- exactly like the manual publish path. Nothing is client-writable: inserts
-- and updates happen only through the service-role edge functions, and reads
-- are admin-only under RLS.
--
-- Idempotent: safe to re-run in the SQL Editor.

create table if not exists public.ad_requests (
    id              bigserial primary key,
    shop_id         text not null references public.shops(id) on delete cascade,
    market_slug     text not null references public.markets(slug) on delete cascade,
    advertiser_name text not null,
    title           text not null,
    description     text,
    image_path      text,
    phone           text,
    whatsapp        text,
    url             text,
    lat             double precision,
    lng             double precision,
    nationwide      boolean not null default false,
    days            int not null default 10 check (days between 1 and 10),
    status          text not null default 'pending'
                    check (status in ('pending', 'activated', 'rejected')),
    campaign_id     bigint references public.ad_campaigns(id) on delete set null,
    requested_by    uuid references auth.users(id) on delete set null,
    requested_device text,
    review_note     text,
    created_at      timestamptz not null default now(),
    reviewed_at     timestamptz,
    reviewed_by     uuid
);

alter table public.ad_requests enable row level security;

-- One live request per shop: a second tap answers "already pending" from the
-- unique index instead of stacking duplicates in the owner's queue.
create unique index if not exists ad_requests_one_pending_per_shop
    on public.ad_requests (shop_id) where status = 'pending';

-- Reads: admins only (the owner's in-app review list). Everyone else gets an
-- empty result, so pending requests are invisible to advertisers and reviewers.
drop policy if exists ad_requests_admin_read on public.ad_requests;
create policy ad_requests_admin_read on public.ad_requests
    for select to authenticated using (public.is_admin());

grant select on public.ad_requests to authenticated;
-- Deliberately no insert/update/delete grants for clients: both write paths
-- are edge functions running with the service role.

-- -----------------------------------------------------------------------------
-- 0004: trader accounts, one editable vote per day (see migrations/0004)
-- -----------------------------------------------------------------------------

-- 0004-trader-accounts.sql — trader (email) accounts and one-editable-vote-per-day.
--
-- Guests keep browsing everything read-only, exactly as today. Writing
-- (voting, adding shops, requesting ads) becomes trader-only in the phases
-- that follow; this migration only lays the server rails:
--
--   * profiles.role gains 'trader' (become_trader() promotes a confirmed
--     email user from 'user' without ever demoting a higher role).
--   * shops.owner_id (uuid) joins owner_device: ownership by account, with
--     the device column kept for rows created before accounts existed.
--   * trader_votes: ONE current vote per (trader, market, day), editable
--     until the market's scheduled close (vote_cutoff), then locked. The
--     append-only reports table remains the audit trail and still drives
--     recompute_market_state during the transition.
--
-- Idempotent: safe to re-run in the SQL Editor.

alter table public.profiles drop constraint if exists profiles_role_check;
alter table public.profiles add constraint profiles_role_check
    check (role in ('user', 'owner', 'reviewer', 'admin', 'trader'));

alter table public.shops
    add column if not exists owner_id uuid references auth.users(id) on delete set null;
create index if not exists shops_owner_idx
    on public.shops (owner_id) where owner_id is not null;

create table if not exists public.trader_votes (
    user_id         uuid not null references auth.users(id) on delete cascade,
    market_slug     text not null references public.markets(slug) on delete cascade,
    day             date not null,
    status          text not null check (status in ('open', 'closed')),
    opens_at        text,
    closes_at       text,
    reason          text,
    device_id       text not null,
    weight_at_cutoff double precision,
    scored_at       timestamptz,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    primary key (user_id, market_slug, day)
);

alter table public.trader_votes enable row level security;

drop policy if exists trader_votes_own_read on public.trader_votes;
create policy trader_votes_own_read on public.trader_votes
    for select to authenticated
    using (auth.uid() = user_id or public.is_admin());

grant select on public.trader_votes to authenticated;
-- No insert/update/delete policies for clients: writes go through the
-- trader-vote edge function (service role), which enforces role, email
-- confirmation, integrity, GPS (via the reports trigger) and the cutoff.

create or replace function public.is_trader()
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1 from public.profiles p
        where p.user_id = auth.uid()
          and p.role in ('trader', 'admin', 'owner')
    );
$$;

revoke all on function public.is_trader() from public;
grant execute on function public.is_trader() to authenticated;

-- Promotes the caller to trader once their email is confirmed. Only ever
-- lifts 'user'; reviewer/admin/owner are never demoted by a signup.
create or replace function public.become_trader()
returns void language plpgsql security definer set search_path = public as $$
declare
    v_confirmed timestamptz;
begin
    if auth.uid() is null then
        raise exception 'auth required';
    end if;
    select email_confirmed_at into v_confirmed
      from auth.users where id = auth.uid();
    if v_confirmed is null then
        raise exception 'email not confirmed';
    end if;
    update public.profiles
       set role = 'trader'
     where user_id = auth.uid() and role = 'user';
end;
$$;

revoke all on function public.become_trader() from public;
grant execute on function public.become_trader() to authenticated;

-- When voting for (market, day) locks: the scheduled close in Africa/Algiers,
-- or 15:00 on days the market is usually closed (exceptional-opening votes
-- still get most of the day to be corrected).
create or replace function public.vote_cutoff(p_slug text, p_day date)
returns timestamptz language plpgsql stable set search_path = public as $$
declare
    v_close text;
begin
    select close into v_close
      from public.market_schedule
     where market_slug = p_slug
       and day = extract(isodow from p_day)::int;
    if v_close is null then
        v_close := '15:00';
    end if;
    return (p_day::timestamp + v_close::interval) at time zone 'Africa/Algiers';
end;
$$;

revoke all on function public.vote_cutoff(text, date) from public;
grant execute on function public.vote_cutoff(text, date) to authenticated, anon;

-- Remote-trader weight for trader_votes scoring at cutoff. Extends the live
-- reports weight (inside vote_radius x1.0, inside far_radius x0.35, else 0)
-- with a fourth tier: traders within 20 km of the market vote at 0.15 - a
-- real signal (they may open early or know of an exceptional closure) that
-- can never confirm a day alone. Distance is from the trader's own GPS fix
-- at vote time; accuracy is enforced by the caller storing only fixes the
-- client reports, and the reports trigger remains the live-state path during
-- the transition.
create or replace function public.trader_vote_weight(
    p_distance double precision,
    p_reputation int,
    p_vote_radius double precision,
    p_far_radius double precision
) returns double precision language sql immutable as $$
    select
        (case
            when p_distance is null then 0.0
            when p_distance <= p_vote_radius then 1.0
            when p_distance <= p_far_radius then 0.35
            when p_distance <= 20000 then 0.15
            else 0.0
         end)
        *
        (case
            when p_reputation >= 180 then 1.8
            when p_reputation >= 140 then 1.4
            when p_reputation >= 80  then 1.0
            when p_reputation >= 40  then 0.6
            else 0.4
         end);
$$;

revoke all on function public.trader_vote_weight(double precision, int, double precision, double precision) from public;
grant execute on function public.trader_vote_weight(double precision, int, double precision, double precision) to authenticated, anon;

-- -----------------------------------------------------------------------------
-- 0005: retention + settled-day vote cap (see migrations/0005)
-- -----------------------------------------------------------------------------

-- 0005-retention-and-vote-cap.sql — 30-day retention + settled-day vote cap.
--
-- Two bounds keep the database from filling with votes nobody needs:
--
--   1. Retention: vote-level history (reports, trader votes, daily snapshots,
--      past forecasts) lives 30 days. The History tab reads the same window
--      (HISTORY_DAYS = 31 in the client), so nothing visible disappears.
--      Accounts, shops, campaigns and devices are NOT history - they persist.
--
--   2. Settled-day cap: once today's counted vote reaches a weighted share
--      of 0.85 from at least 5 distinct voters, the day is settled and new
--      voters are refused politely (409). Existing voters may still edit
--      until vote_cutoff. A hard backstop per market
--      (markets.max_voters_per_day) caps the other direction. The live
--      confirmation rule is unchanged (>= 3 voters, winning share >= 0.6);
--      settling is stricter on purpose: it stops collection early only when
--      the answer is already overwhelming.
--
-- Idempotent: safe to re-run in the SQL Editor.

alter table public.markets
    add column if not exists max_voters_per_day int not null default 40
    check (max_voters_per_day >= 3);

alter table public.trader_votes
    add column if not exists distance_m double precision;

-- Deletes vote-level history older than the retention window and reports
-- what went. Called daily by the retention workflow (Management API).
create or replace function public.purge_old_market_data()
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    v_today date := (now() at time zone 'Africa/Algiers')::date;
    v_reports int := 0;
    v_votes int := 0;
    v_history int := 0;
    v_forecasts int := 0;
begin
    delete from public.reports
     where server_time < (v_today - interval '30 days');
    get diagnostics v_reports = row_count;

    delete from public.trader_votes
     where day < v_today - 30;
    get diagnostics v_votes = row_count;

    delete from public.state_history
     where day < v_today - 31;
    get diagnostics v_history = row_count;

    delete from public.market_forecast
     where applies_on < v_today - 30;
    get diagnostics v_forecasts = row_count;

    return jsonb_build_object(
        'reports', v_reports,
        'trader_votes', v_votes,
        'state_history', v_history,
        'market_forecast', v_forecasts
    );
end;
$$;

revoke all on function public.purge_old_market_data() from public;
-- No client grant on purpose: only the Management API (owner token) calls it.

-- -----------------------------------------------------------------------------
-- 0006: one-time ad purchases (see migrations/0006)
-- -----------------------------------------------------------------------------

-- 0006-ad-purchases.sql — one-time ad boost purchases (consumable, 7 days).
--
-- A trader buys ad_market_7d or ad_national_7d in Play; verify-purchase
-- verifies the token with Google, consumes it (so the same product can be
-- bought again), and creates the live campaign from the shop snapshot.
-- ad_purchases is the ledger that ties each token to the campaign it
-- granted, so an RTDN refund can take exactly that campaign down.
--
-- Idempotent: safe to re-run in the SQL Editor.

create table if not exists public.ad_purchases (
    id             bigserial primary key,
    purchase_token text not null unique,
    user_id        uuid not null references auth.users(id) on delete cascade,
    shop_id        text not null references public.shops(id) on delete cascade,
    product_id     text not null,
    campaign_id    bigint references public.ad_campaigns(id) on delete set null,
    created_at     timestamptz not null default now(),
    revoked_at     timestamptz
);

alter table public.ad_purchases enable row level security;

drop policy if exists ad_purchases_admin_read on public.ad_purchases;
create policy ad_purchases_admin_read on public.ad_purchases
    for select to authenticated using (public.is_admin());

grant select on public.ad_purchases to authenticated;
-- Writes only via edge functions (service role).

-- -----------------------------------------------------------------------------
-- 0007: trader vote cutoff scoring (see migrations/0007)
-- -----------------------------------------------------------------------------

-- 0007-trader-scoring.sql — cutoff scoring for trader_votes.
--
-- Each trader vote is judged ONCE, at/after its day's cutoff, against the
-- day's final verdict - never live, never repeatedly. Magnitudes mirror the
-- reports scoring in recompute_market_state (+4 agreed / -3 dissented,
-- reputation clamped to [40, 180], devices counters), so a trader's standing
-- moves the same way whichever path recorded the vote.
--
-- Verdict source, in order:
--   1. the day's snapshot in state_history (admin override or live consensus
--      already settled it),
--   2. the trader tally itself (weighted, >= 3 voters, winning share >= 0.6 -
--      the same confirmation rule recompute uses).
-- An inconclusive day stamps nothing: a later override snapshot can still
-- settle it within the retention window, and nobody is punished for a day
-- nobody could confirm.
--
-- Idempotent: scored rows are never re-judged (scored_at guard).

create or replace function public.score_trader_vote_day(p_slug text, p_day date)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    m       public.markets%rowtype;
    v_open  double precision := 0;
    v_closed double precision := 0;
    v_voters int := 0;
    v_verdict text := null;
    v_scored int := 0;
begin
    select * into m from public.markets where slug = p_slug and active;
    if not found then
        return jsonb_build_object('slug', p_slug, 'day', p_day, 'scored', 0, 'verdict', null);
    end if;

    -- Weighted tally over unscored rows, using each device's CURRENT
    -- reputation (weights are a function of standing at scoring time).
    select
        coalesce(sum(case when tv.status = 'open'
            then public.trader_vote_weight(tv.distance_m, coalesce(d.reputation, 100), m.vote_radius_m, m.far_radius_m)
            else 0 end), 0),
        coalesce(sum(case when tv.status = 'closed'
            then public.trader_vote_weight(tv.distance_m, coalesce(d.reputation, 100), m.vote_radius_m, m.far_radius_m)
            else 0 end), 0),
        count(*)
      into v_open, v_closed, v_voters
      from public.trader_votes tv
      left join public.devices d on d.device_id = tv.device_id
     where tv.market_slug = p_slug
       and tv.day = p_day
       and tv.scored_at is null;

    if v_voters = 0 then
        return jsonb_build_object('slug', p_slug, 'day', p_day, 'scored', 0, 'verdict', null);
    end if;

    select status into v_verdict
      from public.state_history
     where market_slug = p_slug and day = p_day
       and status in ('open', 'closed')
     limit 1;

    if v_verdict is null and v_voters >= 3 then
        if v_open + v_closed > 0 then
            if v_open / (v_open + v_closed) >= 0.6 then
                v_verdict := 'open';
            elsif v_closed / (v_open + v_closed) >= 0.6 then
                v_verdict := 'closed';
            end if;
        end if;
    end if;

    if v_verdict is null then
        -- Inconclusive: stamp nothing, judge nobody.
        return jsonb_build_object('slug', p_slug, 'day', p_day, 'scored', 0, 'verdict', null);
    end if;

    with judged as (
        update public.trader_votes tv
           set weight_at_cutoff = public.trader_vote_weight(
                   tv.distance_m,
                   coalesce(d.reputation, 100),
                   m.vote_radius_m,
                   m.far_radius_m
               ),
               scored_at = now()
          from public.devices d
         where tv.market_slug = p_slug
           and tv.day = p_day
           and tv.scored_at is null
           and d.device_id = tv.device_id
        returning tv.device_id, tv.status
    )
    update public.devices d set
        votes_agreed    = d.votes_agreed + case when j.status = v_verdict then 1 else 0 end,
        votes_dissented = d.votes_dissented + case when j.status <> v_verdict then 1 else 0 end,
        reputation = least(180, greatest(40,
            d.reputation + case when j.status = v_verdict then 4 else -3 end
        ))
      from judged j
     where d.device_id = j.device_id;

    get diagnostics v_scored = row_count;

    return jsonb_build_object(
        'slug', p_slug, 'day', p_day, 'scored', v_scored, 'verdict', v_verdict
    );
end;
$$;

create or replace function public.score_all_unscored_trader_vote_days()
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    r record;
    v_total int := 0;
    v_result jsonb;
begin
    for r in
        select distinct market_slug, day
          from public.trader_votes
         where scored_at is null
         order by market_slug, day
    loop
        v_result := public.score_trader_vote_day(r.market_slug, r.day);
        v_total := v_total + coalesce((v_result ->> 'scored')::int, 0);
    end loop;
    return jsonb_build_object('scored', v_total);
end;
$$;

revoke all on function public.score_trader_vote_day(text, date) from public;
revoke all on function public.score_all_unscored_trader_vote_days() from public;
-- No client grants: scoring runs only from the retention workflow
-- (Management API, owner token) after each day's cutoff has passed.

-- -----------------------------------------------------------------------------
-- 0008: owner hard-deletes own shop (see migrations/0008)
-- -----------------------------------------------------------------------------

-- 0008-shop-hard-delete.sql — owner deletes their own shop, permanently.
--
-- Hard delete, no recovery window (owner decision): the shops row goes, and
-- the FK graph does the rest - pending ad requests and claims cascade away,
-- ad_items keep their snapshot title with shop_id set null (a paid live
-- campaign still runs to its end; it no longer links back to a shop that
-- the owner chose to erase). The shop photo object is removed best-effort.
--
-- Ownership is re-checked here, server-side: the caller's account owns the
-- shop (owner_id) or the shop's recorded owner device is the caller's
-- linked device - the same rule request-ad uses. The UI button is a
-- courtesy; this function is the control.
--
-- Idempotent: safe to re-run in the SQL Editor.

create or replace function public.delete_my_shop(p_shop_id text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    v_shop public.shops%rowtype;
    v_device text;
    v_image text;
begin
    if auth.uid() is null then
        raise exception 'auth required';
    end if;

    select * into v_shop from public.shops where id = p_shop_id;
    if not found then
        raise exception 'shop not found';
    end if;

    select device_id into v_device
      from public.profiles where user_id = auth.uid();

    if not (v_shop.owner_id = auth.uid()
            or (v_device is not null and v_shop.owner_device = v_device)) then
        raise exception 'not your shop';
    end if;

    v_image := v_shop.image_path;

    delete from public.shops where id = p_shop_id;

    -- Best-effort photo cleanup: a leftover object is a storage cost, a
    -- failed delete must never resurrect the shop or fail the request.
    if v_image is not null then
        begin
            delete from storage.objects
             where bucket_id = 'shop-images' and name = v_image;
        exception when others then
            null;
        end;
    end if;

    return jsonb_build_object('deleted', p_shop_id, 'name', v_shop.name);
end;
$$;

revoke all on function public.delete_my_shop(text) from public;
grant execute on function public.delete_my_shop(text) to authenticated;

-- free_boost_claims: one free 7-day market ad per month for active Pro (migration 0010).
create table if not exists public.free_boost_claims (
    user_id     uuid not null references auth.users(id) on delete cascade,
    period      text not null,
    shop_id     text not null references public.shops(id) on delete cascade,
    campaign_id bigint references public.ad_campaigns(id) on delete set null,
    created_at  timestamptz not null default now(),
    primary key (user_id, period)
);

alter table public.free_boost_claims enable row level security;

drop policy if exists free_boost_claims_own_read on public.free_boost_claims;
create policy free_boost_claims_own_read on public.free_boost_claims
    for select to authenticated
    using (auth.uid() = user_id or public.is_admin());

grant select on public.free_boost_claims to authenticated;


-- -----------------------------------------------------------------------------
-- 0011: audit fixes (see supabase/migrations/0011-audit-fixes.sql)
-- -----------------------------------------------------------------------------

-- 0011-audit-fixes.sql — findings from the 2026-12-15 full audit (session 51).
--
-- 1. link_device theft chain: shops.owner_device was anon-readable and
--    link_device freed the previous owner's link unconditionally, so any
--    identity that learned a device string could steal its shop ownership.
--    Two-part fix: (a) link_device refuses to free a profile whose user has
--    a confirmed email (a trader identity); freeing an ANONYMOUS predecessor
--    (the reinstall path) still works. (b) clients no longer read the raw
--    column at all — see shops_public below.
-- 2. shops_public view (security_invoker): every shop column EXCEPT
--    owner_device, plus server-computed `mine`. Column revoked from
--    anon/authenticated on the table; market_forecast.device_id likewise
--    (the client selects explicit columns there and never needed it).
-- 3. review_shop_claim: an approved NEW-shop claim inserted the shop with
--    no owner at all, so the legitimate claimant failed every ownership
--    check afterwards. The insert now records owner_id + claimant device,
--    like the existing-shop branch always did.
-- 4. claim_promo: a live admin grant could be overwritten by a promo grant
--    (source flipped admin->promo). Live admin rows now return unchanged,
--    mirroring the live-Play protection.
-- 5. my_reputation: derived the device from a caller-supplied argument and
--    was granted to anon — anyone could read anyone's reputation. Now it
--    resolves the caller's own linked device from auth.uid(); anon revoked.
-- 6. recompute_market_state / recompute_all_markets were SECURITY DEFINER
--    with no REVOKE: callable by anon via RPC (forced recompute spam).
--    Revoked from public/anon/authenticated; service_role + owner only.
--    (The pg_cron recompute jobs run as the DB owner and are unaffected.)
-- 7. score_all_unscored_trader_vote_days scored TODAY too (no cutoff
--    guard): a manual run before close stamped scored_at from a live tally
--    and later edits never re-judged. Days are now skipped until their
--    vote_cutoff has passed.
-- 8. shops.claim_code: an unused secret-shaped column on an anon-readable
--    table. Dropped.
-- 9. service_role grants made explicit for the post-0002 tables (the early
--    GRANT ALL ran before they existed; later migrations granted only
--    authenticated SELECT and relied on default privileges).
-- 10. The pg_cron 'sntp-prune' job duplicated purge_old_market_data() with
--     a different window definition. The retention workflow is the single
--     pruner now; the cron job is unscheduled.
--
-- Idempotent: safe to re-run in the SQL Editor.

-- --------------------------------------------------------------- 1. link_device
create or replace function public.link_device(p_device text)
returns void language plpgsql security definer set search_path = public as $$
declare
    v_old uuid;
begin
    if auth.uid() is null then
        raise exception 'auth required';
    end if;
    select user_id into v_old
      from public.profiles where device_id = p_device and user_id <> auth.uid();
    if v_old is not null then
        -- Never free a confirmed trader identity's link: device strings were
        -- readable from shops/market_forecast, so freeing it let any new
        -- anonymous identity adopt the device (and with it, shop ownership).
        -- Freeing an anonymous predecessor stays allowed — that is the
        -- reinstall path this function exists for. A trader re-linking after
        -- a reinstall logs in as the SAME uid, so v_old excludes them above.
        if exists (
            select 1 from auth.users u
             where u.id = v_old and u.email_confirmed_at is not null
        ) then
            raise exception 'device already linked to a trader account'
                using errcode = '42501';
        end if;
        update public.profiles set device_id = null where user_id = v_old;
    end if;
    insert into public.profiles (user_id, device_id, linked_at)
    values (auth.uid(), p_device, now())
    on conflict (user_id) do update
        set device_id = excluded.device_id, linked_at = now();
end;
$$;

revoke all on function public.link_device(text) from public;
grant execute on function public.link_device(text) to authenticated;

-- ------------------------------------------------- 2. shops_public + revokes
-- shops_public.mine is computed by a DEFINER helper, and it takes the shop id
-- rather than the owner columns: the view runs security_invoker, so anything
-- passed to the helper is a column the CALLER must be able to read, and
-- owner_device/owner_id are deliberately withheld from guests (see 0011 and
-- the column grants below). Resolving the owner inside the definer body is
-- what actually keeps the view working for an anonymous request.
-- The 2-arg form is dropped, not kept alongside: it took owner_device as an
-- argument, which is the very key 0011 removed from guest reach, and an anon
-- caller could probe it directly. Nothing after 0013 needs it.
drop function if exists public.shop_mine(uuid, text);

create or replace function public.shop_mine(p_shop_id text)
returns boolean language sql stable security definer set search_path = public as $$
    select coalesce(
        exists (
            select 1 from public.shops s
             where s.id = p_shop_id and s.owner_id = auth.uid()
        )
        or exists (
            select 1
              from public.shops s
              join public.profiles p on p.device_id = s.owner_device
             where s.id = p_shop_id and p.user_id = auth.uid()
        ),
        false
    );
$$;
revoke all on function public.shop_mine(text) from public;
grant execute on function public.shop_mine(text) to anon, authenticated;

-- Drop-then-create, not create-or-replace: the second pass of this file runs
-- after 0013 has already widened this view, and `create or replace view` cannot
-- drop columns ("cannot drop columns from view"). Dropping is safe - the grant
-- is reissued two lines below and no other object depends on the view.
drop view if exists public.shops_public;

create view public.shops_public
with (security_invoker = on) as
select
    s.id, s.market_slug, s.name, s.category, s.phone, s.whatsapp,
    s.is_verified, s.verified_owner, s.shop_number,
    s.lat, s.lng, s.description_ar, s.description_fr, s.image_path,
    s.tags, s.active, s.owner_id,
    public.shop_mine(s.id) as mine
from public.shops s;

grant select on public.shops_public to anon, authenticated;
-- Column revokes alone do NOT subtract a table-level grant (Postgres
-- privileges are additive): the table-level SELECTs from the base schema
-- must go, replaced by explicit column lists that exclude the device keys.
revoke select on public.shops from anon, authenticated;
grant select (
    id, market_slug, name, category, phone, whatsapp, is_verified,
    verified_owner, shop_number, lat, lng, description_ar, description_fr,
    image_path, tags, active, owner_id
) on public.shops to anon, authenticated;
revoke select on public.market_forecast from anon, authenticated;
grant select (
    id, market_slug, applies_on, user_id, status, opens_at, closes_at, note,
    client_time, server_time, updated_at
) on public.market_forecast to anon, authenticated;

-- ------------------------------------------------- 7. scoring cutoff guard
create or replace function public.score_all_unscored_trader_vote_days()
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    r record;
    v_total int := 0;
    v_result jsonb;
begin
    for r in
        select distinct market_slug, day
          from public.trader_votes
         where scored_at is null
         order by market_slug, day
    loop
        -- Never score a day whose vote cutoff has not passed: scoring stamps
        -- scored_at from the live snapshot, and edits after that are never
        -- re-judged. The retention workflow runs daily after close; this
        -- guard makes a manual early run harmless instead of permanent.
        if now() < public.vote_cutoff(r.market_slug, r.day) then
            continue;
        end if;
        v_result := public.score_trader_vote_day(r.market_slug, r.day);
        v_total := v_total + coalesce((v_result ->> 'scored')::int, 0);
    end loop;
    return jsonb_build_object('scored', v_total);
end;
$$;

revoke all on function public.score_all_unscored_trader_vote_days() from public;

-- ------------------------------------------------------- 5. my_reputation
create or replace function public.my_reputation(p_device_id text)
returns table (reputation int, votes_total int, votes_agreed int, votes_dissented int)
language sql
security definer
set search_path = public
as $$
    -- The device comes from the caller's own profile, never the argument:
    -- granted to anon with a caller-supplied id, this returned ANY device's
    -- reputation and vote counts to anyone who asked.
    select d.reputation, d.votes_total, d.votes_agreed, d.votes_dissented
    from public.devices d
    where d.device_id = (
        select p.device_id from public.profiles p where p.user_id = auth.uid()
    )
    limit 1;
$$;

revoke all on function public.my_reputation(text) from public;
grant execute on function public.my_reputation(text) to authenticated;

-- ------------------------------------------------------------- 6. recompute
revoke execute on function public.recompute_market_state(text) from public;
revoke execute on function public.recompute_market_state(text) from anon, authenticated;
revoke execute on function public.recompute_all_markets() from public;
revoke execute on function public.recompute_all_markets() from anon, authenticated;
grant execute on function public.recompute_market_state(text) to service_role;
grant execute on function public.recompute_all_markets() to service_role;

-- ---------------------------------------------------------- 8. claim_code
alter table public.shops drop column if exists claim_code;

-- ------------------------------------------------- 9. service_role grants
grant all on public.ad_requests to service_role;
grant all on public.trader_votes to service_role;
grant all on public.ad_purchases to service_role;
grant all on public.free_boost_claims to service_role;
grant all on all sequences in schema public to service_role;

-- ------------------------------------------------------------- 10. cron
do $$
begin
    if exists (select 1 from pg_namespace where nspname = 'cron') then
        perform cron.unschedule('sntp-prune')
         where exists (select 1 from cron.job where jobname = 'sntp-prune');
    end if;
exception when others then
    null;  -- pg_cron absent or job already gone: the workflow pruner stands alone
end $$;

-- ------------------------------------------- 3. review_shop_claim ownership
create or replace function public.review_shop_claim(
    p_claim_id bigint,
    p_decision text,
    p_note     text default null
) returns text
language plpgsql security definer set search_path = public as $$
declare
    c          public.shop_claims;
    v_device   text;
    v_shop_id  text;
    v_old      jsonb;
    v_system   boolean;
begin
    v_system := auth.uid() is null and coalesce(
        (select rolsuper or rolbypassrls from pg_roles where rolname = session_user),
        false
    );
    if not (public.is_reviewer() or v_system) then
        raise exception 'not a reviewer' using errcode = '42501';
    end if;
    if p_decision not in ('approved','rejected') then
        raise exception 'bad decision %', p_decision using errcode = '22023';
    end if;

    select * into c from public.shop_claims where id = p_claim_id for update;
    if not found then
        raise exception 'no such claim' using errcode = 'P0002';
    end if;
    if c.status <> 'pending' then
        raise exception 'claim already %', c.status using errcode = '22023';
    end if;

    if p_decision = 'approved' then
        if c.shop_id is not null then
            select to_jsonb(s) into v_old from public.shops s where s.id = c.shop_id;
            if v_old is null then
                raise exception 'claimed shop no longer exists' using errcode = 'P0002';
            end if;
            if (v_old->>'market_slug') <> c.market_slug then
                raise exception 'claim market does not match the shop' using errcode = '22023';
            end if;

            select p.device_id into v_device from public.profiles p where p.user_id = c.user_id;

            update public.shops s set
                verified_owner = true,
                owner_device   = coalesce(s.owner_device, v_device),
                phone          = coalesce(s.phone, c.phone),
                whatsapp       = coalesce(s.whatsapp, c.whatsapp),
                lat            = coalesce(s.lat, c.lat),
                lng            = coalesce(s.lng, c.lng),
                image_path     = coalesce(s.image_path, c.image_path)
             where s.id = c.shop_id;
            v_shop_id := c.shop_id;
        else
            v_shop_id := c.market_slug || '-claim-' || c.id::text;
            select p.device_id into v_device from public.profiles p where p.user_id = c.user_id;
            insert into public.shops (
                id, market_slug, name, category, phone, whatsapp, shop_number,
                lat, lng, image_path, active, owner_id, owner_device
            ) values (
                v_shop_id, c.market_slug, coalesce(nullif(c.name,''), 'محل'), c.category,
                c.phone, c.whatsapp, c.shop_number, c.lat, c.lng, c.image_path,
                true, c.user_id, v_device
            )
            on conflict (id) do nothing;
            v_old := null;
        end if;
    end if;

    update public.shop_claims set
        status      = p_decision,
        review_note = p_note,
        reviewed_at = now(),
        reviewed_by = auth.uid()
     where id = p_claim_id;

    insert into public.admin_actions (actor, action, market_slug, payload)
    values (
        auth.uid()::text,
        case when c.shop_id is null then 'add_shop' else 'claim_shop' end,
        c.market_slug,
        jsonb_build_object(
            'claim_id', c.id,
            'decision', p_decision,
            'shop_id',  v_shop_id,
            'old',      v_old,
            'note',     p_note
        )
    );

    return v_shop_id;
end $$;

revoke all on function public.review_shop_claim(bigint, text, text) from public;
grant execute on function public.review_shop_claim(bigint, text, text) to authenticated;

-- ------------------------------------------------- 4. claim_promo admin guard
create or replace function public.claim_promo(p_device_id text)
returns table (tier text, source text, expires_at timestamptz)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_granted int;
    v_source  text;
    v_expires timestamptz;
    v_device  text;
begin
    if auth.uid() is null then
        raise exception 'auth required' using errcode = '42501';
    end if;
    select pr.device_id into v_device
      from public.profiles pr where pr.user_id = auth.uid();
    if v_device is null or v_device <> p_device_id then
        raise exception 'device does not belong to this identity' using errcode = '42501';
    end if;

    perform pg_advisory_xact_lock(500500);

    select e.source, e.expires_at into v_source, v_expires
      from public.entitlements e where e.device_id = v_device;

    if v_source = 'play' and (v_expires is null or v_expires > now()) then
        return query
            select e.tier, e.source, e.expires_at
            from public.entitlements e
            where e.device_id = v_device
            limit 1;
        return;
    end if;

    -- A live admin grant is not a promo seat to consume or overwrite: the
    -- upsert below used to accept source='admin' in its WHERE, flipping an
    -- admin grant's provenance to 'promo' the first time the owner opened
    -- the app. Live admin rows return unchanged, like live Play rows.
    if v_source = 'admin' and (v_expires is null or v_expires > now()) then
        return query
            select e.tier, e.source, e.expires_at
            from public.entitlements e
            where e.device_id = v_device
            limit 1;
        return;
    end if;

    -- Ownership gate: see the first definition above. Duplicated here because
    -- this second body replaces the first one when the script runs again. Kept
    -- in the same order as the first body (gate, then count) so a future edit
    -- cannot leave the two disagreeing about what a seat means.
    if not public.owns_shop(v_device) then
        return;
    end if;

    -- Only the 100 owner seats count. The counter used to be a plain COUNT(*),
    -- and the retired offer had already pushed it to 90: 90 installs held
    -- lifetime Pro, so the cap compared against that total instead of against
    -- the owner offer's own budget. Existing grants are left untouched (that
    -- decision is the owner's); the reason filter keeps them from consuming a
    -- budget they were never part of. Readback on 18 Dec 2026 confirmed those
    -- 90 are 90 distinct devices, none orphaned, granted over ten days from
    -- 30 Nov — real seats, not seeded rows.
    select count(*) into v_granted
      from public.promo_grants
     where reason = 'first-100-owners';

    if v_granted < 100 then
        insert into public.promo_grants (device_id, tier, reason)
        values (v_device, 'pro', 'first-100-owners')
        on conflict (device_id) do nothing;

        insert into public.entitlements (device_id, tier, source, expires_at)
        values (v_device, 'pro', 'promo', null)
        on conflict (device_id) do update set
            tier = excluded.tier,
            source = excluded.source,
            expires_at = excluded.expires_at,
            updated_at = now()
        where entitlements.source in ('promo', 'admin')
           or entitlements.expires_at <= now();
    end if;

    return query
        select e.tier, e.source, e.expires_at
        from public.entitlements e
        where e.device_id = v_device
          and (e.expires_at is null or e.expires_at > now())
        limit 1;
end;
$$;

revoke all on function public.claim_promo(text) from public;
grant execute on function public.claim_promo(text) to authenticated;
revoke all on function public.owns_shop(text) from public;
grant execute on function public.owns_shop(text) to authenticated;


-- ============================================================================
-- 0013 - shop hours + presence (appended from supabase/admin/add-shop-hours.sql)
-- ============================================================================
-- ============================================================================
-- 0013 — shop opening hours + owner presence
--
-- The market has a timetable (market_schedule) and a community state
-- (market_state). A SHOP had neither: the `shops` table carries a name, a
-- phone, a photo and a claim, and nothing about when it is open. The point
-- this migration adds is therefore not decoration - it is the first source of
-- per-shop information the app has ever shown.
--
-- Two separate signals, deliberately:
--
--   * hours  - the owner's *declared* week. It answers "should be open".
--   * presence - the owner's *confirmed* state right now, a tap. It answers
--              "is open". Never inferred: a green dot driven by the timetable
--              is a lie the moment a shop closes early, and this app's only
--              currency is that it does not lie.
--
-- Presence is not a 3-hour nag (owner decision, 18 Dec 2026): one tap keeps
-- the shop green for the rest of its declared day. The window ends at the
-- declared close, or at +14h when there are no hours, so the dot can never
-- stay green through the night on a stale tap.
--
-- Both writes are Pro + ownership gated. Owned by the same gate as
-- claim-free-boost (trader account, confirmed email, linked device), so a
-- guest owner can see the button but the server is what refuses.
--
-- Idempotent: safe to re-run in the SQL Editor.
-- ============================================================================

alter table public.shops
    add column if not exists presence       text,
    add column if not exists presence_until timestamptz,
    add column if not exists presence_at    timestamptz;

-- A typo cannot become a state: only the two words the UI renders exist.
do $$
begin
    if not exists (
        select 1 from pg_constraint where conname = 'shops_presence_check'
    ) then
        alter table public.shops
            add constraint shops_presence_check
            check (presence is null or presence in ('open', 'closed'));
    end if;
end $$;

-- Declared week per shop. Same shape as market_schedule on purpose: one DTO,
-- one set of validators, and a shop with no rows simply falls back to the
-- market's timetable (the client shows that fallback labelled as the market's,
-- never as the owner's).
create table if not exists public.shop_hours (
    shop_id text not null references public.shops(id) on delete cascade,
    day     int  not null check (day between 1 and 7),   -- 1 = Monday … 7 = Sunday
    open    text,                                        -- 'HH24:MI', null = closed
    close   text,
    primary key (shop_id, day)
);

alter table public.shop_hours enable row level security;

-- Read by everyone: hours are public information, like the market's.
drop policy if exists read_shop_hours on public.shop_hours;
create policy read_shop_hours on public.shop_hours for select using (true);

-- No insert/update/delete policy on purpose: the only writer is
-- shop_set_hours(), which re-checks ownership and Pro. A policy here would
-- let a client write another shop's week directly.

-- ---------------------------------------------------------------------------
-- Is this shop's owner an active Pro? shop_mine() precedent: the view runs
-- security_invoker, so entitlements/profiles RLS would hide the owner's row
-- from a guest and every shop would sort as non-Pro for everybody.
-- ---------------------------------------------------------------------------
-- Takes the shop id, NOT the owner columns: shops_public is security_invoker,
-- so a guest calling this helper would still have to read the columns it is
-- passed, and owner_device is deliberately not granted to guests (0011). The
-- helper resolves the owner itself, inside the definer body.
create or replace function public.shop_owner_is_pro(p_shop_id text)
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1
          from public.shops s
          join public.entitlements e
            on e.device_id = coalesce(
                   s.owner_device,
                   (select pr.device_id from public.profiles pr
                     where pr.user_id = s.owner_id)
               )
         where s.id = p_shop_id
           and (e.expires_at is null or e.expires_at > now())
           and e.tier in ('pro', 'boutique')
    );
$$;
revoke all on function public.shop_owner_is_pro(text) from public;
grant execute on function public.shop_owner_is_pro(text) to anon, authenticated;

-- ---------------------------------------------------------------------------
-- Owner-only guard, shared by both write paths.
-- Returns the shop row or raises. SECURITY DEFINER so the checks see the
-- caller's profile and the shop's owner columns even when RLS would not.
-- ---------------------------------------------------------------------------
create or replace function public.owner_shop_or_raise(p_shop_id text)
returns public.shops language plpgsql security definer set search_path = public as $$
declare
    v_shop   public.shops%rowtype;
    v_device text;
    v_ok     boolean;
begin
    if auth.uid() is null then
        raise exception 'auth required';
    end if;

    select * into v_shop from public.shops where id = p_shop_id and active;
    if not found then
        raise exception 'shop not found';
    end if;

    select p.device_id into v_device
      from public.profiles p where p.user_id = auth.uid();

    if not (v_shop.owner_id = auth.uid()
            or (v_device is not null and v_shop.owner_device = v_device)) then
        raise exception 'not your shop';
    end if;

    -- Trader writes only. A guest owner (device-linked arm of the check above)
    -- can see the controls; the server is what refuses them, exactly like
    -- claim-free-boost and request-ad.
    select coalesce(
               (select pr.role in ('trader', 'admin', 'owner')
                  from public.profiles pr where pr.user_id = auth.uid()),
               false)
           and coalesce(
               (select u.email_confirmed_at is not null
                  from auth.users u where u.id = auth.uid()),
               false)
      into v_ok;
    if not v_ok then
        raise exception 'trader account required';
    end if;

    -- Pro: the signal is a Pro benefit, not a free listing feature. Checked
    -- against the caller's own linked device, never a supplied one.
    if not public.shop_owner_is_pro(v_shop.id) then
        raise exception 'pro required';
    end if;

    return v_shop;
end;
$$;
revoke all on function public.owner_shop_or_raise(text) from public;

-- ---------------------------------------------------------------------------
-- Declared week. p_hours is a 7-entry array, each {"day":1..7,"open":"07:00",
-- "close":"13:00"} - null times mean closed that day. Replaces wholesale so a
-- cleared day is actually cleared instead of surviving as an old row.
-- ---------------------------------------------------------------------------
create or replace function public.shop_set_hours(p_shop_id text, p_hours jsonb)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    v_shop    public.shops%rowtype;
    v_row     jsonb;
    v_day     int;
    v_open    text;
    v_close   text;
    v_count   int := 0;
    v_today   text;
begin
    v_shop := public.owner_shop_or_raise(p_shop_id);

    if p_hours is null or jsonb_typeof(p_hours) <> 'array' then
        raise exception 'hours must be an array';
    end if;

    if jsonb_array_length(p_hours) > 7 then
        raise exception 'at most 7 days';
    end if;

    delete from public.shop_hours where shop_id = v_shop.id;

    for v_row in select * from jsonb_array_elements(p_hours) loop
        v_day := (v_row ->> 'day')::int;
        if v_day is null or v_day < 1 or v_day > 7 then
            raise exception 'bad day';
        end if;

        v_open  := nullif(btrim(coalesce(v_row ->> 'open', '')), '');
        v_close := nullif(btrim(coalesce(v_row ->> 'close', '')), '');

        -- Shape, not just intent: a value Postgres accepts as text but the
        -- clock cannot parse would render as a shop open at "7:0".
        if v_open is not null and v_open !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' then
            raise exception 'bad open time';
        end if;
        if v_close is not null and v_close !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' then
            raise exception 'bad close time';
        end if;
        -- Half a window is not a window. Both or neither.
        if (v_open is null) <> (v_close is null) then
            raise exception 'open and close must be set together';
        end if;

        if v_open is not null then
            insert into public.shop_hours (shop_id, day, open, close)
            values (v_shop.id, v_day, v_open, v_close)
            on conflict (shop_id, day) do update set
                open = excluded.open, close = excluded.close;
            v_count := v_count + 1;
        end if;
    end loop;

    -- A live "open" window is measured against the hours it was declared in,
    -- so re-declaring the week has to re-measure it: an owner who moves today's
    -- close from 17:00 to 12:00 must not stay green until five.
    v_today := to_char(now() at time zone 'Africa/Algiers', 'HH24:MI');

    select h.close into v_close
      from public.shop_hours h
     where h.shop_id = v_shop.id
       and h.day = extract(isodow from (now() at time zone 'Africa/Algiers'))::int
       and h.open is not null and h.close is not null;

    if v_shop.presence = 'open' then
        if v_close is not null and v_today < v_close then
            update public.shops
               set presence_until = (
                       to_char(now() at time zone 'Africa/Algiers', 'YYYY-MM-DD')
                       || ' ' || v_close
                   )::timestamp at time zone 'Africa/Algiers'
             where id = v_shop.id;
        else
            update public.shops
               set presence_until = now() + interval '14 hours'
             where id = v_shop.id;
        end if;
    end if;

    return jsonb_build_object('shop_id', v_shop.id, 'days', v_count);
end;
$$;
revoke all on function public.shop_set_hours(text, jsonb) from public;
grant execute on function public.shop_set_hours(text, jsonb) to authenticated;

-- ---------------------------------------------------------------------------
-- Presence tap. "open" lives until the declared close (or +14h without
-- hours); "closed" lives until the next declared open, so an owner who closes
-- early is not asked again in ten minutes.
--
-- Cooldown is 15 minutes and only for a repeated identical state: correcting
-- (open -> closed -> open) is always allowed, spamming the same word is not.
-- ---------------------------------------------------------------------------
create or replace function public.shop_heartbeat(p_shop_id text, p_state text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    v_shop    public.shops%rowtype;
    v_day     int;
    v_local   timestamp := (now() at time zone 'Africa/Algiers');
    v_today   text    := to_char(v_local, 'HH24:MI');
    v_h       record;
    v_until   timestamptz;
    v_until_str text;
    v_offset  int;
begin
    if p_state not in ('open', 'closed') then
        raise exception 'unknown state';
    end if;

    v_shop := public.owner_shop_or_raise(p_shop_id);

    if v_shop.presence = p_state
       and v_shop.presence_at is not null
       and v_shop.presence_at > now() - interval '15 minutes' then
        raise exception 'too soon - try again in a few minutes';
    end if;

    v_day := extract(isodow from v_local)::int;   -- 1 = Monday

    if p_state = 'open' then
        -- Until the close of the day it opened in. A window that already
        -- ended today means the shop declared itself open outside its own
        -- hours: still honoured (the owner is standing in the shop), capped
        -- at 14h so it cannot survive into tomorrow by accident.
        select h.open, h.close into v_h
          from public.shop_hours h
         where h.shop_id = v_shop.id and h.day = v_day
           and h.open is not null and h.close is not null;

        if found and v_today >= v_h.open and v_today < v_h.close then
            v_until_str := to_char(v_local, 'YYYY-MM-DD') || ' ' || v_h.close;
            v_until := (v_until_str)::timestamp at time zone 'Africa/Algiers';
        else
            v_until := now() + interval '14 hours';
        end if;

        -- A close time earlier than "now" (a late tap seconds before closing)
        -- would produce a window already expired; floor it at 1 hour.
        if v_until <= now() + interval '1 hour' then
            v_until := now() + interval '1 hour';
        end if;
    else
        -- Closed until the next declared open, day by day, up to a week out.
        v_until := null;
        for v_offset in 0..7 loop
            select h.open into v_h
              from public.shop_hours h
             where h.shop_id = v_shop.id
               and h.day = ((v_day - 1 + v_offset) % 7) + 1
               and h.open is not null and h.close is not null;
            if found then
                v_until_str := to_char(
                    v_local + make_interval(days => v_offset), 'YYYY-MM-DD'
                ) || ' ' || v_h.open;
                v_until := (v_until_str)::timestamp at time zone 'Africa/Algiers';
                if v_until > now() then
                    exit;
                end if;
                v_until := null;
            end if;
        end loop;

        -- No declared week at all: a closed word cannot be permanent, or a
        -- shop that never sets hours would read "closed" for ever.
        if v_until is null then
            v_until := now() + interval '14 hours';
        end if;
    end if;

    update public.shops
       set presence       = p_state,
           presence_until = v_until,
           presence_at    = now()
     where id = v_shop.id;

    return jsonb_build_object(
        'shop_id', v_shop.id,
        'presence', p_state,
        'presence_until', v_until
    );
end;
$$;
revoke all on function public.shop_heartbeat(text, text) from public;
grant execute on function public.shop_heartbeat(text, text) to authenticated;

-- ---------------------------------------------------------------------------
-- shops_public: add presence + declared hours + is_pro_shop.
--
-- is_pro_shop exists so the directory can put Pro owners first. The ordering
-- is the owner's decision (18 Dec 2026): Pro, then alphabetical. It is a
-- tiebreak inside the same city, never a removal - every active shop still
-- appears, and paid placements stay the separate, labelled layer.
-- ---------------------------------------------------------------------------
drop view if exists public.shops_public;

create view public.shops_public
with (security_invoker = on) as
select
    s.id, s.market_slug, s.name, s.category, s.phone, s.whatsapp,
    s.is_verified, s.verified_owner, s.shop_number,
    s.lat, s.lng, s.description_ar, s.description_fr, s.image_path,
    s.tags, s.active, s.owner_id,
    s.presence, s.presence_until,
    hs.hours,
    public.shop_mine(s.id) as mine,
    public.shop_owner_is_pro(s.id) as is_pro_shop
from public.shops s
left join lateral (
    select coalesce(
               json_agg(
                   json_build_object('day', h.day, 'open', h.open, 'close', h.close)
                   order by h.day
               ),
               '[]'::json
           ) as hours
      from public.shop_hours h
     where h.shop_id = s.id
) hs on true;

grant select on public.shops_public to anon, authenticated;

-- The table-level SELECTs were revoked in 0011 (privileges are additive): the
-- new columns must be listed explicitly or the view cannot read them and the
-- directory dies on a permission error.
revoke select on public.shops from anon, authenticated;
grant select (
    id, market_slug, name, category, phone, whatsapp, is_verified,
    verified_owner, shop_number, lat, lng, description_ar, description_fr,
    image_path, tags, active, owner_id, presence, presence_until
) on public.shops to anon, authenticated;

grant select on public.shop_hours to anon, authenticated;

