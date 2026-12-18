\set ON_ERROR_STOP on
\i supabase/tests/stubs.sql
-- Strip pg_cron only: not present in postgres:15. Everything else runs verbatim.
\! sed '/create extension if not exists "pg_cron"/d' supabase/schema.sql > /tmp/sntp-schema.sql
\i /tmp/sntp-schema.sql
-- Re-running the schema must not duplicate policies/triggers or fail.
\i /tmp/sntp-schema.sql

-- ---------------------------------------------------------------------------
-- Helper: raise instead of `select 1/0 where ...`. A constant `1/0` is folded
-- by the planner before the WHERE clause runs, so that idiom fails even when
-- the condition is false.
-- ---------------------------------------------------------------------------
create or replace function pg_temp.expect(p_ok boolean, p_msg text)
returns void language plpgsql as $$
begin
    if not p_ok then
        raise exception 'assertion failed: %', p_msg;
    end if;
end $$;

-- ---------------------------------------------------------------------------
-- No direct-client write path into reports
-- ---------------------------------------------------------------------------
do $$
declare v_blocked boolean := false;
begin
    set local role authenticated;
    begin
        insert into public.reports (market_slug, status, device_id)
        values ('sntp-el-hamiz', 'open', 'forged-device');
    exception when insufficient_privilege or check_violation then
        v_blocked := true;
    end;
    reset role;
    if not v_blocked then
        raise exception 'anon INSERT into reports must be denied';
    end if;
end $$;

-- Identity tables exist and are usable.
select count(*) from public.profiles;
select count(*) from public.integrity_grants;

-- Both identity tables have RLS enabled.
select pg_temp.expect(
    (select c.relrowsecurity from pg_class c
      join pg_namespace n on n.oid = c.relnamespace
      where n.nspname = 'public' and c.relname = 'profiles'),
    'RLS not enabled on profiles');
select pg_temp.expect(
    (select c.relrowsecurity from pg_class c
      join pg_namespace n on n.oid = c.relnamespace
      where n.nspname = 'public' and c.relname = 'integrity_grants'),
    'RLS not enabled on integrity_grants');

-- integrity_grants is service-role only: no client policy at all.
select pg_temp.expect(
    not exists (
        select 1 from pg_policy p
        join pg_class c on c.oid = p.polrelid
        join pg_namespace n on n.oid = c.relnamespace
        where n.nspname = 'public' and c.relname = 'integrity_grants'),
    'integrity_grants must have no client policy');

-- ---------------------------------------------------------------------------
-- link_device
-- ---------------------------------------------------------------------------
insert into auth.users (id) values
    ('11111111-1111-4111-8111-111111111111'),
    ('22222222-2222-4222-8222-222222222222');

-- Refuses an anonymous caller.
do $$ begin
    perform public.link_device('device001');
    raise exception 'link_device should require auth';
exception when others then
    if sqlerrm not like 'auth required%' then raise; end if;
end $$;

-- Reinstall on the same device: the old row loses its device_id so
-- unique(device_id) is free. The new identity does NOT inherit reputation —
-- carrying it over let one person move a trusted label to a fresh account.
set app.test_uid = '11111111-1111-4111-8111-111111111111';
select public.link_device('device001');
update public.profiles set reputation = 180
 where user_id = current_setting('app.test_uid')::uuid;
reset app.test_uid;

set app.test_uid = '22222222-2222-4222-8222-222222222222';
select public.link_device('device001');
reset app.test_uid;

do $$
declare v_rep int; v_old text; v_cnt int;
begin
    select reputation into v_rep from public.profiles
      where user_id = '22222222-2222-4222-8222-222222222222';
    if v_rep = 180 then raise exception 'reputation was carried across identities: %', v_rep; end if;
    select device_id into v_old from public.profiles
      where user_id = '11111111-1111-4111-8111-111111111111';
    if v_old is not null then raise exception 'old device link not cleared'; end if;
    select count(*) into v_cnt from public.profiles where device_id = 'device001';
    if v_cnt <> 1 then raise exception 'device001 linked to % identities', v_cnt; end if;
end $$;

