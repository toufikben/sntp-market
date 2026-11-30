-- Applied to the NEW project achhfcaxesujgglcjqdk after the 07b878b audit.
-- Safe to re-run; every statement is idempotent.

-- 1. Entitlements are read for the caller's linked device, never for a device
--    string supplied by the caller.
create or replace function public.my_entitlement(p_device_id text)
returns table (tier text, source text, expires_at timestamptz)
language plpgsql
security definer
set search_path = public
as $$
begin
    return query
    select e.tier, e.source, e.expires_at
    from public.entitlements e
    where e.device_id = (
              select pr.device_id from public.profiles pr where pr.user_id = auth.uid()
          )
      and (e.expires_at is null or e.expires_at > now())
    order by
        case e.source when 'play' then 0 when 'admin' then 1 else 2 end,
        case e.tier when 'boutique' then 0 when 'pro' then 1 else 2 end
    limit 1;
end;
$$;

-- 2. Promo seats belong to the signed-in identity.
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

revoke all on function public.my_entitlement(text) from public;
revoke all on function public.claim_promo(text) from public;
grant execute on function public.my_entitlement(text) to authenticated;
grant execute on function public.claim_promo(text) to authenticated;

-- 3. Reinstall no longer carries a trusted label into a new anonymous identity.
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


-- Edge Functions use the service_role key. Without explicit grants (the new
-- project was created from a Management API session, not the SQL editor's
-- default-privilege path) writes to purchases/billing_events failed silently
-- and RTDN left no evidence at all.
grant usage on schema public to service_role;
grant all on all tables in schema public to service_role;
grant all on all sequences in schema public to service_role;
grant usage on schema public to anon, authenticated;
