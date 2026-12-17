package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.widget.ScrollView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ShowsHubStateTest {
    @Test
    public void restoresVerticalHubPositionAfterRecreation() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView first = hub(activity);
        activity.setContentView(first);
        first.setCrazyShit(items(12, "/series/"));
        first.setEfukt(items(8, "https://efukt.com/series/test-"));
        first.setCategories(items(10, "/category/"));
        first.setBaddieHubCategories(items(7, "https://baddiehub.com/category/test-"));
        first.finishLoading();

        layout(first);
        ScrollView firstScroll = (ScrollView) first.getChildAt(0);
        firstScroll.scrollTo(0, 260);

        Bundle saved = new Bundle();
        first.saveState(saved);
        assertTrue(saved.getInt("scroll_y", 0) > 0);

        ShowsHubView restored = hub(activity);
        activity.setContentView(restored);
        restored.restoreState(saved);
        restored.setCrazyShit(items(12, "/series/"));
        restored.setEfukt(items(8, "https://efukt.com/series/test-"));
        restored.setCategories(items(10, "/category/"));
        restored.setBaddieHubCategories(items(7, "https://baddiehub.com/category/test-"));
        layout(restored);
        restored.finishLoading();
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks();

        ScrollView restoredScroll = (ScrollView) restored.getChildAt(0);
        assertTrue(restoredScroll.getScrollY() > 0);
    }

    @Test
    public void baddieHubShelfCountsAndClearsIndependently() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = hub(activity);
        hub.setCrazyShit(items(2, "/series/"));
        hub.setBaddieHubCategories(items(3, "https://baddiehub.com/category/test-"));

        assertEquals(5, hub.itemCount());

        hub.setBaddieHubCategories(new ArrayList<>());
        assertEquals(2, hub.itemCount());
        hub.clear();
        assertEquals(0, hub.itemCount());
    }

    @Test
    public void xMegaDriveShelfCountsAndClearsIndependently() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = hub(activity);
        hub.setCrazyShit(items(2, "/series/"));
        List<NativeContentItem> categories = items(4, "https://example.invalid/category/no-art-");
        categories.add(new NativeContentItem(NativeContentItem.KIND_CATEGORY,
                "Blank artwork", "https://example.invalid/category/blank/", "   ", "", "", ""));
        for (int index = 0; index < 4; index++) {
            categories.add(new NativeContentItem(NativeContentItem.KIND_CATEGORY,
                    "Category " + index, "https://example.invalid/category/" + index,
                    "https://example.invalid/image-" + index + ".jpg", "", "", ""));
        }
        hub.setXMegaDriveCategories(categories);
        assertEquals(9, categories.size()); // Binding must not mutate the cached directory.

        assertEquals(11, hub.itemCount());
        assertEquals(View.VISIBLE, xMegaDriveShelf(hub).getVisibility());

        hub.setXMegaDriveCategories(items(4, "https://example.invalid/category/no-art-"));
        assertEquals(6, hub.itemCount());
        assertEquals(View.VISIBLE, xMegaDriveShelf(hub).getVisibility());
        hub.clear();
        assertEquals(0, hub.itemCount());
    }

    @Test
    public void restoresBaddieHubHorizontalShelfPosition() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView first = hub(activity);
        activity.setContentView(first);
        first.setBaddieHubCategories(items(12, "https://baddiehub.com/category/test-"));
        layout(first);
        RecyclerView firstRail = baddieHubRail(first);
        LinearLayoutManager firstLayout = (LinearLayoutManager) firstRail.getLayoutManager();
        firstLayout.scrollToPositionWithOffset(4, -18);
        layout(firstRail);
        int firstVisiblePosition = firstLayout.findFirstVisibleItemPosition();
        assertTrue(firstVisiblePosition >= 0);

        Bundle saved = new Bundle();
        first.saveState(saved);
        assertTrue(saved.containsKey("baddiehub_categories_position"));
        assertEquals(firstVisiblePosition, saved.getInt("baddiehub_categories_position"));

        ShowsHubView restored = hub(activity);
        activity.setContentView(restored);
        restored.restoreState(saved);
        restored.setBaddieHubCategories(items(12, "https://baddiehub.com/category/test-"));
        layout(restored);
        restored.finishLoading();
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks();

        RecyclerView restoredRail = baddieHubRail(restored);
        layout(restoredRail);
        LinearLayoutManager restoredLayout = (LinearLayoutManager) restoredRail.getLayoutManager();
        assertEquals(saved.getInt("baddiehub_categories_position"),
                restoredLayout.findFirstVisibleItemPosition());
    }

    @Test public void restoresWeeklyRailThatArrivesAfterCoreProvidersAndOffersEmptyRetry() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = hub(activity);
        activity.setContentView(hub);
        int[] retries = {0};
        hub.setRetry(() -> retries[0]++);
        Bundle saved = new Bundle();
        saved.putInt("this_week_position", 6);
        saved.putInt("this_week_offset", -12);
        hub.restoreState(saved);
        hub.finishLoading();
        View retry = ReflectionHelpers.getField(hub, "loadingLabel");
        assertTrue(retry.isEnabled());
        retry.performClick();
        assertEquals(1, retries[0]);
        hub.setThisWeek(items(24, "https://example.com/video/"));
        layout(hub);
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks();
        RecyclerView weekly = ReflectionHelpers.getField(ReflectionHelpers.getField(hub, "thisWeekShelf"), "rail");
        layout(weekly);
        assertEquals(6, ((LinearLayoutManager) weekly.getLayoutManager()).findFirstVisibleItemPosition());
        assertEquals(View.GONE, retry.getVisibility());
    }

    @Test public void partialFailureRetriesOnceAndPreservesTheWorkingShelf() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = hub(activity);
        int[] retries = {0};
        hub.directoryResult("EFukt Series", () -> retries[0]++);
        android.widget.TextView footer = ReflectionHelpers.getField(hub, "directoryStatus");
        assertEquals(View.GONE, footer.getVisibility());
        hub.setCategories(items(4, "https://crazyshit.com/category/"));
        hub.finishLoading();
        assertEquals(View.VISIBLE, footer.getVisibility());
        assertTrue(footer.getText().toString().contains("EFukt Series"));
        footer.performClick();
        footer.performClick();
        assertEquals(1, retries[0]);
        assertEquals(4, hub.itemCount());
        hub.directoryResult("EFukt Series", () -> retries[0]++);
        hub.clear();
        footer.performClick();
        assertEquals(1, retries[0]);
    }

    private static ShowsHubView hub(Activity activity) {
        return new ShowsHubView(activity, item -> { }, item -> { }, item -> { });
    }

    private static List<NativeContentItem> items(int count, String prefix) {
        ArrayList<NativeContentItem> items = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            String url = prefix.startsWith("http")
                    ? prefix + index + "/"
                    : CrazyShitRepository.BASE + prefix.substring(1) + index + "/";
            items.add(new NativeContentItem(
                    NativeContentItem.KIND_SERIES,
                    "Show " + index,
                    url,
                    "",
                    "",
                    "",
                    ""
            ));
        }
        return items;
    }

    private static RecyclerView baddieHubRail(ShowsHubView hub) {
        Object shelf = ReflectionHelpers.getField(hub, "baddieHubCategoryShelf");
        return ReflectionHelpers.getField(shelf, "rail");
    }

    private static View xMegaDriveShelf(ShowsHubView hub) {
        Object shelf = ReflectionHelpers.getField(hub, "xMegaDriveCategoryShelf");
        return ReflectionHelpers.getField(shelf, "container");
    }

    private static void layout(View view) {
        int width = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY);
        view.measure(width, height);
        view.layout(0, 0, 1080, 600);
    }
}