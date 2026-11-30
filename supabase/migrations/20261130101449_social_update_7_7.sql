-- Optional profile data and a reference-only extension to the existing DM contract.
-- No existing rows are rewritten and legacy message bodies remain ordinary text.

create function private.valid_zerochill_video_reference(video jsonb)
returns boolean
language sql immutable
set search_path = ''
as $$
    select coalesce(case when jsonb_typeof(video) = 'object' then
        (video - array['page_url','source','title','thumbnail_url']) = '{}'::jsonb
        and jsonb_typeof(video->'page_url') = 'string'
        and jsonb_typeof(video->'source') = 'string'
        and jsonb_typeof(video->'title') = 'string'
        and char_length(video->>'page_url') between 12 and 420
        and strpos(video->>'page_url', chr(92)) = 0
        and (video->>'source' = 'bunkr' or (video->>'page_url') !~* '[.](mp4|webm|m4v|m3u8|mpd)$')
        and char_length(btrim(video->>'title')) between 1 and 160
        and (video->>'title') !~ '[[:cntrl:]]'
        and case video->>'source'
            when 'crazyshit' then (video->>'page_url') ~ '^https://(www[.])?crazyshit[.]com/cnt/medias/[^?#[:space:]\\]+$'
            when 'efukt' then (video->>'page_url') ~ '^https://(www[.])?efukt[.]com/[^?#[:space:]\\]+$'
            when 'kaotic' then (video->>'page_url') ~ '^https://(www[.])?kaotic[.]com/video/[^?#[:space:]\\]+$'
            when 'fapello' then (video->>'page_url') ~ '^https://([a-z0-9-]+[.])*fapello[.]com/[^?#[:space:]\\]+$'
            when 'bunkr' then (video->>'page_url') ~ '^https://(www[.])?bunkr[.](fi|cr|site|ph|ru|sk|si|la|su|is|ws)/(f|v|d)/[^?#[:space:]\\]+$'
            when 'onlyhaven' then (video->>'page_url') ~ '^https://([a-z0-9-]+[.])*cum[.]st/[^?#[:space:]\\]+$'
            when 'baddiehub' then (video->>'page_url') ~ '^https://(www[.])?baddiehub[.]com/[^?#[:space:]\\]+$'
            when 'xmegadrive' then (video->>'page_url') ~ '^https://([a-z0-9-]+[.])*xmegadrive[.]com/[^?#[:space:]\\]+$'
            when 'erome' then (video->>'page_url') ~ '^https://(www[.])?erome[.]com/a/[A-Za-z0-9_-]+#[A-Za-z0-9_-]{2,80}$'
            else false
        end
        and (not video ? 'thumbnail_url' or (
            jsonb_typeof(video->'thumbnail_url') = 'string'
            and char_length(video->>'thumbnail_url') <= 420
            and strpos(video->>'thumbnail_url', chr(92)) = 0
            and (video->>'thumbnail_url') ~ '^https://([a-z0-9-]+[.])*(crazyshit[.]com|efukt[.]com|kaotic[.]com|fapello[.]com|bunkr[.](cr|fi|site|ph)|cdn[.]cr|cum[.]st|baddiehub[.]com|xmegadrive[.]com|erome[.]com)/[^?#[:space:]\\]+[.](jpg|jpeg|png|webp|avif)$'
        ))
    else false end, false);
$$;
revoke all on function private.valid_zerochill_video_reference(jsonb) from public, anon;
grant execute on function private.valid_zerochill_video_reference(jsonb) to authenticated, service_role;

create function private.zerochill_share_message_body(video jsonb, note text)
returns text
language sql immutable
set search_path = ''
as $$
    select 'Shared a video' || chr(10) || (video->>'page_url') ||
        case when note = '' then '' else chr(10) || chr(10) || note end;
$$;
revoke all on function private.zerochill_share_message_body(jsonb,text) from public, anon;
grant execute on function private.zerochill_share_message_body(jsonb,text) to authenticated, service_role;

alter table public.direct_messages
    add column shared_video jsonb,
    add column shared_note text,
    add constraint direct_messages_shared_video_check check (
        (shared_video is null and shared_note is null) or
        (shared_video is not null and shared_note is not null
            and char_length(shared_note) <= 1500
            and attachment_bucket = '' and attachment_path = ''
            and private.valid_zerochill_video_reference(shared_video)
            and body = private.zerochill_share_message_body(shared_video, shared_note))
    );

