package com.webapp.crazyshit;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Spotlight's projection of the existing verified creator identities. */
final class SpotlightCreators {
    private SpotlightCreators() { }

    private static OnlyFapSearchSource source(String url) {
        if (url == null || !url.startsWith("https://")) return null;
        try {
            URI uri = URI.create(url);
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getPort() != -1) return null;
        } catch (IllegalArgumentException invalid) { return null; }
        if (FapelloRepository.isModelUrl(url)) return OnlyFapSearchSource.FAPELLO;
        if (OnlyHavenRepository.isShareableProfile(url)) return OnlyFapSearchSource.ONLYHAVEN;
        if (PawchiveRepository.isProfile(url)) return OnlyFapSearchSource.PAWCHIVE;
        if (WikiFeetRepository.isXProfileUrl(url)) return OnlyFapSearchSource.WIKIFEET_X;
        return null;
    }

    /** Primary first. Never manufacture profile links from search text or a display name. */
    static Map<OnlyFapSearchSource, String> choices(NativeContentItem item) {
        Map<OnlyFapSearchSource, String> profiles = new LinkedHashMap<>();
        if (item == null || !item.isCreator()) return profiles;
        OnlyFapSearchSource primary = source(item.url);
        if (primary != null) profiles.put(primary, item.url);
        for (String url : item.creatorProfileUrls) {
            if (url.equals(item.url)) continue;
            OnlyFapSearchSource source = source(url);
            if (source != null) profiles.putIfAbsent(source, url);
        }
        return profiles;
    }

    static String sources(NativeContentItem item) {
        return sources(choices(item));
    }

    static String sources(Map<OnlyFapSearchSource, String> profiles) {
        List<String> labels = new ArrayList<>();
        for (OnlyFapSearchSource source : profiles.keySet()) labels.add(source.label);
        return String.join(" · ", labels);
    }

    static boolean hasChoices(NativeContentItem item) {
        return item != null && !item.creatorProfileUrls.isEmpty() && choices(item).size() > 1;
    }

    static String badge(NativeContentItem item) {
        return badge(choices(item));
    }

    static String badge(Map<OnlyFapSearchSource, String> profiles) {
        if (profiles.isEmpty()) return "OnlyFap";
        String first = profiles.keySet().iterator().next().label;
        return profiles.size() == 1 ? first : first + " +" + (profiles.size() - 1) + " ▾";
    }

    private static int logo(OnlyFapSearchSource source) {
        switch (source) {
            case FAPELLO: return R.drawable.ic_source_fapello;
            case ONLYHAVEN: return R.drawable.ic_source_onlyhaven;
            case PAWCHIVE: return R.drawable.ic_content_pawchive;
            case WIKIFEET_X: return R.drawable.ic_source_wikifeet;
            default: return R.drawable.ic_nav_onlyfap;
        }
    }

    /** The gallery stays unified. Only its primary profile hint changes for this open. */
    private static NativeContentItem primary(NativeContentItem item, String url) {
        if (item.url.equals(url)) return item;
        List<String> seeds = new ArrayList<>(item.creatorProfileUrls);
        if (!item.url.isEmpty() && !seeds.contains(item.url)) {
            // The new primary is already sent separately. Keep space for the old primary.
            seeds.remove(url);
            seeds.add(0, item.url);
        }
        return new NativeContentItem(item.kind, item.title, url, "", "", "", "")
                .merge(item).withCreatorIdentity(item.creatorAliases, seeds);
    }

    static void showSources(Activity activity, NativeContentItem item, Consumer<NativeContentItem> open) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Map<OnlyFapSearchSource, String> choices = choices(item);
        if (choices.size() < 2) return;
        List<OnlyFapSearchSource> sources = new ArrayList<>(choices.keySet());
        Set<OnlyFapSearchSource> unavailable = new HashSet<>();
        for (Map.Entry<OnlyFapSearchSource, String> source : choices.entrySet()) {
            if (CreatorProfileAvailability.confirmedMissing(activity, source.getValue()))
                unavailable.add(source.getKey());
        }
        ZeroChillDialog.Builder sheet = new ZeroChillDialog.Builder(activity).bottom();
        ArrayAdapter<OnlyFapSearchSource> rows = new ArrayAdapter<OnlyFapSearchSource>(sheet.getContext(),
                android.R.layout.simple_list_item_1, sources) {
            @Override public boolean areAllItemsEnabled() { return unavailable.isEmpty(); }
            @Override public boolean isEnabled(int position) { return !unavailable.contains(getItem(position)); }
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView row = (TextView) super.getView(position, recycled, parent);
                OnlyFapSearchSource source = sources.get(position);
                boolean primary = item.url.equals(choices.get(source));
                boolean missing = !isEnabled(position);
                row.setText(source.label + (missing ? " · Unavailable (404)" : primary ? " · Default" : ""));
                row.setTextColor(missing ? AppearanceTheme.mutedText(activity)
                        : primary ? AppearanceTheme.accent(activity) : AppearanceTheme.primaryText(activity));
                row.setEnabled(!missing);
                Drawable icon = activity.getDrawable(logo(source)).mutate();
                int size = BrowseUi.dp(activity, 22);
                icon.setBounds(0, 0, size, size);
                row.setCompoundDrawablesRelative(icon, null, null, null);
                row.setCompoundDrawablePadding(BrowseUi.dp(activity, 12));
                return row;
            }
        };
        String owner = ZeroChillSessionStore.currentUserId(activity);
        sheet.setTitle("Open unified gallery with…")
                .setAdapter(rows, (dialog, position) -> {
                    if (!rows.isEnabled(position) || activity.isFinishing() || activity.isDestroyed()
                            || !owner.equals(ZeroChillSessionStore.currentUserId(activity))) return;
                    open.accept(primary(item, choices.get(sources.get(position))));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
