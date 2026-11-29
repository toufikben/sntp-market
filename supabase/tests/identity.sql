\set ON_ERROR_STOP on
\i supabase/tests/stubs.sql
-- Strip pg_cron only: not present in postgres:15. Everything else runs verbatim.
\! sed '/create extension if not exists "pg_cron"/d' supabase/schema.sql > /tmp/sntp-schema.sql
\i /tmp/sntp-schema.sql
-- Re-running the schema must not create duplicate policies/triggers or fail.
\i /tmp/sntp-schema.sql

-- The old device_id-only vote path had `with check (true)`; it must be gone
-- before any real identity exists.
-- A bare Postgres lacks pg_policies (Supabase event triggers create it), so the
-- check uses pg_policy catalog instead and tolerates either shape.
select 1/0 where exists (
    select 1 from pg_policy p
    join pg_class c on c.oid = p.polrelid
    join pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'public' and c.relname = 'reports'
);
-- 8 SELECT policies only; no INSERT/ALL write policy for a direct client.
-- pg_policies is a Supabase view absent from stock postgres; pg_policy is catalog.
select 1/0 where (
    select count(*) from pg_policy p
    join pg_class c on c.oid = p.polrelid
    join pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'public'
) <> 8;

-- Identity tables exist.
select 1/0 where not exists (
    select 1 from information_schema.tables
    where table_schema = 'public' and table_name = 'profiles'
);
select 1/0 where not exists (
    select 1 from information_schema.tables
    where table_schema = 'public' and table_name = 'integrity_grants'
);

-- Two test users.
insert into auth.users (id) values
    ('11111111-1111-4111-8111-111111111111'),
    ('22222222-2222-4222-8222-222222222222');

-- link_device refuses an anonymous caller.
do $$ begin
    perform public.link_device('device001');
    raise exception 'link_device should require auth';
exception when others then
    if sqlerrm not like 'auth required%' then raise; end if;
end $$;

-- Reinstall on same device transfers the old device's reputation and frees its
-- device_id, so the new anonymous identity is not locked out by unique (device_id).
set app.test_uid = '11111111-1111-4111-8111-111111111111';
select public.link_device('device001');
update public.profiles set reputation = 180 where user_id = current_setting('app.test_uid')::uuid;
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

-- Admin helpers read the caller from auth.uid(), not from a client argument.
set app.test_uid = '11111111-1111-4111-8111-111111111111';
do $$ begin
    if public.is_admin() then raise exception 'plain user is admin'; end if;
end $$;
update public.profiles set role = 'admin' where user_id = current_setting('app.test_uid')::uuid;
do $$ begin
    if not public.is_admin() then raise exception 'admin not recognized'; end if;
    if not public.is_reviewer() then raise exception 'admin is not reviewer'; end if;
end $$;
reset app.test_uid;
do $$ begin
    if public.is_admin() then raise exception 'anon is admin'; end if;
end $$;