create policy "video shares require a current session" on public.direct_messages
as restrictive for insert to authenticated
with check (
    shared_video is null or (
        (select private.current_zerochill_session())
        and created_at = (select now())
        and read_at is null
    )
);

-- Existing RLS, message write limits and push triggers run on each row.
-- A denied recipient does not prevent delivery to the other selected members.
create function public.send_zerochill_video_share(recipients jsonb, video jsonb, note text)
returns jsonb
language plpgsql security invoker
set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    destination jsonb;
    target uuid;
    client_id uuid;
    output jsonb := '[]'::jsonb;
    existing public.direct_messages%rowtype;
    status text;
begin
    if actor is null or not private.current_zerochill_session() then
        raise exception 'A current account session is required' using errcode = '42501';
    end if;
    if not private.valid_zerochill_video_reference(video) or note is null
        or char_length(note) > 1500
        or jsonb_typeof(recipients) is distinct from 'array' then
        raise exception 'Invalid video share' using errcode = '22023';
    end if;
    if jsonb_array_length(recipients) not between 1 and 10 then
        raise exception 'Select up to 10 recipients' using errcode = '22023';
    end if;
    if exists (
        select 1 from jsonb_array_elements(recipients) entry
        where jsonb_typeof(entry) <> 'object'
           or (entry->>'recipient_id') is null or (entry->>'client_id') is null
    ) or (
        select count(distinct (entry->>'recipient_id')::uuid) <> count(*)
            or count(distinct (entry->>'client_id')::uuid) <> count(*)
        from jsonb_array_elements(recipients) entry
    ) then
        raise exception 'Invalid share recipients' using errcode = '22023';
    end if;
    perform pg_advisory_xact_lock(hashtextextended(actor::text, 0));
    for destination in select value from jsonb_array_elements(recipients) loop
        target := (destination->>'recipient_id')::uuid;
        client_id := (destination->>'client_id')::uuid;
        select * into existing from public.direct_messages dm
        where dm.id = client_id and dm.sender_id = actor;
        status := 'unavailable';
        if found then
            if existing.recipient_id = target and existing.shared_video = video
                and existing.shared_note = note then
                status := 'sent';
            end if;
        else
            begin
                insert into public.direct_messages (id, recipient_id, body, shared_video, shared_note)
                values (client_id, target, private.zerochill_share_message_body(video, note), video, note);
                status := 'sent';
            exception when insufficient_privilege or foreign_key_violation or unique_violation or check_violation then
                -- Do not reveal whether a member blocked the sender, was deleted, or hit a messaging limit.
                status := 'unavailable';
            end;
        end if;
        output := output || jsonb_build_array(jsonb_build_object('recipient_id', target, 'status', status));
    end loop;
    return output;
end;
$$;
revoke all on function public.send_zerochill_video_share(jsonb,jsonb,text) from public, anon, authenticated;
grant execute on function public.send_zerochill_video_share(jsonb,jsonb,text) to authenticated;

create table private.zerochill_profile_style (
    user_id uuid primary key references public.profiles(user_id) on delete cascade,
    avatar_preset text not null default '' check (avatar_preset in ('','swipe','search','gallery','stack','skate','popcorn','lightning')),
    banner_preset text not null default '' check (banner_preset in ('','aurora','grid','lightning')),
    accent_preset text not null default '' check (accent_preset in ('','cyan','purple','blue','green','red','pink','white')),
    show_comments boolean not null default false,
    show_reactions boolean not null default false,
    show_favorite_creators boolean not null default false,
    share_mutual_creators boolean not null default false,
    featured_creator_keys text[] not null default '{}' check (cardinality(featured_creator_keys) <= 6)
);

create table private.zerochill_profile_badges (
    user_id uuid not null references public.profiles(user_id) on delete cascade,
    badge text not null check (badge in ('founder','early_supporter','og_member','bug_hunter','contributor')),
    primary key (user_id, badge)
);
create unique index zerochill_single_founder on private.zerochill_profile_badges (badge) where badge = 'founder';
comment on table private.zerochill_profile_badges is
    'Operator-managed awards. Assign Founder only to the independently verified owner Auth UUID.';

