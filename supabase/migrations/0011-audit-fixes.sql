-- 0011-audit-fixes.sql — findings from the 2026-12-15 full audit (session 51).
--
-- 1. link_device theft chain: shops.owner_device was anon-readable and
--    link_device freed the previous owner's link unconditionally, so any
--    identity that learned a device string could steal its shop ownership.
--    Two-part fix: (a) link_device refuses to free a profile whose user has
--    a confirmed email (a trader identity); freeing an ANONYMOUS predecessor
--    (the reinstall path) still works. (b) clients no longer read the raw
--    column at all — see shops_public below.
-- 2. shops_public view (security_invoker): every shop column EXCEPT
--    owner_device, plus server-computed `mine`. Column revoked from
--    anon/authenticated on the table; market_forecast.device_id likewise
--    (the client selects explicit columns there and never needed it).
-- 3. review_shop_claim: an approved NEW-shop claim inserted the shop with
--    no owner at all, so the legitimate claimant failed every ownership
--    check afterwards. The insert now records owner_id + claimant device,
--    like the existing-shop branch always did.
-- 4. claim_promo: a live admin grant could be overwritten by a promo grant
--    (source flipped admin->promo). Live admin rows now return unchanged,
--    mirroring the live-Play protection.
-- 5. my_reputation: derived the device from a caller-supplied argument and
--    was granted to anon — anyone could read anyone's reputation. Now it
--    resolves the caller's own linked device from auth.uid(); anon revoked.
-- 6. recompute_market_state / recompute_all_markets were SECURITY DEFINER
--    with no REVOKE: callable by anon via RPC (forced recompute spam).
--    Revoked from public/anon/authenticated; service_role + owner only.
--    (The pg_cron recompute jobs run as the DB owner and are unaffected.)
-- 7. score_all_unscored_trader_vote_days scored TODAY too (no cutoff
--    guard): a manual run before close stamped scored_at from a live tally
--    and later edits never re-judged. Days are now skipped until their
--    vote_cutoff has passed.
-- 8. shops.claim_code: an unused secret-shaped column on an anon-readable
--    table. Dropped.
-- 9. service_role grants made explicit for the post-0002 tables (the early
--    GRANT ALL ran before they existed; later migrations granted only
--    authenticated SELECT and relied on default privileges).
-- 10. The pg_cron 'sntp-prune' job duplicated purge_old_market_data() with
--     a different window definition. The retention workflow is the single
--     pruner now; the cron job is unscheduled.
--
-- Idempotent: safe to re-run in the SQL Editor.

-- --------------------------------------------------------------- 1. link_device
create or replace function public.link_device(p_device text)
returns void language plpgsql security definer set search_path = public as $$
declare
    v_old uuid;
begin
    if auth.uid() is null then
        raise exception 'auth required';
    end if;
    select user_id into v_old
      from public.profiles where device_id = p_device and user_id <> auth.uid();
    if v_old is not null then
        -- Never free a confirmed trader identity's link: device strings were
        -- readable from shops/market_forecast, so freeing it let any new
        -- anonymous identity adopt the device (and with it, shop ownership).
        -- Freeing an anonymous predecessor stays allowed — that is the
        -- reinstall path this function exists for. A trader re-linking after
        -- a reinstall logs in as the SAME uid, so v_old excludes them above.
        if exists (
            select 1 from auth.users u
             where u.id = v_old and u.email_confirmed_at is not null
        ) then
            raise exception 'device already linked to a trader account'
                using errcode = '42501';
        end if;
        update public.profiles set device_id = null where user_id = v_old;
    end if;
    insert into public.profiles (user_id, device_id, linked_at)
    values (auth.uid(), p_device, now())
    on conflict (user_id) do update
        set device_id = excluded.device_id, linked_at = now();
end;
$$;

revoke all on function public.link_device(text) from public;
grant execute on function public.link_device(text) to authenticated;

-- ------------------------------------------------- 2. shops_public + revokes
-- shops_public.mine is computed by a DEFINER helper: the view runs
-- security_invoker for RLS (active-only rows), but the helper reads
-- profiles/owner state the caller may not hold privileges for, and
-- auth.uid() null (anon key without a session) must yield false, not NULL
-- (the client DTO field is non-null Boolean).
create or replace function public.shop_mine(p_owner_id uuid, p_owner_device text)
returns boolean language sql stable security definer set search_path = public as $$
    select coalesce(
        p_owner_id = auth.uid()
        or exists (
            select 1 from public.profiles p
             where p.user_id = auth.uid() and p.device_id = p_owner_device
        ),
        false
    );
$$;
revoke all on function public.shop_mine(uuid, text) from public;
grant execute on function public.shop_mine(uuid, text) to anon, authenticated;

