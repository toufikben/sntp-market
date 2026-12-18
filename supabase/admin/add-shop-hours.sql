-- ============================================================================
-- 0013 — shop opening hours + owner presence
--
-- The market has a timetable (market_schedule) and a community state
-- (market_state). A SHOP had neither: the `shops` table carries a name, a
-- phone, a photo and a claim, and nothing about when it is open. The point
-- this migration adds is therefore not decoration - it is the first source of
-- per-shop information the app has ever shown.
--
-- Two separate signals, deliberately:
--
--   * hours  - the owner's *declared* week. It answers "should be open".
--   * presence - the owner's *confirmed* state right now, a tap. It answers
--              "is open". Never inferred: a green dot driven by the timetable
--              is a lie the moment a shop closes early, and this app's only
--              currency is that it does not lie.
--
-- Presence is not a 3-hour nag (owner decision, 18 Dec 2026): one tap keeps
-- the shop green for the rest of its declared day. The window ends at the
-- declared close, or at +14h when there are no hours, so the dot can never
-- stay green through the night on a stale tap.
--
-- Both writes are Pro + ownership gated. Owned by the same gate as
-- claim-free-boost (trader account, confirmed email, linked device), so a
-- guest owner can see the button but the server is what refuses.
--
-- Idempotent: safe to re-run in the SQL Editor.
-- ============================================================================

alter table public.shops
    add column if not exists presence       text,
    add column if not exists presence_until timestamptz,
    add column if not exists presence_at    timestamptz;

-- A typo cannot become a state: only the two words the UI renders exist.
do $$
begin
    if not exists (
        select 1 from pg_constraint where conname = 'shops_presence_check'
    ) then
        alter table public.shops
            add constraint shops_presence_check
            check (presence is null or presence in ('open', 'closed'));
    end if;
end $$;

-- Declared week per shop. Same shape as market_schedule on purpose: one DTO,
-- one set of validators, and a shop with no rows simply falls back to the
-- market's timetable (the client shows that fallback labelled as the market's,
-- never as the owner's).
create table if not exists public.shop_hours (
    shop_id text not null references public.shops(id) on delete cascade,
    day     int  not null check (day between 1 and 7),   -- 1 = Monday … 7 = Sunday
    open    text,                                        -- 'HH24:MI', null = closed
    close   text,
    primary key (shop_id, day)
);

alter table public.shop_hours enable row level security;

-- Read by everyone: hours are public information, like the market's.
drop policy if exists read_shop_hours on public.shop_hours;
create policy read_shop_hours on public.shop_hours for select using (true);

-- No insert/update/delete policy on purpose: the only writer is
-- shop_set_hours(), which re-checks ownership and Pro. A policy here would
-- let a client write another shop's week directly.

-- ---------------------------------------------------------------------------
-- Is this shop's owner an active Pro? shop_mine() precedent: the view runs
-- security_invoker, so entitlements/profiles RLS would hide the owner's row
-- from a guest and every shop would sort as non-Pro for everybody.
-- ---------------------------------------------------------------------------
-- Takes the shop id, NOT the owner columns: shops_public is security_invoker,
-- so a guest calling this helper would still have to read the columns it is
-- passed, and owner_device is deliberately not granted to guests (0011). The
-- helper resolves the owner itself, inside the definer body.
create or replace function public.shop_owner_is_pro(p_shop_id text)
returns boolean language sql stable security definer set search_path = public as $$
    select exists (
        select 1
          from public.shops s
          join public.entitlements e
            on e.device_id = coalesce(
                   s.owner_device,
                   (select pr.device_id from public.profiles pr
                     where pr.user_id = s.owner_id)
               )
         where s.id = p_shop_id
           and (e.expires_at is null or e.expires_at > now())
           and e.tier in ('pro', 'boutique')
    );
$$;
revoke all on function public.shop_owner_is_pro(text) from public;
grant execute on function public.shop_owner_is_pro(text) to anon, authenticated;