create table private.zerochill_shared_collections (
    user_id uuid not null references public.profiles(user_id) on delete cascade,
    id uuid not null,
    name text not null check (char_length(btrim(name)) between 1 and 80),
    videos jsonb not null check (jsonb_typeof(videos) = 'array' and jsonb_array_length(videos) between 1 and 20),
    primary key (user_id, id)
);

alter table private.zerochill_profile_style enable row level security;
alter table private.zerochill_profile_badges enable row level security;
alter table private.zerochill_shared_collections enable row level security;
revoke all on private.zerochill_profile_style, private.zerochill_profile_badges, private.zerochill_shared_collections
    from public, anon, authenticated;
grant select, insert, delete on private.zerochill_profile_badges to service_role;

-- Each editor submits only the fields it changed. A stale appearance editor must
-- never overwrite a privacy choice made on a different device.
create function private.save_zerochill_profile_style(changes jsonb)
returns void
language plpgsql security definer
set search_path = ''
as $$
begin
    if auth.uid() is null or not private.current_zerochill_session() then
        raise exception 'Profile changes are unavailable' using errcode = '42501';
    end if;
    if jsonb_typeof(changes) is distinct from 'object' or changes = '{}'::jsonb then
        raise exception 'Invalid profile changes' using errcode = '22023';
    end if;
    if exists (select 1 from jsonb_each(changes) field
        where (field.key in ('avatar_preset','banner_preset','accent_preset')
            and jsonb_typeof(field.value) <> 'string')
        or (field.key not in ('avatar_preset','banner_preset','accent_preset')
            and (field.key not in ('show_comments','show_reactions','show_favorite_creators','share_mutual_creators')
                or jsonb_typeof(field.value) <> 'boolean'))) then
        raise exception 'Invalid profile changes' using errcode = '22023';
    end if;
    if private.is_socially_banned(auth.uid()) and exists (
        select 1 from jsonb_each(changes) field where field.value <> 'false'::jsonb
    ) then
        raise exception 'Profile changes are unavailable' using errcode = '42501';
    end if;
    insert into private.zerochill_profile_style as style
        (user_id, avatar_preset, banner_preset, accent_preset, show_comments, show_reactions,
         show_favorite_creators, share_mutual_creators)
    values (
        auth.uid(),
        coalesce(changes->>'avatar_preset', ''),
        coalesce(changes->>'banner_preset', ''),
        coalesce(changes->>'accent_preset', ''),
        coalesce((changes->>'show_comments')::boolean, false),
        coalesce((changes->>'show_reactions')::boolean, false),
        coalesce((changes->>'show_favorite_creators')::boolean, false),
        coalesce((changes->>'share_mutual_creators')::boolean, false)
    )
    on conflict (user_id) do update set
        avatar_preset = coalesce(changes->>'avatar_preset', style.avatar_preset),
        banner_preset = coalesce(changes->>'banner_preset', style.banner_preset),
        accent_preset = coalesce(changes->>'accent_preset', style.accent_preset),
        show_comments = coalesce((changes->>'show_comments')::boolean, style.show_comments),
        show_reactions = coalesce((changes->>'show_reactions')::boolean, style.show_reactions),
        show_favorite_creators = coalesce((changes->>'show_favorite_creators')::boolean, style.show_favorite_creators),
        share_mutual_creators = coalesce((changes->>'share_mutual_creators')::boolean, style.share_mutual_creators);
end;
$$;

create function private.save_zerochill_featured_creators(creator_keys text[])
returns void
language plpgsql security definer
set search_path = ''
as $$
declare
    actor uuid := auth.uid();
begin
    if actor is null or not private.current_zerochill_session()
        or (cardinality(creator_keys) > 0 and private.is_socially_banned(actor)) then
        raise exception 'Profile changes are unavailable' using errcode = '42501';
    end if;
    if creator_keys is null or cardinality(creator_keys) > 6 or exists (
        select 1 from unnest(creator_keys) key
        where not exists (select 1 from public.creator_favorites f where f.user_id = actor and f.creator_key = key)
    ) or cardinality(creator_keys) <> (select count(distinct key) from unnest(creator_keys) key) then
        raise exception 'Choose up to six of your synced favorite creators' using errcode = '22023';
    end if;
    insert into private.zerochill_profile_style (user_id, featured_creator_keys) values (actor, creator_keys)
    on conflict (user_id) do update set featured_creator_keys = excluded.featured_creator_keys;
