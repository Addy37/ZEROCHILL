-- Beta 5 private relationship graph, profile audiences, and reference-only bookmarks.
create table private.zerochill_follows (
    follower_id uuid not null references public.profiles(user_id) on delete cascade,
    followed_id uuid not null references public.profiles(user_id) on delete cascade,
    event_id uuid not null default gen_random_uuid() unique,
    primary key (follower_id, followed_id),
    check (follower_id <> followed_id)
);
create index zerochill_follows_incoming_idx on private.zerochill_follows(followed_id, follower_id);

create table private.zerochill_profile_privacy (
    user_id uuid primary key references public.profiles(user_id) on delete cascade,
    audiences jsonb not null default '{}'::jsonb,
    bookmark_sync boolean not null default false,
    bookmark_revision bigint not null default 0
);
create table private.zerochill_bookmarks (
    user_id uuid not null references public.profiles(user_id) on delete cascade,
    page_url text not null,
    video jsonb not null check (private.valid_zerochill_video_reference(video)),
    saved_at timestamptz not null default now(),
    primary key (user_id, page_url),
    check (page_url = video->>'page_url')
);
create index zerochill_bookmarks_recent_idx on private.zerochill_bookmarks(user_id, saved_at desc, page_url desc);

alter table private.zerochill_follows enable row level security;
alter table private.zerochill_profile_privacy enable row level security;
alter table private.zerochill_bookmarks enable row level security;
revoke all on private.zerochill_follows, private.zerochill_profile_privacy, private.zerochill_bookmarks
    from public, anon, authenticated;

alter table public.video_likes add column video jsonb
    check (video is null or private.valid_zerochill_video_reference(video));
create index zerochill_video_likes_owner_recent_idx on public.video_likes(user_id, created_at desc, content_key desc);
drop policy "video likes are publicly readable" on public.video_likes;
create policy "owners read their own video likes" on public.video_likes for select to authenticated
    using (user_id = (select auth.uid()));

-- Preserve the published 7.6 RPC signature and creator/video popularity without exposing individual likes.
create function private.zerochill_video_social_counts(key text)
returns table(like_count bigint, comment_count bigint, liked_by_me boolean)
language sql stable security definer set search_path = ''
as $$
    select (select count(*) from public.video_likes v where v.content_key = key),
           (select count(*) from public.comments c where c.content_key = key and c.deleted_at is null),
           exists(select 1 from public.video_likes v where v.content_key = key and v.user_id = (select auth.uid()))
    where char_length(key) between 16 and 128;
$$;
create or replace function public.zerochill_video_social_summary(p_content_key text)
returns table(like_count bigint, comment_count bigint, liked_by_me boolean)
language sql stable security invoker set search_path = ''
as $$ select * from private.zerochill_video_social_counts(p_content_key); $$;
revoke all on function private.zerochill_video_social_counts(text), public.zerochill_video_social_summary(text)
    from public, anon, authenticated;
grant execute on function private.zerochill_video_social_counts(text), public.zerochill_video_social_summary(text)
    to anon, authenticated;
grant usage on schema private to anon;

-- This count-only view deliberately aggregates before applying per-member row visibility.
create or replace view public.shittok_video_popularity with (security_invoker = false, security_barrier = true) as
select content_key, count(*)::integer as likes,
       count(*) filter (where created_at >= now() - interval '24 hours')::integer as recent_24h,
       count(*) filter (where created_at >= now() - interval '7 days')::integer as recent_7d
from public.video_likes group by content_key;
revoke all on public.shittok_video_popularity from public, anon, authenticated;
grant select on public.shittok_video_popularity to anon, authenticated;

create function private.zerochill_blocked_pair(a uuid, b uuid)
returns boolean language sql stable security invoker set search_path = ''
as $$
    select exists (select 1 from public.user_blocks x
      where (x.blocker_id = a and x.blocked_id = b) or (x.blocker_id = b and x.blocked_id = a));
$$;

