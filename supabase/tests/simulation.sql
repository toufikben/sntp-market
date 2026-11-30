\set ON_ERROR_STOP on
\i supabase/tests/stubs.sql
-- Strip pg_cron only: not present in postgres:15. Everything else runs verbatim.
\! sed '/create extension if not exists "pg_cron"/d' supabase/schema.sql > /tmp/sntp-schema.sql
\i /tmp/sntp-schema.sql

-- ============================================================================
-- SNTP simulation harness
-- Runs on disposable CI postgres with Supabase stubs. Asserts the real
-- voting/consensus/reputation/history/forecast/shop logic with seeded rows and
-- manipulated observation times. No device, no network, no Play build.
-- ============================================================================
create schema if not exists sim;
grant usage on schema sim to anon, authenticated, service_role;
grant all on all tables in schema sim to anon, authenticated, service_role;
grant all on all sequences in schema sim to anon, authenticated, service_role;
alter default privileges in schema sim grant all on tables to anon, authenticated, service_role;
alter default privileges in schema sim grant all on sequences to anon, authenticated, service_role;

drop table if exists sim.results cascade;
create table sim.results (
    n          serial primary key,
    scenario   text not null,
    check_name text not null,
    expected   text not null,
    actual     text not null,
    pass       boolean not null
);
grant all on sim.results to anon, authenticated, service_role;
grant all on sim.results_n_seq to anon, authenticated, service_role;

create or replace function sim.expect(
    p_scenario text, p_name text, p_expected text, p_actual text
) returns void language plpgsql as $$
begin
    insert into sim.results (scenario, check_name, expected, actual, pass)
    values (p_scenario, p_name, p_expected, coalesce(p_actual, '<null>'),
            p_expected is not distinct from p_actual);
end $$;

create or replace function sim.reset(p_slug text) returns void language plpgsql as $$
begin
    delete from public.reports         where market_slug = p_slug;
    delete from public.state_history   where market_slug = p_slug;
    delete from public.market_override where market_slug = p_slug;
    -- forecast_audit trigger writes history on DELETE; history.forecast_id FK
    -- references forecast(id), so deleting forecast after audit insert fails.
    -- Disable trigger for deterministic test cleanup.
    alter table public.market_forecast disable trigger forecast_audit;
    delete from public.market_forecast_history h
     using public.market_forecast f
     where h.forecast_id = f.id and f.market_slug = p_slug;
    delete from public.market_forecast where market_slug = p_slug;
    alter table public.market_forecast enable trigger forecast_audit;
    delete from public.shops           where market_slug = p_slug;
    delete from public.shop_claims     where market_slug = p_slug;
    delete from public.devices         where device_id like 'sim-%';
    update public.market_state
       set status = 'unknown', opens_at = null, closes_at = null,
           reason_ar = null, reason_fr = null, confidence = 0,
           reporters_count = 0, source = 'seed', updated_at = null
     where market_slug = p_slug;
end $$;

-- Inserts a report through the real trigger path. The trigger overwrites
-- server_time/weight/counted/distance; client_time drives observed_at.
create or replace function sim.vote(
    p_slug text, p_dev text, p_status text, p_min_ago int,
    p_shift_m double precision default 0,
    p_open text default null, p_close text default null,
    p_acc double precision default 10
) returns void language plpgsql as $$
declare
    m public.markets%rowtype;
    v_lat double precision;
    v_lng double precision;
begin
    select * into m from public.markets where slug = p_slug;
    v_lat := m.lat + (p_shift_m / 111320.0);
    v_lng := m.lng;
    insert into public.devices (device_id) values (p_dev)
    on conflict (device_id) do nothing;
    insert into public.reports
        (market_slug, status, device_id, lat, lng, accuracy_m, client_time, opens_at, closes_at)
    values
        (p_slug, p_status, p_dev, v_lat, v_lng, p_acc,
         now() - make_interval(mins => p_min_ago), p_open, p_close);
end $$;

create or replace function sim.state(p_slug text)
returns table (status text, conf numeric, reporters int, src text, opens text, closes text)
language sql stable as $$
    select ms.status, round(ms.confidence::numeric, 3), ms.reporters_count, ms.source,
           ms.opens_at, ms.closes_at
      from public.market_state ms where ms.market_slug = p_slug;
$$;

grant usage on schema sim to anon, authenticated, service_role;
grant execute on all functions in schema sim to anon, authenticated, service_role;
grant all on sim.results to anon, authenticated, service_role;
grant all on sim.results_n_seq to anon, authenticated, service_role;

