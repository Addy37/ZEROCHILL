-- Disposable test database only. The presentation minimum must never add
-- qualified playback events or expose private viewing records.
begin;

insert into auth.users(id, raw_user_meta_data)
values ('88418000-0000-4000-8000-000000000001',
        '{"username":"viewfloor1","adult_confirmed":true,"terms_accepted":true}'),
       ('88418000-0000-4000-8000-000000000002',
        '{"username":"viewfloor2","adult_confirmed":true,"terms_accepted":true}');

insert into public.video_likes(user_id, content_key)
values ('88418000-0000-4000-8000-000000000001', repeat('d',64)),
       ('88418000-0000-4000-8000-000000000002', repeat('d',64));

set local role authenticated;
select set_config('request.jwt.claim.sub', '88418000-0000-4000-8000-000000000001', true);

do $test$
declare
    social_key text := repeat('d',64);
    clip_key text := repeat('e',64);
    legacy_fields jsonb;
    summary jsonb;
    invalid_key text;
begin
    select to_jsonb(s) into legacy_fields from public.zerochill_video_social_summary(social_key) s;
    select to_jsonb(s) into summary from public.zerochill_video_social_summary_v2(social_key,social_key) s;
    if legacy_fields is distinct from '{"like_count":2,"comment_count":0,"liked_by_me":true}'::jsonb
       or summary - 'view_count' is distinct from legacy_fields
       or summary->'view_count' is distinct from '2'::jsonb then
        raise exception 'Like-derived view minimum or legacy summary changed';
    end if;

    -- Album hearts and clip playback keep separate keys. The returned minimum
    -- belongs to this summary; it must not create a playback record for the clip.
    if (select view_count from public.zerochill_video_social_summary_v2(social_key,clip_key)) <> 2
       or private.zerochill_video_view_count(clip_key) <> 0
       or private.zerochill_video_view_count(social_key) <> 0 then
        raise exception 'Separate identities lost their minimum or raw count';
    end if;

    foreach invalid_key in array array[null::text,'','invalid',repeat('A',64)] loop
        if (select view_count from public.zerochill_video_social_summary_v2(social_key,invalid_key)) is not null then
            raise exception 'Unsupported video acquired a view count';
        end if;
    end loop;
    if (select view_count from public.zerochill_video_social_summary_v2(clip_key,clip_key)) <> 0 then
        raise exception 'Unliked, unviewed video lost its known zero';
    end if;
end;
$test$;

-- New likes are reflected immediately without a repair job or playback upload.
delete from public.video_likes where content_key=repeat('d',64) and user_id=auth.uid();
do $test$
begin
    if (select view_count from public.zerochill_video_social_summary_v2(repeat('d',64),repeat('e',64))) <> 1 then
        raise exception 'Unliking retained an unsupported minimum';
    end if;
end;
$test$;
insert into public.video_likes(user_id,content_key) values(auth.uid(),repeat('d',64));

set local role anon;
select set_config('request.jwt.claim.sub','',true);
do $test$
begin
    if (select view_count from public.zerochill_video_social_summary_v2(repeat('d',64),repeat('e',64))) <> 2
       or (select liked_by_me from public.zerochill_video_social_summary_v2(repeat('d',64),repeat('e',64))) then
        raise exception 'Public summary lost the minimum or leaked personal state';
    end if;
    if has_table_privilege(current_user,'private.zerochill_video_view_totals','SELECT,INSERT,UPDATE,DELETE')
       or has_table_privilege(current_user,'private.zerochill_video_view_days','SELECT,INSERT,UPDATE,DELETE')
       or has_function_privilege(current_user,'public.zerochill_record_video_views(jsonb,uuid)','EXECUTE') then
        raise exception 'Anonymous viewing privileges expanded';
    end if;
end;
$test$;
reset role;

do $test$
begin
    if exists(select from private.zerochill_video_view_totals
              where content_key in (decode(repeat('d',64),'hex'),decode(repeat('e',64),'hex')))
       or exists(select from private.zerochill_video_view_days
                 where user_id in ('88418000-0000-4000-8000-000000000001','88418000-0000-4000-8000-000000000002'))
       or exists(select from private.zerochill_video_view_quota
                 where user_id in ('88418000-0000-4000-8000-000000000001','88418000-0000-4000-8000-000000000002')) then
        raise exception 'Summary reads or likes fabricated playback records';
    end if;
end;
$test$;

insert into private.zerochill_video_view_totals(content_key,view_count)
values(decode(repeat('e',64),'hex'),5);
do $test$
begin
    if (select view_count from public.zerochill_video_social_summary_v2(repeat('d',64),repeat('e',64))) <> 5
       or private.zerochill_video_view_count(repeat('d',64)) <> 0
       or private.zerochill_video_view_count(repeat('e',64)) <> 5 then
        raise exception 'Higher playback totals or independent clip keys changed';
    end if;
end;
$test$;

rollback;
