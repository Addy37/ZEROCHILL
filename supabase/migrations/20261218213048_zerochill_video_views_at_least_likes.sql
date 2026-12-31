-- A like establishes a minimum observed audience, including likes recorded
-- before native playback counting. Keep qualified-playback records unchanged.
create or replace function public.zerochill_video_social_summary_v2(
    p_content_key text,
    p_view_content_key text
)
returns table(like_count bigint, comment_count bigint, liked_by_me boolean, view_count bigint)
language sql stable security invoker set search_path = ''
as $function$
    with playback as materialized (
        select private.zerochill_video_view_count(p_view_content_key) as counted_views
    )
    select social.like_count, social.comment_count, social.liked_by_me,
           case when playback.counted_views is null then null
                else greatest(playback.counted_views, social.like_count)
           end
    from public.zerochill_video_social_summary(p_content_key) social
    cross join playback;
$function$;

-- CREATE OR REPLACE preserves the existing anon/authenticated execution grants.
-- The legacy summary, raw view totals, per-day deduplication and quotas are unchanged.

