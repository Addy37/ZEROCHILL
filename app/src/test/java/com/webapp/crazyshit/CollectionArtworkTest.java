package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Looper;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h640dp-mdpi",
        shadows = { CollectionArtworkTest.Posters.class, CollectionArtworkTest.Frames.class,
                CollectionArtworkTest.Albums.class, CollectionArtworkTest.Erome.class })
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CollectionArtworkTest {
    private static final String PAGE = "https://bunkr.cr/f/clip43";
    private static final String ALBUM = "https://bunkr.cr/a/album43";
    private static final String EROME = "https://www.erome.com/a/Abcd1234";
    private static final String ART = "https://static.scdn.st/thumbs/";
    @Implements(value = BunkrArtworkResolver.class, isInAndroidSdk = false)
    public static class Posters {
        static final Map<String, Consumer<String>> requests = new LinkedHashMap<>();
        @Implementation protected static boolean request(Context context, String page, String rejected,
                                                         Consumer<String> callback) {
            requests.put(page, callback);
            return true;
        }
    }
    @Implements(value = BunkrMediaPreview.class, isInAndroidSdk = false)
    public static class Frames {
        static Consumer<File> callback;
        static BunkrMediaPreview.Task task;
        @Implementation protected static BunkrMediaPreview.Task request(Context context,
                NativeContentItem item, Consumer<File> ready) {
            callback = ready;
            return task = new BunkrMediaPreview.Task();
        }
    }
    @Implements(value = BunkrRepository.class, isInAndroidSdk = false)
    public static class Albums {
        @Implementation protected List<BunkrRepository.CreatorArtwork> fetchCreatorArtworkPreviews(
                Context app, String page) {
            return Arrays.asList(new BunkrRepository.CreatorArtwork(ART + "expired.jpg", page),
                    new BunkrRepository.CreatorArtwork(ART + "second.jpg", page));
        }
    }
    @Implements(value = EromeRepository.class, isInAndroidSdk = false)
    public static class Erome {
        @Implementation protected List<NativeContentItem> firstPageForArtwork(Context app, String page) {
            return Arrays.asList(item("media", EROME + "#one", "https://s1.erome.com/1/Abcd1234/one.jpg"),
                    item("media", EROME + "#two", "https://s1.erome.com/1/Abcd1234/two.jpg"));
        }
    }

    private ActivityController<Activity> controller;
    private Activity host;
    private CollectionArtwork loader;
    private ScrollView scroll;
    private LinearLayout cards;
    private final Map<String, String> successes = new HashMap<>();
    private static NativeContentItem item(String kind, String page, String image) {
        return new NativeContentItem(kind, "Example", page, image, "", "", "");
    }

    @Before public void setup() {
        Posters.requests.clear();
        Frames.callback = null;
        controller = Robolectric.buildActivity(Activity.class).setup();
        host = controller.get();
        Glide.init(host, new GlideBuilder());
        scroll = new ScrollView(host);
        cards = new LinearLayout(host);
        cards.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(cards);
        host.setContentView(scroll);
        loader = new CollectionArtwork(host, scroll, successes, (page, vertical) -> {}, null);
    }

    @After public void close() {
        loader.close();
        controller.pause().stop().destroy();
        shadowOf(Looper.getMainLooper()).idle();
        Glide.tearDown();
    }

    private ImageView bind(NativeContentItem content) {
        ImageView image = new ImageView(host);
        cards.addView(image, new LinearLayout.LayoutParams(250, 750));
        loader.bind(image, content, null, null);
        return image;
    }

    private void await(BooleanSupplier ready) throws Exception {
        long until = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40));
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Collection artwork timeout. Posters " + Posters.requests.size() + ", loaded " + successes.size());
    }

    private File poster() throws Exception {
        File file = File.createTempFile("artwork", ".jpg", host.getCacheDir());
        Bitmap pixels = Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888);
        pixels.eraseColor(Color.CYAN);
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(pixels.compress(Bitmap.CompressFormat.JPEG, 90, out));
        } finally { pixels.recycle(); }
        return file;
    }

    @Test public void failedStoredPosterRecoversFromCacheBeforeRequestingMetadata() throws Exception {
        String cached = Uri.fromFile(poster()).toString();
        host.getSharedPreferences("native_thumbnail_cache", 0).edit().putString(PAGE, cached).apply();
        bind(item("media", PAGE, "file:///missing/photo.jpg"));
        await(() -> cached.equals(successes.get(PAGE)));
        assertTrue(Posters.requests.isEmpty());
        assertNull(Frames.callback);
    }

    @Test public void visibleMissingFileFallsBackFromMetadataToFrameOnlyOnce() throws Exception {
        bind(item("media", PAGE, ""));
        bind(item("media", PAGE + "hidden", ""));
        await(() -> Posters.requests.containsKey(PAGE));
        assertEquals(1, Posters.requests.size());
        Posters.requests.get(PAGE).accept("");
        await(() -> Frames.callback != null);
        Frames.callback.accept(poster());
        await(() -> successes.containsKey(PAGE));
        assertEquals(1, Posters.requests.size());
        scroll.scrollTo(0, 760);
        await(() -> Posters.requests.containsKey(PAGE + "hidden"));
    }

    @Test public void hiddenCollectionWaitsForRevealAndStopsFramesWhenClosed() throws Exception {
        host.getSharedPreferences("app_prefs", 0).edit().putBoolean(LibraryPrivacy.SETTING, true).apply();
        LibraryPrivacy curtain = LibraryPrivacy.install(host, host.findViewById(android.R.id.content), false);
        bind(item("media", PAGE, ""));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120));
        assertTrue(Posters.requests.isEmpty());
        curtain.performClick();
        await(() -> Posters.requests.containsKey(PAGE));
        Posters.requests.get(PAGE).accept("");
        await(() -> Frames.callback != null);
        loader.close();
        assertTrue(Frames.task.canceled);
    }

    @Test public void lateMetadataAfterClosingCannotStartAFrameOrUpdateTheGrid() throws Exception {
        bind(item("media", PAGE, ""));
        await(() -> Posters.requests.containsKey(PAGE));
        loader.close();
        Posters.requests.get(PAGE).accept("");
        assertNull(Frames.callback);
        assertTrue(successes.isEmpty());
    }

    @Test public void missingAndStaleAlbumCoversHaveIndependentAlternatives() throws Exception {
        assertEquals(Arrays.asList(ART + "expired.jpg", ART + "second.jpg"),
                CollectionArtwork.freshCovers(host, item("series", ALBUM, "")));
        assertEquals(Collections.singletonList(ART + "second.jpg"),
                CollectionArtwork.freshCovers(host, item("series", ALBUM, ART + "expired.jpg")));
        List<String> same = CollectionArtwork.freshCovers(host, item("media", EROME + "#two", ""));
        assertFalse(same.isEmpty());
        assertTrue(same.stream().allMatch(url -> url.endsWith("/two.jpg")));
        assertTrue(CollectionArtwork.freshCovers(host, item("media", EROME + "#deleted", "")).isEmpty());
    }

    @Test public void realCollectionRecoversAnAlbumWithoutChangingTheBookmark() throws Exception {
        MediaCollectionStore.assignAlbum(host, item("series", ALBUM, ""), Collections.emptySet(), "Example");
        String id = MediaCollectionStore.load(host).get(0).id;
        String cached = Uri.fromFile(poster()).toString();
        host.getSharedPreferences("native_thumbnail_cache", 0).edit().putString(ALBUM, cached).apply();
        ActivityController<FavoritesActivity> actual = Robolectric.buildActivity(FavoritesActivity.class,
                FavoritesActivity.collection(host, id)).setup();
        try {
            Map<String,String> results = org.robolectric.util.ReflectionHelpers.getField(
                    actual.get(), "resolvedThumbnails");
            await(() -> cached.equals(results.get(ALBUM)));
            assertEquals(1, MediaCollectionStore.items(host, id, true).size());
            assertEquals("", MediaCollectionStore.find(host, id).albums.get(ALBUM).content.imageUrl);
            assertTrue(Posters.requests.isEmpty());
        } finally { actual.pause().stop().destroy(); }
    }

    @Test public void unavailablePhotoHasAnIconAndRemainsInPlace() throws Exception {
        ImageView image = bind(item("image", "https://example.invalid/photo.jpg", ""));
        await(() -> image.getDrawable() != null);
        assertEquals(ImageView.ScaleType.CENTER, image.getScaleType());
        assertEquals(1, cards.getChildCount());
        assertTrue(successes.isEmpty());
    }
}