create function private.zerochill_profile_audience(target uuid, section text)
returns text language sql stable security invoker set search_path = ''
as $$
    select coalesce(
        (select audiences->>section from private.zerochill_profile_privacy where user_id = target),
        case when section = 'collections' and exists (
            select 1 from private.zerochill_shared_collections where user_id = target
        ) then 'everyone' else 'private' end
    );
$$;

create function private.zerochill_can_view_profile_section(target uuid, section text)
returns boolean language sql stable security invoker set search_path = ''
as $$
    select coalesce(target = auth.uid() or (
        not private.zerochill_blocked_pair(auth.uid(),target)
        and case private.zerochill_profile_audience(target, section)
          when 'everyone' then true
          when 'friends' then exists (select 1 from private.zerochill_follows f
              where f.follower_id = auth.uid() and f.followed_id = target)
            and exists (select 1 from private.zerochill_follows f
              where f.follower_id = target and f.followed_id = auth.uid())
          else false end
    ), false);
$$;

create function private.zerochill_member_state(target uuid)
returns jsonb language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object(
        'blocked', private.zerochill_blocked_pair(auth.uid(),target),
        'following', exists(select 1 from private.zerochill_follows f where f.follower_id=auth.uid() and f.followed_id=target),
        'following_count', case when allowed then (select count(*) from private.zerochill_follows f
            where f.follower_id=target and not private.zerochill_blocked_pair(auth.uid(),f.followed_id)) end,
        'followers', case when allowed then (select count(*) from private.zerochill_follows f
            where f.followed_id=target and not private.zerochill_blocked_pair(auth.uid(),f.follower_id)) end,
        'friends', case when allowed then (select count(*) from private.zerochill_follows f
            where f.follower_id=target and not private.zerochill_blocked_pair(auth.uid(),f.followed_id)
              and exists(select 1 from private.zerochill_follows other
                  where other.follower_id=f.followed_id and other.followed_id=target)) end,
        'visibility', case when auth.uid()=target then jsonb_build_object(
            'creators', private.zerochill_profile_audience(target,'creators'),
            'liked', private.zerochill_profile_audience(target,'liked'),
            'saved', private.zerochill_profile_audience(target,'saved'),
            'collections', private.zerochill_profile_audience(target,'collections'),
            'relationships', private.zerochill_profile_audience(target,'relationships')) end,
        'legacy_creators_shared', auth.uid()=target
            and not exists(select 1 from private.zerochill_profile_privacy p
                           where p.user_id=target and p.audiences?'creators')
            and exists(select 1 from private.zerochill_profile_style style where style.user_id=target
                       and (style.share_mutual_creators or cardinality(style.featured_creator_keys)>0)),
        'bookmark_sync', auth.uid()=target and coalesce((select bookmark_sync
            from private.zerochill_profile_privacy where user_id=target),false)
    ) from (select private.zerochill_can_view_profile_section(target,'relationships') as allowed) flags
    where exists(select 1 from public.profiles p where p.user_id=target);
$$;

create function private.zerochill_lock_pair(a uuid, b uuid)
returns void language sql volatile security invoker set search_path = ''
as $$
    select pg_advisory_xact_lock(hashtextextended(least(a,b)::text || ':' || greatest(a,b)::text, 516));
$$;

create function private.zerochill_set_following(target uuid, enabled boolean)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
begin
    if actor is null or not private.current_zerochill_session()
       or target is null or target=actor or enabled is null then
        raise exception 'Follow is unavailable' using errcode='42501';
    end if;
    perform private.zerochill_lock_pair(actor,target);
    if enabled then
        if private.zerochill_blocked_pair(actor,target) or private.is_socially_banned(actor) then
            raise exception 'Follow is unavailable' using errcode='42501';
        end if;
        if exists(select 1 from private.zerochill_follows where follower_id=actor and followed_id=target) then
            return private.zerochill_member_state(target);
        end if;
        perform pg_advisory_xact_lock(hashtextextended(actor::text || ':follow',0));
        if (select count(*) from private.social_rate_events
            where actor_id=actor and event_type='follow' and created_at>=now()-interval '1 minute') >= 20 then
            raise exception 'Follow limit reached. Try again shortly.' using errcode='P0001';
        end if;
        insert into private.zerochill_follows(follower_id,followed_id) values(actor,target);
        insert into private.social_rate_events(actor_id,event_type) values(actor,'follow');
    else
        delete from private.zerochill_follows where follower_id=actor and followed_id=target;
    end if;
    return private.zerochill_member_state(target);
