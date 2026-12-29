package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * ShitTok-only category selection. Migrates the legacy shared preference once
 * without altering OnlyFap or Settings, which continue to use ContentPreference.
 */
final class ShitTokContentPreference {
    static final String KEY = "shittok_content_preference";
    static final String CREATORS_ONLY = "shittok_explore_creators_only";

    private ShitTokContentPreference() { }

    static boolean creatorsOnly(Context context, ContentPreference mode) {
        return ShitTokCategoryStrip.Tab.forPreference(mode).isExplore()
                && ContentPreference.prefs(context).getBoolean(CREATORS_ONLY, false);
    }

    static void setCreatorsOnly(Context context, boolean enabled) {
        SharedPreferences prefs = ContentPreference.prefs(context);
        if (prefs.getBoolean(CREATORS_ONLY, false) == enabled) return;
        prefs.edit().putBoolean(CREATORS_ONLY, enabled).apply();
        ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.SHITTOK, ZeroChillDiagnostics.Event.SHITTOK_CREATOR_FILTER);
    }

    /** Additional restriction on the existing category evidence. Never infer a category from a name. */
    static boolean allowsCreator(Context context, ContentPreference mode, NativeContentItem item) {
        return !creatorsOnly(context, mode) || (item != null && item.isVideo()
                && ShitTokFeedSources.creatorSource(ShitTokAspectPriority.sourceKey(item))
                && ShitTokCreatorMetadata.hasCreator(item));
    }

    static synchronized ContentPreference get(Context context) {
        SharedPreferences prefs = ContentPreference.prefs(context);
        String value = prefs.getString(KEY, null);
        if (value == null) {
            ContentPreference previous = ContentPreference.get(context);
            // Complete this small migration before returning, so overlapping feed
            // and settings reads cannot copy different legacy values.
            prefs.edit().putString(KEY, previous.value).commit();
            return previous;
        }
        if (ContentPreference.FOLLOWING.value.equals(value)) return ContentPreference.FOLLOWING;
        for (ContentPreference option : ContentPreference.standardValues()) {
            if (option.value.equals(value)) return option;
        }
        return ContentPreference.ALL;
    }

    static synchronized boolean set(Context context, ContentPreference mode) {
        if (mode == null || mode == ContentPreference.PAWCHIVE || mode == ContentPreference.TRANS
                || mode.onlyFapSource() || mode == get(context)) return false;
        ContentPreference.prefs(context).edit().putString(KEY, mode.value).apply();
        return true;
    }
}
