begin;

insert into auth.users(id, raw_user_meta_data)
select ('77100000-0000-4000-8000-00000000000' || i)::uuid,
       jsonb_build_object('username', 'storytest' || i, 'adult_confirmed', true, 'terms_accepted', true)
from generate_series(1, 3) i;
insert into auth.sessions(id, user_id)
select ('78100000-0000-4000-8000-00000000000' || i)::uuid,
       ('77100000-0000-4000-8000-00000000000' || i)::uuid
from generate_series(1, 3) i;
insert into public.user_blocks(blocker_id, blocked_id)
values ('77100000-0000-4000-8000-000000000003', '77100000-0000-4000-8000-000000000001');

set local role authenticated;
select set_config('request.jwt.claim.sub', '77100000-0000-4000-8000-000000000001', true);
select set_config('request.jwt.claims', '{"session_id":"78100000-0000-4000-8000-000000000001"}', true);

do $$
declare
    video constant jsonb := '{"source":"crazyshit","page_url":"https://www.crazyshit.com/shitshow/sample-story/","title":"Sample Story"}';
    destinations constant jsonb := '[
        {"recipient_id":"77100000-0000-4000-8000-000000000002","client_id":"79100000-0000-4000-8000-000000000002"},
        {"recipient_id":"77100000-0000-4000-8000-000000000003","client_id":"79100000-0000-4000-8000-000000000003"}
    ]';
    invalid_url text;
    result jsonb;
begin
    result := public.send_zerochill_video_share(destinations, video, 'A story note');
    if result->0->>'status' is distinct from 'sent' or result->1->>'status' is distinct from 'unavailable'
        or public.send_zerochill_video_share(destinations, video, 'A story note') <> result
        or (select count(*) from public.direct_messages where shared_video = video) <> 1
        then raise exception 'Invalid story recipients or retry %', result; end if;

    foreach invalid_url in array array[
        'https://crazyshit.com/shitshow/', 'https://crazyshit.com/shitshow/abc/extra',
        'https://crazyshit.com/shitshow/abc%2fdef', 'https://crazyshit.com/shitshow/abc.mp4',
        'https://crazyshit.com/shitshow/abc?q=1', 'https://crazyshit.com/shitshow/abc#part',
        'https://crazyshit.com.evil.invalid/shitshow/abc', 'https://other.crazyshit.com/shitshow/abc',
        'https://crazyshit.com:443/shitshow/abc', 'https://name@crazyshit.com/shitshow/abc'
    ] loop
        if private.valid_zerochill_video_reference(video || jsonb_build_object('page_url', invalid_url))
            then raise exception 'Accepted invalid story %', invalid_url; end if;
    end loop;
end;
$$;

select set_config('request.jwt.claim.sub', '77100000-0000-4000-8000-000000000002', true);
select set_config('request.jwt.claims', '{"session_id":"78100000-0000-4000-8000-000000000002"}', true);
do $$
begin
    if not exists (
        select id from public.visible_zerochill_direct_messages()
        where id = '79100000-0000-4000-8000-000000000002'
          and body = E'Shared a video\nhttps://www.crazyshit.com/shitshow/sample-story/\n\nA story note'
    ) or not exists (
        select id from public.direct_messages
        where id = '79100000-0000-4000-8000-000000000002'
          and shared_video->>'page_url' = 'https://www.crazyshit.com/shitshow/sample-story/'
          and shared_note = 'A story note'
    ) then raise exception 'Story metadata or legacy projection missing'; end if;
end;
$$;

rollback;