-- ---------------------------------------------------------------------------
-- Owner-only guard, shared by both write paths.
-- Returns the shop row or raises. SECURITY DEFINER so the checks see the
-- caller's profile and the shop's owner columns even when RLS would not.
-- ---------------------------------------------------------------------------
create or replace function public.owner_shop_or_raise(p_shop_id text)
returns public.shops language plpgsql security definer set search_path = public as $$
declare
    v_shop   public.shops%rowtype;
    v_device text;
    v_ok     boolean;
begin
    if auth.uid() is null then
        raise exception 'auth required';
    end if;

    select * into v_shop from public.shops where id = p_shop_id and active;
    if not found then
        raise exception 'shop not found';
    end if;

    select p.device_id into v_device
      from public.profiles p where p.user_id = auth.uid();

    if not (v_shop.owner_id = auth.uid()
            or (v_device is not null and v_shop.owner_device = v_device)) then
        raise exception 'not your shop';
    end if;

    -- Trader writes only. A guest owner (device-linked arm of the check above)
    -- can see the controls; the server is what refuses them, exactly like
    -- claim-free-boost and request-ad.
    select coalesce(
               (select pr.role in ('trader', 'admin', 'owner')
                  from public.profiles pr where pr.user_id = auth.uid()),
               false)
           and coalesce(
               (select u.email_confirmed_at is not null
                  from auth.users u where u.id = auth.uid()),
               false)
      into v_ok;
    if not v_ok then
        raise exception 'trader account required';
    end if;

    -- Pro: the signal is a Pro benefit, not a free listing feature. Checked
    -- against the caller's own linked device, never a supplied one.
    if not public.shop_owner_is_pro(v_shop.id) then
        raise exception 'pro required';
    end if;

    return v_shop;
end;
$$;
revoke all on function public.owner_shop_or_raise(text) from public;

-- ---------------------------------------------------------------------------
-- Declared week. p_hours is a 7-entry array, each {"day":1..7,"open":"07:00",
-- "close":"13:00"} - null times mean closed that day. Replaces wholesale so a
-- cleared day is actually cleared instead of surviving as an old row.
-- ---------------------------------------------------------------------------
create or replace function public.shop_set_hours(p_shop_id text, p_hours jsonb)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    v_shop    public.shops%rowtype;
    v_row     jsonb;
    v_day     int;
    v_open    text;
    v_close   text;
    v_count   int := 0;
    v_today   text;
begin
    v_shop := public.owner_shop_or_raise(p_shop_id);

    if p_hours is null or jsonb_typeof(p_hours) <> 'array' then
        raise exception 'hours must be an array';
    end if;

    if jsonb_array_length(p_hours) > 7 then
        raise exception 'at most 7 days';
    end if;

    delete from public.shop_hours where shop_id = v_shop.id;

    for v_row in select * from jsonb_array_elements(p_hours) loop
        v_day := (v_row ->> 'day')::int;
        if v_day is null or v_day < 1 or v_day > 7 then
            raise exception 'bad day';
        end if;

        v_open  := nullif(btrim(coalesce(v_row ->> 'open', '')), '');
        v_close := nullif(btrim(coalesce(v_row ->> 'close', '')), '');

        -- Shape, not just intent: a value Postgres accepts as text but the
        -- clock cannot parse would render as a shop open at "7:0".
        if v_open is not null and v_open !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' then
            raise exception 'bad open time';
        end if;
        if v_close is not null and v_close !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$' then
            raise exception 'bad close time';
        end if;
        -- Half a window is not a window. Both or neither.
        if (v_open is null) <> (v_close is null) then
            raise exception 'open and close must be set together';
        end if;

        if v_open is not null then
            insert into public.shop_hours (shop_id, day, open, close)
            values (v_shop.id, v_day, v_open, v_close)
            on conflict (shop_id, day) do update set
                open = excluded.open, close = excluded.close;
            v_count := v_count + 1;
        end if;
    end loop;

    -- A live "open" window is measured against the hours it was declared in,
    -- so re-declaring the week has to re-measure it: an owner who moves today's
    -- close from 17:00 to 12:00 must not stay green until five.
    v_today := to_char(now() at time zone 'Africa/Algiers', 'HH24:MI');

    select h.close into v_close
      from public.shop_hours h
     where h.shop_id = v_shop.id
       and h.day = extract(isodow from (now() at time zone 'Africa/Algiers'))::int
       and h.open is not null and h.close is not null;

    if v_shop.presence = 'open' then
        if v_close is not null and v_today < v_close then
            update public.shops
               set presence_until = (
                       to_char(now() at time zone 'Africa/Algiers', 'YYYY-MM-DD')
                       || ' ' || v_close
                   )::timestamp at time zone 'Africa/Algiers'
             where id = v_shop.id;
        else
            update public.shops
               set presence_until = now() + interval '14 hours'
             where id = v_shop.id;
        end if;
    end if;

    return jsonb_build_object('shop_id', v_shop.id, 'days', v_count);
