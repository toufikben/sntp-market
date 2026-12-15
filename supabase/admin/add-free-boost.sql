-- 0010-free-boost.sql — one free 7-day market ad per month for active Pro.
--
-- The entitlement is the subscription itself: claim-free-boost checks the
-- device entitlements row (tier pro/boutique, not expired - Play subs,
-- first-500 promo and admin grants all count, they are all "active Pro"),
-- then grants at most one campaign per user per Africa/Algiers calendar
-- month. No owner action per month; the owner keeps a kill switch by
-- revoking the grant, same as any entitlement.
--
-- Idempotent: safe to re-run in the SQL Editor.

create table if not exists public.free_boost_claims (
    user_id     uuid not null references auth.users(id) on delete cascade,
    period      text not null,          -- 'YYYY-MM' in Africa/Algiers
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
-- Writes only via the claim-free-boost edge function (service role).