-- ---------------------------------------------------------------------------
-- Simulation market: isolated from real markets, deleted at end.
-- ---------------------------------------------------------------------------
insert into public.markets
    (id, slug, name_ar, name_fr, area_ar, area_fr, lat, lng, vote_radius_m, far_radius_m)
values ('sim-lab', 'sim-lab', 'مختبر المحاكاة', 'Labo simulation',
        'محاكاة', 'Simulation', 36.2500, 2.2300, 5000, 20000)
on conflict (id) do update set
    lat = excluded.lat, lng = excluded.lng,
    vote_radius_m = excluded.vote_radius_m, far_radius_m = excluded.far_radius_m;

insert into public.market_state (market_slug) values ('sim-lab')
on conflict (market_slug) do nothing;

insert into public.market_schedule (market_slug, day, open, close, note_ar, note_fr)
select 'sim-lab', d,
       case when d in (1,5) then null else '07:00' end,
       case when d in (1,5) then null else '13:00' end,
       case when d in (1,5) then 'إغلاق شبه كامل' else null end,
       case when d in (1,5) then 'Fermeture quasi totale' else null end
from generate_series(1,7) d
on conflict (market_slug, day) do update set
    open = excluded.open, close = excluded.close,
    note_ar = excluded.note_ar, note_fr = excluded.note_fr;

-- S1: one vote alone never becomes a confirmed state.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0);
select sim.expect('S1 single vote', 'status', 'unknown', status) from sim.state('sim-lab');
select sim.expect('S1 single vote', 'confidence', '0.333', conf::text) from sim.state('sim-lab');
select sim.expect('S1 single vote', 'reporters', '1', reporters::text) from sim.state('sim-lab');
select sim.expect('S1 single vote', 'source', 'traders', src) from sim.state('sim-lab');

-- S2: three different devices, same direction => confirmed open.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0, 0, '07:00', '13:00');
select sim.vote('sim-lab', 'sim-b', 'open', 0);
select sim.vote('sim-lab', 'sim-c', 'open', 0);
select sim.expect('S2 three agree', 'status', 'open', status) from sim.state('sim-lab');
select sim.expect('S2 three agree', 'confidence', '1.000', conf::text) from sim.state('sim-lab');
select sim.expect('S2 three agree', 'reporters', '3', reporters::text) from sim.state('sim-lab');
select sim.expect('S2 three agree', 'opens_at', '07:00', coalesce(opens,'<null>')) from sim.state('sim-lab');
select sim.expect('S2 three agree', 'closes_at kept', '13:00', coalesce(closes,'<null>')) from sim.state('sim-lab');

-- S3: 2 open, 1 closed => 66.7% open, meets 60%+3 devices.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0);
select sim.vote('sim-lab', 'sim-b', 'open', 0);
select sim.vote('sim-lab', 'sim-c', 'closed', 0);
select sim.expect('S3 2v1', 'status', 'open', status) from sim.state('sim-lab');
select sim.expect('S3 2v1', 'confidence', '0.667', conf::text) from sim.state('sim-lab');

-- S4: 1v1 tie => unknown, confidence scaled by device count.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0);
select sim.vote('sim-lab', 'sim-b', 'closed', 0);
select sim.expect('S4 tie 1v1', 'status', 'unknown', status) from sim.state('sim-lab');
select sim.expect('S4 tie 1v1', 'confidence', '0.333', conf::text) from sim.state('sim-lab');

-- S5: reputation weighting matters, but one max-trusted vote (1.8) cannot beat
-- two default votes (1.0+1.0). Total 3.8, open 2.0/3.8 = 52.6% < 60% => unknown.
select sim.reset('sim-lab');
insert into public.devices (device_id, reputation) values ('sim-trusted', 180)
on conflict (device_id) do update set reputation = 180;
select sim.vote('sim-lab', 'sim-trusted', 'closed', 0);
select sim.vote('sim-lab', 'sim-a', 'open', 0);
select sim.vote('sim-lab', 'sim-b', 'open', 0);
select sim.expect('S5 reputation', 'status unknown (60% bar not met)', 'unknown', status) from sim.state('sim-lab');
select sim.expect('S5 reputation', 'confidence', '0.526', conf::text) from sim.state('sim-lab');

