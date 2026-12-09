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