-- Linking twice for the same identity is idempotent, not an error.
set app.test_uid = '22222222-2222-4222-8222-222222222222';
select public.link_device('device001');
reset app.test_uid;

-- ---------------------------------------------------------------------------
-- Admin helpers read the caller from auth.uid(), never from an argument
-- ---------------------------------------------------------------------------
set app.test_uid = '11111111-1111-4111-8111-111111111111';
do $$ begin
    if public.is_admin() then raise exception 'plain user is admin'; end if;
end $$;
update public.profiles set role = 'admin'
 where user_id = current_setting('app.test_uid')::uuid;
do $$ begin
    if not public.is_admin() then raise exception 'admin not recognized'; end if;
    if not public.is_reviewer() then raise exception 'admin is not reviewer'; end if;
end $$;
reset app.test_uid;
do $$ begin
    if public.is_admin() then raise exception 'anon is admin'; end if;
    if public.is_reviewer() then raise exception 'anon is reviewer'; end if;
end $$;

\echo 'identity.sql: all checks passed'

-- ---------------------------------------------------------------------------
-- Paid offers: 10-item cap, 10-day window, live-window RLS.
-- ---------------------------------------------------------------------------
insert into public.markets (id,slug,name_ar,name_fr,lat,lng)
values ('adtest','adtest','a','b',0,0) on conflict do nothing;
insert into public.ad_campaigns
    (market_slug,advertiser_name,starts_at,ends_at,active)
values ('adtest','x',now()-interval '1 day',now()+interval '1 day',true);
insert into public.ad_items (campaign_id,title)
select currval('public.ad_campaigns_id_seq')::bigint, 't' || i from generate_series(1,10) i;
do $$
declare v_blocked boolean := false;
begin
    begin
        insert into public.ad_items
            (campaign_id,title) values (currval('public.ad_campaigns_id_seq')::bigint,'11');
    exception when others then
        if sqlstate = 'P0001' then v_blocked := true; else raise; end if;
    end;
    if not v_blocked then raise exception '11th ad item must be rejected'; end if;
end $$;
select pg_temp.expect(
    (select count(*) from public.ad_items) = 10,
    'exactly 10 ad items kept');
do $$
declare v_blocked boolean := false;
begin
    begin
        insert into public.ad_campaigns
            (market_slug,advertiser_name,starts_at,ends_at,package)
        values ('adtest','x',now(),now()+interval '11 days','ten_shops_10d');
    exception when others then
        if sqlstate = 'P0001' then v_blocked := true; else raise; end if;
    end;
    if not v_blocked then raise exception 'ten_shops_10d over 10 days must be rejected'; end if;
end $$;
-- An inactive or expired campaign is invisible to authenticated readers.
do $$
declare v_visible int;
begin
    set local role authenticated;
    select count(*) into v_visible from public.ad_campaigns where market_slug = 'adtest';
    reset role;
    if v_visible <> 1 then raise exception 'live campaign must be readable'; end if;
    update public.ad_campaigns set active = false where market_slug = 'adtest';
    set local role authenticated;
    select count(*) into v_visible from public.ad_campaigns where market_slug = 'adtest';
    reset role;
    if v_visible <> 0 then raise exception 'inactive campaign must be hidden'; end if;
end $$;

-- ---------------------------------------------------------------------------
-- Forecasts: one row per (market, day, user), audit trail, day independence.
-- ---------------------------------------------------------------------------
insert into public.markets (id,slug,name_ar,name_fr,lat,lng)
values ('fc','fc','a','b',0,0) on conflict do nothing;
insert into auth.users (id) values
    ('00000000-0000-0000-0000-000000000001'),
    ('00000000-0000-0000-0000-000000000002'),
    ('00000000-0000-0000-0000-000000000003')
on conflict do nothing;
insert into public.market_forecast
    (market_slug,applies_on,user_id,device_id,status)
values
    ('fc', current_date+1, '00000000-0000-0000-0000-000000000001','d1','open'),
    ('fc', current_date+1, '00000000-0000-0000-0000-000000000002','d2','open'),
    ('fc', current_date+1, '00000000-0000-0000-0000-000000000003','d3','closed'),
    ('fc', current_date+2, '00000000-0000-0000-0000-000000000001','d1','closed');