end;
$$;

create function private.zerochill_clear_blocked_follows()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
    perform private.zerochill_lock_pair(new.blocker_id,new.blocked_id);
    delete from private.zerochill_follows
        where (follower_id=new.blocker_id and followed_id=new.blocked_id)
           or (followed_id=new.blocker_id and follower_id=new.blocked_id);
    return new;
end;
$$;
create trigger zerochill_block_removes_follows after insert on public.user_blocks
for each row execute function private.zerochill_clear_blocked_follows();

create function private.zerochill_save_profile_privacy(changes jsonb)
returns void language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
begin
    if actor is null or not private.current_zerochill_session() then
        raise exception 'Privacy changes are unavailable' using errcode='42501';
    end if;
    if jsonb_typeof(changes) is distinct from 'object' or changes='{}'::jsonb or exists(
        select 1 from jsonb_each(changes) f where case when f.key='bookmark_sync'
            then jsonb_typeof(f.value)<>'boolean'
            else f.key not in ('creators','liked','saved','collections','relationships')
                or f.value not in ('"everyone"'::jsonb,'"friends"'::jsonb,'"private"'::jsonb) end
    ) then raise exception 'Invalid privacy choices' using errcode='22023'; end if;
    if private.is_socially_banned(actor) and exists(select 1 from jsonb_each(changes) f
        where f.value not in ('"private"'::jsonb,'false'::jsonb)) then
        raise exception 'Privacy changes are unavailable' using errcode='42501';
    end if;
    insert into private.zerochill_profile_privacy as p(user_id,audiences,bookmark_sync)
    values(actor,changes-'bookmark_sync',coalesce((changes->>'bookmark_sync')::boolean,false))
    on conflict(user_id) do update set
        audiences=p.audiences || (changes-'bookmark_sync'),
        bookmark_sync=coalesce((changes->>'bookmark_sync')::boolean,p.bookmark_sync);
end;
$$;

-- Keyset pages return at most 24 rows and a continuation only when there is another row.
create function private.zerochill_member_page(target uuid, section text, cursor_key text)
returns jsonb language plpgsql stable security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    audience text := case when section in ('following','followers','friends') then 'relationships' else section end;
    result jsonb;
    after_when timestamptz;
    after_key text;
