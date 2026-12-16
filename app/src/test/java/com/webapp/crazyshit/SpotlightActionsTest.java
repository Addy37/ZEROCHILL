package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.os.Looper;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SpotlightActionsTest {
    private ActivityController<Activity> host;
    private Activity activity;

    @Before public void start() {
        host = Robolectric.buildActivity(Activity.class).setup();
        activity = host.get();
        activity.setTheme(R.style.Theme_CrazyShit);
    }

    @After public void stop() {
        Dialog sheet = ShadowDialog.getLatestDialog();
        if (sheet != null && sheet.isShowing()) sheet.dismiss();
        host.pause().stop().destroy();
    }

    @Test public void watchLaterAndFavoriteAreIndependentAndKeepTheGalleryKey() throws Exception {
        NativeContentItem video = item(NativeContentItem.KIND_MEDIA, "https://crazyshit.com/cnt/medias/123-test");
        FavoriteStore.setMediaFavorite(activity, video, true, "original-gallery");
        AtomicInteger refreshes = new AtomicInteger();
        View first = sheet(video, refreshes::incrementAndGet);
        assertNotNull(action(first, "Play"));
        assertNotNull(action(first, "Unfavorite"));
        assertNotNull(action(first, "Download"));
        assertNotNull(action(first, "Save to collections"));
        assertTrue(action(first, "Watch Later").performClick());
        assertTrue(FavoriteStore.contains(activity, video.url));
        assertEquals(1, refreshes.get());
        View second = sheet(video, refreshes::incrementAndGet);
        assertTrue(action(second, "Remove from Watch Later").performClick());
        assertFalse(FavoriteStore.contains(activity, video.url));
        assertEquals(2, refreshes.get());
        assertEquals("original-gallery", FavoriteStore.mediaFavorites(activity).get(0).galleryKey);
    }

    @Test public void onlyLibraryPromisesResumeWhenThereIsAPlaybackPosition() throws Exception {
        NativeContentItem video = item(NativeContentItem.KIND_MEDIA, "https://crazyshit.com/cnt/medias/456-test");
        PlaybackHistoryStore.record(activity, video, 42_000L, 90_000L, false, true);
        View ordinary = sheet(video, null);
        assertNotNull(action(ordinary, "Play"));
        assertNull(action(ordinary, "Resume"));
        ShadowDialog.getLatestDialog().dismiss();
        View library = sheet(video, null, true);
        assertNotNull(action(library, "Resume"));
        assertNull(action(library, "Play"));
        PlaybackHistoryStore.awaitPendingWritesForTests();
    }

    @Test public void albumAndPhotoActionsRespectTheUnderlyingType() throws Exception {
        NativeContentItem album = item(NativeContentItem.KIND_SERIES, "https://www.erome.com/a/Abcd1234");
        AtomicInteger opens = new AtomicInteger();
        SpotlightActions.show(activity, album, opens::incrementAndGet, null);
        View root = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertNotNull(action(root, "Share Link"));
        assertNull(action(root, "Watch Later"));
        assertNull(action(root, "Download"));
        assertTrue(action(root, "Open album").performClick());
        assertEquals(1, opens.get());
        View photo = sheet(item(NativeContentItem.KIND_IMAGE, "https://fapello.com/test/3/"), null);
        assertNotNull(action(photo, "Open photo"));
        assertNotNull(action(photo, "Favorite"));
        assertNull(action(photo, "Play"));
        assertNull(action(photo, "Watch Later"));
    }

    @Test public void queryPayloadAndRecycledCardsRefreshMatchProviderAndOpenTarget() {
        NativeContentItem category = item(NativeContentItem.KIND_CATEGORY, "https://kaotic.com/category/test");
        NativeContentItem series = item(NativeContentItem.KIND_SERIES, "https://example.invalid/series/1");
        AtomicReference<NativeContentItem> opened = new AtomicReference<>();
        GlobalSearchAdapter adapter = new GlobalSearchAdapter(opened::set);
        try {
            adapter.replace(Arrays.asList(GlobalSearchAdapter.Entry.item(category, 0, "Shows"),
                    GlobalSearchAdapter.Entry.item(series, 0)));
            for (SearchCardStyle style : new SearchCardStyle[]{SearchCardStyle.LIST, SearchCardStyle.LANDSCAPE}) {
                adapter.setStyle(style);
                adapter.setQuery("trail");
                var holder = adapter.onCreateViewHolder(new FrameLayout(activity), adapter.getItemViewType(0));
                adapter.onBindViewHolder(holder, 0);
                boolean row = holder instanceof GlobalSearchAdapter.ResultHolder;
                TextView title = row ? ((GlobalSearchAdapter.ResultHolder) holder).title
                        : ((GlobalSearchAdapter.CardHolder) holder).title;
                TextView provider = row ? ((GlobalSearchAdapter.ResultHolder) holder).provider
                        : ((GlobalSearchAdapter.CardHolder) holder).provider;
                assertEquals(row ? "Kaotic  ·  Category" : "Kaotic", provider.getText().toString());
                assertNotNull(provider.getCompoundDrawablesRelative()[0]);
                assertEquals(1, ((Spanned) title.getText()).getSpans(0, title.length(), ForegroundColorSpan.class).length);
                adapter.setQuery("other");
                adapter.onBindViewHolder(holder, 0, Collections.singletonList("query"));
                assertEquals(category.title, title.getText().toString());
                assertFalse(title.getText() instanceof Spanned
                        && ((Spanned) title.getText()).getSpans(0, title.length(), ForegroundColorSpan.class).length > 0);
                adapter.onBindViewHolder(holder, 1);
                assertEquals(View.GONE, provider.getVisibility());
                assertNull(provider.getCompoundDrawablesRelative()[0]);
                assertTrue(holder.itemView.performLongClick());
                View sheet = ShadowDialog.getLatestDialog().getWindow().getDecorView();
                assertNull(action(sheet, "Open category"));
                assertTrue(action(sheet, "Open show").performClick());
                assertSame(series, opened.getAndSet(null));
                adapter.onViewRecycled(holder);
            }
        } finally {
            adapter.close();
        }
    }

    private static NativeContentItem item(String kind, String url) {
        return new NativeContentItem(kind, "Mountain trail", url, "", "", "", "");
    }

    private View sheet(NativeContentItem item, Runnable refresh) throws Exception {
        return sheet(item, refresh, false);
    }

    private View sheet(NativeContentItem item, Runnable refresh, boolean library) throws Exception {
        Dialog previous = ShadowDialog.getLatestDialog();
        SpotlightActions.show(activity, item, () -> {}, refresh, library);
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < limit) {
            shadowOf(Looper.getMainLooper()).idle();
            Dialog current = ShadowDialog.getLatestDialog();
            if (current != previous && current instanceof ShitTokShareSheet)
                return current.getWindow().getDecorView();
            Thread.sleep(5);
        }
        throw new AssertionError("No media action sheet for " + item.kind);
    }

    private static View action(View root, String label) {
        return GlassMenuTestSupport.description(root, label);
    }
}
