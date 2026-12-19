package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

final class CollectionOriginActions {
    private CollectionOriginActions() { }

    static TextView addBadge(FrameLayout thumbnail, CollectionOrigin.Provider provider, int columns) {
        if (provider == CollectionOrigin.Provider.UNKNOWN) return null;
        Activity activity = ShitTokShareSheet.activity(thumbnail);
        TextView badge = BrowseUi.text(activity, provider.label, columns >= 4 ? 9 : 11,
                AppearanceTheme.primaryText(activity));
        badge.setTypeface(null, Typeface.BOLD);
        badge.setSingleLine(true);
        badge.setEllipsize(TextUtils.TruncateAt.END);
        int inset = BrowseUi.dp(activity, columns >= 4 ? 3 : 5);
        badge.setPadding(inset, BrowseUi.dp(activity, 1), inset, BrowseUi.dp(activity, 1));
        badge.setTag("collection-provider");
        updateBadge(badge, false);
        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        layout.setMarginStart(inset);
        layout.setMarginEnd(inset);
        layout.bottomMargin = inset;
        thumbnail.addView(badge, layout);
        return badge;
    }

    static void updateBadge(TextView badge, boolean associated) {
        if (badge == null) return;
        GradientDrawable background = new GradientDrawable();
        background.setColor(AppearanceTheme.floating(badge.getContext()));
        background.setCornerRadius(BrowseUi.dp(badge.getContext(), 5));
        background.setStroke(BrowseUi.dp(badge.getContext(), 1), associated
                ? AppearanceTheme.accent(badge.getContext()) : AppearanceTheme.outline(badge.getContext()));
        badge.setBackground(background);
        badge.setContentDescription(badge.getText() + (associated ? ", origin available" : ""));
    }

    static List<VideoActionSheet.Action> actions(Activity host, View anchor, FavoriteStore.Item item,
                                               CollectionOrigin.Result origin) {
        List<VideoActionSheet.Action> actions = new ArrayList<>();
        CollectionOrigin.Link creator = origin.creator(), album = origin.album();
        if (creator.present() && (creator.url().startsWith("merged:v2:")
                || !CollectionOrigin.profile(creator.url()).isEmpty() && enabled(creator.url()))) {
            actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_gallery, "View Creator Gallery",
                    creator.title(), () -> navigate(host, item, 1, () -> openCreator(host, anchor, creator))));
        }
        String canonicalAlbum = AlbumBookmarks.canonical(album.url());
        if (!canonicalAlbum.isEmpty() && enabled(canonicalAlbum)) {
            actions.add(VideoActionSheet.action(R.drawable.ic_more_library, "View Original Album", album.title(),
                    () -> navigate(host, item, 2, () -> {
                        String fallback = EromeRepository.isAlbumUrl(canonicalAlbum) ? "Erome album" : "Bunkr album";
                        NativeContentItem link = new NativeContentItem(NativeContentItem.KIND_SERIES,
                                album.title().isEmpty() ? fallback : album.title(), canonicalAlbum,
                                "", "", "", "", fallback);
                        LibraryPlayback.open(host, link, -1L);
                    })));
        }
        if (!CollectionOrigin.sourcePage(origin.source(), true).isEmpty() && enabled(origin.source())) {
            actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_view, "Open Original Source", "",
                    () -> navigate(host, item, 3, () -> {
                        Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse(origin.source()));
                        host.startActivity(browser);
                    })));
        }
        return actions;
    }

    private static void openCreator(Activity host, View anchor, CollectionOrigin.Link creator) {
        CreatorGallerySpec spec = null;
        if (creator.url().startsWith("merged:v2:")) {
            for (CreatorCatalog.FavoriteGroup group : CreatorCatalog.favoriteGroups(host)) {
                CreatorGallerySpec candidate = CreatorGallerySpec.from(group);
                if (candidate.cacheKey.equals(creator.url())) {
                    spec = candidate;
                    break;
                }
            }
        } else {
            String label = creator.title();
            if (label.isEmpty()) {
                String path = Uri.parse(creator.url()).getLastPathSegment();
                label = path == null ? "Creator gallery" : path;
            }
            spec = CreatorGallerySpec.from(new NativeContentItem(NativeContentItem.KIND_CREATOR,
                    label, creator.url(), "", "", "", "", "", label));
        }
        if (spec == null || spec.profileHint.isEmpty() && spec.seedUrls.isEmpty())
            throw new IllegalStateException("Creator destination unavailable");
        CreatorGalleryTransition.start(host, SavedGalleryMedia.galleryIntent(host, spec), anchor);
    }

    private static boolean enabled(String url) {
        SourceConfig config = RemoteSourceConfigManager.snapshotOrNull();
        if (config == null || !config.sourceKillSwitchesEnabled) return true;
        return switch (CollectionOrigin.provider(url)) {
            case BUNKR -> config.bunkr.enabled;
            case FAPELLO -> config.fapello.enabled;
            case WIKIFEET -> false;
            case WIKIFEET_X -> config.wikiFeetX.enabled;
            case ONLYHAVEN -> config.onlyHaven.enabled;
            case BADDIEHUB -> config.baddieHub.enabled;
            case KAOTIC -> config.kaotic.enabled;
            default -> true;
        };
    }

    private static void navigate(Activity host, FavoriteStore.Item item, int destination, Runnable action) {
        try { action.run(); }
        catch (RuntimeException unavailable) {
            CollectionOriginRecovery.log(item, ZeroChillDiagnostics.Event.COLLECTION_ORIGIN_NAVIGATION_FAILURE, destination);
            ZeroChillToast.makeText(host, "This original destination is unavailable.",
                    ZeroChillToast.LENGTH_SHORT).show();
        }
    }
}