create or replace view public.shops_public
with (security_invoker = on) as
select
    s.id, s.market_slug, s.name, s.category, s.phone, s.whatsapp,
    s.is_verified, s.verified_owner, s.shop_number,
    s.lat, s.lng, s.description_ar, s.description_fr, s.image_path,
    s.tags, s.active, s.owner_id,
    public.shop_mine(s.owner_id, s.owner_device) as mine
from public.shops s;

grant select on public.shops_public to anon, authenticated;
-- Column revokes alone do NOT subtract a table-level grant (Postgres
-- privileges are additive): the table-level SELECTs from the base schema
-- must go, replaced by explicit column lists that exclude the device keys.
revoke select on public.shops from anon, authenticated;
grant select (
    id, market_slug, name, category, phone, whatsapp, is_verified,
    verified_owner, shop_number, lat, lng, description_ar, description_fr,
    image_path, tags, active, owner_id
) on public.shops to anon, authenticated;
revoke select on public.market_forecast from anon, authenticated;
grant select (
    id, market_slug, applies_on, user_id, status, opens_at, closes_at, note,
    client_time, server_time, updated_at
) on public.market_forecast to anon, authenticated;

-- ------------------------------------------------- 7. scoring cutoff guard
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
        -- Never score a day whose vote cutoff has not passed: scoring stamps
        -- scored_at from the live snapshot, and edits after that are never
        -- re-judged. The retention workflow runs daily after close; this
        -- guard makes a manual early run harmless instead of permanent.
        if now() < public.vote_cutoff(r.market_slug, r.day) then
            continue;
        end if;
        v_result := public.score_trader_vote_day(r.market_slug, r.day);
        v_total := v_total + coalesce((v_result ->> 'scored')::int, 0);
    end loop;
    return jsonb_build_object('scored', v_total);
end;
$$;

revoke all on function public.score_all_unscored_trader_vote_days() from public;

-- ------------------------------------------------------- 5. my_reputation
create or replace function public.my_reputation(p_device_id text)
returns table (reputation int, votes_total int, votes_agreed int, votes_dissented int)
language sql
security definer
set search_path = public
as $$
    -- The device comes from the caller's own profile, never the argument:
    -- granted to anon with a caller-supplied id, this returned ANY device's
    -- reputation and vote counts to anyone who asked.
    select d.reputation, d.votes_total, d.votes_agreed, d.votes_dissented
    from public.devices d
    where d.device_id = (
        select p.device_id from public.profiles p where p.user_id = auth.uid()
    )
    limit 1;
$$;

revoke all on function public.my_reputation(text) from public;
grant execute on function public.my_reputation(text) to authenticated;

-- ------------------------------------------------------------- 6. recompute
revoke execute on function public.recompute_market_state(text) from public;
revoke execute on function public.recompute_market_state(text) from anon, authenticated;
revoke execute on function public.recompute_all_markets() from public;
revoke execute on function public.recompute_all_markets() from anon, authenticated;
grant execute on function public.recompute_market_state(text) to service_role;
grant execute on function public.recompute_all_markets() to service_role;

-- ---------------------------------------------------------- 8. claim_code
alter table public.shops drop column if exists claim_code;

-- ------------------------------------------------- 9. service_role grants
grant all on public.ad_requests to service_role;
grant all on public.trader_votes to service_role;
grant all on public.ad_purchases to service_role;
grant all on public.free_boost_claims to service_role;
grant all on all sequences in schema public to service_role;

-- ------------------------------------------------------------- 10. cron
do $$
begin
    if exists (select 1 from pg_namespace where nspname = 'cron') then
        perform cron.unschedule('sntp-prune')
         where exists (select 1 from cron.job where jobname = 'sntp-prune');
    end if;
exception when others then
    null;  -- pg_cron absent or job already gone: the workflow pruner stands alone
end $$;

-- ------------------------------------------- 3. review_shop_claim ownership
create or replace function public.review_shop_claim(
    p_claim_id bigint,
    p_decision text,
    p_note     text default null
) returns text
language plpgsql security definer set search_path = public as $$
declare
    c          public.shop_claims;
    v_device   text;
    v_shop_id  text;
    v_old      jsonb;
    v_system   boolean;
