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

-- Reinstall on the same device: the new anonymous identity inherits the old
-- reputation and the old row loses its device_id, so unique(device_id) is free.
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
    if v_rep <> 180 then raise exception 'reputation not transferred: %', v_rep; end if;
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