-- S5b: reputation can flip outcome when weights cross 60%.
-- trusted 180 => 1.8, low-rep 40 => 0.6, low-rep 40 => 0.6; closed 1.8/3.0=60%.
select sim.reset('sim-lab');
insert into public.devices (device_id, reputation) values ('sim-trusted2', 180)
on conflict (device_id) do update set reputation = 180;
insert into public.devices (device_id, reputation) values ('sim-low1', 40)
on conflict (device_id) do update set reputation = 40;
insert into public.devices (device_id, reputation) values ('sim-low2', 40)
on conflict (device_id) do update set reputation = 40;
select sim.vote('sim-lab', 'sim-trusted2', 'closed', 0);
select sim.vote('sim-lab', 'sim-low1', 'open', 0);
select sim.vote('sim-lab', 'sim-low2', 'open', 0);
select sim.expect('S5b reputation flip', 'status', 'closed', status) from sim.state('sim-lab');
select sim.expect('S5b reputation flip', 'confidence', '0.600', conf::text) from sim.state('sim-lab');

-- S6: far ring (8km, inside far radius) counts at 0.35 proximity.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0, 0);
select sim.vote('sim-lab', 'sim-b', 'open', 0, 0);
select sim.vote('sim-lab', 'sim-far', 'closed', 0, 8000);
select sim.expect('S6 far ring', 'status', 'open', status) from sim.state('sim-lab');
select sim.expect('S6 far ring', 'confidence', '0.851', conf::text) from sim.state('sim-lab');

-- S7: outside far radius is stored but not counted.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0, 0);
select sim.vote('sim-lab', 'sim-b', 'open', 0, 0);
select sim.vote('sim-lab', 'sim-way-out', 'open', 0, 60000);
select sim.expect('S7 outside radius', 'status', 'unknown', status) from sim.state('sim-lab');
select sim.expect('S7 outside radius', 'reporters', '2', reporters::text) from sim.state('sim-lab');
select sim.expect('S7 outside radius', 'stored row', '1',
    (select count(*)::text from public.reports where market_slug='sim-lab' and device_id='sim-way-out'));
select sim.expect('S7 outside radius', 'not counted', 'false',
    (select counted::text from public.reports where market_slug='sim-lab' and device_id='sim-way-out'));

-- S8: freshness decay - 2h old vote has 0.4 age factor.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'closed', 0);
select sim.vote('sim-lab', 'sim-b', 'closed', 0);
select sim.vote('sim-lab', 'sim-old', 'open', 120);
select sim.expect('S8 freshness', 'status', 'closed', status) from sim.state('sim-lab');
select sim.expect('S8 freshness', 'confidence', '0.833', conf::text) from sim.state('sim-lab');

-- S9: votes older than 3h are not counted.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 200);
select sim.vote('sim-lab', 'sim-b', 'open', 200);
select sim.vote('sim-lab', 'sim-c', 'open', 200);
select sim.expect('S9 ageing out', 'status', 'unknown', status) from sim.state('sim-lab');
select sim.expect('S9 ageing out', 'reporters', '0', reporters::text) from sim.state('sim-lab');
select sim.expect('S9 ageing out', 'rows kept', '3',
    (select count(*)::text from public.reports where market_slug='sim-lab'));

-- S10: 20-minute symmetric rate limit on observation time.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0);
do $$
begin
    begin
        perform sim.vote('sim-lab', 'sim-a', 'closed', 10);
        perform sim.expect('S10 rate limit', '10 min later rejected', 'rejected', 'accepted');
    exception when others then
        perform sim.expect('S10 rate limit', '10 min later rejected', 'rejected',
            case when sqlerrm like '%rate limited%' then 'rejected' else sqlerrm end);
    end;
end $$;
do $$
begin
    perform sim.vote('sim-lab', 'sim-a', 'closed', 30);
    perform sim.expect('S10 rate limit', '30 min later accepted', 'accepted', 'accepted');
exception when others then
    perform sim.expect('S10 rate limit', '30 min later accepted', 'accepted', sqlerrm);
end $$;

-- S11: one device, two votes = one voice (latest observation wins).
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'closed', 40);
select sim.vote('sim-lab', 'sim-a', 'open', 0);
select sim.vote('sim-lab', 'sim-b', 'open', 0);
select sim.expect('S11 one device one voice', 'reporters', '2', reporters::text) from sim.state('sim-lab');
select sim.expect('S11 one device one voice', 'status under 3 devices', 'unknown', status) from sim.state('sim-lab');