begin
    v_system := auth.uid() is null and coalesce(
        (select rolsuper or rolbypassrls from pg_roles where rolname = session_user),
        false
    );
    if not (public.is_reviewer() or v_system) then
        raise exception 'not a reviewer' using errcode = '42501';
    end if;
    if p_decision not in ('approved','rejected') then
        raise exception 'bad decision %', p_decision using errcode = '22023';
    end if;

    select * into c from public.shop_claims where id = p_claim_id for update;
    if not found then
        raise exception 'no such claim' using errcode = 'P0002';
    end if;
    if c.status <> 'pending' then
        raise exception 'claim already %', c.status using errcode = '22023';
    end if;

    if p_decision = 'approved' then
        if c.shop_id is not null then
            select to_jsonb(s) into v_old from public.shops s where s.id = c.shop_id;
            if v_old is null then
                raise exception 'claimed shop no longer exists' using errcode = 'P0002';
            end if;
            if (v_old->>'market_slug') <> c.market_slug then
                raise exception 'claim market does not match the shop' using errcode = '22023';
            end if;

            select p.device_id into v_device from public.profiles p where p.user_id = c.user_id;

            update public.shops s set
                verified_owner = true,
                owner_device   = coalesce(s.owner_device, v_device),
                phone          = coalesce(s.phone, c.phone),
                whatsapp       = coalesce(s.whatsapp, c.whatsapp),
                lat            = coalesce(s.lat, c.lat),
                lng            = coalesce(s.lng, c.lng),
                image_path     = coalesce(s.image_path, c.image_path)
             where s.id = c.shop_id;
            v_shop_id := c.shop_id;
        else
            v_shop_id := c.market_slug || '-claim-' || c.id::text;
            select p.device_id into v_device from public.profiles p where p.user_id = c.user_id;
            insert into public.shops (
                id, market_slug, name, category, phone, whatsapp, shop_number,
                lat, lng, image_path, active, owner_id, owner_device
            ) values (
                v_shop_id, c.market_slug, coalesce(nullif(c.name,''), 'محل'), c.category,
                c.phone, c.whatsapp, c.shop_number, c.lat, c.lng, c.image_path,
                true, c.user_id, v_device
            )
            on conflict (id) do nothing;
            v_old := null;
        end if;
    end if;

    update public.shop_claims set
        status      = p_decision,
        review_note = p_note,
        reviewed_at = now(),
        reviewed_by = auth.uid()
     where id = p_claim_id;

    insert into public.admin_actions (actor, action, market_slug, payload)
    values (
        auth.uid()::text,
        case when c.shop_id is null then 'add_shop' else 'claim_shop' end,
        c.market_slug,
        jsonb_build_object(
            'claim_id', c.id,
            'decision', p_decision,
            'shop_id',  v_shop_id,
            'old',      v_old,
            'note',     p_note
        )
    );

    return v_shop_id;
end $$;

revoke all on function public.review_shop_claim(bigint, text, text) from public;
grant execute on function public.review_shop_claim(bigint, text, text) to authenticated;

-- ------------------------------------------------- 4. claim_promo admin guard
create or replace function public.claim_promo(p_device_id text)
returns table (tier text, source text, expires_at timestamptz)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_granted int;
    v_source  text;
    v_expires timestamptz;
    v_device  text;
begin
    if auth.uid() is null then
        raise exception 'auth required' using errcode = '42501';
    end if;
    select pr.device_id into v_device
      from public.profiles pr where pr.user_id = auth.uid();
    if v_device is null or v_device <> p_device_id then
        raise exception 'device does not belong to this identity' using errcode = '42501';
    end if;

    perform pg_advisory_xact_lock(500500);

    select e.source, e.expires_at into v_source, v_expires
      from public.entitlements e where e.device_id = v_device;

    if v_source = 'play' and (v_expires is null or v_expires > now()) then
        return query
            select e.tier, e.source, e.expires_at
            from public.entitlements e
            where e.device_id = v_device
            limit 1;
        return;
    end if;

    -- A live admin grant is not a promo seat to consume or overwrite: the
    -- upsert below used to accept source='admin' in its WHERE, flipping an
    -- admin grant's provenance to 'promo' the first time the owner opened
    -- the app. Live admin rows return unchanged, like live Play rows.
    if v_source = 'admin' and (v_expires is null or v_expires > now()) then
        return query
            select e.tier, e.source, e.expires_at
            from public.entitlements e
            where e.device_id = v_device
            limit 1;
        return;
    end if;

    select count(*) into v_granted from public.promo_grants;

    if v_granted < 500 then
        insert into public.promo_grants (device_id, tier, reason)
        values (v_device, 'pro', 'first-500')
        on conflict (device_id) do nothing;

        insert into public.entitlements (device_id, tier, source, expires_at)
        values (v_device, 'pro', 'promo', null)
        on conflict (device_id) do update set
            tier = excluded.tier,
            source = excluded.source,
            expires_at = excluded.expires_at,
            updated_at = now()
        where entitlements.source in ('promo', 'admin')
           or entitlements.expires_at <= now();
    end if;

    return query
        select e.tier, e.source, e.expires_at
        from public.entitlements e
        where e.device_id = v_device
          and (e.expires_at is null or e.expires_at > now())
        limit 1;
end;
$$;

revoke all on function public.claim_promo(text) from public;
grant execute on function public.claim_promo(text) to authenticated;
