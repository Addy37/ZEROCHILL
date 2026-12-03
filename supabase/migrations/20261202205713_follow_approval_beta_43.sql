-- Accepted edges remain the only source of profile access and mutual friendship.
alter table private.zerochill_profile_privacy
    add column require_follow_approval boolean not null default true;

-- Preserve collections explicitly published before audiences defaulted to private.
insert into private.zerochill_profile_privacy as p(user_id, audiences)
select distinct user_id, '{"collections":"everyone"}'::jsonb
from private.zerochill_shared_collections
on conflict(user_id) do update set audiences = p.audiences || excluded.audiences
where not p.audiences ? 'collections';

create table private.zerochill_follow_requests (
    requester_id uuid not null references public.profiles(user_id) on delete cascade,
    target_id uuid not null references public.profiles(user_id) on delete cascade,
    request_id uuid not null default gen_random_uuid() unique,
    requested_at timestamptz not null default now(),
    push_claimed boolean not null default false,
    primary key (requester_id, target_id),
    check (requester_id <> target_id)
);
create index zerochill_follow_requests_target_idx
    on private.zerochill_follow_requests(target_id, request_id);
alter table private.zerochill_follow_requests enable row level security;
revoke all on private.zerochill_follow_requests from public, anon, authenticated;

alter table private.zerochill_follows
    add column approved_at timestamptz,
    add column approval_push_claimed boolean not null default false;
create index zerochill_follow_approval_inbox_idx
    on private.zerochill_follows(follower_id, approved_at desc) where approved_at is not null;

-- Realtime carries only a revision. Each authenticated user can read only their own row.
create table public.zerochill_relationship_revision (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null unique references public.profiles(user_id) on delete cascade,
    revision bigint not null default 1
);
alter table public.zerochill_relationship_revision enable row level security;
revoke all on public.zerochill_relationship_revision from public, anon, authenticated;
grant select on public.zerochill_relationship_revision to authenticated;
create policy "Read own relationship revision" on public.zerochill_relationship_revision
    for select to authenticated using (user_id = (select auth.uid()));
do $$
begin
    if exists(select 1 from pg_publication where pubname = 'supabase_realtime') then
        alter publication supabase_realtime add table public.zerochill_relationship_revision;
    end if;
end;
$$;

create function private.zerochill_signal_relationship(a uuid, b uuid)
returns void language sql volatile set search_path = ''
as $$
    insert into public.zerochill_relationship_revision as r(user_id)
    select p.user_id from public.profiles p where p.user_id in (a,b) order by p.user_id
    on conflict(user_id) do update set revision = r.revision + 1;
$$;

create or replace function private.zerochill_profile_audience(target uuid, section text)
returns text language sql stable security invoker set search_path = ''
as $$
    select coalesce(
        (select audiences->>section from private.zerochill_profile_privacy where user_id = target),
        'private'
    );
$$;