end;
$$;
revoke all on function public.shop_set_hours(text, jsonb) from public;
grant execute on function public.shop_set_hours(text, jsonb) to authenticated;

-- ---------------------------------------------------------------------------
-- Presence tap. "open" lives until the declared close (or +14h without
-- hours); "closed" lives until the next declared open, so an owner who closes
-- early is not asked again in ten minutes.
--
-- Cooldown is 15 minutes and only for a repeated identical state: correcting
-- (open -> closed -> open) is always allowed, spamming the same word is not.
-- ---------------------------------------------------------------------------
create or replace function public.shop_heartbeat(p_shop_id text, p_state text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    v_shop    public.shops%rowtype;
    v_day     int;
    v_local   timestamp := (now() at time zone 'Africa/Algiers');
    v_today   text    := to_char(v_local, 'HH24:MI');
    v_h       record;
    v_until   timestamptz;
    v_until_str text;
    v_offset  int;
begin
    if p_state not in ('open', 'closed') then
        raise exception 'unknown state';
    end if;

    v_shop := public.owner_shop_or_raise(p_shop_id);

    if v_shop.presence = p_state
       and v_shop.presence_at is not null
       and v_shop.presence_at > now() - interval '15 minutes' then
        raise exception 'too soon - try again in a few minutes';
    end if;

    v_day := extract(isodow from v_local)::int;   -- 1 = Monday

    if p_state = 'open' then
        -- Until the close of the day it opened in. A window that already
        -- ended today means the shop declared itself open outside its own
        -- hours: still honoured (the owner is standing in the shop), capped
        -- at 14h so it cannot survive into tomorrow by accident.
        select h.open, h.close into v_h
          from public.shop_hours h
         where h.shop_id = v_shop.id and h.day = v_day
           and h.open is not null and h.close is not null;

        if found and v_today >= v_h.open and v_today < v_h.close then
            v_until_str := to_char(v_local, 'YYYY-MM-DD') || ' ' || v_h.close;
            v_until := (v_until_str)::timestamp at time zone 'Africa/Algiers';
        else
            v_until := now() + interval '14 hours';
        end if;

        -- A close time earlier than "now" (a late tap seconds before closing)
        -- would produce a window already expired; floor it at 1 hour.
        if v_until <= now() + interval '1 hour' then
            v_until := now() + interval '1 hour';
        end if;
    else
        -- Closed until the next declared open, day by day, up to a week out.
        v_until := null;
        for v_offset in 0..7 loop
            select h.open into v_h
              from public.shop_hours h
             where h.shop_id = v_shop.id
               and h.day = ((v_day - 1 + v_offset) % 7) + 1
               and h.open is not null and h.close is not null;
            if found then
                v_until_str := to_char(
                    v_local + make_interval(days => v_offset), 'YYYY-MM-DD'
                ) || ' ' || v_h.open;
                v_until := (v_until_str)::timestamp at time zone 'Africa/Algiers';
                if v_until > now() then
                    exit;
                end if;
                v_until := null;
            end if;
        end loop;

        -- No declared week at all: a closed word cannot be permanent, or a
        -- shop that never sets hours would read "closed" for ever.
        if v_until is null then
            v_until := now() + interval '14 hours';
        end if;
    end if;

    update public.shops
       set presence       = p_state,
           presence_until = v_until,
           presence_at    = now()
     where id = v_shop.id;

    return jsonb_build_object(
        'shop_id', v_shop.id,
        'presence', p_state,
        'presence_until', v_until
    );
end;
$$;
revoke all on function public.shop_heartbeat(text, text) from public;
grant execute on function public.shop_heartbeat(text, text) to authenticated;

-- ---------------------------------------------------------------------------
-- shops_public: add presence + declared hours + is_pro_shop.
--
-- is_pro_shop exists so the directory can put Pro owners first. The ordering
-- is the owner's decision (18 Dec 2026): Pro, then alphabetical. It is a
-- tiebreak inside the same city, never a removal - every active shop still
-- appears, and paid placements stay the separate, labelled layer.
-- ---------------------------------------------------------------------------
-- shop_mine() is rebuilt to take the SHOP ID rather than the owner columns.
-- The view runs security_invoker, so every argument is a column the caller
-- must be able to read, and owner_device is exactly what 0011 removed from
-- guest reach. Resolving the owner inside the definer body is what keeps the
-- guest directory working.
--
-- Order matters on the live project: the existing shops_public depends on the
-- old 2-arg form, so it cannot be dropped until the view has been rebuilt.
-- Create the new signature first, rebuild the view, THEN drop the old one.
create or replace function public.shop_mine(p_shop_id text)
returns boolean language sql stable security definer set search_path = public as $$
    select coalesce(
        exists (
            select 1 from public.shops s
             where s.id = p_shop_id and s.owner_id = auth.uid()
        )
        or exists (
            select 1
              from public.shops s
              join public.profiles p on p.device_id = s.owner_device
             where s.id = p_shop_id and p.user_id = auth.uid()
        ),
        false
    );
$$;
revoke all on function public.shop_mine(text) from public;
grant execute on function public.shop_mine(text) to anon, authenticated;

drop view if exists public.shops_public;

create view public.shops_public
with (security_invoker = on) as
select
    s.id, s.market_slug, s.name, s.category, s.phone, s.whatsapp,
    s.is_verified, s.verified_owner, s.shop_number,
    s.lat, s.lng, s.description_ar, s.description_fr, s.image_path,
    s.tags, s.active, s.owner_id,
    s.presence, s.presence_until,
    hs.hours,
    public.shop_mine(s.id) as mine,
    public.shop_owner_is_pro(s.id) as is_pro_shop
from public.shops s
left join lateral (
    select coalesce(
               json_agg(
                   json_build_object('day', h.day, 'open', h.open, 'close', h.close)
                   order by h.day
               ),
               '[]'::json
           ) as hours
      from public.shop_hours h
     where h.shop_id = s.id
) hs on true;

grant select on public.shops_public to anon, authenticated;

-- The table-level SELECTs were revoked in 0011 (privileges are additive): the
-- new columns must be listed explicitly or the view cannot read them and the
-- directory dies on a permission error. owner_device stays out of the list for
-- the same reason it was removed in 0011 - it is a device-link theft key.
revoke select on public.shops from anon, authenticated;
grant select (
    id, market_slug, name, category, phone, whatsapp, is_verified,
    verified_owner, shop_number, lat, lng, description_ar, description_fr,
    image_path, tags, active, owner_id, presence, presence_until
) on public.shops to anon, authenticated;

grant select on public.shop_hours to anon, authenticated;

-- Only now that the view no longer references it: the 2-arg form took
-- owner_device as an argument and was anon-executable, so a guest could probe
-- the device key it is not allowed to select. Dropped last, because the
-- previous view definition still depends on it until the lines above run.
drop function if exists public.shop_mine(uuid, text);