-- S12: hours coalesced by newest non-null per column; bare vote does not erase.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0, 0, '07:00', '13:00');
select sim.vote('sim-lab', 'sim-b', 'open', 0);
select sim.vote('sim-lab', 'sim-c', 'open', 0);
select sim.expect('S12 hours', 'opens kept', '07:00', coalesce(opens,'<null>')) from sim.state('sim-lab');
select sim.expect('S12 hours', 'closes kept', '13:00', coalesce(closes,'<null>')) from sim.state('sim-lab');

-- S13: archive day is evidence day in market timezone, not cron day.
select sim.reset('sim-lab');
select public.snapshot_day('sim-lab', 'open', '07:00', '13:00', 0.9, 'traders',
       timestamptz '2026-11-29 23:50:00+01');
select public.snapshot_day('sim-lab', 'open', '07:00', '13:00', 0.9, 'traders',
       timestamptz '2026-11-30 00:05:00+01');
select sim.expect('S13 archive day', '23:50+01 -> 2026-11-29', 'open',
    coalesce((select status from public.state_history where market_slug='sim-lab' and day=date '2026-11-29'), '<null>'));
select sim.expect('S13 archive day', '00:05+01 -> 2026-11-30', 'open',
    coalesce((select status from public.state_history where market_slug='sim-lab' and day=date '2026-11-30'), '<null>'));

-- S14: open is sticky in archive; closing hour not erased by bare closed vote.
select sim.reset('sim-lab');
select public.snapshot_day('sim-lab', 'open', '07:00', '13:00', 0.9, 'traders',
       timestamptz '2026-11-28 09:00:00+01');
select public.snapshot_day('sim-lab', 'closed', null, null, 0.8, 'traders',
       timestamptz '2026-11-28 15:00:00+01');
select sim.expect('S14 sticky open', 'day stays open', 'open',
    (select status from public.state_history where market_slug='sim-lab' and day=date '2026-11-28'));
select sim.expect('S14 sticky open', 'closes kept', '13:00',
    coalesce((select closes_at from public.state_history where market_slug='sim-lab' and day=date '2026-11-28'), '<null>'));

-- S15: admin override beats traders; expired override ignored.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0);
select sim.vote('sim-lab', 'sim-b', 'open', 0);
select sim.vote('sim-lab', 'sim-c', 'open', 0);
insert into public.market_override (market_slug, status, opens_at, closes_at, reason_ar, reason_fr, expires_at)
values ('sim-lab', 'closed', null, null, 'إغلاق رسمي', 'Fermeture officielle', now() + interval '2 days');
select public.recompute_market_state('sim-lab');
select sim.expect('S15 override', 'status closed', 'closed', status) from sim.state('sim-lab');
select sim.expect('S15 override', 'source admin', 'admin', src) from sim.state('sim-lab');
select sim.expect('S15 override', 'confidence 1.000', '1.000', conf::text) from sim.state('sim-lab');
select sim.reset('sim-lab');
insert into public.market_override (market_slug, status, opens_at, closes_at, reason_ar, reason_fr, expires_at)
values ('sim-lab', 'closed', null, null, 'إغلاق', 'Fermeture', now() - interval '1 day');
select public.recompute_market_state('sim-lab');
select sim.expect('S15 override', 'expired ignored', 'unknown', status) from sim.state('sim-lab');

-- S16: reputation moves on state transition only; no farming on quiet recompute.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0);
select sim.vote('sim-lab', 'sim-b', 'open', 0);
select sim.vote('sim-lab', 'sim-c', 'open', 0);
select sim.expect('S16 reputation', 'agreed +4', '104',
    (select reputation::text from public.devices where device_id='sim-a'));
select public.recompute_market_state('sim-lab');
select public.recompute_market_state('sim-lab');
select sim.expect('S16 reputation', 'no farming', '104',
    (select reputation::text from public.devices where device_id='sim-a'));

-- S17: prune semantics - 31d deleted, 29d kept.
select sim.reset('sim-lab');
insert into public.reports (market_slug, status, device_id, client_time)
values ('sim-lab', 'open', 'sim-old-31', now() - interval '31 days');
insert into public.reports (market_slug, status, device_id, client_time)
values ('sim-lab', 'open', 'sim-old-29', now() - interval '29 days');
delete from public.reports
 where public.observed_at(client_time, server_time) < now() - interval '30 days'
   and market_slug = 'sim-lab';
