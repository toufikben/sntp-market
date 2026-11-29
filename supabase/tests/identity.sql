\set ON_ERROR_STOP on
\i supabase/tests/stubs.sql
-- Strip pg_cron only: not present in postgres:15. Everything else runs verbatim.
\! sed '/create extension if not exists "pg_cron"/d' supabase/schema.sql > /tmp/sntp-schema.sql
\i /tmp/sntp-schema.sql
-- Re-running the schema must not create duplicate policies/triggers or fail.
\i /tmp/sntp-schema.sql

-- No direct-client write policy on reports: with RLS enabled and no policy,
-- an INSERT by an `authenticated` caller must be rejected. The old
-- `with check (true)` policy made this succeed, so this is a behavioral test.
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
reset role;

-- Identity tables exist and are readable by the service role (ON_ERROR_STOP
-- turns a missing table into a failure here).
select count(*) from public.profiles;
select count(*) from public.integrity_grants;

-- Both identity tables have RLS enabled; integrity_grants has no client policy
-- at all (only the service role may touch it).
select c.relname, c.relrowsecurity from pg_class c
join pg_namespace n on n.oid = c.relnamespace
where n.nspname = 'public' and c.relname in ('profiles','integrity_grants');
do $$
begin
    if not (select c.relrowsecurity from pg_class c
            join pg_namespace n on n.oid = c.relnamespace
            where n.nspname = 'public' and c.relname = 'profiles') then
        raise exception 'RLS not enabled on profiles';
    end if;
    if not (select c.relrowsecurity from pg_class c
            join pg_namespace n on n.oid = c.relnamespace
            where n.nspname = 'public' and c.relname = 'integrity_grants') then
        raise exception 'RLS not enabled on integrity_grants';
    end if;
end $$;
select 1/0 where exists (
    select 1 from pg_policy p
    join pg_class c on c.oid = p.polrelid
    join pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'public' and c.relname = 'integrity_grants'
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
