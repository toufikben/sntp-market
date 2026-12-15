-- 0009-live-trader-tally.sql — recompute reads trader_votes live.
--
-- The live tally now unions today's trader votes (one current row per
-- trader, distance-tier weighted) with guest reports, deduplicated by
-- device: a trader's current vote supersedes their reports rows for the
-- day, so nobody counts twice. Trader devices are excluded from the
-- immediate reputation judging in recompute - they are judged once at
-- cutoff by score_trader_vote_day instead.
--
-- Known limitation: the opens/closes hours picked for the card still come
-- from reports rows (a trader's first vote writes one with their hours);
-- an edit that changes only the hours reflects in the day snapshot at
-- scoring time, not instantly.
--
-- Idempotent: safe to re-run in the SQL Editor.

create or replace function public.recompute_market_state(p_slug text)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    m            public.markets%rowtype;
    ov           public.market_override%rowtype;
    v_open_w     double precision := 0;
    v_closed_w   double precision := 0;
    v_total_w    double precision := 0;
    v_devices    int := 0;
    v_conf       double precision := 0;
    v_status     text := 'unknown';
    v_opens      text := null;
    v_closes     text := null;
    v_prev_status text;
    v_evidence   timestamptz;
    v_snapshot   timestamptz;
    v_evidence_trader timestamptz;
begin
    select * into m from public.markets where slug = p_slug and active;
    if not found then return; end if;

    -- What the screen says right now. Reputation must only move when this
    -- actually changes, not on every cron pass.
    select status into v_prev_status
      from public.market_state where market_slug = p_slug;
    -- A brand-new market has no row yet; coalesce so the comparison below works.
    v_prev_status := coalesce(v_prev_status, 'unknown');

    -- 1) تجاوز الإدارة يتقدّم دائماً
    select * into ov from public.market_override
     where market_slug = p_slug and expires_at > now();

    if found then
        -- An upsert, not an update. `update ... where market_slug = p_slug` wrote
        -- nothing at all when the row did not exist — a market added to `markets`
        -- without the matching `market_state` insert (any second market, or a
        -- project where that one line was skipped) accepted votes, computed a
        -- consensus, and then discarded it: the client's query returned an empty
        -- set, `fetchState` fell back to the seed, and the traders' reports never
        -- reached the screen. The single shipped market happens to have its row,
        -- which is why this never showed.
        insert into public.market_state as ms (
            market_slug, status, opens_at, closes_at, reason_ar, reason_fr,
            confidence, reporters_count, source, updated_at
        ) values (
            p_slug, ov.status, ov.opens_at, ov.closes_at, ov.reason_ar, ov.reason_fr,
            1.0, 0, 'admin', ov.updated_at
        )
        on conflict (market_slug) do update set
            status = excluded.status,
            opens_at = excluded.opens_at,
            closes_at = excluded.closes_at,
            reason_ar = excluded.reason_ar,
            reason_fr = excluded.reason_fr,
            confidence = excluded.confidence,
            reporters_count = excluded.reporters_count,
            source = excluded.source,
            -- The age of the decision, not of this cron pass. Stamping now() here
            -- made an official closure issued six hours ago look like it had been
            -- confirmed seconds ago, on the one card people trust most.
            updated_at = excluded.updated_at;

        -- An official closure is the most important row in the history; it used
        -- to be lost because this branch returned before writing it.
        -- NULL on purpose, unlike the traders' branch: an override is a standing
        -- instruction that covers every day it is valid for, so each pass has to
        -- stamp the day it is covering. Passing `ov.updated_at` would mark only the
        -- day the closure was announced and leave the rest of a three-day shutdown
        -- looking like nobody knew.
        perform public.snapshot_day(p_slug, ov.status, ov.opens_at, ov.closes_at, 1.0, 'admin', null);
        return;
    end if;

    -- 2) التصويتات: أحدث تصويت لكل جهاز داخل آخر 3 ساعات
    --
    --  الوثائق تقول إن الوزن = القرب × السمعة × الحداثة، لكن الحداثة كانت
    --  تُحسب صفراً عند الإدخال ثم تُهمَل هنا، فتصويت عمره ساعتان ونصف كان
    --  يزن مثل تصويت عمره دقيقة. تُطبَّق هنا على وزن التصويت المخزّن.
    with latest as (
        select distinct on (device_id)
            device_id, status, opens_at, closes_at,
            server_time, distance_m, weight,
            public.observed_at(client_time, server_time) as seen_at
        from public.reports
        where market_slug = p_slug
          and counted
          -- A trader's current vote supersedes their reports rows today;
          -- counting both would double-count the same person.
          and not exists (select 1 from public.trader_votes tv
                where tv.device_id = reports.device_id
                  and tv.market_slug = p_slug
                  and tv.day = (now() at time zone m.timezone)::date)
          -- The window is on when the trader saw it, not on when the vote
          -- reached us: a queue flushed at noon must not resurrect last night.
          and public.observed_at(client_time, server_time) > now() - interval '3 hours'
        -- Newest by observation. Ordering by arrival let an old queued vote
        -- outrank a newer live one and become "the latest vote from this device".
        order by device_id, seen_at desc
    ), aged as (
        select
            status, opens_at, closes_at,
            coalesce(weight, 0) * (case
                when extract(epoch from (now() - seen_at)) / 60.0 <= 45  then 1.0
                when extract(epoch from (now() - seen_at)) / 60.0 <= 90  then 0.7
                when extract(epoch from (now() - seen_at)) / 60.0 <= 180 then 0.4
                else 0.0
            end) as w
        from latest
        union all
        -- Trader votes: one current row per trader, weighted by distance
        -- tier (inside / near / remote-20km) x reputation, recency on update.
        select
            tv.status, tv.opens_at, tv.closes_at,
            public.trader_vote_weight(tv.distance_m, coalesce(d.reputation, 100), m.vote_radius_m, m.far_radius_m)
            * (case
                when extract(epoch from (now() - tv.updated_at)) / 60.0 <= 45  then 1.0
                when extract(epoch from (now() - tv.updated_at)) / 60.0 <= 90  then 0.7
                when extract(epoch from (now() - tv.updated_at)) / 60.0 <= 180 then 0.4
                else 0.0
            end) as w
        from public.trader_votes tv
        left join public.devices d on d.device_id = tv.device_id
        where tv.market_slug = p_slug
          and tv.day = (now() at time zone m.timezone)::date
          and tv.updated_at > now() - interval '3 hours'
    )
    select
        coalesce(sum(case when status = 'open'   then w else 0 end), 0),
        coalesce(sum(case when status = 'closed' then w else 0 end), 0),
        coalesce(sum(w), 0),
        count(*) filter (where w > 0)
    into v_open_w, v_closed_w, v_total_w, v_devices
    from aged;

    if v_total_w > 0 then
        -- الفائز يجب أن يحقق 60% من الوزن
        if v_open_w >= 0.6 * v_total_w then
            v_status := 'open';
            v_conf   := v_open_w / v_total_w;
        elsif v_closed_w >= 0.6 * v_total_w then
            v_status := 'closed';
            v_conf   := v_closed_w / v_total_w;
        else
            v_status := 'unknown';
            v_conf   := greatest(v_open_w, v_closed_w) / v_total_w;
        end if;

        -- لا نعتمد إلا بإجماع 3 أجهزة مختلفة على الأقل
        if v_devices < 3 then
            v_status := 'unknown';
            v_conf   := v_conf * (v_devices::double precision / 3.0);
        end if;

        -- وقت الفتح/الإغلاق من أحدث تصويت في الجهة الفائزة
        if v_status in ('open','closed') then
            -- Per column, and the newest row that actually carries a value — not the
            -- newest row.
            --
            -- The hours must come from the most recently *observed* vote, not the
            -- most recently delivered one: a queued vote from 06:00 arriving at
            -- noon would otherwise overwrite the hours a trader reported at 11:45.
            -- But `limit 1` took that newest row whole, nulls included, and a
            -- "closed" vote normally carries no hour at all: one trader tapping
            -- «مغلق» at 14:05 erased the closing time another trader reported at
            -- 14:00 — the card dropped from «يغلق 14:00» back to a bare «مغلق», and
            -- the calendar lost it too. Each column keeps its own newest non-null
            -- value; a vote that knows only one hour still contributes that one.
            -- Two scalar subqueries, not one row and not a CTE: plpgsql substitutes
            -- `into` only in a plain SELECT, and each column needs its own "newest
            -- non-null" anyway.
            select
                (select r.opens_at from public.reports r
                  where r.market_slug = p_slug
                    and r.counted
                    and r.status = v_status
                    and r.opens_at is not null
                    and public.observed_at(r.client_time, r.server_time) > now() - interval '3 hours'
                  order by public.observed_at(r.client_time, r.server_time) desc
                  limit 1),
                (select r.closes_at from public.reports r
                  where r.market_slug = p_slug
                    and r.counted
                    and r.status = v_status
                    and r.closes_at is not null
                    and public.observed_at(r.client_time, r.server_time) > now() - interval '3 hours'
                  order by public.observed_at(r.client_time, r.server_time) desc
                  limit 1)
            into v_opens, v_closes;
        end if;
    end if;

    -- updated_at is the evidence timestamp the screen prints ("آخر تحديث") and the
    -- client uses to decide whether to show the stale warning. Two wrong versions
    -- came before this one: now() on every cron pass made a state built from a
    -- three-hour-old vote look seconds old, and tying it to the moment the status
    -- last changed made a market confirmed again ten minutes ago look stale
    -- because the status had not flipped. The honest value is when the newest
    -- counted vote was *observed*: that is the age of the information on screen.
    -- It used to read server_time, so a vote flushed an hour after the trader
    -- tapped it arrived looking brand new.
    select max(public.observed_at(client_time, server_time)) into v_evidence
      from public.reports
     where market_slug = p_slug
       and counted
       and public.observed_at(client_time, server_time) > now() - interval '3 hours';

    select max(updated_at) into v_evidence_trader
      from public.trader_votes
     where market_slug = p_slug
       and day = (now() at time zone m.timezone)::date
       and updated_at > now() - interval '3 hours';
    v_evidence := greatest(v_evidence, v_evidence_trader);

    -- The day written into the archive is the day of the evidence that *won*, not
    -- the newest vote of any side. Three traders seeing «open» at 23:50 and one
    -- dissenter at 00:02 still produce «open», but v_evidence would be 00:02 and
    -- that verdict would land on tomorrow's cell — a day nobody confirmed as open.
    -- For an unconfirmed verdict there is no winning side, so the newest vote is
    -- the evidence: it is what made the answer uncertain.
    v_snapshot := v_evidence;
    if v_status in ('open','closed') then
        select max(public.observed_at(client_time, server_time)) into v_snapshot
          from public.reports
         where market_slug = p_slug
           and counted
           and status = v_status
           and public.observed_at(client_time, server_time) > now() - interval '3 hours';

        select max(updated_at) into v_evidence_trader
          from public.trader_votes
         where market_slug = p_slug
           and day = (now() at time zone m.timezone)::date
           and status = v_status
           and updated_at > now() - interval '3 hours';
        v_snapshot := greatest(v_snapshot, v_evidence_trader);
    end if;

    -- Same upsert, same reason: the traders' verdict must survive a market whose
    -- `market_state` row was never created.
    insert into public.market_state as ms (
        market_slug, status, opens_at, closes_at, reason_ar, reason_fr,
        confidence, reporters_count, source, updated_at
    ) values (
        p_slug, v_status, v_opens, v_closes, null, null,
        round(v_conf::numeric, 3), v_devices,
        case when v_devices > 0 then 'traders' else 'seed' end,
        v_evidence
    )
    on conflict (market_slug) do update set
        status          = excluded.status,
        opens_at        = excluded.opens_at,
        closes_at       = excluded.closes_at,
        reason_ar       = excluded.reason_ar,
        reason_fr       = excluded.reason_fr,
        confidence      = excluded.confidence,
        reporters_count = excluded.reporters_count,
        -- Provenance has to describe what is actually behind the row. This used to
        -- be hardcoded 'traders', so a market nobody had voted on since it was
        -- created still claimed its source was the traders' votes: the card printed
        -- "لا بيانات اليوم" and, two lines under it, "المصدر: تصويت التجار" —
        -- attribution for votes that do not exist, on the one screen built to be
        -- trusted at a glance. With no counted devices the answer is the seed.
        source          = excluded.source,
        -- coalesce, not a plain assignment: a row that has evidence keeps it when a
        -- quiet pass finds nothing. Losing it turned a day the traders reported into
        -- «لا بيانات اليوم» the moment the votes aged out of the window, on a day
        -- the calendar one tap away still recorded as open.
        updated_at      = coalesce(excluded.updated_at, ms.updated_at);

    -- A day nobody reported on is not a day the traders disagreed about. This
    -- function runs from cron every five minutes, so with no reports v_status is
    -- 'unknown' and snapshot_day's unknown branch still wrote a row for today:
    -- the calendar then showed "unconfirmed" for days the app had simply never
    -- heard about, and the honest "لا سجل بعد" state became unreachable.
    -- An unknown verdict is only worth recording when someone actually voted.
    if v_status <> 'unknown' or v_total_w > 0 then
        perform public.snapshot_day(p_slug, v_status, v_opens, v_closes, v_conf, 'traders', v_snapshot);
    end if;

    -- Reputation: a vote that matched the consensus raises the device; a lone
    -- dissent lowers it. Until now this column kept its default forever while the
    -- app told users their score comes from agreeing with later consensus.
    --
    -- It must move only on a real *change* of state. This function runs every five
    -- minutes from cron and after every insert; rewarding on each run would push
    -- every trader to 180 within an hour and make the weight meaningless.
    -- Scores stay in 40..180: one bad day must not make a trader worthless, and
    -- one good day must not make a stranger authoritative.
    if v_status in ('open','closed') and v_prev_status is distinct from v_status then
        -- One vote per device is judged: the same one the consensus above was built
        -- from. Scoring *every* report was the opposite of what the screen promises,
        -- and it punished the best reporters. A trader who reports "open" at 08:00
        -- and then "closed" at 08:25, because he watched it shut, agreed with the
        -- consensus on his newest observation and was still docked 3 for the one he
        -- had correctly superseded — so diligence cost him score, and the more
        -- often a trader updated his answer the lower his weight fell.
        --
        -- Each report is still scored at most once (scored_at), so a state that
        -- flips back and forth cannot be farmed. The marking and the reward happen
        -- in the same statement, which is what makes that guarantee hold.
        with latest as (
            select distinct on (r.device_id)
                r.id, r.device_id, r.status, r.scored_at,
                -- Observed time, not arrival: a vote queued inside the market and
                -- flushed at noon must not be scored as if it were cast then.
                public.observed_at(r.client_time, r.server_time) as seen_at
            from public.reports r
            where r.market_slug = p_slug
              and r.counted
              and public.observed_at(r.client_time, r.server_time) > now() - interval '3 hours'
            -- `id desc` breaks a tie between two votes observed in the same
            -- second; without it the choice is arbitrary and a device could be
            -- judged on the older of the two.
            order by r.device_id, seen_at desc, r.id desc
        ), judged as (
            update public.reports r
               set scored_at = now()
              from latest l
             where r.id = l.id
               -- The newest observation is the one under judgement, and it is
               -- judged once. Filtering on scored_at *inside* the DISTINCT ON
               -- above would have made an older, already-superseded vote the
               -- "latest" the moment the real one was scored.
               and l.scored_at is null
               -- Trader devices are judged once at cutoff scoring instead;
               -- scoring their reports row here too would double-adjust.
               and not exists (select 1 from public.trader_votes tv
                     where tv.device_id = l.device_id
                       and tv.market_slug = p_slug
                       and tv.day = (now() at time zone m.timezone)::date)
               -- Only a *fresh* contradiction is judged at all. A trader who
               -- reported "open" at 12:30 was right at the time; when the market
               -- closes at 14:00 his vote is still inside the 3-hour window but
               -- must not be scored as a dissent, or the honest early reporter is
               -- punished by hindsight alone. Left unmarked on purpose: if the
               -- consensus later reaches his answer, that same vote is rewarded
               -- then, which is the outcome he earned.
               and (l.status = v_status or l.seen_at > now() - interval '45 minutes')
            returning l.device_id, l.status, l.seen_at
        )
        update public.devices d set
            votes_agreed    = d.votes_agreed
                              + case when j.status = v_status then 1 else 0 end,
            votes_dissented = d.votes_dissented
                              + case when j.status <> v_status then 1 else 0 end,
            reputation = least(180, greatest(40,
                d.reputation
                + case when j.status = v_status then 4 else -3 end
            ))
        from judged j
        where d.device_id = j.device_id;
    end if;
end;
$$