do $$
declare v_blocked boolean := false;
begin
    begin
        insert into public.market_forecast
            (market_slug,applies_on,user_id,device_id,status)
        values ('fc', current_date+1, '00000000-0000-0000-0000-000000000001','d1','closed');
    exception when unique_violation then v_blocked := true;
    end;
    if not v_blocked then raise exception 'one row per user per day must be enforced'; end if;
end $$;
-- A second day is a separate row, not an overwrite of the first.
select pg_temp.expect(
    (select count(*) from public.market_forecast
      where market_slug = 'fc' and applies_on = current_date+1) = 3,
    'day one keeps three distinct users');
select pg_temp.expect(
    (select status from public.market_forecast
      where market_slug = 'fc' and applies_on = current_date+2
        and user_id = '00000000-0000-0000-0000-000000000001') = 'closed',
    'day two is independent of day one');
-- Every insert wrote an audit row.
select pg_temp.expect(
    (select count(*) from public.market_forecast_history) >= 4,
    'forecast history records each change');
-- Updating the same row is an update, never a new voter.
update public.market_forecast set status = 'open'
 where market_slug = 'fc' and applies_on = current_date+1
   and user_id = '00000000-0000-0000-0000-000000000003';
select pg_temp.expect(
    (select count(distinct user_id) from public.market_forecast
      where market_slug = 'fc' and applies_on = current_date+1) = 3,
    'editing a forecast does not add a voter');
-- Admin announcement is readable only while its window covers today.
insert into public.market_announcement
    (market_slug,from_date,to_date,status,reason_ar,reason_fr)
values ('fc', current_date, current_date, 'closed', 'x', 'y');
do $$
declare v_visible int;
begin
    set local role authenticated;
    select count(*) into v_visible from public.market_announcement where market_slug = 'fc';
    reset role;
    if v_visible <> 1 then raise exception 'live announcement must be readable'; end if;
    update public.market_announcement set active = false where market_slug = 'fc';
    set local role authenticated;
    select count(*) into v_visible from public.market_announcement where market_slug = 'fc';
    reset role;
    if v_visible <> 0 then raise exception 'inactive announcement must be hidden'; end if;
end $$;


-- Feedback: default open, only the author can read it.
insert into public.feedback (user_id, market_slug, kind, text)
values ('00000000-0000-0000-0000-000000000001', 'fc', 'wrong_time', 'test');
select pg_temp.expect(
    (select status from public.feedback where kind = 'wrong_time' limit 1) = 'open',
    'new report is open');
do $$
declare v_visible int;
begin
    perform set_config('app.test_uid', '00000000-0000-0000-0000-000000000001', true);
    set local role authenticated;
    select count(*) into v_visible from public.feedback;
    reset role;
    if v_visible <> 1 then raise exception 'author must see own report'; end if;
end $$;

-- ---------------------------------------------------------------------------
-- Shop moderation: a claim is a queue entry, and only a reviewer's approval
-- publishes. Before `review_shop_claim` existed a row could be written and never
-- acted on, so "add a shop under review" was a promise with no executor.
-- Written as one block because `\gset` variables are not interpolated inside a
-- dollar-quoted body.
-- ---------------------------------------------------------------------------
insert into public.markets (id,slug,name_ar,name_fr,lat,lng)
values ('mt','mt','a','b',0,0) on conflict do nothing;
insert into auth.users (id) values
    ('00000000-0000-0000-0000-0000000000a1'),
    ('00000000-0000-0000-0000-0000000000a2'),
    ('00000000-0000-0000-0000-0000000000a3')
on conflict do nothing;
insert into public.profiles (user_id, role) values
    ('00000000-0000-0000-0000-0000000000a1', 'user'),
    ('00000000-0000-0000-0000-0000000000a2', 'reviewer')
on conflict (user_id) do update set role = excluded.role;

do $$
declare
    v_claim  bigint;
    v_claim2 bigint;
    v_claim3 bigint;
    v_shops  int;
