package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Extra search options a provider can actually honor.
 * Layout is handled separately. Album filters stay inside galleries.
 * No provider currently exposes a real sort, so none is invented here.
 */
final class SearchProviderControls {
    static final class Option {
        final String id;
        final String label;

        Option(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    private SearchProviderControls() {}

    private static final String PREFS = "spotlight_filters";

    static boolean hasFilters(SearchPanel.Scope scope) {
        return scope == SearchPanel.Scope.ONLYFAP || scope == SearchPanel.Scope.EROME;
    }

    static boolean supportsCategories(OnlyFapSearchSource source) {
        return source == OnlyFapSearchSource.ALL || source == OnlyFapSearchSource.ONLYHAVEN;
    }

    static ContentPreference categoryFor(OnlyFapSearchSource source, String value) {
        if (source != OnlyFapSearchSource.ONLYHAVEN) return ContentPreference.ALL;
        for (ContentPreference choice : ContentPreference.standardValues())
            if (choice.name().equals(value)) return choice;
        return ContentPreference.ALL;
    }

    static OnlyFapSearchSource savedSource(android.content.Context context) {
        return OnlyFapSearchSource.fromId(context.getSharedPreferences(PREFS, 0).getString("source", "ALL"));
    }

    static ContentPreference savedCategory(android.content.Context context) {
        return categoryFor(savedSource(context),
                context.getSharedPreferences(PREFS, 0).getString("category", "ALL"));
    }

    static void saveOnlyFap(android.content.Context context, OnlyFapSearchSource source, ContentPreference category) {
        context.getSharedPreferences(PREFS, 0).edit().putString("source", source.name())
                .putString("category", categoryFor(source, category.name()).name()).apply();
    }

    static List<Option> supported(SearchPanel.Scope scope) {
        if (scope == SearchPanel.Scope.ONLYFAP) {
            ArrayList<Option> sources = new ArrayList<>();
            for (OnlyFapSearchSource source : OnlyFapSearchSource.values())
                sources.add(new Option(source.name(), source.label));
            return sources;
        }
        if (scope != SearchPanel.Scope.EROME) return Collections.emptyList();
        ArrayList<Option> options = new ArrayList<>();
        for (EromePreference.Choice choice : EromePreference.Choice.values()) {
            options.add(new Option(choice.slug, choice.label));
        }
        return options;
    }
}
