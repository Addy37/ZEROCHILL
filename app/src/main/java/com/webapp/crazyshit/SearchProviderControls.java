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
        return source == OnlyFapSearchSource.ONLYHAVEN;
    }

    static ContentPreference categoryFor(OnlyFapSearchSource source, String value) {
        if (source != OnlyFapSearchSource.ONLYHAVEN) return ContentPreference.ALL;
        if ("TRANS_WOMEN".equals(value) || "TRANS_MEN".equals(value)) return ContentPreference.TRANS;
        for (ContentPreference choice : onlyHavenCategories())
            if (choice.name().equals(value)) return choice;
        return ContentPreference.ALL;
    }

    static OnlyFapSearchSource savedSource(android.content.Context context) {
        return OnlyFapSearchSource.fromId(context.getSharedPreferences(PREFS, 0).getString("source", "ALL"));
    }

    static ContentPreference[] onlyHavenCategories() {
        return new ContentPreference[]{ContentPreference.ALL, ContentPreference.WOMEN,
                ContentPreference.TRANS, ContentPreference.MEN, ContentPreference.GROUPS};
    }

    static String categoryLabel(ContentPreference choice) {
        return choice == ContentPreference.ALL ? "All" : choice.label;
    }

    static ContentPreference rememberedOnlyHavenCategory(android.content.Context context) {
        return categoryFor(OnlyFapSearchSource.ONLYHAVEN,
                context.getSharedPreferences(PREFS, 0).getString("category", "ALL"));
    }

    static ContentPreference savedCategory(android.content.Context context) {
        return savedSource(context) == OnlyFapSearchSource.ONLYHAVEN
                ? rememberedOnlyHavenCategory(context) : ContentPreference.ALL;
    }

    static void saveOnlyFap(android.content.Context context, OnlyFapSearchSource source, ContentPreference category) {
        android.content.SharedPreferences.Editor editor = context.getSharedPreferences(PREFS, 0)
                .edit().putString("source", source.name());
        // Leaving OnlyHaven hides the filter but retains its last chosen category.
        if (source == OnlyFapSearchSource.ONLYHAVEN)
            editor.putString("category", categoryFor(source, category.name()).name());
        editor.apply();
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