begin
    -- A plain user submits a new shop.
    insert into public.shop_claims
        (market_slug, user_id, name, category, phone, lat, lng)
    values ('mt','00000000-0000-0000-0000-0000000000a1',
            'محل الاختبار','أحذية','0550000000',36.72,3.17)
    returning id into v_claim;

    if (select count(*) from public.shops where market_slug = 'mt') <> 0 then
        raise exception 'a pending claim must not create a shop';
    end if;

    -- A plain user cannot approve, and the refusal publishes nothing.
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000a1', true);
    set local role authenticated;
    begin
        perform public.review_shop_claim(v_claim, 'approved');
        raise exception 'a plain user approved a claim';
    exception when insufficient_privilege then null;
    end;
    reset role;

    if (select count(*) from public.shops where market_slug = 'mt') <> 0 then
        raise exception 'a refused approval must not publish anything';
    end if;

    -- A reviewer's approval publishes exactly one shop and records the decision.
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000a2', true);
    set local role authenticated;
    perform public.review_shop_claim(v_claim, 'approved', 'ok');
    reset role;

    if (select count(*) from public.shops where market_slug = 'mt') <> 1 then
        raise exception 'approval must publish exactly one shop';
    end if;
    if (select phone from public.shops where market_slug = 'mt') <> '0550000000' then
        raise exception 'the published shop must carry the submitted phone';
    end if;
    if (select status from public.shop_claims where id = v_claim) <> 'approved' then
        raise exception 'the claim must be marked approved';
    end if;
    if (select reviewed_by from public.shop_claims where id = v_claim)
       <> '00000000-0000-0000-0000-0000000000a2'::uuid then
        raise exception 'the reviewer must be recorded';
    end if;
    if (select count(*) from public.admin_actions
         where action = 'add_shop' and market_slug = 'mt') <> 1 then
        raise exception 'the approval must be in the audit log';
    end if;

    -- A second decision on the same claim is refused: the first one is final.
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000a2', true);
    set local role authenticated;
    begin
        perform public.review_shop_claim(v_claim, 'rejected');
        raise exception 'a settled claim was reviewed twice';
    exception when invalid_parameter_value then null;
    end;
    reset role;

    -- An ownership claim updates the shop it names instead of creating a copy.
    insert into public.shops (id, market_slug, name, active)
    values ('mt-shop-1','mt','محل قائم',true);
    insert into public.shop_claims (shop_id, market_slug, user_id, phone)
    values ('mt-shop-1','mt','00000000-0000-0000-0000-0000000000a3','0661111111')
    returning id into v_claim2;

    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000a2', true);
    set local role authenticated;
    perform public.review_shop_claim(v_claim2, 'approved');
    reset role;

    select count(*) into v_shops from public.shops where market_slug = 'mt';
    if v_shops <> 2 then
        raise exception 'an ownership claim must not create a second shop (got %)', v_shops;
    end if;
    if not (select verified_owner from public.shops where id = 'mt-shop-1') then
        raise exception 'the claim must mark the existing shop as owner-verified';
    end if;
    if (select phone from public.shops where id = 'mt-shop-1') <> '0661111111' then
        raise exception 'the claimed phone must be written onto the shop';
    end if;

    -- A rejected claim publishes nothing at all.
    insert into public.shop_claims (market_slug, user_id, name)
    values ('mt','00000000-0000-0000-0000-0000000000a1','محل مرفوض')
    returning id into v_claim3;

    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000a2', true);
    set local role authenticated;
    perform public.review_shop_claim(v_claim3, 'rejected', 'بيانات ناقصة');
    reset role;

    select count(*) into v_shops from public.shops where market_slug = 'mt';
    if v_shops <> 2 then
        raise exception 'a rejected claim must not publish';
    end if;
    if (select review_note from public.shop_claims where id = v_claim3) <> 'بيانات ناقصة' then
        raise exception 'the rejection note must be kept';
    end if;

    -- The SQL Editor path: no JWT, database owner. This is the documented way to
    -- moderate, and it must work — a queue with no usable executor is a queue
    -- that never empties.
    insert into public.shop_claims (market_slug, user_id, name)
    values ('mt','00000000-0000-0000-0000-0000000000a1','محل من المحرر')
    returning id into v_claim3;

    perform set_config('app.test_uid', '', true);
    perform public.review_shop_claim(v_claim3, 'approved', 'editor');
    if (select count(*) from public.shops where market_slug = 'mt') <> 3 then
        raise exception 'a system approval from the SQL editor must publish';
    end if;
    if (select actor from public.admin_actions
         where action = 'add_shop' and payload->>'claim_id' = v_claim3::text) is not null then
        raise exception 'a system approval has no user actor';
    end if;
