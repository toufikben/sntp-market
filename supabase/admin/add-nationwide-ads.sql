-- VIP national reach for paid campaigns.
--
-- Run once on an existing project (schema.sql already carries the column for
-- fresh installs). Safe to re-run.
--
-- Why: until now an ad campaign belonged to exactly one market, and the app's
-- Ads tab asked only for that market's slug. A boutique that paid for VIP was
-- therefore invisible to anyone browsing a different market. `nationwide = true`
-- makes one campaign appear on every market's Ads tab.
--
-- Nothing else changes: the 10-item cap and the 10-day window stay enforced by
-- ad_items_limit() and ad_package_window(); RLS already publishes a campaign
-- only while it is active and inside its window.

alter table public.ad_campaigns
    add column if not exists nationwide boolean not null default false;

-- Reading is already governed by read_live_campaigns / read_live_items, which
-- do not filter by market — the market filter was client-side only. Keeping it
-- that way means no policy rewrite is needed.

comment on column public.ad_campaigns.nationwide is
    'VIP: show this campaign in every market''s Ads tab, not only market_slug.';
