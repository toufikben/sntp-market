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
