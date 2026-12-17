package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SpotlightMatchTest {
    @Test public void punctuationAccentsAndTransposedLettersRankWithoutDroppingProviderHits() {
        NativeContentItem first = video("Other");
        NativeContentItem second = video("Elsewhere");
        NativeContentItem exact = video("Café-Sunset");
        NativeContentItem prefix = video("Café sunset watch");
        NativeContentItem near = video("Cafe susnet");
        List<NativeContentItem> input = Arrays.asList(first, near, prefix, exact, second);
        assertEquals(Arrays.asList(exact, prefix, near, first, second),
                SearchRelevance.prefer("@cafe_sunset", input));
        assertSame(first, input.get(0));
        assertEquals(0, SpotlightMatch.score("@cafesunset", exact.title));
        assertEquals(2, SpotlightMatch.score("sunset", exact.title));
        assertEquals(3, SpotlightMatch.score("unset", exact.title));
        assertEquals(4, SpotlightMatch.score("sunste", exact.title));
        assertEquals(4, SpotlightMatch.score("sunet", exact.title));
        assertEquals(4, SpotlightMatch.score("sunnset", exact.title));
        assertEquals(4, SpotlightMatch.score("sunsat", exact.title));
        assertEquals(Integer.MAX_VALUE, SpotlightMatch.score("son", "sun"));
        assertEquals(Integer.MAX_VALUE, SpotlightMatch.score("sunxyz", "sunset"));
        assertEquals(Integer.MAX_VALUE, SpotlightMatch.score("Coast 24", "Coast 25"));
        assertEquals(Integer.MAX_VALUE, SpotlightMatch.score("", "sunset"));
    }

    @Test public void highlightTracksOriginalOffsetsAndThemeAndKeepsFullText() {
        Context context = RuntimeEnvironment.getApplication();
        String title = "★ 🎥 Café-Sunset reel";
        Spanned result = (Spanned) SpotlightMatch.highlight(context, title, "@cafe_sunset");
        assertEquals(title, result.toString());
        ForegroundColorSpan[] colors = result.getSpans(0, title.length(), ForegroundColorSpan.class);
        assertEquals(1, colors.length);
        assertEquals(AppearanceTheme.accent(context), colors[0].getForegroundColor());
        assertEquals("Café-Sunset", title.substring(result.getSpanStart(colors[0]), result.getSpanEnd(colors[0])));
        assertSame(title, SpotlightMatch.highlight(context, title, "sunste"));
    }

    @Test public void scopedSuggestionsAreLocalBoundedAndHiddenInEitherPrivacyMode() {
        Context context = RuntimeEnvironment.getApplication();
        RecentSearchStore.remember(context, SearchPanel.Scope.SHOWS, "Coast watch");
        RecentSearchStore.remember(context, SearchPanel.Scope.EROME, "Coast private");
        CreatorCatalog.remember(context, Collections.singletonList(new NativeContentItem(
                NativeContentItem.KIND_CREATOR, "Coast Pilot", "https://fapello.com/coast-pilot/", "", "", "", "")));
        PlaybackHistoryStore.record(context, "Coast night", "https://kaotic.com/video/night", 8_000, 80_000, false);
        PlaybackHistoryStore.awaitPendingWritesForTests();
        FavoriteStore.add(context, video("Coast-watch"));
        FavoriteStore.add(context, video("Coast guard"));
        List<String> matches = SpotlightMatch.suggestions(context, "coas", false, SearchPanel.Scope.SHOWS);
        assertEquals(Arrays.asList("Coast watch", "Coast Pilot", "Coast night", "Coast guard"), matches);
        assertTrue(SpotlightMatch.suggestions(context, "pilot", true).isEmpty());
        assertTrue(SpotlightMatch.suggestions(context, "https://kaotic.com/video/night", false).isEmpty());
        assertTrue(SpotlightMatch.suggestions(context, "coast pliot", false).contains("Coast Pilot"));
        for (int i = 0; i < 8; i++) RecentSearchStore.remember(context, "Coast " + i);
        assertEquals(5, SpotlightMatch.suggestions(context, "coast", false).size());
        context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit()
                .putBoolean(LibraryPrivacy.SETTING, true).apply();
        assertTrue(SpotlightMatch.suggestions(context, "coas", false).isEmpty());
    }

    private static NativeContentItem video(String title) {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, title,
                "https://kaotic.com/video/" + title.hashCode(), "", "", "", "");
    }
}
