package com.webapp.crazyshit;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local ranking only. A fuzzy match is never evidence that two creators are the same person. */
final class SpotlightMatch {
    private static final int SUGGESTION_LIMIT = 5;

    private SpotlightMatch() {}

    static int score(String query, String title) {
        return new Query(query).score(title);
    }

    static final class Query {
        private final String words;
        private final String compact;
        private final boolean allowTypo;

        Query(String query) {
            words = CreatorNameMatcher.normalized(query);
            compact = words.replace(" ", "");
            // Never turn one episode number or numeric handle into an adjacent one.
            allowTypo = compact.length() >= 4 && compact.length() <= 64
                    && compact.chars().noneMatch(Character::isDigit);
        }

        int score(String title) {
            if (compact.isEmpty()) return Integer.MAX_VALUE;
            String name = CreatorNameMatcher.normalized(title);
            String joined = name.replace(" ", "");
            if (joined.equals(compact)) return 0;
            if (joined.startsWith(compact)) return 1;
            if (name.contains(" " + words)) return 2;
            if (joined.contains(compact)) return 3;
            if (allowTypo) {
                if (oneEdit(compact, joined)) return 4;
                if (words.indexOf(' ') < 0 && name.indexOf(' ') >= 0) {
                    for (String word : name.split(" ")) if (oneEdit(compact, word)) return 4;
                }
            }
            return Integer.MAX_VALUE;
        }
    }

    // Linear check for insertion, deletion, substitution or an adjacent transposition.
    private static boolean oneEdit(String a, String b) {
        int delta = a.length() - b.length();
        if (Math.abs(delta) > 1) return false;
        int i = 0;
        int end = Math.min(a.length(), b.length());
        while (i < end && a.charAt(i) == b.charAt(i)) i++;
        if (i == end) return true;
        if (delta > 0) return a.regionMatches(i + 1, b, i, end - i);
        if (delta < 0) return b.regionMatches(i + 1, a, i, end - i);
        return a.regionMatches(i + 1, b, i + 1, end - i - 1)
                || (i + 1 < end && a.charAt(i) == b.charAt(i + 1) && a.charAt(i + 1) == b.charAt(i)
                && a.regionMatches(i + 2, b, i + 2, end - i - 2));
    }

    static CharSequence highlight(Context context, String title, String query) {
        if (title == null || title.isEmpty()) return "";
        String needle = CreatorNameMatcher.normalized(query).replace(" ", "");
        if (needle.length() < 2) return title;
        int offset = CreatorNameMatcher.normalized(title).replace(" ", "").indexOf(needle);
        if (offset < 0) return title; // Don't paint a guessed spelling as an exact match.

        // A normalized handle may omit spaces, marks or punctuation. Color the original range
        // without splitting a surrogate pair or changing the accessible text.
        int start = -1;
        int seen = 0;
        for (int i = 0; i < title.length();) {
            int code = title.codePointAt(i);
            int next = i + Character.charCount(code);
            if (Character.isLetterOrDigit(code)) {
                if (start < 0 && seen >= offset) start = i;
                seen += code < 128 ? 1 : CreatorNameMatcher.normalized(title.substring(i, next)).length();
                if (seen >= offset + needle.length() && start >= 0) {
                    SpannableString styled = new SpannableString(title);
                    styled.setSpan(new ForegroundColorSpan(AppearanceTheme.accent(context)), start, next,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    return styled;
                }
            }
            i = next;
        }
        return title;
    }

    static List<String> suggestions(Context context, String query, boolean privateMode) {
        return suggestions(context, query, privateMode, null);
    }

    /** Called on the search worker. Read local data only and retain no suggestions between requests. */
    static List<String> suggestions(Context context, String query, boolean privateMode, SearchPanel.Scope scope) {
        if (privateMode || LibraryPrivacy.enabled(context) || SpotlightLinks.looksLikeLink(query)) {
            return Collections.emptyList();
        }
        Query needle = new Query(query);
        if (needle.compact.length() < 2 || needle.compact.length() > 200) return Collections.emptyList();
        long account = ZeroChillSessionStore.accountEpoch();
        List<Pick> best = new ArrayList<>(SUGGESTION_LIMIT);
        for (String term : scope == null ? RecentSearchStore.load(context) : RecentSearchStore.suggestions(context, scope)) {
            suggest(needle, term, null, best);
        }
        if (needsMore(best)) {
            for (NativeContentItem item : CreatorCatalog.discovery(context)) {
                if (!needsMore(best)) break;
                suggest(needle, item.title, item, best);
            }
        }
        if (needsMore(best)) {
            for (PlaybackHistoryStore.Item item : PlaybackHistoryStore.load(context)) {
                if (!needsMore(best)) break;
                suggest(needle, item.title, item.content, best);
            }
        }
        if (needsMore(best)) {
            for (FavoriteStore.Item item : FavoriteStore.loadLocal(context)) {
                if (!needsMore(best)) break;
                suggest(needle, item.title, item.content, best);
            }
        }
        if (Thread.currentThread().isInterrupted() || LibraryPrivacy.enabled(context)
                || account != ZeroChillSessionStore.accountEpoch()) {
            return Collections.emptyList();
        }
        List<String> values = new ArrayList<>(best.size());
        for (Pick pick : best) values.add(pick.text);
        return values;
    }

    private static boolean needsMore(List<Pick> best) {
        // Exact queries are already in the field. Once all five are prefixes nothing can outrank them.
        return !Thread.currentThread().isInterrupted()
                && (best.size() < SUGGESTION_LIMIT || best.get(SUGGESTION_LIMIT - 1).score > 1);
    }

    private static final class Pick {
        final String text, key;
        final int score;

        Pick(String text, int score) {
            this.text = text;
            this.score = score;
            key = CreatorNameMatcher.normalized(text).replace(" ", "");
        }
    }

    private static void suggest(Query needle, String value, NativeContentItem item, List<Pick> best) {
        if (value == null || value.length() > 200) return;
        String text = value.trim();
        int score = needle.score(text);
        if (score == 0 || score == Integer.MAX_VALUE || SpotlightLinks.looksLikeLink(text)) return;
        int index = 0;
        while (index < best.size() && best.get(index).score <= score) index++;
        if (index >= SUGGESTION_LIMIT || WikiFeetRepository.isRetiredItem(item)) return;
        Pick pick = new Pick(text, score);
        for (Pick current : best) if (current.key.equals(pick.key)) return;
        if (best.size() == SUGGESTION_LIMIT) best.remove(SUGGESTION_LIMIT - 1);
        best.add(index, pick);
    }
}