begin
    if audience is null or audience not in ('relationships','creators','liked','saved','collections')
       or section='relationships' or cursor_key is null or length(cursor_key)>550 then
        raise exception 'Invalid profile page' using errcode='22023';
    end if;
    if not private.zerochill_can_view_profile_section(target,audience)
        or (section='saved' and not coalesce((select bookmark_sync from private.zerochill_profile_privacy
                                                where user_id=target),false)) then
        return '{"visible":false,"rows":[],"next_cursor":""}'::jsonb;
    end if;
    if section='creators' then
        select jsonb_agg(jsonb_build_object('key',f.creator_key,'row',to_jsonb(f)) order by f.creator_key) into result
        from (select creator_key,left(creator_name,160) as creator_name from public.creator_favorites
              where user_id=target and creator_key>cursor_key order by creator_key limit 25) f;
    elsif section in ('liked','saved') then
        if cursor_key<>'' then
            after_when := split_part(cursor_key,'~',1)::timestamptz;
            after_key := substring(cursor_key from position('~' in cursor_key)+1);
        end if;
        if section='liked' then
            select jsonb_agg(jsonb_build_object('key',f.created_at::text||'~'||f.content_key,'row',
                jsonb_build_object('content_key',f.content_key,'video',f.video))
                order by f.created_at desc,f.content_key desc) into result
            from (select content_key,video,created_at from public.video_likes where user_id=target
                  and (after_when is null or (created_at,content_key)<(after_when,after_key))
                  and (actor=target or video is not null)
                  order by created_at desc,content_key desc limit 25) f;
        else
            select jsonb_agg(jsonb_build_object('key',f.saved_at::text||'~'||f.page_url,'row',
                jsonb_build_object('video',f.video)) order by f.saved_at desc,f.page_url desc) into result
            from (select video,page_url,saved_at from private.zerochill_bookmarks where user_id=target
                  and (after_when is null or (saved_at,page_url)<(after_when,after_key))
                  order by saved_at desc,page_url desc limit 25) f;
        end if;
    elsif section='collections' then
        select jsonb_agg(jsonb_build_object('key',f.id,'row',to_jsonb(f)) order by f.id) into result
        from (select id,name,videos from private.zerochill_shared_collections
              where user_id=target and id>coalesce(nullif(cursor_key,'')::uuid,'00000000-0000-0000-0000-000000000000')
              order by id limit 25) f;
    else
        select jsonb_agg(jsonb_build_object('key',p.user_id,'row',to_jsonb(p)) order by p.user_id) into result
        from (
            select profile.user_id,profile.username,profile.display_name,profile.avatar_path
            from public.profiles profile join (
                select followed_id as member from private.zerochill_follows
                    where section in ('following','friends') and follower_id=target
                union all
                select follower_id from private.zerochill_follows where section='followers' and followed_id=target
            ) pair on pair.member=profile.user_id
            where pair.member>coalesce(nullif(cursor_key,'')::uuid,'00000000-0000-0000-0000-000000000000')
                and not private.zerochill_blocked_pair(actor,pair.member)
                and (section<>'friends' or exists(select 1 from private.zerochill_follows r
                    where r.follower_id=pair.member and r.followed_id=target))
            order by profile.user_id limit 25
        ) p;
    end if;
    return jsonb_build_object(
        'visible',true,
        'rows',coalesce((select jsonb_agg(item->'row' order by n)
            from jsonb_array_elements(result) with ordinality page(item,n) where n<=24),'[]'::jsonb),
        'next_cursor',case when jsonb_array_length(result)>24 then result->23->>'key' else '' end);
end;
$$;

-- Beta 4 explicit shares remain available until the owner chooses a new audience.
-- Once configured, the same audience is enforced on legacy and current APIs.
alter function private.zerochill_public_profile(uuid) rename to zerochill_beta4_public_profile;
revoke all on function private.zerochill_beta4_public_profile(uuid) from public, anon, authenticated;
create function private.zerochill_public_profile(target uuid)
returns jsonb language sql stable security definer set search_path = ''
as $$
    select j
        || case when private.zerochill_can_view_profile_section(target,'collections')
            then '{}'::jsonb else '{"shared_collections":[]}'::jsonb end
        || case when not private.zerochill_blocked_pair(auth.uid(),target) and (
                private.zerochill_can_view_profile_section(target,'creators')
                or not exists(select 1 from private.zerochill_profile_privacy p
                              where p.user_id=target and p.audiences?'creators'))
            then '{}'::jsonb else '{"featured_creators":[],"favorite_creator_count":null}'::jsonb end
    from private.zerochill_beta4_public_profile(target) j;
$$;
create or replace function public.zerochill_public_profile(target uuid)
returns jsonb language sql stable security invoker set search_path = ''
as $$ select private.zerochill_public_profile(target); $$;
revoke all on function private.zerochill_public_profile(uuid) from public, anon, authenticated;
grant execute on function private.zerochill_public_profile(uuid) to authenticated;

alter function private.shared_zerochill_creators(uuid) rename to zerochill_beta4_shared_creators;
revoke all on function private.zerochill_beta4_shared_creators(uuid) from public, anon, authenticated;
create function private.shared_zerochill_creators(target_user_id uuid)
returns table(creator_key text,creator_name text)
language sql stable security definer set search_path = ''
as $$
    select * from private.zerochill_beta4_shared_creators(target_user_id)
    where private.zerochill_can_view_profile_section(target_user_id,'creators')
       or not exists(select 1 from private.zerochill_profile_privacy p
                     where p.user_id=target_user_id and p.audiences?'creators');
