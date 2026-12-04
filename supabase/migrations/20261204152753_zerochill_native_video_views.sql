-- Keep individual records private and publish only aggregate video counts.
begin;

create extension if not exists pg_cron;

create table private.zerochill_video_view_totals (
    content_key bytea primary key check (octet_length(content_key) = 32),
    view_count bigint not null check (view_count > 0)
) with (fillfactor = 80);

create table private.zerochill_video_view_days (
    view_day date not null,
    user_id uuid not null references auth.users(id) on delete cascade,
    content_key bytea not null check (octet_length(content_key) = 32),
    primary key (view_day, user_id, content_key)
);
create index zerochill_video_view_days_user_idx on private.zerochill_video_view_days(user_id);

create table private.zerochill_video_view_quota (
    quota_day date not null,
    user_id uuid not null references auth.users(id) on delete cascade,
    minute_bucket timestamptz not null,
    minute_requests smallint not null check (minute_requests between 1 and 15),
    day_items smallint not null check (day_items between 1 and 1440),
    primary key (quota_day, user_id)
) with (fillfactor = 80);
create index zerochill_video_view_quota_user_idx on private.zerochill_video_view_quota(user_id);

alter table private.zerochill_video_view_totals enable row level security;
alter table private.zerochill_video_view_days enable row level security;
alter table private.zerochill_video_view_quota enable row level security;
revoke all on private.zerochill_video_view_totals, private.zerochill_video_view_days,
    private.zerochill_video_view_quota from public, anon, authenticated, service_role;

create function private.zerochill_record_video_views(p_views jsonb, p_owner uuid)
returns table(content_key text, view_count bigint)
language plpgsql volatile security definer set search_path = ''
as $$
declare
    actor uuid := auth.uid();
    received_at timestamptz := statement_timestamp();
    today date := (received_at at time zone 'UTC')::date;
    today_text text := to_char(today, 'YYYY-MM-DD');
    yesterday_text text := to_char(today - 1, 'YYYY-MM-DD');
    receive_minute timestamptz := date_trunc('minute', received_at, 'UTC');
    item jsonb;
    item_count integer;
begin
    if actor is null or actor is distinct from p_owner
       or coalesce(auth.jwt()->>'is_anonymous', 'false') = 'true' then
        raise exception using errcode = '42501', message = 'Authenticated view owner required';
    end if;

    if jsonb_typeof(p_views) is distinct from 'array' or pg_column_size(p_views) > 8192 then
        raise exception using errcode = '22023', message = 'Invalid video view batch';
    end if;
    item_count := jsonb_array_length(p_views);
    if item_count not between 1 and 20 then
        raise exception using errcode = '22023', message = 'Invalid video view batch size';
    end if;

    for item in select value from jsonb_array_elements(p_views) loop
        if jsonb_typeof(item) is distinct from 'object' then
            raise exception using errcode = '22023', message = 'Invalid video view record';
        end if;
        if (item - 'content_key' - 'view_day') <> '{}'::jsonb
           or jsonb_typeof(item->'content_key') is distinct from 'string'
           or octet_length(item->>'content_key') <> 64
           or (item->>'content_key') collate "C" !~ '^[0-9a-f]{64}$'
           or jsonb_typeof(item->'view_day') is distinct from 'string'
           or item->>'view_day' not in (today_text, yesterday_text) then
            raise exception using errcode = '22023', message = 'Invalid video view record';
        end if;
    end loop;

    -- Serialize budget updates per account and count valid attempts, including duplicates.
    insert into private.zerochill_video_view_quota as quota
        (quota_day, user_id, minute_bucket, minute_requests, day_items)
    values (today, actor, receive_minute, 1, item_count)
    on conflict (quota_day, user_id) do update set
        minute_bucket = greatest(quota.minute_bucket, excluded.minute_bucket),
        minute_requests = case when quota.minute_bucket < excluded.minute_bucket
            then 1 else quota.minute_requests + 1 end,
        day_items = quota.day_items + excluded.day_items
    where (quota.minute_bucket < excluded.minute_bucket or quota.minute_requests < 15)
      and quota.day_items + excluded.day_items <= 1440;
    if not found then
        raise exception using errcode = 'PT429', message = 'Video view rate limit reached';
    end if;

    -- Requests straddling midnight can overlap on the previous day's ledger despite
    -- using different quota rows. Lock ledger and aggregate keys in a consistent order.
    with inserted as (
        insert into private.zerochill_video_view_days (view_day, user_id, content_key)
        select case when v.value->>'view_day' = today_text then today else today - 1 end as day,
               actor, decode(v.value->>'content_key', 'hex') as decoded_key
          from jsonb_array_elements(p_views) as v
        order by day, decoded_key
        on conflict on constraint zerochill_video_view_days_pkey do nothing
        returning zerochill_video_view_days.content_key as key
    )
    insert into private.zerochill_video_view_totals as totals(content_key, view_count)
    select i.key, count(*) from inserted i group by i.key order by i.key
    on conflict on constraint zerochill_video_view_totals_pkey do update
        set view_count = totals.view_count + excluded.view_count;

    return query
        select encode(totals.content_key, 'hex'), totals.view_count
        from (
            select distinct decode(v.value->>'content_key', 'hex') as key
            from jsonb_array_elements(p_views) as v
        ) input
        join private.zerochill_video_view_totals totals on totals.content_key = input.key;
end;
$$;

create function public.zerochill_record_video_views(p_views jsonb, p_owner uuid)
returns table(content_key text, view_count bigint)
language sql volatile security invoker set search_path = ''
as $$ select * from private.zerochill_record_video_views(p_views, p_owner); $$;

create function private.zerochill_video_view_count(p_content_key text)
returns bigint
language sql stable security definer set search_path = ''
as $$
    select case when octet_length(p_content_key) = 64
                 and p_content_key collate "C" ~ '^[0-9a-f]{64}$' then
        coalesce((select view_count from private.zerochill_video_view_totals
                   where content_key = decode(p_content_key, 'hex')), 0)
    end;
$$;

-- Keep the original RPC unchanged for installed versions. A clip can share its
-- existing like/comment identity with a gallery while using its own view key.
create function public.zerochill_video_social_summary_v2(p_content_key text, p_view_content_key text)
returns table(like_count bigint, comment_count bigint, liked_by_me boolean, view_count bigint)
language sql stable security invoker set search_path = ''
as $$
    select social.like_count, social.comment_count, social.liked_by_me,
           private.zerochill_video_view_count(p_view_content_key)
    from public.zerochill_video_social_summary(p_content_key) social;
$$;

revoke all on function private.zerochill_record_video_views(jsonb, uuid),
    public.zerochill_record_video_views(jsonb, uuid), private.zerochill_video_view_count(text),
    public.zerochill_video_social_summary_v2(text, text) from public, anon, authenticated, service_role;

grant execute on function private.zerochill_record_video_views(jsonb, uuid),
    public.zerochill_record_video_views(jsonb, uuid) to authenticated;
grant execute on function private.zerochill_video_view_count(text),
    public.zerochill_video_social_summary_v2(text, text) to anon, authenticated;

-- Expire yesterday's qualifying day when it falls out of the retry window.
-- Quota rows are keyed by submission day and need no previous-day retention.
select cron.schedule('zerochill-expire-video-view-records', '7 * * * *', $job$
    delete from private.zerochill_video_view_days
        where view_day < (statement_timestamp() at time zone 'UTC')::date - 1;
    delete from private.zerochill_video_view_quota
        where quota_day < (statement_timestamp() at time zone 'UTC')::date;
$job$);

commit;
