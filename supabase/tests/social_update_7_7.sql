begin;

insert into auth.users(id, raw_user_meta_data)
select ('77000000-0000-4000-8000-00000000000' || i)::uuid,
    jsonb_build_object('username', 'socialtest' || i, 'adult_confirmed', true,
        'terms_accepted', true, 'badge', 'founder')
from generate_series(1, 5) i;
insert into auth.sessions(id, user_id)
select ('78000000-0000-4000-8000-00000000000' || i)::uuid,
       ('77000000-0000-4000-8000-00000000000' || i)::uuid
from generate_series(1, 5) i;
insert into vault.decrypted_secrets values ('zerochill_project_url', 'https://local.invalid'),
    ('zerochill_push_webhook_key', 'fixture');
insert into public.user_blocks (blocker_id, blocked_id)
values ('77000000-0000-4000-8000-000000000003', '77000000-0000-4000-8000-000000000001');
insert into public.creator_favorites (user_id, creator_key, creator_name)
values ('77000000-0000-4000-8000-000000000001', 'shared', 'Shared Creator'),
       ('77000000-0000-4000-8000-000000000001', 'private', 'Private Creator'),
       ('77000000-0000-4000-8000-000000000002', 'shared', 'Shared Creator');
insert into public.comments(user_id, content_key, canonical_url, body)
values ('77000000-0000-4000-8000-000000000001', repeat('5', 64),
        'https://crazyshit.com/cnt/medias/123', 'Public comment');
insert into public.video_likes(user_id, content_key)
values ('77000000-0000-4000-8000-000000000001', repeat('5', 64));
insert into private.social_bans(user_id) values ('77000000-0000-4000-8000-000000000005');

set local role service_role;
insert into private.zerochill_profile_badges values ('77000000-0000-4000-8000-000000000001', 'founder');
do $$
begin
    begin
        insert into private.zerochill_profile_badges values ('77000000-0000-4000-8000-000000000002', 'founder');
        raise exception 'Two Founder awards accepted';
    exception when unique_violation then null;
    end;
end;
$$;

set local role authenticated;
select set_config('request.jwt.claim.sub', '77000000-0000-4000-8000-000000000001', true);
select set_config('request.jwt.claims', '{"session_id":"78000000-0000-4000-8000-000000000001"}', true);

-- Legacy insert and projection continue to work across the migration.
insert into public.direct_messages(id, recipient_id, body)
values ('79000000-0000-4000-8000-000000000001', '77000000-0000-4000-8000-000000000002', 'Legacy text');
do $$
declare
    target constant uuid := '77000000-0000-4000-8000-000000000001';
    video constant jsonb := '{"source":"crazyshit","page_url":"https://crazyshit.com/cnt/medias/123","title":"Clip","thumbnail_url":"https://img.crazyshit.com/poster.jpg"}';
    destinations constant jsonb := '[
        {"recipient_id":"77000000-0000-4000-8000-000000000002","client_id":"79000000-0000-4000-8000-000000000002"},
        {"recipient_id":"77000000-0000-4000-8000-000000000003","client_id":"79000000-0000-4000-8000-000000000003"},
        {"recipient_id":"77000000-0000-4000-8000-000000000004","client_id":"79000000-0000-4000-8000-000000000004"}
    ]';
    result jsonb;
    profile jsonb;
begin
    result := public.send_zerochill_video_share(destinations, video, 'A note');
    if result->0->>'status' <> 'sent' or result->1->>'status' <> 'unavailable'
        or result->2->>'status' <> 'sent' then raise exception 'Mixed recipient result %', result; end if;
    if public.send_zerochill_video_share(destinations, video, 'A note') <> result
        or (select count(*) from public.direct_messages where shared_video = video) <> 2
        or (select count(*) from public.zerochill_recent_share_recipients()) <> 2
        or not exists (
            select id, sender_id, recipient_id, body, created_at, read_at
            from public.visible_zerochill_direct_messages()
            where body = E'Shared a video\nhttps://crazyshit.com/cnt/medias/123\n\nA note'
        ) then raise exception 'Retry, recents or legacy projection failed'; end if;

    begin
        perform public.send_zerochill_video_share(destinations,
            video || '{"thumbnail_url":"https://untested.invalid/poster.jpg"}', '');
        raise exception 'Untrusted poster accepted';
    exception when invalid_parameter_value then null;
    end;
    begin
        perform public.send_zerochill_video_share(destinations, video || '{"media_url":"https://signed.invalid/?token=123"}', '');
        raise exception 'Extra payload accepted';
    exception when invalid_parameter_value then null;
    end;
    begin
        insert into public.direct_messages(recipient_id, body, shared_video, shared_note)
        values ('77000000-0000-4000-8000-000000000002', 'Mismatched legacy body', video, '');
        raise exception 'Mismatched fallback accepted';
    exception when check_violation then null;
    end;
    begin
        insert into public.direct_messages(recipient_id, body, shared_video, shared_note, created_at)
        values ('77000000-0000-4000-8000-000000000002',
            E'Shared a video\nhttps://crazyshit.com/cnt/medias/123', video, '', now() - interval '1 day');
        raise exception 'Caller timestamp could bypass share rate limits';
    exception when insufficient_privilege then null;
    end;

    profile := public.zerochill_public_profile(target);
    if profile->'badges' <> '["founder"]' or profile->'comment_count' <> 'null'
        or profile->'reaction_count' <> 'null' or profile->'favorite_creator_count' <> 'null'
        or profile->'featured_creators' <> '[]' or profile->'shared_collections' <> '[]'
        then raise exception 'Profile default leaked opt-in data %', profile; end if;
    begin
        insert into private.zerochill_profile_badges values (target, 'og_member');
        raise exception 'Member granted their own badge';
    exception when insufficient_privilege then null;
    end;
    perform public.save_zerochill_profile_style('{"avatar_preset":"lightning","banner_preset":"aurora","accent_preset":"green",
        "show_comments":true,"show_reactions":true,"show_favorite_creators":true,"share_mutual_creators":true}');
    perform public.save_zerochill_featured_creators(array['shared']);
    perform public.save_zerochill_shared_collection('7a000000-0000-4000-8000-000000000001',
        'Published clips', jsonb_build_array(video));
    begin
        perform public.save_zerochill_featured_creators(array['unknown']);
        raise exception 'Unowned featured creator accepted';
    exception when invalid_parameter_value then null;
    end;
    begin
        perform public.save_zerochill_profile_style('{"avatar_preset":"founder"}');
        raise exception 'Invalid style accepted';
    exception when check_violation then null;
    end;
