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
