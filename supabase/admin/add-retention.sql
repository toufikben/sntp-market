-- 0005-retention-and-vote-cap.sql — 30-day retention + settled-day vote cap.
--
-- Two bounds keep the database from filling with votes nobody needs:
--
--   1. Retention: vote-level history (reports, trader votes, daily snapshots,
--      past forecasts) lives 30 days. The History tab reads the same window
--      (HISTORY_DAYS = 31 in the client), so nothing visible disappears.
--      Accounts, shops, campaigns and devices are NOT history - they persist.
--
--   2. Settled-day cap: once today's counted vote reaches a weighted share
--      of 0.85 from at least 5 distinct voters, the day is settled and new
--      voters are refused politely (409). Existing voters may still edit
--      until vote_cutoff. A hard backstop per market
--      (markets.max_voters_per_day) caps the other direction. The live
--      confirmation rule is unchanged (>= 3 voters, winning share >= 0.6);
--      settling is stricter on purpose: it stops collection early only when
--      the answer is already overwhelming.
--
-- Idempotent: safe to re-run in the SQL Editor.

alter table public.markets
    add column if not exists max_voters_per_day int not null default 40
    check (max_voters_per_day >= 3);

alter table public.trader_votes
    add column if not exists distance_m double precision;

-- Deletes vote-level history older than the retention window and reports
-- what went. Called daily by the retention workflow (Management API).
create or replace function public.purge_old_market_data()
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    v_today date := (now() at time zone 'Africa/Algiers')::date;
    v_reports int := 0;
    v_votes int := 0;
    v_history int := 0;
    v_forecasts int := 0;
begin
    delete from public.reports
     where server_time < (v_today - interval '30 days');
    get diagnostics v_reports = row_count;

    delete from public.trader_votes
     where day < v_today - 30;
    get diagnostics v_votes = row_count;

    delete from public.state_history
     where day < v_today - 31;
    get diagnostics v_history = row_count;

    delete from public.market_forecast
     where applies_on < v_today - 30;
    get diagnostics v_forecasts = row_count;

    return jsonb_build_object(
        'reports', v_reports,
        'trader_votes', v_votes,
        'state_history', v_history,
        'market_forecast', v_forecasts
    );
end;
$$;

revoke all on function public.purge_old_market_data() from public;
-- No client grant on purpose: only the Management API (owner token) calls it.