$$;
create or replace function public.shared_zerochill_creators(target_user_id uuid)
returns table (creator_key text,creator_name text)
language sql stable security invoker set search_path = ''
as $$ select * from private.shared_zerochill_creators(target_user_id); $$;
revoke all on function private.shared_zerochill_creators(uuid) from public, anon, authenticated;
grant execute on function private.shared_zerochill_creators(uuid) to authenticated;

create function private.zerochill_sync_bookmarks(changes jsonb, known_revision bigint)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    state private.zerochill_profile_privacy%rowtype;
    change jsonb;
    link text;
    ref jsonb;
    affected integer;
    changed boolean := false;
    origin_revision bigint;
    total integer;
    present boolean;
    saved_time timestamptz;
    delta jsonb := '[]'::jsonb;
    rejected jsonb := '[]'::jsonb;
begin
    if actor is null or not private.current_zerochill_session() then
        raise exception 'Bookmark synchronization is unavailable' using errcode='42501';
    end if;
    if jsonb_typeof(changes) is distinct from 'array' then
        raise exception 'Invalid bookmark changes' using errcode='22023';
    end if;
    if jsonb_array_length(changes)>50 then
        raise exception 'Bookmark batch is too large' using errcode='22023';
    end if;
    select * into state from private.zerochill_profile_privacy p where p.user_id=actor for update;
    if not coalesce(state.bookmark_sync,false) then
        return '{"enabled":false}'::jsonb;
    end if;
    origin_revision := state.bookmark_revision;
    if jsonb_array_length(changes)>0 then
        select count(*) into total from private.zerochill_bookmarks b where b.user_id=actor;
    end if;
    for change in select value from jsonb_array_elements(changes)
        order by (value->'video' is distinct from 'null'::jsonb)
    loop
        if jsonb_typeof(change)<>'object' or (change-array['page_url','video'])<>'{}'::jsonb then
            raise exception 'Invalid bookmark reference' using errcode='22023';
        end if;
        link := change->>'page_url';
        ref := change->'video';
        if link is null or length(link) not between 12 and 420 then
            raise exception 'Invalid bookmark reference' using errcode='22023';
        end if;
        if ref='null'::jsonb then
            delete from private.zerochill_bookmarks b where b.user_id=actor and b.page_url=link;
            get diagnostics affected = row_count;
            total := total-affected;
            if affected>0 then
                delta := delta||jsonb_build_array(jsonb_build_object('page_url',link,'video',null));
            end if;
        else
            if private.is_socially_banned(actor) or not private.valid_zerochill_video_reference(ref)
               or ref->>'page_url'<>link then
                raise exception 'Bookmark is unavailable' using errcode='42501';
            end if;
            select exists(select 1 from private.zerochill_bookmarks b where b.user_id=actor and b.page_url=link)
                into present;
            if not present and total>=2000 then
                rejected := rejected||jsonb_build_array(link);
                continue;
            end if;
            insert into private.zerochill_bookmarks as b(user_id,page_url,video) values(actor,link,ref)
            on conflict(user_id,page_url) do update set video=excluded.video where b.video is distinct from excluded.video
            returning saved_at into saved_time;
            get diagnostics affected = row_count;
            if not present then total := total+affected; end if;
            if affected>0 then
                delta := delta||jsonb_build_array(jsonb_build_object('page_url',link,'video',ref,
                    'saved_at_ms',(extract(epoch from saved_time)*1000)::bigint));
            end if;
        end if;
        changed := changed or affected>0;
    end loop;
    if changed then
        update private.zerochill_profile_privacy set bookmark_revision=bookmark_revision+1
            where user_id=actor returning bookmark_revision into state.bookmark_revision;
    end if;
    return jsonb_build_object('enabled',true,'revision',state.bookmark_revision)
        || case when jsonb_array_length(rejected)>0 then jsonb_build_object('rejected',rejected) else '{}'::jsonb end
        || case when known_revision is not distinct from state.bookmark_revision then '{}'::jsonb
            when known_revision=origin_revision then jsonb_build_object('delta',delta)
            else jsonb_build_object('rows',coalesce((select jsonb_agg(
                jsonb_build_object('video',b.video,'saved_at_ms', (extract(epoch from b.saved_at)*1000)::bigint)
                 order by b.saved_at desc,b.page_url desc)
                from private.zerochill_bookmarks b where b.user_id=actor),'[]'::jsonb)) end;
