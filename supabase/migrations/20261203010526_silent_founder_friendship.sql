-- Automatic founder connections are social links, not consent to share private content.
alter table private.zerochill_follows add column founder_auto boolean not null default false;
comment on column private.zerochill_follows.founder_auto is
    'True only for an operator-seeded founder edge. Never grants Friends-only access or emits a follow notification.';

create or replace function private.zerochill_can_view_profile_section(target uuid, section text)
returns boolean language sql stable security invoker set search_path = ''
as $$
    select auth.uid() is not null and coalesce(target = auth.uid() or (
        not private.zerochill_blocked_pair(auth.uid(),target)
        and case private.zerochill_profile_audience(target, section)
          when 'everyone' then true
          when 'friends' then exists (select 1 from private.zerochill_follows f
              where f.follower_id = auth.uid() and f.followed_id = target and not f.founder_auto)
            and exists (select 1 from private.zerochill_follows f
              where f.follower_id = target and f.followed_id = auth.uid() and not f.founder_auto)
          else false end
    ), false);
$$;

create or replace function private.zerochill_enqueue_follower_push()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
    if new.founder_auto then return new; end if;
    if new.approved_at is null then
        perform private.zerochill_enqueue_relationship_push('new_follower',new.event_id,new.follower_id,new.followed_id);
    else
        perform private.zerochill_enqueue_relationship_push('follow_approved',new.event_id,new.followed_id,new.follower_id);
    end if;
    return new;
end;
$$;

create or replace function private.zerochill_follower_event(follow_event uuid)
returns table(follower_id uuid, followed_id uuid)
language sql stable security definer set search_path = ''
as $$
    select f.follower_id,f.followed_id from private.zerochill_follows f
    where f.event_id=follow_event and not f.founder_auto
      and not private.zerochill_blocked_pair(f.follower_id,f.followed_id)
      and not private.is_socially_banned(f.follower_id);
$$;

-- Internal only. Never replace an existing edge or bypass an outstanding request.
create function private.zerochill_seed_founder_friend(member uuid, signal_revision boolean)
returns boolean language plpgsql security invoker set search_path = ''
as $$
declare
    founder uuid;
    added integer;
begin
    select b.user_id into founder from private.zerochill_profile_badges b
        where b.badge='founder';
    if founder is null or member is null or member=founder then return false; end if;
    perform private.zerochill_lock_pair(member,founder);
    if private.zerochill_blocked_pair(member,founder)
       or private.is_socially_banned(member) or private.is_socially_banned(founder)
       or not exists(select 1 from public.profiles p where p.user_id=member)
       or exists(select 1 from private.zerochill_follow_requests r
           where (r.requester_id=member and r.target_id=founder)
              or (r.requester_id=founder and r.target_id=member))
    then return false; end if;
    insert into private.zerochill_follows(follower_id,followed_id,founder_auto,approval_push_claimed)
    values (member,founder,true,true),(founder,member,true,true)
    on conflict(follower_id,followed_id) do nothing;
    get diagnostics added = row_count;
    if added>0 and signal_revision then
        perform private.zerochill_signal_relationship(member,founder);
    end if;
    return added>0;
end;
$$;
revoke all on function private.zerochill_seed_founder_friend(uuid,boolean)
    from public, anon, authenticated, service_role;

create function private.zerochill_new_profile_founder_friend()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
    perform private.zerochill_seed_founder_friend(new.user_id,true);
    return new;
end;
$$;
revoke all on function private.zerochill_new_profile_founder_friend()
    from public, anon, authenticated, service_role;

-- Profile insertion only; a member who removes or blocks the founder is not re-enrolled.
create trigger zerochill_new_profile_founder_friend
after insert on public.profiles for each row
execute function private.zerochill_new_profile_founder_friend();

-- One-time backfill. Coalesce revision notifications to one per changed account.
with enrolled as materialized (
    select p.user_id,private.zerochill_seed_founder_friend(p.user_id,false) as added
    from public.profiles p order by p.user_id
), affected as (
    select user_id from enrolled where added
    union
    select b.user_id from private.zerochill_profile_badges b
        where b.badge='founder' and exists(select 1 from enrolled where added)
)
insert into public.zerochill_relationship_revision as r(user_id)
select user_id from affected order by user_id
on conflict(user_id) do update set revision=r.revision+1;

-- Transactional signup/privacy smoke test. The synthetic account and its changes
-- are always rolled back; real accounts and privacy settings are never edited.
do $$
declare
    founder uuid;
    fixture uuid := gen_random_uuid();
    section_name text;
begin
    select b.user_id into founder from private.zerochill_profile_badges b where b.badge='founder';
    if founder is null or private.is_socially_banned(founder) then return; end if;
    begin
        insert into auth.users(id,raw_user_meta_data)
        values(fixture,jsonb_build_object('username','fndtest'||left(replace(fixture::text,'-',''),12),
            'adult_confirmed',true,'terms_accepted',true));
        if (select count(*) from private.zerochill_follows f where f.founder_auto
            and ((f.follower_id=fixture and f.followed_id=founder)
              or (f.follower_id=founder and f.followed_id=fixture))) <> 2 then
            raise exception 'Founder signup did not seed both silent edges';
        end if;
        insert into private.zerochill_profile_privacy(user_id,audiences)
        values(fixture,'{"creators":"friends","liked":"friends","saved":"friends","collections":"friends","relationships":"friends"}')
        on conflict(user_id) do update set audiences=excluded.audiences;
        perform set_config('request.jwt.claim.sub',founder::text,true);
        perform set_config('request.jwt.claims',jsonb_build_object('sub',founder)::text,true);
        if private.zerochill_member_state(fixture)->>'follow_state' is distinct from 'friends' then
            raise exception 'Founder connection is not displayed as a friendship';
        end if;
        foreach section_name in array array['creators','liked','saved','collections','relationships'] loop
            if private.zerochill_can_view_profile_section(fixture,section_name) is distinct from false then
                raise exception 'Automatic founder friendship disclosed a protected section';
            end if;
        end loop;
        if exists(select 1 from private.zerochill_follows f
            cross join lateral private.zerochill_follower_event(f.event_id) e
            where f.founder_auto and (f.follower_id=fixture or f.followed_id=fixture)) then
            raise exception 'Automatic founder event could dispatch a notification';
        end if;
        -- Explicit mutual edges retain the ordinary consent behavior.
        update private.zerochill_follows set founder_auto=false
        where (follower_id=fixture and followed_id=founder) or (follower_id=founder and followed_id=fixture);
        if private.zerochill_can_view_profile_section(fixture,'liked') is distinct from true then
            raise exception 'Explicit mutual friendship lost access';
        end if;
        delete from private.zerochill_follows where follower_id=fixture and followed_id=founder;
        update public.profiles set display_name='Fixture' where user_id=fixture;
        if exists(select 1 from private.zerochill_follows where follower_id=fixture and followed_id=founder) then
            raise exception 'Profile edit re-added removed founder';
        end if;
        raise exception using errcode='ZCF01',message='Rollback successful founder smoke test';
    exception when sqlstate 'ZCF01' then
        null;
    end;
end;
$$;
