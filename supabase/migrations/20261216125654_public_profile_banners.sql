-- The authenticated profile style RPC remains the only writer.
-- Resolve a photo token under the profile owner's avatars folder in the client.
-- Never accept a URL, a client-provided folder or an arbitrary object name.
set local lock_timeout = '3s';

alter table private.zerochill_profile_style
    drop constraint zerochill_profile_style_banner_preset_check,
    add constraint zerochill_profile_style_banner_preset_check check (
        banner_preset in ('', 'aurora', 'grid', 'lightning', 'moonrise', 'orbit', 'waves')
        or (octet_length(banner_preset) = 38 and banner_preset collate "C" ~ '^photo_[0-9a-f]{32}$')
    );