end;
$$;

alter table public.notification_preferences add column new_followers boolean not null default true;
grant select (new_followers) on public.notification_preferences to service_role;

create function private.zerochill_enqueue_follower_push()
returns trigger language plpgsql security definer set search_path = ''
as $$
declare
    project_url text;
    webhook_key text;
    event_key text := 'follower_push:'||new.followed_id::text;
begin
    if exists(select 1 from private.social_rate_events e
              where e.actor_id=new.follower_id and e.event_type=event_key
                 and e.created_at>=now()-interval '1 hour') then return new; end if;
    select decrypted_secret into project_url from vault.decrypted_secrets where name='zerochill_project_url' limit 1;
    select decrypted_secret into webhook_key from vault.decrypted_secrets where name='zerochill_push_webhook_key' limit 1;
    if coalesce(project_url,'')<>'' and coalesce(webhook_key,'')<>'' then
        perform net.http_post(
            url := rtrim(project_url,'/')||'/functions/v1/push-dispatch',
            body := jsonb_build_object('event_type','new_follower','follow_id',new.event_id::text),
            headers := jsonb_build_object('Content-Type','application/json','x-zerochill-push-key',webhook_key),
            timeout_milliseconds := 3000);
        delete from private.social_rate_events where actor_id=new.follower_id and event_type=event_key;
        insert into private.social_rate_events(actor_id,event_type) values(new.follower_id,event_key);
    end if;
    return new;
end;
$$;
create trigger zerochill_follower_push after insert on private.zerochill_follows
for each row execute function private.zerochill_enqueue_follower_push();

create function private.zerochill_follower_event(follow_event uuid)
returns table(follower_id uuid,followed_id uuid)
language sql stable security definer set search_path = ''
as $$
    select f.follower_id,f.followed_id from private.zerochill_follows f
    where f.event_id=follow_event and not private.zerochill_blocked_pair(f.follower_id,f.followed_id)
      and not private.is_socially_banned(f.follower_id);
$$;
create function public.zerochill_follower_event(follow_event uuid)
returns table(follower_id uuid,followed_id uuid)
language sql stable security invoker set search_path = ''
as $$ select * from private.zerochill_follower_event(follow_event); $$;
revoke all on function public.zerochill_follower_event(uuid), private.zerochill_follower_event(uuid)
    from public, anon, authenticated;
grant execute on function public.zerochill_follower_event(uuid), private.zerochill_follower_event(uuid)
    to service_role;

create function public.zerochill_member_state(target uuid)
returns jsonb language sql stable security invoker set search_path = ''
as $$ select private.zerochill_member_state(target); $$;
create function public.zerochill_member_page(target uuid, section text, cursor_key text)
returns jsonb language sql stable security invoker set search_path = ''
as $$ select private.zerochill_member_page(target,section,cursor_key); $$;
create function public.zerochill_set_following(target uuid, enabled boolean)
returns jsonb language sql volatile security invoker set search_path = ''
as $$ select private.zerochill_set_following(target,enabled); $$;
create function public.zerochill_save_profile_privacy(changes jsonb)
returns void language sql volatile security invoker set search_path = ''
as $$ select private.zerochill_save_profile_privacy(changes); $$;
create function public.zerochill_sync_bookmarks(changes jsonb, known_revision bigint)
returns jsonb language sql volatile security invoker set search_path = ''
as $$ select private.zerochill_sync_bookmarks(changes,known_revision); $$;