create or replace function private.zerochill_can_view_profile_section(target uuid, section text)
returns boolean language sql stable security invoker set search_path = ''
as $$
    select auth.uid() is not null and coalesce(target = auth.uid() or (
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

create or replace function private.zerochill_member_state(target uuid)
returns jsonb language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object(
        'blocked', blocked,
        'following', not blocked and exists(select 1 from private.zerochill_follows f where f.follower_id=auth.uid() and f.followed_id=target),
        'follows_you', not blocked and exists(select 1 from private.zerochill_follows f
            where f.follower_id=target and f.followed_id=auth.uid()),
        'follow_state', case when blocked then 'follow'
            when exists(select 1 from private.zerochill_follows f where f.follower_id=auth.uid() and f.followed_id=target)
                then case when exists(select 1 from private.zerochill_follows f where f.follower_id=target and f.followed_id=auth.uid())
                    then 'friends' else 'following' end
            when exists(select 1 from private.zerochill_follow_requests r where r.requester_id=auth.uid()
                    and r.target_id=target and r.requested_at>now()-interval '30 days')
                then 'requested' else 'follow' end,
        'relationship_event', case when not blocked then coalesce(
            (select f.event_id from private.zerochill_follows f where f.follower_id=auth.uid() and f.followed_id=target),
            (select r.request_id from private.zerochill_follow_requests r where r.requester_id=auth.uid()
                and r.target_id=target and r.requested_at>now()-interval '30 days')) end,
        'require_follow_approval', case when auth.uid()=target then coalesce(
            (select require_follow_approval from private.zerochill_profile_privacy where user_id=target),true) end,
        'section_access', jsonb_build_object(
            'creators', private.zerochill_can_view_profile_section(target,'creators'),
            'liked', private.zerochill_can_view_profile_section(target,'liked'),
            'saved', private.zerochill_can_view_profile_section(target,'saved') and coalesce(
                (select bookmark_sync from private.zerochill_profile_privacy where user_id=target),false),
            'collections', private.zerochill_can_view_profile_section(target,'collections'),
            'relationships', allowed),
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
    ) from (select private.zerochill_can_view_profile_section(target,'relationships') as allowed,
                 private.zerochill_blocked_pair(auth.uid(),target) as blocked) flags
    where auth.uid() is not null and exists(select 1 from public.profiles p where p.user_id=target);
$$;

create or replace function private.zerochill_save_profile_privacy(changes jsonb)
returns void language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
begin
    if actor is null or not private.current_zerochill_session() then
        raise exception 'Privacy changes are unavailable' using errcode='42501';
    end if;
    if jsonb_typeof(changes) is distinct from 'object' or changes='{}'::jsonb or exists(
        select 1 from jsonb_each(changes) f where case when f.key in ('bookmark_sync','require_follow_approval')
            then jsonb_typeof(f.value)<>'boolean'
            else f.key not in ('creators','liked','saved','collections','relationships')
                or f.value not in ('"everyone"'::jsonb,'"friends"'::jsonb,'"private"'::jsonb) end
    ) then raise exception 'Invalid privacy choices' using errcode='22023'; end if;
    if private.is_socially_banned(actor) and exists(select 1 from jsonb_each(changes) f
        where case when f.key='require_follow_approval' then f.value <> 'true'::jsonb
                   else f.value not in ('"private"'::jsonb,'false'::jsonb) end) then
        raise exception 'Privacy changes are unavailable' using errcode='42501';
    end if;
    insert into private.zerochill_profile_privacy as p(user_id,audiences,bookmark_sync,require_follow_approval)
    values(actor,changes-'bookmark_sync'-'require_follow_approval',
        coalesce((changes->>'bookmark_sync')::boolean,false),
        coalesce((changes->>'require_follow_approval')::boolean,true))
    on conflict(user_id) do update set
        audiences=p.audiences || (changes-'bookmark_sync'-'require_follow_approval'),
        bookmark_sync=coalesce((changes->>'bookmark_sync')::boolean,p.bookmark_sync),
        require_follow_approval=coalesce((changes->>'require_follow_approval')::boolean,p.require_follow_approval);
    perform private.zerochill_signal_relationship(actor,actor);
end;
$$;

-- Both installed clients and Beta 43 use the same guarded transaction.
create or replace function private.zerochill_set_following(target uuid, enabled boolean)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    pending private.zerochill_follow_requests%rowtype;
    changed boolean;
begin
    if actor is null or not private.current_zerochill_session()
       or target is null or target=actor or enabled is null then
        raise exception 'Follow is unavailable' using errcode='42501';
    end if;
    perform private.zerochill_lock_pair(actor,target);
    if not enabled then
        delete from private.zerochill_follow_requests where requester_id=actor and target_id=target;
        changed := found;
        delete from private.zerochill_follows where follower_id=actor and followed_id=target;
        if found or changed then perform private.zerochill_signal_relationship(actor,target); end if;
        return private.zerochill_member_state(target);
    end if;
    if private.zerochill_blocked_pair(actor,target) or private.is_socially_banned(actor)
       or private.is_socially_banned(target)
       or not exists(select 1 from public.profiles where user_id=target) then
        raise exception 'Follow is unavailable' using errcode='42501';
    end if;
    if exists(select 1 from private.zerochill_follows where follower_id=actor and followed_id=target) then
        return private.zerochill_member_state(target);
    end if;

    perform pg_advisory_xact_lock(hashtextextended(actor::text || ':follow',0));
    delete from private.zerochill_follow_requests where requester_id=actor and target_id=target
        and requested_at<=now()-interval '30 days';
    if exists(select 1 from private.zerochill_follow_requests where requester_id=actor and target_id=target) then
        return private.zerochill_member_state(target);
    end if;
    if (select count(*) from private.social_rate_events
        where actor_id=actor and event_type='follow' and created_at>=now()-interval '1 minute') >= 20 then
        raise exception 'Follow limit reached. Try again shortly.' using errcode='P0001';
    end if;
    if coalesce((select require_follow_approval from private.zerochill_profile_privacy where user_id=target), true) then
        if (select count(*) from private.zerochill_follow_requests where requester_id=actor
                    and requested_at>now()-interval '30 days')>=100 then
            raise exception 'Cancel a pending follow request before sending another.' using errcode='P0001';
        end if;
        insert into private.zerochill_follow_requests(requester_id,target_id) values(actor,target)
            returning * into pending;
        perform private.zerochill_enqueue_relationship_push('follow_request', pending.request_id, actor, target);
    else
        insert into private.zerochill_follows(follower_id,followed_id) values(actor,target);
    end if;
    insert into private.social_rate_events(actor_id,event_type) values(actor,'follow');
    perform private.zerochill_signal_relationship(actor,target);
    return private.zerochill_member_state(target);
end;
$$;

create or replace function private.zerochill_clear_blocked_follows()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
    perform private.zerochill_lock_pair(new.blocker_id,new.blocked_id);
    delete from private.zerochill_follow_requests
        where (requester_id=new.blocker_id and target_id=new.blocked_id)
           or (target_id=new.blocker_id and requester_id=new.blocked_id);
    delete from private.zerochill_follows
        where (follower_id=new.blocker_id and followed_id=new.blocked_id)
           or (followed_id=new.blocker_id and follower_id=new.blocked_id);
    perform private.zerochill_signal_relationship(new.blocker_id,new.blocked_id);
    return new;
end;
$$;

create function private.zerochill_signal_unblock()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
    perform private.zerochill_lock_pair(old.blocker_id,old.blocked_id);
    perform private.zerochill_signal_relationship(old.blocker_id,old.blocked_id);
    return old;
end;
$$;
create trigger zerochill_unblock_relationship after delete on public.user_blocks
for each row execute function private.zerochill_signal_unblock();

-- The existing pg_net webhook remains post-commit and uses its server-held key.
create function private.zerochill_enqueue_relationship_push(kind text, event uuid, actor uuid, recipient uuid)
returns void language plpgsql volatile set search_path = ''
as $$
declare
    project_url text;
    webhook_key text;
    rate_key text := kind||':'||recipient::text;
begin
    if not coalesce((select new_followers from public.notification_preferences where user_id=recipient),true)
       or (kind='new_follower' and exists(select 1 from private.social_rate_events e
               where e.actor_id=actor and e.event_type=rate_key and e.created_at>=now()-interval '1 hour'))
       then return; end if;
    select decrypted_secret into project_url from vault.decrypted_secrets where name='zerochill_project_url' limit 1;
    select decrypted_secret into webhook_key from vault.decrypted_secrets where name='zerochill_push_webhook_key' limit 1;
    if coalesce(project_url,'')<>'' and coalesce(webhook_key,'')<>'' then
        perform net.http_post(
            url := rtrim(project_url,'/')||'/functions/v1/push-dispatch',
            body := jsonb_build_object('event_type',kind,'follow_id',event),
            headers := jsonb_build_object('Content-Type','application/json','x-zerochill-push-key',webhook_key),
            timeout_milliseconds := 3000);
        if kind='new_follower' then
            delete from private.social_rate_events where actor_id=actor and event_type=rate_key;
            insert into private.social_rate_events(actor_id,event_type) values(actor,rate_key);
        end if;
    end if;
end;
$$;

create or replace function private.zerochill_enqueue_follower_push()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
    if new.approved_at is null then
        perform private.zerochill_enqueue_relationship_push('new_follower',new.event_id,new.follower_id,new.followed_id);
    else
        perform private.zerochill_enqueue_relationship_push('follow_approved',new.event_id,new.followed_id,new.follower_id);
    end if;
    return new;
end;
$$;

create function private.zerochill_manage_follow(request_id uuid, accept boolean)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    owner uuid := auth.uid();
    requester uuid;
begin
    if owner is null or not private.current_zerochill_session() or request_id is null or accept is null then
        raise exception 'Follow request is unavailable' using errcode='42501';
    end if;
    select r.requester_id into requester from private.zerochill_follow_requests r
    where r.request_id=zerochill_manage_follow.request_id and r.target_id=owner;
    if requester is null then return '{"changed":false}'::jsonb; end if;

    perform private.zerochill_lock_pair(owner,requester);
    perform p.user_id from public.profiles p where p.user_id in (owner,requester)
        order by p.user_id for key share;
    delete from private.zerochill_follow_requests r where r.request_id=zerochill_manage_follow.request_id
        and r.requester_id=requester and r.target_id=owner and r.requested_at>now()-interval '30 days';
    if not found then return '{"changed":false}'::jsonb; end if;
    if accept then
        if private.zerochill_blocked_pair(owner,requester) or private.is_socially_banned(owner)
           or private.is_socially_banned(requester) then
            raise exception 'Follow request is unavailable' using errcode='42501';
        end if;
        insert into private.zerochill_follows(follower_id,followed_id,approved_at)
        values(requester,owner,now()) on conflict(follower_id,followed_id) do nothing;
    end if;
    perform private.zerochill_signal_relationship(owner,requester);
    return '{"changed":true}'::jsonb;
end;
$$;

create function private.zerochill_remove_follower(follower uuid)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    owner uuid := auth.uid();
begin
    if owner is null or not private.current_zerochill_session() or follower is null or follower=owner then
        raise exception 'Follower removal is unavailable' using errcode='42501';
    end if;
    perform private.zerochill_lock_pair(owner,follower);
    delete from private.zerochill_follows where follower_id=follower and followed_id=owner;
    if not found then return '{"changed":false}'::jsonb; end if;
    perform private.zerochill_signal_relationship(owner,follower);
    return '{"changed":true}'::jsonb;
end;
$$;

create function private.zerochill_follow_inbox(after_request uuid)
returns jsonb language sql stable security definer set search_path = ''
as $$
    with pending as (
        select r.request_id, p.user_id, p.username, p.display_name, p.avatar_path, r.requested_at
        from private.zerochill_follow_requests r join public.profiles p on p.user_id=r.requester_id
        where r.target_id=auth.uid() and r.requested_at>now()-interval '30 days'
          and (after_request is null or r.request_id>after_request)
          and not private.zerochill_blocked_pair(r.requester_id,r.target_id)
          and not private.is_socially_banned(r.requester_id)
        order by r.request_id limit 25
    ), approved as (
        select f.event_id, p.user_id, p.username, p.display_name, p.avatar_path, f.approved_at
        from private.zerochill_follows f join public.profiles p on p.user_id=f.followed_id
        where after_request is null and f.follower_id=auth.uid() and f.approved_at>now()-interval '30 days'
          and not private.zerochill_blocked_pair(f.follower_id,f.followed_id)
          and not private.is_socially_banned(f.followed_id)
          and coalesce((select new_followers from public.notification_preferences where user_id=auth.uid()),true)
        order by f.approved_at desc, f.event_id limit 25
    )
    select jsonb_build_object(
        'requests',coalesce((select jsonb_agg(to_jsonb(p) order by p.request_id)
             from (select * from pending order by request_id limit 24) p),'[]'::jsonb),
        'next_cursor',case when (select count(*) from pending)>24
            then (select request_id from pending order by request_id offset 23 limit 1) end,
        'approvals',coalesce((select jsonb_agg(to_jsonb(a) order by a.approved_at desc,a.event_id) from approved a),'[]'::jsonb)
    ) where auth.uid() is not null and private.current_zerochill_session();
$$;

-- Check a delivered Firebase event against current state before showing a notification.
create function private.zerochill_follow_alert(event uuid, kind text)
returns jsonb language sql stable security definer set search_path = ''
as $$
    select jsonb_build_object('actor_id',p.user_id,'actor_name',coalesce(nullif(p.display_name,''),p.username),
                             'avatar_path',p.avatar_path,'event_at',e.event_at)
    from public.profiles p join (
        select requester_id as actor, target_id as recipient, requested_at as event_at from private.zerochill_follow_requests
            where kind='follow_request' and request_id=event and requested_at>now()-interval '1 hour'
        union all
        select followed_id,follower_id,approved_at from private.zerochill_follows
            where kind='follow_approved' and event_id=event and approved_at>now()-interval '1 day'
    ) e on p.user_id=e.actor
    where e.recipient=auth.uid() and private.current_zerochill_session()
      and not private.zerochill_blocked_pair(e.actor,e.recipient) and not private.is_socially_banned(e.actor)
      and coalesce((select new_followers from public.notification_preferences where user_id=auth.uid()),true);
$$;

-- Webhook replays cannot fan out the same event twice. Claim only after push setup,
-- and recheck the active event, preference, and block boundary in the claim transaction.
create function private.zerochill_relationship_push_event(event uuid, kind text, claim boolean)
returns table(actor_id uuid, recipient_id uuid)
language plpgsql volatile security definer set search_path = ''
as $$
declare
    actor uuid;
    recipient uuid;
begin
    if kind='follow_request' then
        select r.requester_id,r.target_id into actor,recipient from private.zerochill_follow_requests r
            where r.request_id=event and not r.push_claimed and r.requested_at>now()-interval '1 hour';
    elsif kind='follow_approved' then
        select f.followed_id,f.follower_id into actor,recipient from private.zerochill_follows f
            where f.event_id=event and not f.approval_push_claimed and f.approved_at>now()-interval '1 day';
    end if;
    if actor is null then return; end if;
    if claim then perform private.zerochill_lock_pair(actor,recipient); end if;
    if private.zerochill_blocked_pair(actor,recipient) or private.is_socially_banned(actor)
       or not coalesce((select new_followers from public.notification_preferences where user_id=recipient),true)
       then return; end if;
    if exists(select 1 from private.social_rate_events e
        where e.actor_id=actor and e.event_type=kind||':'||recipient::text
          and e.created_at>=clock_timestamp()-interval '1 hour') then return; end if;
    if claim then
        if kind='follow_request' then
            update private.zerochill_follow_requests set push_claimed=true where request_id=event
                and not push_claimed and requested_at>clock_timestamp()-interval '1 hour';
        else
            update private.zerochill_follows set approval_push_claimed=true where event_id=event
                and not approval_push_claimed and approved_at>clock_timestamp()-interval '1 day';
        end if;
        if not found then return; end if;
        delete from private.social_rate_events e where e.actor_id=actor and e.event_type=kind||':'||recipient::text;
        insert into private.social_rate_events(actor_id,event_type) values(actor,kind||':'||recipient::text);
    end if;
    return query select actor,recipient;
end;
$$;

-- Beta 43 checks the exact edge/request identity before applying a destructive action.
-- A pending request and its resulting approved edge have different identities.
create function private.zerochill_change_follow(target uuid, enabled boolean, expected_event uuid)
returns jsonb language plpgsql security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    changed boolean;
begin
    if enabled then return private.zerochill_set_following(target,true); end if;
    if actor is null or not private.current_zerochill_session() or target is null or target=actor
       or enabled is null or expected_event is null then
        raise exception 'Follow is unavailable' using errcode='42501';
    end if;

    perform private.zerochill_lock_pair(actor,target);
    delete from private.zerochill_follow_requests where requester_id=actor and target_id=target
        and request_id=expected_event;
    changed := found;
    delete from private.zerochill_follows where follower_id=actor and followed_id=target
        and event_id=expected_event;
    if found or changed then perform private.zerochill_signal_relationship(actor,target); end if;
    return private.zerochill_member_state(target);
end;
$$;

create function public.zerochill_change_follow(target uuid, enabled boolean, expected_event uuid)
returns jsonb language sql volatile security invoker set search_path = ''
as $$ select private.zerochill_change_follow(target,enabled,expected_event); $$;
create function public.zerochill_manage_follow(request_id uuid, accept boolean)
returns jsonb language sql volatile security invoker set search_path = ''
as $$ select private.zerochill_manage_follow(request_id,accept); $$;
create function public.zerochill_remove_follower(follower uuid)
returns jsonb language sql volatile security invoker set search_path = ''
as $$ select private.zerochill_remove_follower(follower); $$;
create function public.zerochill_follow_inbox(after_request uuid)
returns jsonb language sql stable security invoker set search_path = ''
as $$ select private.zerochill_follow_inbox(after_request); $$;
create function public.zerochill_follow_alert(event uuid, kind text)
returns jsonb language sql stable security invoker set search_path = ''
as $$ select private.zerochill_follow_alert(event,kind); $$;
create function public.zerochill_relationship_push_event(event uuid, kind text, claim boolean)
returns table(actor_id uuid, recipient_id uuid)
language sql volatile security invoker set search_path = ''
as $$ select * from private.zerochill_relationship_push_event(event,kind,claim); $$;

revoke all on function private.zerochill_signal_relationship(uuid,uuid),
    private.zerochill_signal_unblock(),private.zerochill_enqueue_relationship_push(text,uuid,uuid,uuid),
    private.zerochill_change_follow(uuid,boolean,uuid),public.zerochill_change_follow(uuid,boolean,uuid),
    private.zerochill_manage_follow(uuid,boolean),public.zerochill_manage_follow(uuid,boolean),
    private.zerochill_remove_follower(uuid),public.zerochill_remove_follower(uuid),
    private.zerochill_follow_inbox(uuid),public.zerochill_follow_inbox(uuid),
    private.zerochill_follow_alert(uuid,text),public.zerochill_follow_alert(uuid,text),
    private.zerochill_relationship_push_event(uuid,text,boolean),public.zerochill_relationship_push_event(uuid,text,boolean)
    from public, anon, authenticated;
grant execute on function private.zerochill_change_follow(uuid,boolean,uuid),public.zerochill_change_follow(uuid,boolean,uuid),
    private.zerochill_manage_follow(uuid,boolean),public.zerochill_manage_follow(uuid,boolean),
    private.zerochill_remove_follower(uuid),public.zerochill_remove_follower(uuid),
    private.zerochill_follow_inbox(uuid),public.zerochill_follow_inbox(uuid),
    private.zerochill_follow_alert(uuid,text),public.zerochill_follow_alert(uuid,text) to authenticated;
grant execute on function private.zerochill_relationship_push_event(uuid,text,boolean),
    public.zerochill_relationship_push_event(uuid,text,boolean) to service_role;

-- Legacy snapshots must honor explicit section privacy and hide blocked pairs.
-- Legacy disclosures with no newer audience still honor the owner's prior opt-in.
create or replace function private.zerochill_public_profile(target uuid)
returns jsonb language sql stable security definer set search_path = ''
as $$
    select j
        || case when private.zerochill_can_view_profile_section(target,'collections')
            then '{}'::jsonb else '{"shared_collections":[]}'::jsonb end
        || case when private.zerochill_can_view_profile_section(target,'creators')
                or not exists(select 1 from private.zerochill_profile_privacy p
                              where p.user_id=target and p.audiences?'creators')
            then '{}'::jsonb else '{"featured_creators":[],"favorite_creator_count":null}'::jsonb end
        || case when private.zerochill_can_view_profile_section(target,'liked')
                or not exists(select 1 from private.zerochill_profile_privacy p
                              where p.user_id=target and p.audiences?'liked')
            then '{}'::jsonb else '{"reaction_count":null}'::jsonb end
    from private.zerochill_beta4_public_profile(target) j
    where auth.uid() is not null and not private.zerochill_blocked_pair(auth.uid(),target);
$$;

notify pgrst, 'reload schema';
