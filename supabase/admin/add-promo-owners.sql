-- ============================================================================
-- Promo: أول 100 صاحب محل (كان: أول 500 مستخدم، ثم 20)
-- ============================================================================
-- The lifetime Pro offer is aimed at shop owners, not at anyone who installs
-- the app: a guest seat is a permanent free subscription handed to a visitor
-- who has nothing to promote. Two things change here, both server-side:
--
--   * the counter becomes 100 owner seats;
--   * a claim now requires an active shop the caller owns (owner_id = auth.uid()
--     or owner_device = the caller's device), checked INSIDE the function.
--
-- Why 100 and not 20: the readback on 18 Dec 2026 showed the retired "first
-- 500 users" offer had already granted 90 lifetime seats to 90 distinct
-- devices, none orphaned, across ten days. At a cap of 20 the owner offer was
-- smaller than the accidental one the app had handed out, so it was raised.
--
-- The client gate is a courtesy only. Builds already installed call
-- claim_promo unconditionally on first launch, so the refusal has to live here.
-- A caller with no shop gets an empty answer and consumes no seat: the day his
-- shop is approved he can claim the same device again.
--
-- Idempotent: safe to re-run. Must be applied AFTER add-audit-fixes.sql, which
-- still carries the previous 500-seat body.
-- ============================================================================

-- Ownership test shared by the gate below and by the client (`owns_shop`).
-- Role is NOT a substitute: a claimant whose shop was approved through
-- review_shop_claim stays role='user', yet owns a live shop in every sense that
-- matters here. plpgsql so the body is parsed at call time, not at install.
create or replace function public.owns_shop(p_device_id text)
returns boolean language plpgsql stable security definer set search_path = public as $$
begin
    if auth.uid() is null and (p_device_id is null or p_device_id = '') then
        return false;
    end if;
    return exists (
        select 1 from public.shops s
         where s.active
           and (s.owner_id = auth.uid()
                or (s.owner_device is not null
                    and s.owner_device = p_device_id))
    );
end $$;

revoke all on function public.owns_shop(text) from public;
grant execute on function public.owns_shop(text) to authenticated;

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

    if v_source = 'admin' and (v_expires is null or v_expires > now()) then
        return query
            select e.tier, e.source, e.expires_at
            from public.entitlements e
            where e.device_id = v_device
            limit 1;
        return;
    end if;

    if not public.owns_shop(v_device) then
        return;
    end if;

    -- Only the 100 owner seats count: see the first definition above. The retired
    -- offer's rows (reason 'first-500') must not eat this budget.
    select count(*) into v_granted
      from public.promo_grants
     where reason = 'first-100-owners';

    if v_granted < 100 then
        insert into public.promo_grants (device_id, tier, reason)
        values (v_device, 'pro', 'first-100-owners')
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
