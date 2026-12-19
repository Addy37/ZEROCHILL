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

    static String savedQuery(FavoriteStore.Item item) {
        // The old gallery grid wrote its actual search query here. A session digest is never a name.
        String key = item.galleryKey.trim();
        if (key.isEmpty() || key.length() > 100 || key.contains(":") || key.contains("/")
                || !key.equals(CollectionOrigin.cleanTitle(key)) || !key.codePoints().anyMatch(Character::isLetter)
                || LibraryBrowseGroups.isRawIdentifier(key) || WikiFeetRepository.isRetiredItem(item.content)
                || CollectionOrigin.provider(item) == CollectionOrigin.Provider.WIKIFEET) return "";
        return key;
    }

    static String description(FavoriteStore.Item item, CollectionOrigin.Result result) {
        if (result.creator().present()) {
            String name = CollectionOrigin.creatorLabel(result.creator());
            String kind = result.album().present() ? "Gallery + album" : "Creator gallery";
            return name.isEmpty() ? kind : name + (result.album().present() ? " · Album" : " · Gallery");
        }
        if (result.album().present()) {
            String name = result.album().title();
            return name.isEmpty() ? "Original album" : "Album · " + name;
        }
        if (result.ambiguous()) return "Multiple possible origins";
        if (result.standalone()) return "Standalone post";
        if (CollectionOrigin.provider(item) == CollectionOrigin.Provider.WIKIFEET) return "Source retired";
        String query = savedQuery(item);
        if (!query.isEmpty()) return "Gallery search · " + query;
        if (item.galleryKey.startsWith("creator-gallery:") || item.galleryKey.startsWith("merged:"))
            return "Saved from a gallery";
        return "Origin unknown";
    }

    static String status(FavoriteStore.Item item, CollectionOrigin.Result result, boolean checking) {
        String provider = CollectionOrigin.provider(item).label;
        String prefix = provider.isEmpty() ? "" : provider + " · ";
        if (checking) return prefix + "Checking saved sources…";
        if (result.creator().present() || result.album().present()) {
            if (result.ambiguous()) return prefix + "Other matches are unclear";
            if (result.creator().present() && result.album().present()) return prefix + "Creator gallery and album";
            return prefix + (result.album().present() ? "Original album" : "Creator gallery");
        }
        if (result.ambiguous()) return prefix + "Multiple matches. No unique origin found.";
        if (result.standalone() || CollectionOrigin.provider(item) == CollectionOrigin.Provider.WIKIFEET)
            return prefix + description(item, result);
        if (!item.galleryKey.isBlank()) return prefix + "Saved from a gallery · Creator unknown";
        return prefix + "No verified creator or album";
    }

    static void showCardOrigin(FavoriteStore.Item item, CollectionOrigin.Result result,
                               TextView badge, TextView caption) {
        boolean verified = result.association() == CollectionOrigin.Association.CONFIRMED;
        updateBadge(badge, verified);
        if (caption == null) return;
        String detail = description(item, result);
        caption.setText(detail);
        caption.setTextColor(verified ? AppearanceTheme.accent(caption.getContext())
                : AppearanceTheme.secondaryText(caption.getContext()));
        if (badge != null) badge.setContentDescription(badge.getText() + ", " + detail);
    }

    static List<VideoActionSheet.Action> actions(Activity host, View anchor, FavoriteStore.Item item,
                                               CollectionOrigin.Result origin) {
        List<VideoActionSheet.Action> actions = new ArrayList<>();
        CollectionOrigin.Link creator = origin.creator(), album = origin.album();
        boolean viewCreator = creator.gallery() != null ? enabled(creator.gallery().profileHint)
                : creator.present() && !CollectionOrigin.profile(creator.url()).isEmpty() && enabled(creator.url());
        if (viewCreator) {
            String name = CollectionOrigin.creatorLabel(creator);
            actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_gallery, "View Creator Gallery",
                    name, () -> navigate(host, item, 1, () -> openCreator(host, anchor, creator))));
        }
        if (!creator.present() && !origin.ambiguous()) {
            String query = savedQuery(item);
            if (!query.isEmpty()) actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_search,
                    "Reopen Gallery Search", query, () -> navigate(host, item, 4, () -> {
                        NativeContentItem search = new NativeContentItem(NativeContentItem.KIND_CREATOR,
                                query, "", "", "", "", "", "", query);
                        CreatorGalleryTransition.start(host, SavedGalleryMedia.galleryIntent(host,
                                CreatorGallerySpec.from(search)), anchor);
                    })));
        }
        String canonicalAlbum = AlbumBookmarks.canonical(album.url());
        boolean viewAlbum = !canonicalAlbum.isEmpty() && enabled(canonicalAlbum);
        if (viewAlbum) {
            actions.add(VideoActionSheet.action(R.drawable.ic_more_library, "View Original Album", album.title(),
                    () -> navigate(host, item, 2, () -> {
                        String fallback = EromeRepository.isAlbumUrl(canonicalAlbum) ? "Erome album" : "Bunkr album";
                        NativeContentItem link = new NativeContentItem(NativeContentItem.KIND_SERIES,
                                album.title().isEmpty() ? fallback : album.title(), canonicalAlbum,
                                "", "", "", "", fallback);
                        LibraryPlayback.open(host, link, -1L);
                    })));
        }
        if (!viewCreator && !viewAlbum && !CollectionOrigin.sourcePage(origin.source(), true).isEmpty()
                && enabled(origin.source())) {
            actions.add(VideoActionSheet.action(android.R.drawable.ic_menu_view, "Open Original Source", "",
                    () -> navigate(host, item, 3, () -> {
                        Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse(origin.source()));
                        host.startActivity(browser);
                    })));
        }
        return actions;
    }

    private static void openCreator(Activity host, View anchor, CollectionOrigin.Link creator) {
        CreatorGallerySpec spec = creator.gallery();
        if (spec == null) {
            String label = creator.title();
            if (label.isEmpty()) {
                String path = Uri.parse(creator.url()).getLastPathSegment();
                label = path == null ? "Creator gallery" : path;
            }
            spec = CreatorGallerySpec.from(new NativeContentItem(NativeContentItem.KIND_CREATOR,
                    label, creator.url(), "", "", "", "", "", label));
        }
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
