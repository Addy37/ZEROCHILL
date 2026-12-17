package com.webapp.crazyshit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.graphics.Rect;
import android.view.View;

import com.webapp.crazyshit.SearchPanel.Scope;
import com.webapp.crazyshit.SpotlightResults.Row;
import com.webapp.crazyshit.SpotlightResults.Section;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SpotlightResultsTest {
    @Test public void ranksAcrossProvidersAndKeepsTheHeroOutOfBoundedPreviews() {
        List<NativeContentItem> videos = new ArrayList<>();
        for (int i = 0; i < 30; i++) videos.add(item("Ridge " + i));
        NativeContentItem exact = item("Ridge");
        List<Row> rows = plan(new Section("CrazyShit", Scope.SHOWS, videos, false, false),
                new Section("Kaotic", Scope.SHOWS, Collections.singletonList(exact), false, false));
        assertEquals(3, rows.size());
        assertEquals("best", rows.get(1).key);
        assertSame(exact, rows.get(1).hits.get(0).item);
        assertEquals("Kaotic", rows.get(1).hits.get(0).source.name);
        Row shows = rows.get(2);
        assertEquals(Scope.SHOWS, shows.scope);
        assertEquals(31, shows.count);
        assertEquals(4, shows.hits.size());
        for (int i = 0; i < 4; i++) assertSame(videos.get(i), shows.hits.get(i).item);
    }

    @Test public void laterBatchesOnlyInvalidateChangedPreviewsAndKeepCategoriesAndCollectionsSeparate() {
        NativeContentItem a = item("Ridge");
        NativeContentItem b = item("Ridge views");
        Section shows = new Section("EFukt", Scope.SHOWS, Arrays.asList(a, b), false, false);
        Section partial = new Section("XMegaDrive", Scope.XMEGADRIVE, Collections.emptyList(), true, false);
        List<Row> before = plan(shows, partial);
        NativeContentItem category = new NativeContentItem(NativeContentItem.KIND_CATEGORY,
                "Mountain ridge", "https://example.invalid/category", "", "", "", "");
        MediaCollectionStore.Preview collection = new MediaCollectionStore.Preview(
                new MediaCollectionStore.Group("1", "Ridge", Collections.emptyList()), 0, Collections.emptyList());
        List<Row> after = plan(shows, new Section("XMegaDrive", Scope.XMEGADRIVE,
                Collections.singletonList(category), false, false),
                new Section("Library", Scope.LIBRARY, Collections.emptyList(), false, false,
                        Collections.singletonList(collection)));
        assertTrue(before.get(1).samePreviews(after.get(1)));
        assertTrue(before.get(2).samePreviews(after.get(2)));
        assertSame(category, after.get(3).categories.get(0).item);
        assertSame(collection, after.get(4).collections.get(0));
        assertTrue(after.get(4).hits.isEmpty());
        List<Row> promoted = plan(shows, new Section("Creators", Scope.ONLYFAP,
                Collections.singletonList(item("Ridge person")), false, false));
        assertTrue(before.get(2).samePreviews(promoted.get(2)));
        assertFalse(before.get(0).samePreviews(promoted.get(0)));
    }

    @Test public void retryLongPressAndViewAllUseTheBoundSourceAfterAnotherProviderArrives() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        List<String> events = new ArrayList<>();
        SpotlightResults results = new SpotlightResults(host, new SpotlightResults.Listener() {
            public void open(Scope scope, NativeContentItem item) { events.add("open " + scope + " " + item.title); }
            public void more(Scope scope) { events.add("more " + scope); }
            public void retry(String name) { events.add("retry " + name); }
            public void actions(Scope scope, NativeContentItem item) { events.add("hold " + scope + " " + item.title); }
            public void collection(MediaCollectionStore.Preview preview) { throw new AssertionError(); }
        });
        Section shows = new Section("Kaotic", Scope.SHOWS, Arrays.asList(item("Ridge walk"), item("Ridge trail")),
                false, false);
        results.render("ridge", Arrays.asList(shows, new Section("Library", Scope.LIBRARY,
                Collections.emptyList(), false, true)));
        View view = results.view();
        layout(view);
        assertTrue(find(view, "Retry Library").performClick());
        results.render("ridge", Arrays.asList(shows, new Section("Library", Scope.LIBRARY,
                Collections.singletonList(item("Ridge")), false, false)));
        layout(view);
        assertTrue(find(view, "Ridge").performLongClick());
        assertTrue(find(view, "Ridge walk").performClick());
        assertTrue(find(view, "View all Shows").performClick());
        assertEquals(Arrays.asList("retry Library", "hold LIBRARY Ridge", "open SHOWS Ridge walk",
                "more SHOWS"), events);
    }

    @Test public void creatorRailAndShowsActionFitTheFirstPhoneViewport() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        SpotlightResults results = new SpotlightResults(host, null);
        List<NativeContentItem> creators = new ArrayList<>();
        for (String name : Arrays.asList("Blue Ridge", "Nova Ridge", "Sky Ridge")) {
            creators.add(new NativeContentItem(NativeContentItem.KIND_CREATOR, name,
                    "https://example.invalid/" + name.hashCode(), "", "", "", ""));
        }
        results.render("ridge", Arrays.asList(
                new Section("Library", Scope.LIBRARY, Arrays.asList(item("Another ridge"), item("Gold ridge")), false, false),
                new Section("Creators", Scope.ONLYFAP, creators, false, false),
                new Section("CrazyShit", Scope.SHOWS, Arrays.asList(item("Ridge walk"), item("Ridge summit")), false, false)));
        View view = results.view();
        int w = BrowseUi.dp(host, 340);
        int h = BrowseUi.dp(host, 640);
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, w, h);
        for (String label : Arrays.asList("Ridge walk", "View all Creators", "View all Shows")) {
            View target = find(view, label);
            Rect bounds = new Rect(0, 0, target.getWidth(), target.getHeight());
            ((android.view.ViewGroup) view).offsetDescendantRectToMyCoords(target, bounds);
            assertTrue(label + " outside viewport: " + bounds, bounds.top >= 0 && bounds.bottom <= h);
        }
    }

    private static void layout(View view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(380, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 380, 1000);
    }

    private static View find(View view, String description) {
        ArrayList<View> matches = new ArrayList<>();
        view.findViewsWithText(matches, description, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for (View match : matches) if (description.equals(match.getContentDescription())) return match;
        throw new AssertionError("Missing control " + description);
    }

    private static List<Row> plan(Section... sections) {
        return SpotlightResults.plan("ridge", Arrays.asList(sections), new IdentityHashMap<>());
    }

    private static NativeContentItem item(String title) {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, title,
                "https://example.invalid/" + title.hashCode(), "", "", "", "");
    }
}