end $$;

-- ---------------------------------------------------------------------------
-- Promo: the first 20 SHOP OWNERS, not the first 20 installs
-- ---------------------------------------------------------------------------
-- The offer shipped as "first 500 users", which handed lifetime Pro to any
-- visitor who installed the app and burned a seat per install. The gate is now
-- ownership, and the cap is 20. Both halves are asserted here because the
-- client-side gate cannot be trusted: already-installed builds call
-- claim_promo unconditionally on first launch.
do $$
declare
    v_rows int;
    v_tier text;
begin
    delete from public.promo_grants;

    -- Rows from the retired offer, seeded FIRST so they are present for every
    -- claim below. Production carried 90 of them; the budget was a plain
    -- COUNT(*), so 90 >= 20 refused the very first shop owner and the rewritten
    -- offer could never grant a single seat. They must not eat this budget.
    insert into public.promo_grants (device_id, tier, reason)
    select 'promo-legacy-' || g, 'pro', 'first-500' from generate_series(1, 90) g;

    -- A guest identity: a device, a profile, no shop.
    insert into auth.users (id, email, email_confirmed_at)
    values ('00000000-0000-0000-0000-0000000000b1', 'guest@test.local', now());
    insert into public.profiles (user_id, device_id, role)
    values ('00000000-0000-0000-0000-0000000000b1', 'promo-guest', 'user');

    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000b1', true);
    set local role authenticated;
    select count(*) into v_rows from public.claim_promo('promo-guest');
    reset role;

    if v_rows <> 0 then
        raise exception 'a guest with no shop took a promo seat';
    end if;
    if (select count(*) from public.promo_grants where device_id = 'promo-guest') <> 0 then
        raise exception 'a refused claim must not consume a seat';
    end if;

    -- The owner of an active shop claims that same device, with the 90 legacy
    -- rows already sitting in the table.
    insert into auth.users (id, email, email_confirmed_at)
    values ('00000000-0000-0000-0000-0000000000b2', 'owner@test.local', now());
    insert into public.profiles (user_id, device_id, role)
    values ('00000000-0000-0000-0000-0000000000b2', 'promo-owner', 'trader');
    insert into public.shops (id, market_slug, name, owner_id, owner_device, active)
    values ('promo-shop-1', 'mt', 'Promo Owner Shop',
            '00000000-0000-0000-0000-0000000000b2', 'promo-owner', true);

    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000b2', true);
    set local role authenticated;
    select tier into v_tier from public.claim_promo('promo-owner') limit 1;
    reset role;

    if v_tier is distinct from 'pro' then
        raise exception 'legacy first-500 rows blocked an owner seat (got %)',
            coalesce(v_tier, 'none');
    end if;
    if (select count(*) from public.promo_grants where device_id = 'promo-owner') <> 1 then
        raise exception 'an owner grant must be recorded';
    end if;

    -- 100 seats: 1 taken above, 99 fillers exhaust it, the next is refused.
    insert into public.promo_grants (device_id, tier, reason)
    select 'promo-filler-' || g, 'pro', 'first-100-owners' from generate_series(1, 99) g;

    if (select count(*) from public.promo_grants where reason = 'first-100-owners') <> 100 then
        raise exception 'the owner seat budget must count owner rows only';
    end if;

    insert into auth.users (id, email, email_confirmed_at)
    values ('00000000-0000-0000-0000-0000000000b3', 'owner2@test.local', now());
    insert into public.profiles (user_id, device_id, role)
    values ('00000000-0000-0000-0000-0000000000b3', 'promo-owner-2', 'trader');
    insert into public.shops (id, market_slug, name, owner_id, owner_device, active)
    values ('promo-shop-2', 'mt', 'Promo Owner Two',
            '00000000-0000-0000-0000-0000000000b3', 'promo-owner-2', true);

    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000b3', true);
    set local role authenticated;
    select count(*) into v_rows from public.claim_promo('promo-owner-2');
    reset role;

    if v_rows <> 0 then
        raise exception 'seat 101 was granted; the cap is not 100';
    end if;
    if (select count(*) from public.promo_grants where reason = 'first-100-owners') <> 100 then
        raise exception 'the owner offer must stop at 100 seats';
    end if;
    -- The retired reasons stay history, they are not rewritten by a new claim.
    if exists (select 1 from public.promo_grants
                where device_id = 'promo-owner-2' and reason = 'first-500') then
        raise exception 'a new claim must not be recorded as first-500';
    end if;
