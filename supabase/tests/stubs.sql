\set ON_ERROR_STOP on
-- Supabase roles absent from stock postgres:15.
do $$ begin
    if not exists (select 1 from pg_roles where rolname = 'anon') then create role anon nologin; end if;
    if not exists (select 1 from pg_roles where rolname = 'authenticated') then create role authenticated nologin; end if;
    if not exists (select 1 from pg_roles where rolname = 'service_role') then create role service_role nologin bypassrls; end if;
end $$;

-- Auth schema/helpers. auth.uid() always null here: RLS write paths are tested
-- through their security-definer functions, not by impersonating a user.
-- Supabase's event triggers create this view lazily; stock postgres lacks it.
create or replace view pg_policies as
select
    n.nspname as schemaname,
    c.relname as tablename,
    p.polname as policyname,
    case p.polcmd when 'r' then 'SELECT' when 'a' then 'ALL'
                  when 'w' then 'UPDATE' when 'd' then 'DELETE'
                  when 'i' then 'INSERT' end as cmd,
    pg_get_expr(p.polqual, p.polrelid) as using_expression,
    pg_get_expr(p.polwithcheck, p.polrelid) as with_check
from pg_policy p
join pg_class c on c.oid = p.polrelid
join pg_namespace n on n.oid = c.relnamespace;

create schema if not exists auth;
-- Tests can impersonate a user with `set app.test_uid = '<uuid>'`; with no
-- setting this stays null, exactly like an anonymous request.
create or replace function auth.uid() returns uuid language sql stable as $$
    select nullif(current_setting('app.test_uid', true), '')::uuid;
$$;
create or replace function auth.role() returns text language sql stable as $$ select 'anon'::text $$;
create table if not exists auth.users (
    id uuid primary key,
    email text,
    email_confirmed_at timestamptz,
    created_at timestamptz not null default now()
);

-- pg_cron is not in the official postgres:15 image; the schema's extension line
-- is stripped by identity.sql and replaced with these syntax-only stubs.
create schema if not exists cron;
create table if not exists cron.job (jobid bigserial primary key, jobname text unique, schedule text, command text);
create or replace function cron.unschedule(p_jobname text) returns boolean language sql as $$
    delete from cron.job where jobname = p_jobname returning true;
$$;
create or replace function cron.schedule(p_job text, p_schedule text, p_command text)
returns bigint language sql as $$
    insert into cron.job (jobname, schedule, command) values (p_job, p_schedule, p_command)
    on conflict (jobname) do update set schedule = excluded.schedule returning jobid;
$$;

-- Storage (used by later phases; defined here for syntax checking).
create schema if not exists storage;
create table if not exists storage.buckets (
    id text primary key, name text not null, public boolean not null default false
);
