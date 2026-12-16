package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.FrameLayout;
import android.widget.ListView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SpotlightCreatorsTest {
    private static final String HAVEN = "https://cum.st/creators/patreon/123";
    private static final String PAW = "https://pawchive.pw/patreon/user/123";
    private static final String FAPELLO = "https://fapello.com/fixture/";

    private static NativeContentItem creator(String url) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, "Sample Creator",
                url, "", "", "", "", "", "sample");
    }

    @Test public void onlyVerifiedMirrorsShareASourceBadge() {
        NativeContentItem other = creator("https://pawchive.pw/patreon/user/456");
        List<NativeContentItem> grouped = OnlyFapResultSnapshot.EMPTY.append(Arrays.asList(
                creator(PAW), other, creator(HAVEN), creator(FAPELLO))).results(OnlyFapSearchSource.ALL);
        assertEquals(3, grouped.size());
        NativeContentItem linked = grouped.get(0);
        assertEquals(HAVEN, linked.url);
        assertEquals("OnlyHaven · Pawchive", SpotlightCreators.sources(linked));
        assertEquals("OnlyHaven +1 ▾", SpotlightCreators.badge(linked));
        assertSame(other, grouped.get(1));
        assertEquals(FAPELLO, grouped.get(2).url);
        assertFalse(SpotlightCreators.hasChoices(other));
        assertSame(linked, OnlyFapSearchSource.PAWCHIVE.filter(grouped).get(0));
    }

    @Test public void profilesAreDistinctAndNeverGuessedFromAlbumOrMediaLinks() {
        NativeContentItem linked = creator(HAVEN).withCreatorIdentity(Collections.emptyList(),
                Arrays.asList(HAVEN, HAVEN + "/", "https://cum.st/media/onlyfans/123",
                        "https://pawchive.pw/patreon/user/123/post/5", "https://example.org/fixture",
                        "https://bunkr.cr/a/example", "http://fapello.com/fixture/"));
        assertEquals("OnlyHaven", SpotlightCreators.badge(linked));
        assertFalse(SpotlightCreators.hasChoices(linked));
        assertEquals("", SpotlightCreators.sources(creator("")));
        assertEquals("", SpotlightCreators.sources(creator("https://cum.st/media/onlyfans/123")));
    }

    @Test public void openingAlternateProfilePreservesUnifiedIdentityAndSkipsKnown404() {
        try (var host = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = host.get();
            activity.setTheme(R.style.Theme_CrazyShit);
            NativeContentItem linked = creator(FAPELLO).withCreatorIdentity(
                    Collections.singletonList("sample"), Arrays.asList(FAPELLO, HAVEN, PAW));
            CreatorProfileAvailability.record(activity, FAPELLO, CreatorProfileAvailability.Status.MISSING);
            List<NativeContentItem> opened = new ArrayList<>();
            SpotlightCreators.showSources(activity, linked, opened::add);
            ListView choices = ShadowAlertDialog.getLatestAlertDialog().getListView();
            assertEquals(3, choices.getCount());
            assertFalse(choices.getAdapter().isEnabled(0));
            assertTrue(choices.getAdapter().isEnabled(1));
            choices.performItemClick(choices.getAdapter().getView(1, null, choices), 1, 1L);
            assertEquals(1, opened.size());
            NativeContentItem selected = opened.get(0);
            assertEquals(HAVEN, CreatorGallerySpec.from(selected).profileHint);
            assertEquals(linked.creatorAliases, selected.creatorAliases);
            assertEquals(linked.creatorProfileUrls, selected.creatorProfileUrls);
            assertEquals(CreatorFavoriteStore.key(linked), CreatorFavoriteStore.key(selected));
            assertEquals(FAPELLO, linked.url);
        }
    }

    @Test public void recycledRowsAndGridCellsKeepClickTargetsAndHighlightsCurrent() {
        try (var host = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = host.get();
            activity.setTheme(R.style.Theme_CrazyShit);
            NativeContentItem linked = creator(HAVEN).withCreatorIdentity(
                    Collections.emptyList(), Arrays.asList(HAVEN, PAW));
            NativeContentItem single = creator(FAPELLO);
            for (int type : new int[]{0, 1}) {
                List<NativeContentItem> opened = new ArrayList<>();
                OnlyFapCreatorSearchAdapter adapter = new OnlyFapCreatorSearchAdapter(opened::add);
                adapter.replace(Arrays.asList(linked, single));
                adapter.setQuery("sample");
                var holder = adapter.onCreateViewHolder(new FrameLayout(activity), type);
                adapter.onBindViewHolder(holder, 0);
                Spanned title = (Spanned) holder.name.getText();
                assertEquals(1, title.getSpans(0, title.length(), ForegroundColorSpan.class).length);
                assertNotNull(holder.favorite.getParent());
                assertTrue(holder.badge.performClick());
                assertTrue(opened.isEmpty());
                ShadowAlertDialog.getLatestAlertDialog().dismiss();
                assertTrue(holder.card.performClick());
                assertSame(linked, opened.get(0));
                adapter.setQuery("");
                adapter.onBindViewHolder(holder, 1);
                assertFalse(holder.badge.isClickable());
                assertFalse(holder.badge.performClick());
                assertEquals("Fapello", holder.badge.getText().toString());
                assertTrue(holder.card.performClick());
                assertSame(single, opened.get(1));
                adapter.onViewRecycled(holder);
                assertNull(holder.favorite.getTag());
            }
        }
    }
}
