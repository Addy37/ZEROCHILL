package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static com.webapp.crazyshit.LibraryProfileTest.description;
import static com.webapp.crazyshit.LibraryProfileTest.text;
import static com.webapp.crazyshit.ZeroChillPublicProfileUiTest.capture;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35, qualifiers = "w390dp-h844dp-mdpi",
        shadows = LibraryHeaderArtworkTest.Session.class)
public class LibraryStudioTest {
    private static void seed(Context host) throws Exception {
        PlaybackHistoryStore.resetForTests();
        AccountProfileCache.preferences(host).edit().putString("owner", "owner").putString("name", "Alex Rivera").commit();
        String[] groups = { MediaCollectionStore.create(host, "Night shift"),
                MediaCollectionStore.create(host, "On the road"), MediaCollectionStore.create(host, "Watch again") };
        String[] names = {"Into the Wild", "Night Swim", "Ocean Drive", "Chasing the Midnight Sun",
                "Sunrise", "Night Lights", "Red Desert", "Deep Blue", "Shadows", "After Hours"};
        for (int i = 0; i < names.length; i++) {
            Bitmap bitmap = ShowsPosterGalleryTest.artwork(i % 6, i % 3 != 0);
            File file = new File(host.getCacheDir(), "lib-" + i + ".png");
            try (FileOutputStream stream = new FileOutputStream(file)) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream); }
            bitmap.recycle();
            String image = file.toURI().toString();
            String url = (i % 3 == 0 ? "https://crazyshit.com/cnt/medias/" : "https://fapello.com/fixture/") + i;
            NativeContentItem item = new NativeContentItem(i % 3 == 1 ? "image" : "media", names[i], url, image, "", "", "");
            MediaCollectionStore.assign(host, item, "", Collections.singleton(groups[i % 3]));
            if (i < 4) FavoriteStore.add(host, item);
            if (i % 3 == 0) PlaybackHistoryStore.record(host, names[i], url, image,
                    60000 + i * 14000, 300000, false, true);
            if (i == 2) {
                SocialContentContextStore.remember(host, item);
                SocialContentContextStore.confirmLike(host, "owner", url, true);
                ShitTokSeenStore.get(host).watch(url, null);
            }
            if (i < 5) {
                String name = new String[]{"Drew", "Charlie", "Jules", "Sam", "Morgan"}[i];
                NativeContentItem creator = new NativeContentItem("creator", name,
                        "https://fapello.com/fixture-" + i + "/", image, "", "", "", "", name);
                CreatorCatalog.remember(host, Collections.singletonList(creator));
                CreatorFavoriteStore.toggle(host, creator);
            }
        }
        PlaybackHistoryStore.awaitPendingWritesForTests();
    }

    private static void drain(ExecutorService worker) throws Exception {
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void publish(LibraryHubView hub, Map<String, Runnable> work) throws Exception {
        work.remove("library-refresh").run();
        drain(ReflectionHelpers.getField(hub, "refreshIo"));
        work.remove("library-publish").run();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void settle() throws Exception {
        for (int i = 0; i < 20; i++) {
            Thread.sleep(15);
            shadowOf(Looper.getMainLooper()).idleFor(30, TimeUnit.MILLISECONDS);
        }
    }

    @Test public void libraryShortcutLabelsAndCaptionsUseTheirOwnFontChoices() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            var preferences = AppearanceTheme.prefs(host).edit();
            AppearanceFont.write(preferences, AppearanceFont.KEY_APP, AppearanceFont.GEIST);
            AppearanceFont.write(preferences, AppearanceFont.KEY_HEADING, AppearanceFont.ROAD_RAGE);
            preferences.apply();

            var tiles = new LibraryCollectionView(host, () -> {}, () -> {}, () -> {}, () -> {});
            var expectedLabel = new android.widget.TextView(host);
            expectedLabel.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
            AppearanceFont.body(expectedLabel);
            for (String label : List.of("Watch Later", "Favorites", "History", "Downloads")) {
                assertEquals(expectedLabel.getTypeface(),
                        ((android.widget.TextView) text(tiles, label)).getTypeface());
            }

            var expectedTitle = new android.widget.TextView(host);
            expectedTitle.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            AppearanceFont.heading(expectedTitle);
            assertEquals(expectedTitle.getTypeface(),
                    LibraryDestinationChrome.mediaCaption(host, "Ocean Drive").getTypeface());
        }
    }

    @Test public void hubShowsEligibleHistoryAndHidingOneWatchKeepsItsProgress() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            seed(host);
            LibraryHubView hub = new LibraryHubView(host, null);
            host.setContentView(hub);
            Map<String, Runnable> work = new LinkedHashMap<>();
            hub.setWorkScheduler(work::put);
            try {
                hub.setSocialActive(true);
                publish(hub, work);
                settle();
                for (String key : new java.util.ArrayList<>(work.keySet()))
                    if (key.startsWith("library-orientation:")) work.remove(key).run();
                capture(hub, "library-studio-home.png", 390, 844);
                android.view.ViewGroup content = ReflectionHelpers.getField(hub, "content");
                assertSame(hub.findViewWithTag("Continue Watching"), content.getChildAt(2));
                assertSame(hub.findViewWithTag("library-custom-collections"), content.getChildAt(3));
                assertTrue(content.getChildAt(content.getChildCount() - 1) instanceof LibraryCacheRow);
                View cache = content.getChildAt(content.getChildCount() - 1);
                hub.scrollTo(0, content.getHeight());
                assertTrue(hub.getScrollY() > 0);
                assertTrue(cache.getBottom() - hub.getScrollY() <= hub.getHeight()
                        - host.getResources().getDimensionPixelSize(R.dimen.zc_bottom_nav_height));
                capture(content, "library-studio-content.png", 390, content.getHeight());
                hub.scrollTo(0, 810);
                settle();
                View lower = ReflectionHelpers.getField(hub, "mediaContent");
                capture(lower, "library-studio-shelves.png", 358, Math.max(400, lower.getHeight()));
                hub.scrollTo(0, 0);
                capture(hub, "library-studio-narrow.png", 320, 740);
                PlaybackHistoryStore.Item watch = PlaybackHistoryStore.continueWatching(host).get(0);
                View resume = hub.findViewWithTag("Continue Watching");
                assertNotNull(description(resume, "Resume " + watch.title));
                LibraryResume.hide(host, watch);
                publish(hub, work);
                assertNull(description(hub.findViewWithTag("Continue Watching"), "Resume " + watch.title));
                assertEquals(watch.positionMs, PlaybackHistoryStore.load(host).get(0).positionMs);
                assertEquals(4, PlaybackHistoryStore.load(host).size());
                PlaybackHistoryStore.record(host, watch.title, watch.pageUrl, watch.posterUrl,
                        watch.positionMs + 20000, watch.durationMs, false, true);
                PlaybackHistoryStore.awaitPendingWritesForTests();
                shadowOf(Looper.getMainLooper()).idle();
                publish(hub, work);
                assertNotNull(description(hub, "Resume " + watch.title));
                description(hub, "View all Your Media").performClick();
                assertEquals(LibraryMediaActivity.class.getName(),
                        shadowOf(host).getNextStartedActivity().getComponent().getClassName());
            } finally { hub.close(); }
        }
    }

    @Test @Config(qualifiers = "w320dp-h760dp-mdpi")
    public void oneResumeExpandsAndLargeUnreadCountsLeaveRoomForLabels() throws Exception {
        org.robolectric.RuntimeEnvironment.setFontScale(1.35f);
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            seed(host);
            AppearanceTheme.setAccent(host, AppearanceTheme.Accent.PURPLE);
            ZeroChillMessageBadgeStore.setUnreadCount(host, 125);
            for (PlaybackHistoryStore.Item item : PlaybackHistoryStore.continueWatching(host))
                if (!item.title.equals("Chasing the Midnight Sun")) LibraryResume.hide(host, item);
            LibraryHubView hub = new LibraryHubView(host, null);
            host.setContentView(hub);
            Map<String, Runnable> work = new LinkedHashMap<>();
            hub.setWorkScheduler(work::put);
            try {
                hub.setSocialActive(true);
                publish(hub, work);
                settle();
                capture(hub, "library-studio-large-type.png", 320, 760);
                View single = description(hub, "Resume Chasing the Midnight Sun");
                assertNotNull(single);
                assertEquals(320 - 2 * (16 + 4), single.getWidth());
                assertNotNull(text(hub, "Messages"));
                assertNotNull(text(hub, "99+"));
                View inbox = description(hub, "Messages. 125 unread");
                assertTrue(inbox.getHeight() >= 48);
                inbox.performClick();
                assertEquals(ZeroChillInboxActivity.class.getName(),
                        shadowOf(host).getNextStartedActivity().getComponent().getClassName());
            } finally { hub.close(); }
        } finally { org.robolectric.RuntimeEnvironment.setFontScale(1f); }
    }

    @Test public void discreetCoverRestoresOnPauseAndDoesNotHideOtherScopes() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            FrameLayout page = new FrameLayout(host);
            host.setContentView(page);
            View privateContent = new View(host);
            page.addView(privateContent);
            LibraryPrivacy cover = LibraryPrivacy.install(host, page, true);
            assertEquals(View.GONE, cover.getVisibility());
            cover.hideNow();
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, privateContent.getImportantForAccessibility());
            capture(page, "library-studio-discreet.png", 390, 760);
            text(cover, "Tap to reveal").performClick();
            assertEquals(View.GONE, cover.getVisibility());
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, privateContent.getImportantForAccessibility());
            controller.pause().resume();
            assertEquals(View.VISIBLE, cover.getVisibility());
            cover.scope(false);
            assertEquals(View.GONE, cover.getVisibility());
            cover.scope(true);
            text(cover, "Turn off discreet mode").performClick();
            assertFalse(LibraryPrivacy.enabled(host));
        }
    }

    @Test public void combinedMediaHasOneCardPerUrlAndFiltersRealSavedMedia() throws Exception {
        seed(org.robolectric.RuntimeEnvironment.getApplication());
        try (var controller = Robolectric.buildActivity(LibraryMediaActivity.class).setup()) {
            LibraryMediaActivity host = controller.get();
            ExecutorService worker = ReflectionHelpers.getField(host, "worker");
            RecyclerView grid = ReflectionHelpers.getField(host, "grid");
            View root = host.findViewById(android.R.id.content);
            drain(worker);
            drain(worker);
            settle();
            List<LibraryMedia.Entry> shown = ReflectionHelpers.getField(host, "visible");
            assertEquals(10, shown.size());
            assertEquals(1, shown.stream().filter(it -> it.matches(0, 2, "")).count());
            assertEquals(1, shown.stream().filter(it -> it.matches(0, 5, "Ocean")).count());
            assertEquals(6, shown.stream().filter(it -> it.matches(0, 3, "")).count());
            assertEquals(4, shown.stream().filter(it -> it.matches(3, 0, "")).count());
            for (int i = 0; i < 3; i++) {
                ReflectionHelpers.callInstanceMethod(host, "setMode", ReflectionHelpers.ClassParameter.from(int.class, i));
                settle();
                capture(root, "library-studio-media-" + i + ".png", 390, 844);
                assertTrue(grid.getChildCount() > 0);
            }
            text(root, "Photos").performClick();
            drain(worker);
            assertEquals(3, grid.getAdapter().getItemCount());
            assertTrue(shown.stream().allMatch(LibraryMedia.Entry::photo));
            ZeroChillEditText input = ReflectionHelpers.getField(host, "input");
            input.setText("night");
            input.setText("desert");
            input.setText("Sunrise");
            drain(worker);
            assertEquals(1, shown.size());
            assertEquals("Sunrise", shown.get(0).item.title);
            assertEquals(10, FavoriteStore.mediaFavorites(host).size());
        }
    }
}