end;
$$;

-- Each recipient sees their own private row. The fourth and fifth users do not see any others.
select set_config('request.jwt.claim.sub', '77000000-0000-4000-8000-000000000002', true);
select set_config('request.jwt.claims', '{"session_id":"78000000-0000-4000-8000-000000000002"}', true);
do $$
declare
    other constant uuid := '77000000-0000-4000-8000-000000000001';
    profile jsonb := public.zerochill_public_profile(other);
begin
    if (select count(*) from public.direct_messages where shared_video is not null) <> 1
        or (select shared_note from public.direct_messages where shared_video is not null) <> 'A note'
        then raise exception 'Recipient access is incorrect'; end if;
    if profile->'comment_count' <> '1' or profile->'reaction_count' <> '1'
        or profile->'favorite_creator_count' <> '2'
        or profile->'featured_creators'->0->>'creator_key' <> 'shared'
        or profile->'shared_collections'->0->>'name' <> 'Published clips'
        or profile->'avatar_preset' <> '"lightning"'
        or profile->>'share_mutual_creators' <> 'false'
        or (select count(*) from public.shared_zerochill_creators(other)) <> 1
        then raise exception 'Opt-in profile details missing %', profile; end if;
    if public.zerochill_public_profile('77000000-0000-4000-8000-000000000002')->'badges' <> '[]'
        then raise exception 'Self-reported Auth metadata granted a badge'; end if;
    perform public.save_zerochill_shared_collection('7a000000-0000-4000-8000-000000000001', null, null);
    if public.zerochill_public_profile(other)->'shared_collections' <> profile->'shared_collections'
        then raise exception 'Another user removed the collection'; end if;
    perform public.toggle_zerochill_dm_reaction('79000000-0000-4000-8000-000000000002', '🔥');
end;
$$;

select set_config('request.jwt.claim.sub', '77000000-0000-4000-8000-000000000004', true);
select set_config('request.jwt.claims', '{"session_id":"78000000-0000-4000-8000-000000000004"}', true);
do $$
begin
    if (select count(*) from public.direct_messages) <> 1 or exists (select 1 from public.dm_reactions)
        then raise exception 'Cross-recipient message or reaction leaked'; end if;
end;
$$;
select set_config('request.jwt.claim.sub', '77000000-0000-4000-8000-000000000005', true);
select set_config('request.jwt.claims', '{"session_id":"78000000-0000-4000-8000-000000000005"}', true);
do $$
begin
    if exists (select 1 from public.direct_messages) or exists (select 1 from public.dm_reactions)
        then raise exception 'An unrelated account read private messages'; end if;
    if public.send_zerochill_video_share(
        '[{"recipient_id":"77000000-0000-4000-8000-000000000002","client_id":"79000000-0000-4000-8000-000000000005"}]',
        '{"source":"erome","page_url":"https://www.erome.com/a/Album#video_2","title":"Clip"}', ''
    )->0->>'status' <> 'unavailable' then raise exception 'Banned sender accepted'; end if;
end;
$$;

select set_config('request.jwt.claim.sub', '77000000-0000-4000-8000-000000000001', true);
select set_config('request.jwt.claims', '{"session_id":"78000000-0000-4000-8000-000000000001"}', true);
select public.save_zerochill_shared_collection('7a000000-0000-4000-8000-000000000001', null, null);
select public.save_zerochill_profile_style('{"show_comments":false,"show_reactions":false,
    "show_favorite_creators":false,"share_mutual_creators":false}');
select public.save_zerochill_profile_style('{"accent_preset":"pink"}');
do $$
begin
    if public.zerochill_public_profile(auth.uid())->'shared_collections' <> '[]'
        then raise exception 'Owner could not unpublish'; end if;
    if public.zerochill_public_profile(auth.uid())->'comment_count' <> 'null'
        or public.zerochill_public_profile(auth.uid())->>'accent_preset' <> 'pink'
        or public.zerochill_public_profile(auth.uid())->>'avatar_preset' <> 'lightning'
        then raise exception 'Appearance edit did not preserve other fields and privacy opt-out'; end if;
end;
$$;

select set_config('request.jwt.claim.sub', '77000000-0000-4000-8000-000000000002', true);
do $$
begin
    if exists (select 1 from public.shared_zerochill_creators('77000000-0000-4000-8000-000000000001'))
        then raise exception 'Mutual creator data stayed visible after opt-out'; end if;
end;
$$;

reset role;
do $$
begin
    if (select count(*) from net.queued_posts) <> 3
        or (select count(*) from net.queued_posts
            where body->>'message_id' in ('79000000-0000-4000-8000-000000000002', '79000000-0000-4000-8000-000000000004')) <> 2
        or exists (select 1 from net.queued_posts
            where url <> 'https://local.invalid/functions/v1/push-dispatch' or body - 'message_id' <> '{}')
        then raise exception 'Share webhook was duplicated, omitted or leaked metadata'; end if;
end;
$$;
rollback;
