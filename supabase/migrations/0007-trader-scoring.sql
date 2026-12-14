-- 0007-trader-scoring.sql — cutoff scoring for trader_votes.
--
-- Each trader vote is judged ONCE, at/after its day's cutoff, against the
-- day's final verdict - never live, never repeatedly. Magnitudes mirror the
-- reports scoring in recompute_market_state (+4 agreed / -3 dissented,
-- reputation clamped to [40, 180], devices counters), so a trader's standing
-- moves the same way whichever path recorded the vote.
--
-- Verdict source, in order:
--   1. the day's snapshot in state_history (admin override or live consensus
--      already settled it),
--   2. the trader tally itself (weighted, >= 3 voters, winning share >= 0.6 -
--      the same confirmation rule recompute uses).
-- An inconclusive day stamps nothing: a later override snapshot can still
-- settle it within the retention window, and nobody is punished for a day
-- nobody could confirm.
--
-- Idempotent: scored rows are never re-judged (scored_at guard).

create or replace function public.score_trader_vote_day(p_slug text, p_day date)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    m       public.markets%rowtype;
    v_open  double precision := 0;
    v_closed double precision := 0;
    v_voters int := 0;
    v_verdict text := null;
    v_scored int := 0;
begin
    select * into m from public.markets where slug = p_slug and active;
    if not found then
        return jsonb_build_object('slug', p_slug, 'day', p_day, 'scored', 0, 'verdict', null);
    end if;

    -- Weighted tally over unscored rows, using each device's CURRENT
    -- reputation (weights are a function of standing at scoring time).
    select
        coalesce(sum(case when tv.status = 'open'
            then public.trader_vote_weight(tv.distance_m, coalesce(d.reputation, 100), m.vote_radius_m, m.far_radius_m)
            else 0 end), 0),
        coalesce(sum(case when tv.status = 'closed'
            then public.trader_vote_weight(tv.distance_m, coalesce(d.reputation, 100), m.vote_radius_m, m.far_radius_m)
            else 0 end), 0),
        count(*)
      into v_open, v_closed, v_voters
      from public.trader_votes tv
      left join public.devices d on d.device_id = tv.device_id
     where tv.market_slug = p_slug
       and tv.day = p_day
       and tv.scored_at is null;

    if v_voters = 0 then
        return jsonb_build_object('slug', p_slug, 'day', p_day, 'scored', 0, 'verdict', null);
    end if;

    select status into v_verdict
      from public.state_history
     where market_slug = p_slug and day = p_day
       and status in ('open', 'closed')
     limit 1;

    if v_verdict is null and v_voters >= 3 then
        if v_open + v_closed > 0 then
            if v_open / (v_open + v_closed) >= 0.6 then
                v_verdict := 'open';
            elsif v_closed / (v_open + v_closed) >= 0.6 then
                v_verdict := 'closed';
            end if;
        end if;
    end if;

    if v_verdict is null then
        -- Inconclusive: stamp nothing, judge nobody.
        return jsonb_build_object('slug', p_slug, 'day', p_day, 'scored', 0, 'verdict', null);
    end if;

    with judged as (
        update public.trader_votes tv
           set weight_at_cutoff = public.trader_vote_weight(
                   tv.distance_m,
                   coalesce(d.reputation, 100),
                   m.vote_radius_m,
                   m.far_radius_m
               ),
               scored_at = now()
          from public.devices d
         where tv.market_slug = p_slug
           and tv.day = p_day
           and tv.scored_at is null
           and d.device_id = tv.device_id
        returning tv.device_id, tv.status
    )
    update public.devices d set
        votes_agreed    = d.votes_agreed + case when j.status = v_verdict then 1 else 0 end,
        votes_dissented = d.votes_dissented + case when j.status <> v_verdict then 1 else 0 end,
        reputation = least(180, greatest(40,
            d.reputation + case when j.status = v_verdict then 4 else -3 end
        ))
      from judged j
     where d.device_id = j.device_id;

    get diagnostics v_scored = row_count;

    return jsonb_build_object(
        'slug', p_slug, 'day', p_day, 'scored', v_scored, 'verdict', v_verdict
    );
end;
$$;

create or replace function public.score_all_unscored_trader_vote_days()
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    r record;
    v_total int := 0;
    v_result jsonb;
begin
    for r in
        select distinct market_slug, day
          from public.trader_votes
         where scored_at is null
         order by market_slug, day
    loop
        v_result := public.score_trader_vote_day(r.market_slug, r.day);
        v_total := v_total + coalesce((v_result ->> 'scored')::int, 0);
    end loop;
    return jsonb_build_object('scored', v_total);
end;
$$;

revoke all on function public.score_trader_vote_day(text, date) from public;
revoke all on function public.score_all_unscored_trader_vote_days() from public;
-- No client grants: scoring runs only from the retention workflow
-- (Management API, owner token) after each day's cutoff has passed.
