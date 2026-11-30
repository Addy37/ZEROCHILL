begin;
insert into auth.users(id,raw_user_meta_data)
select ('85000000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid,
    jsonb_build_object('username','profiletest'||i,'adult_confirmed',true,'terms_accepted',true)
from generate_series(1,34) i;
insert into auth.sessions(id,user_id)
select ('86000000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid,
       ('85000000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid
from generate_series(1,4) i;
insert into public.creator_favorites(user_id,creator_key,creator_name)
values ('85000000-0000-4000-8000-000000000001','creator','Creator');
insert into public.video_likes(user_id,content_key,video)
values ('85000000-0000-4000-8000-000000000001',repeat('a',64),'{"page_url":"https://efukt.com/test.html","source":"efukt","title":"Video"}'),
       ('85000000-0000-4000-8000-000000000002',repeat('a',64),null);
insert into private.zerochill_shared_collections(user_id,id,name,videos)
values ('85000000-0000-4000-8000-000000000001','87000000-0000-4000-8000-000000000001','Existing published collection',
        '[{"page_url":"https://efukt.com/test.html","source":"efukt","title":"Video"}]');
insert into vault.decrypted_secrets values ('zerochill_project_url','https://local.invalid'),('zerochill_push_webhook_key','fixture');

set local role authenticated;
select set_config('request.jwt.claim.sub','85000000-0000-4000-8000-000000000002',true);
select set_config('request.jwt.claims','{"session_id":"86000000-0000-4000-8000-000000000002"}',true);
do $$
declare
    owner constant uuid := '85000000-0000-4000-8000-000000000001';
begin
    if (select count(*) from public.video_likes)<>1
        or (select like_count from public.zerochill_video_social_summary(repeat('a',64)))<>2
        or (select likes from public.shittok_video_popularity where content_key=repeat('a',64))<>2 then
        raise exception 'Raw like privacy or legacy counts failed';
    end if;
    if public.zerochill_member_page(owner,'creators','')->>'visible'<>'false'
        or public.zerochill_member_page(owner,'liked','')->>'visible'<>'false'
        or public.zerochill_member_page(owner,'saved','')->>'visible'<>'false'
        or public.zerochill_member_state(owner)->'followers'<>'null' then
        raise exception 'Private section exposed by default';
    end if;
    if jsonb_array_length(public.zerochill_member_page(owner,'collections','')->'rows')<>1 then
        raise exception 'Previously published collection was lost';
    end if;
    if public.zerochill_set_following(owner,true)->>'following'<>'true'
        or public.zerochill_set_following(owner,true)->>'following'<>'true' then
        raise exception 'Follow was not stable on retry';
    end if;
    perform public.zerochill_set_following(owner,false);
    perform public.zerochill_set_following(owner,true);

    begin
        perform public.zerochill_follower_event('87000000-0000-4000-8000-000000000001');
        raise exception 'Member accessed internal push lookup';
    exception when insufficient_privilege then null;
    end;
end;
$$;

select set_config('request.jwt.claim.sub','85000000-0000-4000-8000-000000000001',true);
select set_config('request.jwt.claims','{"session_id":"86000000-0000-4000-8000-000000000001"}',true);
select public.zerochill_save_profile_privacy(
    '{"creators":"friends","liked":"everyone","saved":"friends","collections":"private","relationships":"friends","bookmark_sync":true}');
do $$
declare
    other constant uuid := '85000000-0000-4000-8000-000000000002';
    self constant uuid := '85000000-0000-4000-8000-000000000001';
    changes constant jsonb := '[{"page_url":"https://efukt.com/test.html","video":{"page_url":"https://efukt.com/test.html","source":"efukt","title":"Video"}}]';
    snapshot jsonb;
begin
    if public.zerochill_member_state(self)->>'friends'<>'0' then raise exception 'One-way follow counted as friend'; end if;
    perform public.zerochill_set_following(other,true);
    if public.zerochill_member_state(self)->>'friends'<>'1' then raise exception 'Mutual friend missing'; end if;
    snapshot:=public.zerochill_sync_bookmarks(changes,-1);
    if snapshot->>'revision'<>'1' or jsonb_array_length(snapshot->'rows')<>1
        or public.zerochill_sync_bookmarks(changes,1)?'rows' then raise exception 'Bookmark retry created duplicate or revision'; end if;
    begin
        perform public.zerochill_sync_bookmarks(
          '[{"page_url":"https://efukt.com/test.html","video":{"page_url":"https://efukt.com/test.html","source":"efukt","title":"Video","media_url":"https://test.invalid/video.mp4"}}]',1);
        raise exception 'Bookmark accepted an extra media field';
    exception when insufficient_privilege then null;
    end;
end;
$$;

select set_config('request.jwt.claim.sub','85000000-0000-4000-8000-000000000002',true);
select set_config('request.jwt.claims','{"session_id":"86000000-0000-4000-8000-000000000002"}',true);
do $$
declare a constant uuid:='85000000-0000-4000-8000-000000000001';
begin
    if jsonb_array_length(public.zerochill_member_page(a,'friends','')->'rows')<>1
        or jsonb_array_length(public.zerochill_member_page(a,'creators','')->'rows')<>1
        or jsonb_array_length(public.zerochill_member_page(a,'liked','')->'rows')<>1
        or jsonb_array_length(public.zerochill_member_page(a,'saved','')->'rows')<>1
        or public.zerochill_member_page(a,'collections','')->>'visible'<>'false'
        or public.zerochill_public_profile(a)->'shared_collections'<>'[]'::jsonb then
        raise exception 'Independent audiences or legacy snapshot restriction failed';
    end if;
    insert into public.user_blocks(blocked_id) values(a);
    if public.zerochill_member_state(a)->>'following'<>'false'
        or public.zerochill_member_page(a,'liked','')->>'visible'<>'false' then
        raise exception 'Block failed to remove follows and suppress public profile content';
    end if;
    begin
        perform public.zerochill_set_following(a,true);
        raise exception 'Block allowed follow';
    exception when insufficient_privilege then null;
    end;
end;
$$;

select set_config('request.jwt.claim.sub','85000000-0000-4000-8000-000000000003',true);
select set_config('request.jwt.claims','{"session_id":"86000000-0000-4000-8000-000000000003"}',true);
do $$
declare a constant uuid:='85000000-0000-4000-8000-000000000001';
begin
    if public.zerochill_member_page(a,'creators','')->>'visible'<>'false'
        or jsonb_array_length(public.zerochill_member_page(a,'liked','')->'rows')<>1
        or public.zerochill_member_page(a,'saved','')->>'visible'<>'false'
        or public.zerochill_member_state(a)->'friends'<>'null'
        then raise exception 'Unrelated viewer admitted to friend-only content'; end if;
end;
$$;

set local role anon;
do $$
begin
    begin
        perform public.zerochill_member_page('85000000-0000-4000-8000-000000000001','liked','');
        raise exception 'A guest could bypass member-level visibility';
    exception when insufficient_privilege then null;
    end;
end;
$$;
reset role;
do $$
begin
    if (select count(*) from net.queued_posts where body->>'event_type'='new_follower')<>2
        or exists(select 1 from net.queued_posts p cross join lateral
            public.zerochill_follower_event((p.body->>'follow_id')::uuid) f
            where p.body->>'event_type'='new_follower') then
        raise exception 'Follow retry duplicated push or removed edge can still notify';
    end if;
end;
$$;
delete from vault.decrypted_secrets;
insert into private.zerochill_follows(follower_id,followed_id)
select ('85000000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid,'85000000-0000-4000-8000-000000000004'
from generate_series(5,34) i;

set local role authenticated;
select set_config('request.jwt.claim.sub','85000000-0000-4000-8000-000000000004',true);
select set_config('request.jwt.claims','{"session_id":"86000000-0000-4000-8000-000000000004"}',true);
do $$
declare first_page jsonb:=public.zerochill_member_page(auth.uid(),'followers','');
        rest jsonb;
begin
    rest:=public.zerochill_member_page(auth.uid(),'followers',first_page->>'next_cursor');
    if jsonb_array_length(first_page->'rows')<>24 or jsonb_array_length(rest->'rows')<>6
        or rest->>'next_cursor'<>'' then raise exception 'Pagination incomplete'; end if;
end;
$$;
select set_config('request.jwt.claim.sub','85000000-0000-4000-8000-000000000001',true);
select set_config('request.jwt.claims','{"session_id":"86000000-0000-4000-8000-000000000001"}',true);
do $$
declare collection constant uuid:='87000000-0000-4000-8000-000000000001';
begin
    if public.zerochill_sync_bookmarks('[{"page_url":"https://efukt.com/test.html","video":null}]',1)
        ->'delta'->0->'video'<>'null'::jsonb then
        raise exception 'Bookmark removal did not update the revision';
    end if;
    if public.zerochill_refresh_shared_collection(collection,'Empty collection','[]')->>'published'<>'true' then
        raise exception 'Collection edit did not update publication';
    end if;
    perform public.zerochill_refresh_shared_collection(collection,null,null);
    if public.zerochill_refresh_shared_collection(collection,'Stale local copy','[]')->>'published'<>'false' then
        raise exception 'Stale device republished removed collection';
    end if;
end;
$$;
rollback;