end;
$$;

create function private.save_zerochill_shared_collection(collection_id uuid, collection_name text, video_refs jsonb)
returns void
language plpgsql security definer
set search_path = ''
as $$
declare
    actor uuid := auth.uid();
begin
    if actor is null or not private.current_zerochill_session() then
        raise exception 'Profile changes are unavailable' using errcode = '42501';
    end if;
    perform pg_advisory_xact_lock(hashtextextended(actor::text, 77));
    if collection_name is null and video_refs is null then
        delete from private.zerochill_shared_collections where user_id = actor and id = collection_id;
        return;
    end if;
    if private.is_socially_banned(actor) then
        raise exception 'Profile changes are unavailable' using errcode = '42501';
    end if;
    if jsonb_typeof(video_refs) is distinct from 'array' then
        raise exception 'Choose videos to share' using errcode = '22023';
    end if;
    if jsonb_array_length(video_refs) not between 1 and 20
        or exists (select 1 from jsonb_array_elements(video_refs) v where not private.valid_zerochill_video_reference(v))
        or jsonb_array_length(video_refs) <> (select count(distinct v->>'page_url') from jsonb_array_elements(video_refs) v) then
        raise exception 'Choose up to 20 supported videos' using errcode = '22023';
    end if;
    if not exists (select 1 from private.zerochill_shared_collections where user_id = actor and id = collection_id)
        and (select count(*) from private.zerochill_shared_collections where user_id = actor) >= 8 then
        raise exception 'You can share up to eight collections' using errcode = '22023';
    end if;
    insert into private.zerochill_shared_collections (user_id, id, name, videos)
    values (actor, collection_id, btrim(collection_name), video_refs)
    on conflict (user_id, id) do update set name = excluded.name, videos = excluded.videos;
end;
$$;

create function private.zerochill_public_profile(target uuid)
returns jsonb
language sql stable security definer
set search_path = ''
as $$
    select jsonb_build_object(
        'user_id', p.user_id, 'username', p.username, 'display_name', p.display_name,
        'avatar_path', p.avatar_path, 'created_at', p.created_at, 'bio', p.bio,
        'avatar_preset', coalesce(s.avatar_preset, ''), 'banner_preset', coalesce(s.banner_preset, ''),
        'accent_preset', coalesce(s.accent_preset, ''),
        'badges', coalesce((select jsonb_agg(b.badge order by b.badge <> 'founder', b.badge)
            from private.zerochill_profile_badges b where b.user_id = target), '[]'::jsonb),
        'share_mutual_creators', coalesce(s.share_mutual_creators and p.user_id = auth.uid(), false),
        'comment_count', case when s.show_comments then (select count(*) from public.comments
            where user_id = target and deleted_at is null) end,
        'reaction_count', case when s.show_reactions then
            (select count(*) from public.video_likes where user_id = target)
            + (select count(*) from public.comment_likes likes join public.comments comments
                on comments.id = likes.comment_id and comments.deleted_at is null where likes.user_id = target) end,
        'favorite_creator_count', case when s.show_favorite_creators then
            (select count(*) from public.creator_favorites where user_id = target) end,
        'featured_creators', coalesce((select jsonb_agg(jsonb_build_object(
                'creator_key', f.creator_key, 'creator_name', left(f.creator_name, 160)) order by chosen.position)
            from unnest(s.featured_creator_keys) with ordinality chosen(key, position)
            join public.creator_favorites f on f.user_id = target and f.creator_key = chosen.key), '[]'::jsonb),
        'shared_collections', coalesce((select jsonb_agg(jsonb_build_object(
                'id', c.id, 'name', c.name, 'videos', c.videos) order by c.name, c.id)
            from private.zerochill_shared_collections c where c.user_id = target), '[]'::jsonb)
    )
    from public.profiles p
    left join private.zerochill_profile_style s on s.user_id = p.user_id
    where p.user_id = target;
$$;

