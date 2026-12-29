package com.webapp.crazyshit;

import java.text.Normalizer;
import java.util.Locale;

/** Shared matching rules for typed names, cached creators and favorite sorting. */
final class CreatorNameMatcher {
    private static final java.util.regex.Pattern MARKS = java.util.regex.Pattern.compile("\\p{M}+");
    private static final java.util.regex.Pattern SEPARATORS = java.util.regex.Pattern.compile("[^\\p{L}\\p{N}]+");

    private CreatorNameMatcher() { }

    static String normalized(String value) {
        if (value == null) return "";
        String unmarked = MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFKD)).replaceAll("");
        // SEPARATORS already collapses each run, including whitespace, to one space.
        return SEPARATORS.matcher(unmarked.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    static int rank(String name, String query) {
        return new Query(query).rank(name);
    }

    /** Reuse a single normalized search term across a catalog and all its aliases. */
    static final class Query {
        private final String needle;
        private final String compact;
        private final String word;

        Query(String query) {
            needle = normalized(query);
            compact = needle.replace(" ", "");
            word = " " + needle;
        }

        int rank(String name) {
            return needle.isEmpty() ? 0 : rankNormalized(normalized(name));
        }

        int rankNormalized(String candidate) {
            if (needle.isEmpty() || candidate.equals(needle)) return 0;
            String compactName = candidate.replace(" ", "");
            if (compactName.equals(compact)) return 0;
            if (candidate.startsWith(needle) || compactName.startsWith(compact)) return 1;
            if (candidate.contains(word)) return 2;
            if (candidate.contains(needle) || compactName.contains(compact)) return 3;
            return Integer.MAX_VALUE;
        }
    }
}