end $$;


-- ---------------------------------------------------------------------------
-- حالة المحل (0013): التوقيت يعلنه المالك فقط، والتأكيد ينتهي بانتهاء نافذته،
-- وحالة المحل لا تتسرّب إلى لوحة السوق.
-- ---------------------------------------------------------------------------
-- This block is the contract the client depends on. Three separate promises:
--   1. Only the owner writes hours, and only with a Pro entitlement.
--   2. A presence word carries an expiry, so a stale tap cannot stay green.
--   3. The shop signal never reaches market_state - an owner recolouring the
--      whole souk by closing early is exactly the failure the split prevents.
do $$
declare
    v_shop_id  text := 'hrs-shop-1';
    v_rows     int;
    v_until    timestamptz;
    v_before   text;
    v_after    text;
    v_state    text;
    v_blocked  boolean;
begin
    insert into auth.users (id, email, email_confirmed_at)
    values ('00000000-0000-0000-0000-0000000000c1', 'hrs-owner@test.local', now())
    on conflict (id) do nothing;
    insert into public.profiles (user_id, device_id, role)
    values ('00000000-0000-0000-0000-0000000000c1', 'hrs-owner-dev', 'trader')
    on conflict (user_id) do update set device_id = 'hrs-owner-dev', role = 'trader';

    insert into public.shops (id, market_slug, name, owner_id, owner_device, active)
    values (v_shop_id, 'mt', 'Hours Shop', '00000000-0000-0000-0000-0000000000c1',
            'hrs-owner-dev', true)
    on conflict (id) do nothing;

    -- A different trader, for the "not your shop" arm.
    insert into auth.users (id, email, email_confirmed_at)
    values ('00000000-0000-0000-0000-0000000000c2', 'hrs-other@test.local', now())
    on conflict (id) do nothing;
    insert into public.profiles (user_id, device_id, role)
    values ('00000000-0000-0000-0000-0000000000c2', 'hrs-other-dev', 'trader')
    on conflict (user_id) do update set device_id = 'hrs-other-dev', role = 'trader';

    -- An owner with no entitlement at all: the free tier must be refused.
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000c1', true);
    set local role authenticated;
    begin
        perform public.shop_set_hours(v_shop_id, '[{"day":1,"open":"08:00","close":"17:00"}]'::jsonb);
        v_blocked := false;
    exception when others then
        v_blocked := true;
    end;
    reset role;
    if not v_blocked then
        raise exception 'hours were written without Pro';
    end if;

    -- Grant Pro on the owner's device, as Play/promo would.
    insert into public.entitlements (device_id, tier, source, expires_at)
    values ('hrs-owner-dev', 'pro', 'promo', now() + interval '1 year')
    on conflict (device_id) do update set tier = 'pro', expires_at = now() + interval '1 year';

    -- Now the week is accepted, and only the declared days exist.
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000c1', true);
    set local role authenticated;
    perform public.shop_set_hours(
        v_shop_id,
        '[{"day":1,"open":"08:00","close":"17:00"},
          {"day":2,"open":"08:00","close":"17:00"},
          {"day":5,"open":null,"close":null}]'::jsonb
    );
    reset role;

    select count(*) into v_rows from public.shop_hours where shop_id = v_shop_id;
    if v_rows <> 2 then
        raise exception 'declared week stored % days, expected 2', v_rows;
    end if;

    -- Half a window is not a window.
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000c1', true);
    set local role authenticated;
    begin
        perform public.shop_set_hours(v_shop_id, '[{"day":3,"open":"09:00","close":null}]'::jsonb);
        v_blocked := false;
    exception when others then
        v_blocked := true;
    end;
    reset role;
    if not v_blocked then
        raise exception 'an open with no close was accepted';
    end if;

    -- A time the clock cannot parse is refused, not rendered as "7:0".
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000c1', true);
    set local role authenticated;
    begin
        perform public.shop_set_hours(v_shop_id, '[{"day":3,"open":"7:0","close":"17:00"}]'::jsonb);
        v_blocked := false;
    exception when others then
        v_blocked := true;
    end;
    reset role;
    if not v_blocked then
        raise exception 'a malformed time was accepted';
    end if;

    -- Another trader cannot touch this shop's week, even with Pro of his own.
    insert into public.entitlements (device_id, tier, source, expires_at)
    values ('hrs-other-dev', 'pro', 'promo', now() + interval '1 year')
    on conflict (device_id) do update set tier = 'pro', expires_at = now() + interval '1 year';
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000c2', true);
    set local role authenticated;
    begin
        perform public.shop_set_hours(v_shop_id, '[{"day":4,"open":"08:00","close":"17:00"}]'::jsonb);
        v_blocked := false;
    exception when others then
        v_blocked := true;
    end;
    reset role;
    if not v_blocked then
        raise exception 'a non-owner rewrote the week';
    end if;
    if (select count(*) from public.shop_hours where shop_id = v_shop_id) <> 2 then
        raise exception 'the refused write still changed the stored week';
    end if;

    -- Presence: a tap stores a state WITH an expiry, and the pair is readable
    -- from shops_public without any other table.
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000c1', true);
    set local role authenticated;
    perform public.shop_heartbeat(v_shop_id, 'open');
    reset role;

    select presence_until into v_until from public.shops where id = v_shop_id;
    if v_until is null or v_until <= now() then
        raise exception 'an open tap stored no future expiry';
    end if;
    if (select presence from public.shops where id = v_shop_id) <> 'open' then
        raise exception 'the open tap did not store the word';
    end if;

    -- The cooldown refuses the same word twice, but a correction is allowed.
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000c1', true);
    set local role authenticated;
    begin
        perform public.shop_heartbeat(v_shop_id, 'open');
        v_blocked := false;
    exception when others then
        v_blocked := true;
    end;
    reset role;
    if not v_blocked then
        raise exception 'the same presence word was accepted twice inside the cooldown';
    end if;

    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000c1', true);
    set local role authenticated;
    perform public.shop_heartbeat(v_shop_id, 'closed');
    reset role;
    if (select presence from public.shops where id = v_shop_id) <> 'closed' then
        raise exception 'a correction open -> closed was refused';
    end if;

    -- The view: presence and is_pro_shop must be there, and the row must be
    -- readable by a guest (security_invoker + the explicit column grants).
    perform set_config('app.test_uid', '', true);
    set local role anon;
    select count(*) into v_rows
      from public.shops_public
     where id = v_shop_id and presence = 'closed' and is_pro_shop;
    reset role;
    if v_rows <> 1 then
        raise exception 'shops_public did not expose presence/is_pro_shop to a guest';
    end if;

    -- Isolation: the shop signal must not move the market board. The row is
    -- seeded here because a missing row would make v_before and v_after both
    -- null and the comparison would pass without testing anything.
    insert into public.market_state (market_slug, status)
    values ('mt', 'open')
    on conflict (market_slug) do update set status = 'open';

    select status into v_before from public.market_state where market_slug = 'mt';
    perform set_config('app.test_uid', '00000000-0000-0000-0000-0000000000c1', true);
    set local role authenticated;
    -- A correction, not a repeat: 'open' after 'closed' is allowed inside the
    -- cooldown, so this arm measures isolation rather than the throttle.
    perform public.shop_heartbeat(v_shop_id, 'open');
    reset role;
    select status into v_after from public.market_state where market_slug = 'mt';
    if v_before is distinct from v_after then
        raise exception 'a shop heartbeat changed the market status (% -> %)', v_before, v_after;
    end if;
end $$;