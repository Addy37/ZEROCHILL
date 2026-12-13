create table private.zerochill_legacy_video_likes (
    content_key text primary key check (content_key collate "C" ~ '^[0-9a-f]{64}$'),
    like_count bigint not null check (like_count > 0 and like_count <= 2147483647),
    inferred_view_key bytea check (inferred_view_key is null or octet_length(inferred_view_key) = 32),
    imported_at timestamptz not null default statement_timestamp()
);
alter table private.zerochill_legacy_video_likes enable row level security;
revoke all on private.zerochill_legacy_video_likes from public, anon, authenticated, service_role;

create or replace function private.zerochill_video_social_counts(key text)
returns table(like_count bigint, comment_count bigint, liked_by_me boolean)
language sql stable security definer set search_path = ''
as $function$
    select (select count(*) from public.video_likes v where v.content_key = key)
           + coalesce((select legacy.like_count from private.zerochill_legacy_video_likes legacy where legacy.content_key = key), 0),
           (select count(*) from public.comments c where c.content_key = key and c.deleted_at is null),
           exists(select 1 from public.video_likes v where v.content_key = key and v.user_id = (select auth.uid()))
    where char_length(key) between 16 and 128;
$function$;

-- Preserve the production aggregate view's permissions and security barrier.
-- Old snapshot likes contribute only to lifetime popularity, never recent trends.
create or replace view public.shittok_video_popularity
with (security_invoker=false, security_barrier=true)
as
select content_key, sum(likes)::integer as likes,
    sum(recent_24h)::integer as recent_24h, sum(recent_7d)::integer as recent_7d
from (
    select content_key, count(*) as likes,
        count(*) filter (where created_at >= now() - interval '24 hours') as recent_24h,
        count(*) filter (where created_at >= now() - interval '7 days') as recent_7d
    from public.video_likes group by content_key
    union all
    select content_key, like_count, 0::bigint, 0::bigint from private.zerochill_legacy_video_likes
) totals group by content_key;
