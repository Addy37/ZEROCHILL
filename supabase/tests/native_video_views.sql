-- Run only against the disposable social test database with pg_cron available.
begin;
set local time zone 'Pacific/Honolulu';

insert into auth.users(id, raw_user_meta_data)
values ('88400000-0000-4000-8000-000000000001',
        '{"username":"viewfixture1","adult_confirmed":true,"terms_accepted":true}'),
       ('88400000-0000-4000-8000-000000000002',
        '{"username":"viewfixture2","adult_confirmed":true,"terms_accepted":true}');

insert into public.video_likes(user_id, content_key)
values ('88400000-0000-4000-8000-000000000001', repeat('c', 64));
insert into public.comments(user_id, content_key, canonical_url, body)
values ('88400000-0000-4000-8000-000000000002', repeat('c', 64),
        'https://example.invalid/gallery', 'Fixture comment');

set local role authenticated;
select set_config('request.jwt.claim.sub', '88400000-0000-4000-8000-000000000001', true);

do $$
declare
    owner_id uuid := auth.uid();
    other uuid := '88400000-0000-4000-8000-000000000002';
    today date := (statement_timestamp() at time zone 'UTC')::date;
    clip text := repeat('a', 64);
    second_clip text := repeat('b', 64);
    gallery text := repeat('c', 64);
    current_view jsonb := jsonb_build_object('content_key', clip, 'view_day', today);
    previous_view jsonb := jsonb_build_object('content_key', clip, 'view_day', today - 1);
    current_batch jsonb := jsonb_build_array(current_view);
    invalid jsonb;
    legacy_fields jsonb;
    upgraded_fields jsonb;
begin
    select to_jsonb(s) into legacy_fields from public.zerochill_video_social_summary(gallery) s;
    select to_jsonb(s) into upgraded_fields from public.zerochill_video_social_summary_v2(gallery, clip) s;
    if upgraded_fields - 'view_count' is distinct from legacy_fields
       or legacy_fields is distinct from '{"like_count":1,"comment_count":1,"liked_by_me":true}'::jsonb
       or upgraded_fields->'view_count' is distinct from '0'::jsonb then
        raise exception 'Published summary or initial native count changed';
    end if;

    if (select view_count from public.zerochill_record_video_views(
            jsonb_build_array(current_view, current_view, previous_view), owner_id)) is distinct from 2::bigint then
        raise exception 'Same-day batch deduplication or second UTC day failed';
    end if;
    if (select view_count from public.zerochill_record_video_views(current_batch, owner_id)) is distinct from 2::bigint
       or (select view_count from public.zerochill_record_video_views(
            jsonb_build_array(previous_view), owner_id)) is distinct from 2::bigint then
        raise exception 'Retry on either UTC day inflated the count';
    end if;

    for invalid in select value from jsonb_array_elements(jsonb_build_array(
        '{}'::jsonb, 'null'::jsonb, '[]'::jsonb, '[1]'::jsonb, '[{}]'::jsonb,
        (select jsonb_agg(current_view) from generate_series(1,21)),
        jsonb_build_array(current_view || '{"user_id":"forbidden"}'),
        jsonb_build_array(current_view || jsonb_build_object('content_key', upper(clip))),
        jsonb_build_array(current_view || jsonb_build_object('content_key', clip || chr(10))),
        jsonb_build_array(current_view || jsonb_build_object('content_key', repeat('a', 9000))),
        jsonb_build_array(current_view || jsonb_build_object('content_key', null)),
        jsonb_build_array(current_view || jsonb_build_object('view_day', today - 2)),
        jsonb_build_array(current_view || jsonb_build_object('view_day', today + 1)),
        jsonb_build_array(current_view || '{"view_day":"2026-02-31"}'),
        jsonb_build_array(current_view || '{"view_day":123}')
    )) loop
        begin
            perform public.zerochill_record_video_views(invalid, owner_id);
            raise exception 'Accepted invalid request';
        exception when invalid_parameter_value then null;
        end;
    end loop;
    begin
        perform public.zerochill_record_video_views(
            jsonb_build_array(current_view || jsonb_build_object('content_key', second_clip), '{}'::jsonb),
            owner_id);
        raise exception 'Accepted mixed-validity request';
    exception when invalid_parameter_value then null;
    end;
    begin
        perform public.zerochill_record_video_views(current_batch, other);
        raise exception 'Accepted another account as owner';
    exception when insufficient_privilege then null;
    end;
    perform set_config('request.jwt.claim.sub', '', true);
    begin
        perform public.zerochill_record_video_views(current_batch, owner_id);
        raise exception 'Accepted missing uid';
    exception when insufficient_privilege then null;
    end;
    perform set_config('request.jwt.claim.sub', owner_id::text, true);
    perform set_config('request.jwt.claims', '{"is_anonymous":true}', true);
    begin
        perform public.zerochill_record_video_views(current_batch, owner_id);
        raise exception 'Accepted anonymous sign-in';
    exception when insufficient_privilege then null;
    end;
    perform set_config('request.jwt.claims', '{}', true);

    if (select view_count from public.zerochill_video_social_summary_v2(gallery, clip)) is distinct from 2::bigint
       or (select view_count from public.zerochill_video_social_summary_v2(gallery, second_clip)) is distinct from 0::bigint
       or (select view_count from public.zerochill_video_social_summary_v2(gallery, null)) is not null
       or (select view_count from public.zerochill_video_social_summary_v2(gallery, 'invalid')) is not null
       or (select to_jsonb(s) from public.zerochill_video_social_summary(gallery) s) is distinct from legacy_fields then
        raise exception 'Summary mixed gallery/clip identities or exposed invalid count';
    end if;

    for attempt in 1..12 loop
        perform public.zerochill_record_video_views(current_batch, owner_id);
    end loop;
    begin
        perform public.zerochill_record_video_views(current_batch, owner_id);
        raise exception 'Accepted sixteenth valid request in one minute';
    exception when sqlstate 'PT429' then null;
    end;

    perform set_config('request.jwt.claim.sub', other::text, true);
    if (select view_count from public.zerochill_record_video_views(current_batch, other)) is distinct from 3::bigint then
        raise exception 'Account switch did not isolate dedupe and rate limit';
    end if;

    if has_table_privilege(current_user, 'private.zerochill_video_view_days', 'SELECT,INSERT,UPDATE,DELETE')
       or has_table_privilege(current_user, 'private.zerochill_video_view_quota', 'SELECT,INSERT,UPDATE,DELETE')
       or has_table_privilege(current_user, 'private.zerochill_video_view_totals', 'SELECT,INSERT,UPDATE,DELETE') then
        raise exception 'Member has table privileges';
    end if;
