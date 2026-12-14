-- 0008-shop-hard-delete.sql — owner deletes their own shop, permanently.
--
-- Hard delete, no recovery window (owner decision): the shops row goes, and
-- the FK graph does the rest - pending ad requests and claims cascade away,
-- ad_items keep their snapshot title with shop_id set null (a paid live
-- campaign still runs to its end; it no longer links back to a shop that
-- the owner chose to erase). The shop photo object is removed best-effort.
--
-- Ownership is re-checked here, server-side: the caller's account owns the
-- shop (owner_id) or the shop's recorded owner device is the caller's
-- linked device - the same rule request-ad uses. The UI button is a
-- courtesy; this function is the control.
--
-- Idempotent: safe to re-run in the SQL Editor.

create or replace function public.delete_my_shop(p_shop_id text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
    v_shop public.shops%rowtype;
    v_device text;
    v_image text;
begin
    if auth.uid() is null then
        raise exception 'auth required';
    end if;

    select * into v_shop from public.shops where id = p_shop_id;
    if not found then
        raise exception 'shop not found';
    end if;

    select device_id into v_device
      from public.profiles where user_id = auth.uid();

    if not (v_shop.owner_id = auth.uid()
            or (v_device is not null and v_shop.owner_device = v_device)) then
        raise exception 'not your shop';
    end if;

    v_image := v_shop.image_path;

    delete from public.shops where id = p_shop_id;

    -- Best-effort photo cleanup: a leftover object is a storage cost, a
    -- failed delete must never resurrect the shop or fail the request.
    if v_image is not null then
        begin
            delete from storage.objects
             where bucket_id = 'shop-images' and name = v_image;
        exception when others then
            null;
        end;
    end if;

    return jsonb_build_object('deleted', p_shop_id, 'name', v_shop.name);
end;
$$;

revoke all on function public.delete_my_shop(text) from public;
grant execute on function public.delete_my_shop(text) to authenticated;