-- Keep the legacy RPC contract while putting mutual creator visibility behind explicit consent.
create or replace function private.shared_zerochill_creators(target_user_id uuid)
returns table (creator_key text, creator_name text)
language sql stable security definer
set search_path = ''
as $$
    select mine.creator_key, mine.creator_name
    from public.creator_favorites mine
    join public.creator_favorites theirs on theirs.creator_key = mine.creator_key
        and theirs.user_id = target_user_id
    join private.zerochill_profile_style style on style.user_id = target_user_id and style.share_mutual_creators
    where auth.uid() is not null and target_user_id <> auth.uid() and mine.user_id = auth.uid()
        and not exists (select 1 from public.user_blocks b
            where (b.blocker_id = auth.uid() and b.blocked_id = target_user_id)
               or (b.blocker_id = target_user_id and b.blocked_id = auth.uid()))
    order by lower(mine.creator_name), mine.creator_key;
$$;

create function public.zerochill_public_profile(target uuid)
returns jsonb language sql stable security invoker set search_path = ''
as $$ select private.zerochill_public_profile(target); $$;
create function public.save_zerochill_profile_style(changes jsonb)
returns void language sql security invoker set search_path = ''
as $$ select private.save_zerochill_profile_style(changes); $$;
create function public.save_zerochill_featured_creators(creator_keys text[])
returns void language sql security invoker set search_path = ''
as $$ select private.save_zerochill_featured_creators(creator_keys); $$;
create function public.save_zerochill_shared_collection(collection_id uuid, collection_name text, video_refs jsonb)
returns void language sql security invoker set search_path = ''
as $$ select private.save_zerochill_shared_collection(collection_id, collection_name, video_refs); $$;

revoke all on function public.zerochill_public_profile(uuid), private.zerochill_public_profile(uuid)
    from public, anon, authenticated;
grant execute on function public.zerochill_public_profile(uuid), private.zerochill_public_profile(uuid)
    to authenticated;

revoke all on function public.save_zerochill_profile_style(jsonb),
    private.save_zerochill_profile_style(jsonb),
    public.save_zerochill_featured_creators(text[]), private.save_zerochill_featured_creators(text[]),
    public.save_zerochill_shared_collection(uuid,text,jsonb), private.save_zerochill_shared_collection(uuid,text,jsonb)
    from public, anon, authenticated;
grant execute on function public.save_zerochill_profile_style(jsonb),
    private.save_zerochill_profile_style(jsonb),
    public.save_zerochill_featured_creators(text[]), private.save_zerochill_featured_creators(text[]),
    public.save_zerochill_shared_collection(uuid,text,jsonb), private.save_zerochill_shared_collection(uuid,text,jsonb)
    to authenticated;

-- The existing pair indexes serve open threads. These two cover the ordered
-- sender/recipient slices needed for the on-demand picker across conversations.
create index direct_messages_sender_latest_idx
    on public.direct_messages (sender_id, created_at desc, id desc) include (recipient_id);
create index direct_messages_recipient_latest_idx
    on public.direct_messages (recipient_id, created_at desc, id desc) include (sender_id);

create function public.zerochill_recent_share_recipients()
returns table(user_id uuid, username text, display_name text, avatar_path text)
language sql stable security invoker
set search_path = ''
as $$
    with outgoing as (
        select dm.recipient_id as partner, dm.created_at, dm.id
        from public.direct_messages dm
        left join public.conversation_clear_state state
            on state.user_id = (select auth.uid()) and state.partner_id = dm.recipient_id
        where dm.sender_id = (select auth.uid())
          and (state.cleared_at is null or dm.created_at > state.cleared_at)
        order by dm.created_at desc, dm.id desc limit 120
    ), incoming as (
        select dm.sender_id as partner, dm.created_at, dm.id
        from public.direct_messages dm
        left join public.conversation_clear_state state
            on state.user_id = (select auth.uid()) and state.partner_id = dm.sender_id
        where dm.recipient_id = (select auth.uid())
          and (state.cleared_at is null or dm.created_at > state.cleared_at)
        order by dm.created_at desc, dm.id desc limit 120
    ), newest as (
        select * from outgoing
        union all select * from incoming
        order by created_at desc, id desc limit 120
    )
    select p.user_id, p.username, p.display_name, p.avatar_path
    from (select partner, max(created_at) as latest from newest group by partner) pairs
    join public.profiles p on p.user_id = pairs.partner
    order by pairs.latest desc, p.user_id limit 12;
$$;
revoke all on function public.zerochill_recent_share_recipients() from public, anon, authenticated;
grant execute on function public.zerochill_recent_share_recipients() to authenticated;