revoke all on function private.zerochill_blocked_pair(uuid,uuid),
    private.zerochill_profile_audience(uuid,text), private.zerochill_can_view_profile_section(uuid,text),
    private.zerochill_lock_pair(uuid,uuid), private.zerochill_clear_blocked_follows(),
    private.zerochill_enqueue_follower_push()
    from public, anon, authenticated;
revoke all on function private.zerochill_member_state(uuid), public.zerochill_member_state(uuid),
    private.zerochill_member_page(uuid,text,text), public.zerochill_member_page(uuid,text,text),
    private.zerochill_set_following(uuid,boolean), public.zerochill_set_following(uuid,boolean),
    private.zerochill_save_profile_privacy(jsonb), public.zerochill_save_profile_privacy(jsonb),
    private.zerochill_sync_bookmarks(jsonb,bigint), public.zerochill_sync_bookmarks(jsonb,bigint)
    from public, anon, authenticated;
grant execute on function private.zerochill_member_state(uuid), public.zerochill_member_state(uuid),
    private.zerochill_member_page(uuid,text,text), public.zerochill_member_page(uuid,text,text)
    to authenticated;
grant execute on function private.zerochill_set_following(uuid,boolean), public.zerochill_set_following(uuid,boolean),
    private.zerochill_save_profile_privacy(jsonb), public.zerochill_save_profile_privacy(jsonb),
    private.zerochill_sync_bookmarks(jsonb,bigint), public.zerochill_sync_bookmarks(jsonb,bigint)
    to authenticated;

-- An empty published collection may remain visible after its last local item is removed.
alter table private.zerochill_shared_collections
    drop constraint zerochill_shared_collections_videos_check,
    add constraint zerochill_shared_collections_videos_check
        check (jsonb_typeof(videos)='array' and jsonb_array_length(videos) between 0 and 20);

-- Live refresh can change a previously published collection and can never publish a new one.
create function private.zerochill_refresh_shared_collection(collection_id uuid, collection_name text, video_refs jsonb)
returns boolean language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid:=auth.uid();
begin
    if actor is null or not private.current_zerochill_session() then
        raise exception 'Profile changes are unavailable' using errcode='42501';
    end if;
    perform pg_advisory_xact_lock(hashtextextended(actor::text,77));
    if collection_name is null and video_refs is null then
        delete from private.zerochill_shared_collections where user_id=actor and id=collection_id;
        return false;
    end if;
    if private.is_socially_banned(actor) then
        raise exception 'Profile changes are unavailable' using errcode='42501';
    end if;
    if jsonb_typeof(video_refs) is distinct from 'array' then
        raise exception 'Invalid collection' using errcode='22023';
    end if;
    if jsonb_array_length(video_refs)>20 or exists(select 1 from jsonb_array_elements(video_refs) v
            where not private.valid_zerochill_video_reference(v))
        or jsonb_array_length(video_refs)<>(select count(distinct v->>'page_url') from jsonb_array_elements(video_refs) v)
        then raise exception 'Invalid collection content' using errcode='22023'; end if;
    update private.zerochill_shared_collections set name=btrim(collection_name),videos=video_refs
    where user_id=actor and id=collection_id;
    return found;
end;
$$;
create function public.zerochill_refresh_shared_collection(collection_id uuid, collection_name text, video_refs jsonb)
returns jsonb language sql volatile security invoker set search_path = ''
as $$ select jsonb_build_object('published', private.zerochill_refresh_shared_collection(collection_id,collection_name,video_refs)); $$;
revoke all on function private.zerochill_refresh_shared_collection(uuid,text,jsonb),
    public.zerochill_refresh_shared_collection(uuid,text,jsonb) from public, anon, authenticated;
grant execute on function private.zerochill_refresh_shared_collection(uuid,text,jsonb),
    public.zerochill_refresh_shared_collection(uuid,text,jsonb) to authenticated;