end;
$$;

reset role;
update private.zerochill_video_view_quota
   set minute_bucket = minute_bucket - interval '1 minute', day_items = 1440
   where user_id = '88400000-0000-4000-8000-000000000001';

set local role authenticated;
select set_config('request.jwt.claim.sub', '88400000-0000-4000-8000-000000000001', true);
do $$
begin
    perform public.zerochill_record_video_views(
        jsonb_build_array(jsonb_build_object(
          'content_key', repeat('b', 64), 'view_day', (statement_timestamp() at time zone 'UTC')::date)),
        auth.uid());
    raise exception 'Accepted attempted items above the daily cap';
exception when sqlstate 'PT429' then null;
end;
$$;

set local role anon;
do $$
begin
    if has_function_privilege(current_user, 'public.zerochill_record_video_views(jsonb,uuid)', 'EXECUTE')
       or has_function_privilege(current_user, 'private.zerochill_record_video_views(jsonb,uuid)', 'EXECUTE')
       or has_table_privilege(current_user, 'private.zerochill_video_view_days', 'SELECT')
       or has_table_privilege(current_user, 'private.zerochill_video_view_quota', 'SELECT') then
        raise exception 'Anonymous role can write or read private viewing activity';
    end if;
    if (select view_count from public.zerochill_video_social_summary_v2(repeat('c',64), repeat('a',64))) is distinct from 3::bigint then
        raise exception 'Anonymous summary lost public aggregate';
    end if;
end;
$$;
reset role;

insert into private.zerochill_video_view_days
values ((statement_timestamp() at time zone 'UTC')::date - 2,
        '88400000-0000-4000-8000-000000000001', decode(repeat('a',64),'hex'));
insert into private.zerochill_video_view_quota
values ((statement_timestamp() at time zone 'UTC')::date - 1,
        '88400000-0000-4000-8000-000000000001', statement_timestamp() - interval '1 day', 1, 1);

do $$
begin
    if not exists (
        select from cron.job
        where jobname = 'zerochill-expire-video-view-records' and active and schedule = '7 * * * *'
          and database = current_database()
          and has_table_privilege(username, 'private.zerochill_video_view_days', 'DELETE')
          and has_table_privilege(username, 'private.zerochill_video_view_quota', 'DELETE')
    ) then
        raise exception 'View ledger expiration is missing a schedule or delete privileges';
    end if;
end;
$$;
select command from cron.job where jobname = 'zerochill-expire-video-view-records'
\gexec

do $$
begin
    if (select count(*) from private.zerochill_video_view_days where content_key = decode(repeat('a',64),'hex')) <> 3
       or (select count(*) from private.zerochill_video_view_quota where user_id = '88400000-0000-4000-8000-000000000001') <> 1
       or (select view_count from private.zerochill_video_view_totals where content_key = decode(repeat('a',64),'hex')) is distinct from 3::bigint then
        raise exception 'Expiration removed a live row, retained an expired row, or changed totals';
    end if;
end;
$$;

delete from auth.users where id = '88400000-0000-4000-8000-000000000001';
do $$
begin
    if exists (select from private.zerochill_video_view_days where user_id = '88400000-0000-4000-8000-000000000001')
       or exists (select from private.zerochill_video_view_quota where user_id = '88400000-0000-4000-8000-000000000001')
       or (select view_count from private.zerochill_video_view_totals where content_key = decode(repeat('a',64),'hex')) is distinct from 3::bigint then
        raise exception 'Account deletion retained private viewing activity or changed totals';
    end if;
end;
$$;

rollback;
