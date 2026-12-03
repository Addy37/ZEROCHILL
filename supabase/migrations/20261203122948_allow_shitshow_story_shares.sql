-- Extend the existing video reference contract to canonical ShitShow stories.

create or replace function private.valid_zerochill_video_reference(video jsonb)
returns boolean
language sql immutable
set search_path = ''
as $$
    select coalesce(case when jsonb_typeof(video) = 'object' then
        (video - array['page_url','source','title','thumbnail_url']) = '{}'::jsonb
        and jsonb_typeof(video->'page_url') = 'string'
        and jsonb_typeof(video->'source') = 'string'
        and jsonb_typeof(video->'title') = 'string'
        and char_length(video->>'page_url') between 12 and 420
        and strpos(video->>'page_url', chr(92)) = 0
        and (video->>'source' = 'bunkr' or (video->>'page_url') !~* '[.](mp4|webm|m4v|m3u8|mpd)$')
        and char_length(btrim(video->>'title')) between 1 and 160
        and (video->>'title') !~ '[[:cntrl:]]'
        and case video->>'source'
            when 'crazyshit' then (video->>'page_url') ~ '^https://(www[.])?crazyshit[.]com/cnt/medias/[^?#[:space:]\\]+$'
                or (video->>'page_url') ~ '^https://(www[.])?crazyshit[.]com/shitshow/[A-Za-z0-9_-]+/?$'
            when 'efukt' then (video->>'page_url') ~ '^https://(www[.])?efukt[.]com/[^?#[:space:]\\]+$'
            when 'kaotic' then (video->>'page_url') ~ '^https://(www[.])?kaotic[.]com/video/[^?#[:space:]\\]+$'
            when 'fapello' then (video->>'page_url') ~ '^https://([a-z0-9-]+[.])*fapello[.]com/[^?#[:space:]\\]+$'
            when 'bunkr' then (video->>'page_url') ~ '^https://(www[.])?bunkr[.](fi|cr|site|ph|ru|sk|si|la|su|is|ws)/(f|v|d)/[^?#[:space:]\\]+$'
            when 'onlyhaven' then (video->>'page_url') ~ '^https://([a-z0-9-]+[.])*cum[.]st/[^?#[:space:]\\]+$'
            when 'baddiehub' then (video->>'page_url') ~ '^https://(www[.])?baddiehub[.]com/[^?#[:space:]\\]+$'
            when 'xmegadrive' then (video->>'page_url') ~ '^https://([a-z0-9-]+[.])*xmegadrive[.]com/[^?#[:space:]\\]+$'
            when 'erome' then (video->>'page_url') ~ '^https://(www[.])?erome[.]com/a/[A-Za-z0-9_-]+#[A-Za-z0-9_-]{2,80}$'
            else false
        end
        and (not video ? 'thumbnail_url' or (
            jsonb_typeof(video->'thumbnail_url') = 'string'
            and char_length(video->>'thumbnail_url') <= 420
            and strpos(video->>'thumbnail_url', chr(92)) = 0
            and (video->>'thumbnail_url') ~ '^https://([a-z0-9-]+[.])*(crazyshit[.]com|efukt[.]com|kaotic[.]com|fapello[.]com|bunkr[.](cr|fi|site|ph)|cdn[.]cr|cum[.]st|baddiehub[.]com|xmegadrive[.]com|erome[.]com)/[^?#[:space:]\\]+[.](jpg|jpeg|png|webp|avif)$'
        ))
    else false end, false);
$$;