select sim.expect('S17 prune', '31d deleted', '0',
    (select count(*)::text from public.reports where market_slug='sim-lab' and device_id='sim-old-31'));
select sim.expect('S17 prune', '29d kept', '1',
    (select count(*)::text from public.reports where market_slug='sim-lab' and device_id='sim-old-29'));

-- S18: shop add queued, approved publishes; re-review refused.
select sim.reset('sim-lab');
do $$
declare v_uid uuid := gen_random_uuid(); v_claim bigint;
begin
    insert into auth.users (id, created_at) values (v_uid, now()) on conflict do nothing;
    insert into public.shop_claims (user_id, market_slug, name, category, phone, lat, lng)
    values (v_uid, 'sim-lab', 'محل تجريبي', 'أحذية', '+213555000111', 36.2501, 2.2301)
    returning id into v_claim;
    perform sim.expect('S18 shop queue', 'pending', 'pending',
        (select status from public.shop_claims where id=v_claim));
    perform public.review_shop_claim(v_claim, 'approved', 'ok');
    perform sim.expect('S18 shop queue', 'published one shop', '1',
        (select count(*)::text from public.shops where market_slug='sim-lab'));
    perform sim.expect('S18 shop queue', 'shop id', 'sim-lab-claim-' || v_claim::text,
        (select id from public.shops where market_slug='sim-lab'));
    perform sim.expect('S18 shop queue', 'claim approved', 'approved',
        (select status from public.shop_claims where id=v_claim));
    begin
        perform public.review_shop_claim(v_claim, 'rejected', null);
        perform sim.expect('S18 shop queue', 're-review refused', '22023', 'accepted');
    exception when others then
        perform sim.expect('S18 shop queue', 're-review refused', '22023', sqlstate);
    end;
end $$;

-- S19: ownership claim updates existing shop in place. Existing non-null
-- fields are preserved (coalesce keeps shop value); missing fields can be filled.
do $$
declare v_uid uuid := gen_random_uuid(); v_claim bigint; v_shop text;
begin
    insert into auth.users (id, created_at) values (v_uid, now()) on conflict do nothing;
    select id into v_shop from public.shops where market_slug='sim-lab' limit 1;
    -- Shop already has phone from S18; ownership claim should not overwrite it.
    insert into public.shop_claims (user_id, market_slug, shop_id, name, phone, whatsapp)
    values (v_uid, 'sim-lab', v_shop, 'محل تجريبي', '+213555999888', '+213555999888')
    returning id into v_claim;
    perform public.review_shop_claim(v_claim, 'approved', null);
    perform sim.expect('S19 ownership', 'still one shop', '1',
        (select count(*)::text from public.shops where market_slug='sim-lab'));
    perform sim.expect('S19 ownership', 'verified_owner', 'true',
        (select verified_owner::text from public.shops where id=v_shop));
    perform sim.expect('S19 ownership', 'existing phone preserved', '+213555000111',
        (select phone from public.shops where id=v_shop));
    perform sim.expect('S19 ownership', 'missing whatsapp filled', '+213555999888',
        (select whatsapp from public.shops where id=v_shop));
end $$;

-- S20: cross-market shop claim refused.
do $$
declare v_uid uuid := gen_random_uuid(); v_claim bigint; v_shop text;
begin
    insert into auth.users (id, created_at) values (v_uid, now()) on conflict do nothing;
    select id into v_shop from public.shops where market_slug='sim-lab' limit 1;
    insert into public.shop_claims (user_id, market_slug, shop_id, name)
    values (v_uid, 'sntp-el-hamiz', v_shop, 'x')
    returning id into v_claim;
    begin
        perform public.review_shop_claim(v_claim, 'approved', null);
        perform sim.expect('S20 cross-market', 'refused', '22023', 'accepted');
    exception when others then
        perform sim.expect('S20 cross-market', 'refused', '22023', sqlstate);
    end;
end $$;

-- S21: non-reviewer authenticated caller cannot review.
do $$
declare
    v_uid uuid := gen_random_uuid();
    v_claim bigint;
    v_result text := 'accepted';
