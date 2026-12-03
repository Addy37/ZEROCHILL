\set ON_ERROR_STOP on
begin;

-- Insert records under the preceding schema to exercise upgrade preservation.
insert into auth.users(id,raw_user_meta_data)
select ('43430000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid,
    jsonb_build_object('username','followtest'||i,'adult_confirmed',true,'terms_accepted',true)
from generate_series(1,5) i;
insert into auth.sessions(id,user_id)
select ('43440000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid,
       ('43430000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid
from generate_series(1,5) i;
insert into private.zerochill_follows(follower_id,followed_id,event_id) values
    ('43430000-0000-4000-8000-000000000004','43430000-0000-4000-8000-000000000005','43450000-0000-4000-8000-000000000004'),
    ('43430000-0000-4000-8000-000000000005','43430000-0000-4000-8000-000000000004','43450000-0000-4000-8000-000000000005'),
    ('43430000-0000-4000-8000-000000000002','43430000-0000-4000-8000-000000000001','43450000-0000-4000-8000-000000000002');
insert into private.zerochill_profile_privacy(user_id,audiences,bookmark_sync,bookmark_revision) values
    ('43430000-0000-4000-8000-000000000004','{"collections":"private","liked":"friends"}',true,7),
    ('43430000-0000-4000-8000-000000000005','{"creators":"friends"}',false,0);
insert into private.zerochill_shared_collections(user_id,id,name,videos) values
    ('43430000-0000-4000-8000-000000000004','43460000-0000-4000-8000-000000000004','Private old collection','[]'),
    ('43430000-0000-4000-8000-000000000005','43460000-0000-4000-8000-000000000005','Previously published','[]');

\ir ../migrations/20261202205713_follow_approval_beta_43.sql

insert into vault.decrypted_secrets values
    ('zerochill_project_url','https://fixture.invalid'),('zerochill_push_webhook_key','fixture');
insert into public.creator_favorites(user_id,creator_key,creator_name)
values ('43430000-0000-4000-8000-000000000002','efukt:fixture','Fixture creator');
insert into public.video_likes(user_id,content_key,video)
values ('43430000-0000-4000-8000-000000000002',repeat('b',64),
        '{"page_url":"https://efukt.com/synthetic.html","source":"efukt","title":"Synthetic video"}');

create function pg_temp.member(i integer) returns uuid language sql immutable
as $$ select ('43430000-0000-4000-8000-'||lpad(i::text,12,'0'))::uuid $$;
create function pg_temp.sign_in(i integer) returns void language plpgsql
as $$
begin
    perform set_config('request.jwt.claim.sub',pg_temp.member(i)::text,true);
    perform set_config('request.jwt.claims',
        jsonb_build_object('session_id','43440000-0000-4000-8000-'||lpad(i::text,12,'0'))::text,true);
end;
$$;
create function pg_temp.check_result(ok boolean, label text) returns void language plpgsql
as $$
begin
    if ok is distinct from true then raise exception 'Follow approval test failed: %', label; end if;
end;
$$;

select pg_temp.check_result((select bookmark_revision=7 and bookmark_sync and audiences='{"collections":"private","liked":"friends"}'
    from private.zerochill_profile_privacy where user_id=pg_temp.member(4)), 'existing explicit privacy and bookmark settings');
select pg_temp.check_result((select audiences='{"collections":"everyone","creators":"friends"}'
    from private.zerochill_profile_privacy where user_id=pg_temp.member(5)), 'previously published collection retained');
select pg_temp.check_result((select count(*)=3 from private.zerochill_follows), 'all prior edges retained');

set local role authenticated;
select pg_temp.sign_in(4);
select pg_temp.check_result(public.zerochill_member_state(pg_temp.member(5))->>'follow_state'='friends', 'existing friendship');
select pg_temp.check_result(public.zerochill_member_state(pg_temp.member(4))->>'require_follow_approval'='true', 'existing accounts default to approval');
select pg_temp.sign_in(2);
select pg_temp.check_result(public.zerochill_member_state(pg_temp.member(2))->>'require_follow_approval'='true', 'missing preferences default to approval');

select public.save_zerochill_shared_collection('43460000-0000-4000-8000-000000000002','Synthetic Collection',
    '[{"page_url":"https://efukt.com/synthetic.html","source":"efukt","title":"Synthetic video"}]');
select pg_temp.check_result(public.zerochill_member_state(pg_temp.member(2))->'visibility'->>'collections'='private',
    'new collection defaults to private');
select public.zerochill_save_profile_privacy('{"creators":"friends","liked":"friends","saved":"friends","collections":"friends","relationships":"friends","bookmark_sync":true}');
select public.zerochill_sync_bookmarks(
    '[{"page_url":"https://efukt.com/synthetic.html","video":{"page_url":"https://efukt.com/synthetic.html","source":"efukt","title":"Synthetic video"}}]',-1);

select pg_temp.sign_in(1);
select pg_temp.check_result(public.zerochill_set_following(pg_temp.member(2),true)->>'following'='false', 'old RPC enforces approval');
select (public.zerochill_change_follow(pg_temp.member(2),true,null)->>'relationship_event')::uuid as request_id \gset
select pg_temp.check_result(public.zerochill_member_state(pg_temp.member(2))->>'follow_state'='requested', 'duplicate retry stays pending');
select pg_temp.check_result(public.zerochill_manage_follow(:'request_id',true)->>'changed'='false', 'requester cannot approve their own request');
select pg_temp.check_result((select bool_and(public.zerochill_member_page(pg_temp.member(2),section,'')->>'visible'='false')
    from unnest(array['creators','liked','saved','collections','followers','following','friends']) section),
    'pending access denied for every friends-only section');
select pg_temp.check_result(public.zerochill_public_profile(pg_temp.member(2))->'shared_collections'='[]', 'legacy profile is filtered');
select pg_temp.check_result((select count(*)=0 from public.video_likes where user_id=pg_temp.member(2)), 'raw likes owner-only');
select pg_temp.check_result((select count(*)=0 from public.creator_favorites where user_id=pg_temp.member(2)), 'raw creators owner-only');
select pg_temp.check_result((select count(*)=0 from public.zerochill_relationship_revision where user_id<>pg_temp.member(1)), 'realtime revision owner-only');

reset role;
select pg_temp.check_result((select count(*)=1 from private.zerochill_follow_requests), 'one pending request');
select pg_temp.check_result((select count(*)=1 from net.queued_posts where body->>'event_type'='follow_request'), 'one request push');
select pg_temp.check_result((select count(*)=0 from net.queued_posts where body->>'event_type'='new_follower'), 'pending request is not a follow notification');
set local role service_role;
select pg_temp.check_result((select recipient_id=pg_temp.member(2) and actor_id=pg_temp.member(1)
    from public.zerochill_relationship_push_event(:'request_id','follow_request',false)), 'service push resolves participants');
select pg_temp.check_result((select count(*)=1 from public.zerochill_relationship_push_event(:'request_id','follow_request',true)), 'push won the claim');
select pg_temp.check_result((select count(*)=0 from public.zerochill_relationship_push_event(:'request_id','follow_request',true)), 'duplicate dispatch denied');

set local role authenticated;
select pg_temp.sign_in(3);
select pg_temp.check_result(public.zerochill_manage_follow(:'request_id',true)->>'changed'='false', 'third party cannot approve');
select pg_temp.check_result(public.zerochill_follow_alert(:'request_id','follow_request') is null, 'third party cannot resolve request alert');
select pg_temp.check_result(jsonb_array_length(public.zerochill_follow_inbox(null)->'requests')=0, 'third party cannot list requests');
select pg_temp.sign_in(2);
select pg_temp.check_result(jsonb_array_length(public.zerochill_follow_inbox(null)->'requests')=1, 'target lists request');
select pg_temp.check_result(public.zerochill_follow_alert(:'request_id','follow_request')->>'actor_id'=pg_temp.member(1)::text, 'recipient resolves request alert');
select pg_temp.check_result(public.zerochill_manage_follow(:'request_id',true)->>'changed'='true', 'target accepts');
select pg_temp.check_result(public.zerochill_manage_follow(:'request_id',true)->>'changed'='false', 'stale acceptance no-op');
select pg_temp.check_result(public.zerochill_follow_alert(:'request_id','follow_request') is null, 'accepted request alert is stale');
select pg_temp.sign_in(1);
select pg_temp.check_result(public.zerochill_change_follow(pg_temp.member(2),false,:'request_id')->>'follow_state'='friends',
    'stale cancel preserves newly accepted edge and mutual friendship');
select pg_temp.check_result((select bool_and(public.zerochill_member_page(pg_temp.member(2),section,'')->>'visible'='true')
    from unnest(array['creators','liked','saved','collections','followers','following','friends']) section),
    'accepted mutual follow unlocks every friends-only section');
select pg_temp.check_result((select bool_and(jsonb_array_length(public.zerochill_member_page(pg_temp.member(2),section,'')->'rows')>0)
    from unnest(array['creators','liked','saved','collections','followers','following','friends']) section),
    'approved payload includes real fixture data and member lists');
select pg_temp.check_result(jsonb_array_length(public.zerochill_follow_inbox(null)->'approvals')=1, 'only requester receives approval');
select (public.zerochill_follow_inbox(null)->'approvals'->0->>'event_id')::uuid as approval_id \gset
select pg_temp.check_result(public.zerochill_follow_alert(:'approval_id','follow_approved')->>'actor_id'=pg_temp.member(2)::text,
    'approval recipient validates push');
reset role;
select pg_temp.check_result((select count(*)=1 from net.queued_posts where body->>'event_type'='follow_approved'), 'approval webhook queued once');

set local role authenticated;
select pg_temp.sign_in(2);
select pg_temp.check_result(public.zerochill_remove_follower(pg_temp.member(1))->>'changed'='true', 'owner removes existing follower');
select pg_temp.check_result(public.zerochill_remove_follower(pg_temp.member(1))->>'changed'='false', 'follower removal is idempotent');
select pg_temp.sign_in(1);
select pg_temp.check_result(public.zerochill_member_state(pg_temp.member(2))->>'follow_state'='follow', 'one remaining reverse edge is not friendship');
select pg_temp.check_result(public.zerochill_member_page(pg_temp.member(2),'saved','')->>'visible'='false', 'removing follower revokes access');
select (public.zerochill_change_follow(pg_temp.member(2),true,null)->>'relationship_event')::uuid as resend \gset
select pg_temp.check_result(public.zerochill_change_follow(pg_temp.member(2),false,:'resend')->>'follow_state'='follow', 'cancel current request');
select (public.zerochill_change_follow(pg_temp.member(2),true,null)->>'relationship_event')::uuid as replacement \gset
select pg_temp.sign_in(2);
select pg_temp.check_result(public.zerochill_manage_follow(:'resend',true)->>'changed'='false', 'canceled ID cannot approve replacement');
select pg_temp.check_result(public.zerochill_manage_follow(:'replacement',false)->>'changed'='true', 'decline');
select pg_temp.sign_in(1);
select pg_temp.check_result(public.zerochill_member_state(pg_temp.member(2))->>'follow_state'='follow', 'declined request cleared');
select pg_temp.check_result(jsonb_array_length(public.zerochill_follow_inbox(null)->'approvals')=0, 'declines do not produce approval');

select public.zerochill_change_follow(pg_temp.member(2),true,null);
select pg_temp.sign_in(2);
insert into public.user_blocks(blocked_id) values(pg_temp.member(1));
select pg_temp.check_result(jsonb_array_length(public.zerochill_follow_inbox(null)->'requests')=0, 'blocking removes incoming request');
select pg_temp.sign_in(1);
select pg_temp.check_result(public.zerochill_public_profile(pg_temp.member(2)) is null, 'legacy profile blocked');
select pg_temp.check_result(public.zerochill_member_state(pg_temp.member(2))->>'blocked'='true', 'block reflected immediately');
select pg_temp.check_result((select bool_and(public.zerochill_member_page(pg_temp.member(2),section,'')->>'visible'='false')
    from unnest(array['creators','liked','saved','collections','followers','following','friends']) section),
    'block denies every section');
select pg_temp.sign_in(2);
delete from public.user_blocks where blocked_id=pg_temp.member(1);
select pg_temp.check_result(public.zerochill_member_state(pg_temp.member(1))->>'follow_state'='follow', 'unblock does not restore relationships');
select public.zerochill_save_profile_privacy(
    '{"require_follow_approval":false,"creators":"everyone","liked":"everyone","saved":"everyone","collections":"everyone","relationships":"everyone"}');
select pg_temp.sign_in(1);
select pg_temp.check_result((select bool_and(public.zerochill_member_page(pg_temp.member(2),section,'')->>'visible'='true')
    from unnest(array['creators','liked','saved','collections','followers','following','friends']) section),
    'signed-in members with no relationship see explicit everyone sections');
select pg_temp.check_result(public.zerochill_set_following(pg_temp.member(2),true)->>'follow_state'='following', 'automatic opt-in works for old clients');

select pg_temp.sign_in(2);
select public.zerochill_save_profile_privacy('{"creators":"private","liked":"private","saved":"private","collections":"private","relationships":"private"}');
select pg_temp.check_result((select bool_and(public.zerochill_member_page(pg_temp.member(2),section,'')->>'visible'='true')
    from unnest(array['creators','liked','saved','collections','followers','following','friends']) section),
    'owner can see private sections');
select pg_temp.sign_in(1);
select pg_temp.check_result((select bool_and(public.zerochill_member_page(pg_temp.member(2),section,'')->>'visible'='false')
    from unnest(array['creators','liked','saved','collections','followers','following','friends']) section),
    'accepted one-way followers cannot view private sections');
select pg_temp.check_result(jsonb_array_length(public.zerochill_member_page(pg_temp.member(5),'collections','')->'rows')=1,
    'legacy published collection preserved after upgrade');

do $$
begin
    begin
        perform public.zerochill_relationship_push_event(gen_random_uuid(),'follow_request',false);
        raise exception 'member accessed service-only RPC';
    exception when insufficient_privilege then null; end;
    begin
        insert into public.zerochill_relationship_revision(user_id) values(pg_temp.member(1));
        raise exception 'member wrote realtime revision';
    exception when insufficient_privilege then null; end;
    begin
        insert into private.zerochill_follows(follower_id,followed_id) values(pg_temp.member(1),pg_temp.member(3));
        raise exception 'member wrote accepted graph directly';
    exception when insufficient_privilege then null; end;
    begin
        insert into private.zerochill_follow_requests(requester_id,target_id) values(pg_temp.member(1),pg_temp.member(3));
        raise exception 'member wrote request table directly';
    exception when insufficient_privilege then null; end;
end;
$$;
reset role;
insert into public.notification_preferences(user_id,new_followers) values(pg_temp.member(3),false);
set local role authenticated;
select pg_temp.sign_in(1);
select (public.zerochill_change_follow(pg_temp.member(3),true,null)->>'relationship_event')::uuid as quiet_request \gset
select pg_temp.sign_in(3);
select pg_temp.check_result(public.zerochill_follow_alert(:'quiet_request','follow_request') is null,
    'opted-out follow alerts are unavailable');
select pg_temp.check_result(jsonb_array_length(public.zerochill_follow_inbox(null)->'requests')=1,
    'notification preference preserves the management queue');
reset role;
select pg_temp.check_result((select count(*)=0 from net.queued_posts where body->>'follow_id'=:'quiet_request'),
    'notification opt-out suppresses webhook');
update private.zerochill_follow_requests set requested_at=now()-interval '31 days' where request_id=:'quiet_request';
insert into private.social_rate_events(actor_id,event_type)
select pg_temp.member(5),'follow' from generate_series(1,20);
set local role authenticated;
select pg_temp.sign_in(3);
select pg_temp.check_result(public.zerochill_manage_follow(:'quiet_request',true)->>'changed'='false', 'expired request cannot be approved');
select pg_temp.check_result(jsonb_array_length(public.zerochill_follow_inbox(null)->'requests')=0, 'expired request hidden');
select pg_temp.sign_in(5);
do $$
begin
    begin
        perform public.zerochill_change_follow(pg_temp.member(2),true,null);
        raise exception 'rate limit failed';
    exception when raise_exception then
        if sqlerrm not like 'Follow limit reached%' then raise; end if;
    end;
end;
$$;
select set_config('request.jwt.claims','{}',true);
do $$
begin
    begin
        perform public.zerochill_change_follow(pg_temp.member(3),true,null);
        raise exception 'missing live session could follow';
    exception when insufficient_privilege then null; end;
end;
$$;

set local role anon;
do $$
begin
    begin
        perform public.zerochill_member_page(pg_temp.member(5),'collections','');
        raise exception 'guest viewed member section';
    exception when insufficient_privilege then null; end;
    begin
        perform public.zerochill_follow_inbox(null);
        raise exception 'guest opened follow inbox';
    exception when insufficient_privilege then null; end;
end;
$$;

reset role;
select pg_temp.check_result((select count(*)=1 from net.queued_posts where body->>'event_type'='follow_approved'), 'decline generated no push');
select pg_temp.check_result((select count(*)=1 from net.queued_posts where body->>'event_type'='new_follower'), 'only opt-in automatic follow generated follower push');

rollback;