begin
    insert into auth.users (id, created_at) values (v_uid, now()) on conflict do nothing;
    insert into public.shop_claims (user_id, market_slug, name)
    values (v_uid, 'sim-lab', 'محل مرفوض من غير مراجع')
    returning id into v_claim;
    perform set_config('request.jwt.claims', json_build_object('sub', v_uid, 'role', 'authenticated')::text, true);
    perform set_config('app.test_uid', v_uid::text, true);
    set local role authenticated;
    begin
        perform public.review_shop_claim(v_claim, 'rejected', null);
        v_result := 'accepted';
    exception when others then
        v_result := sqlstate;
    end;
    reset role;
    perform set_config('app.test_uid', '', true);
    perform sim.expect('S21 review gate', 'non-reviewer refused', '42501', v_result);
end $$;

-- S22: forecasts - one row per person per day, edit replaces, other day untouched.
select sim.reset('sim-lab');
do $$
declare
    u1 uuid := gen_random_uuid();
    u2 uuid := gen_random_uuid();
    u3 uuid := gen_random_uuid();
    d1 date := (now() at time zone 'Africa/Algiers')::date;
begin
    insert into auth.users (id, created_at) values (u1, now()), (u2, now()), (u3, now()) on conflict do nothing;
    insert into public.market_forecast (market_slug, applies_on, user_id, device_id, status, opens_at, closes_at)
    values ('sim-lab', d1 + 1, u1, 'sim-f1', 'open', '07:00', '13:00'),
           ('sim-lab', d1 + 1, u2, 'sim-f2', 'open', null, null),
           ('sim-lab', d1 + 1, u3, 'sim-f3', 'closed', null, null),
           ('sim-lab', d1 + 2, u1, 'sim-f1', 'closed', null, null);
    insert into public.market_forecast (market_slug, applies_on, user_id, device_id, status)
    values ('sim-lab', d1 + 1, u3, 'sim-f3', 'open')
    on conflict (market_slug, applies_on, user_id)
    do update set status = excluded.status, updated_at = now();
    perform sim.expect('S22 forecasts', 'one row per person per day', '3',
        (select count(*)::text from public.market_forecast where market_slug='sim-lab' and applies_on = d1 + 1));
    perform sim.expect('S22 forecasts', 'edit replaces row', 'open',
        (select status from public.market_forecast where market_slug='sim-lab' and applies_on = d1 + 1 and user_id = u3));
    perform sim.expect('S22 forecasts', 'other day untouched', 'closed',
        (select status from public.market_forecast where market_slug='sim-lab' and applies_on = d1 + 2 and user_id = u1));
end $$;

-- S23: two markets isolated - votes in sim-lab must not affect sntp-el-hamiz.
select sim.reset('sim-lab');
select sim.vote('sim-lab', 'sim-a', 'open', 0);
select sim.vote('sim-lab', 'sim-b', 'open', 0);
select sim.vote('sim-lab', 'sim-c', 'open', 0);
select sim.expect('S23 isolation', 'sim-lab open', 'open', status) from sim.state('sim-lab');
select sim.expect('S23 isolation', 'el-hamiz unchanged', 'unknown',
    (select status from public.market_state where market_slug='sntp-el-hamiz'));

-- S24: daily vote affects only today's computed state; history rows persist by day.
select sim.reset('sim-lab');
select public.snapshot_day('sim-lab', 'open', '07:00', '13:00', 1.0, 'traders',
       timestamptz '2026-11-27 09:00:00+01');
select public.snapshot_day('sim-lab', 'closed', null, null, 1.0, 'traders',
       timestamptz '2026-11-28 09:00:00+01');
select sim.expect('S24 history', 'day 27 open', 'open',
    coalesce((select status from public.state_history where market_slug='sim-lab' and day=date '2026-11-27'), '<null>'));
select sim.expect('S24 history', 'day 28 closed', 'closed',
    coalesce((select status from public.state_history where market_slug='sim-lab' and day=date '2026-11-28'), '<null>'));
select sim.expect('S24 history', 'two rows', '2',
    (select count(*)::text from public.state_history where market_slug='sim-lab'));

-- Report
select n, scenario, check_name, expected, actual, pass
from sim.results order by n;

select count(*) as total,
       count(*) filter (where pass) as passed,
       count(*) filter (where not pass) as failed
from sim.results;

do $$
declare f int;
begin
    select count(*) into f from sim.results where not pass;
    if f > 0 then
        raise exception 'simulation failed: % check(s)', f;
    end if;
end $$;

-- Cleanup: leave no simulation residue in a shared DB.
select sim.reset('sim-lab');
delete from public.market_schedule where market_slug = 'sim-lab';
delete from public.market_state    where market_slug = 'sim-lab';
delete from public.markets         where slug = 'sim-lab';
drop schema if exists sim cascade;
