package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.ImageView;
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
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Exercise real profile binding, scrolling and Glide, with only the provider calls offline. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h640dp-mdpi",
        shadows = {ProfileGridArtworkTest.Posters.class, ProfileGridArtworkTest.Frames.class})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ProfileGridArtworkTest {
    @Implements(value = BunkrArtworkResolver.class, isInAndroidSdk = false)
    public static class Posters {
        static final List<Consumer<String>> results = new ArrayList<>();
        @Implementation protected static boolean request(Context context, String page, String rejected,
                                                        Consumer<String> callback) {
            results.add(callback);
            return true;
        }
    }

    @Implements(value = BunkrMediaPreview.class, isInAndroidSdk = false)
    public static class Frames {
        static final List<Consumer<File>> results = new ArrayList<>();
        static BunkrMediaPreview.Task task;
        @Implementation protected static BunkrMediaPreview.Task request(Context context, NativeContentItem item,
                                                                       Consumer<File> ready) {
            results.add(ready);
            return task = new BunkrMediaPreview.Task();
        }
    }

    private ActivityController<Activity> controller;
    private Activity activity;
    private ProfileGrid grid;
    private ScrollView scroll;
    private ProfileContent.Tile tile;

    @Before public void setUp() {
        Posters.results.clear();
        Frames.results.clear();
        controller = Robolectric.buildActivity(Activity.class).setup();
        activity = controller.get();
        Glide.init(activity, new GlideBuilder());
        grid = new ProfileGrid(activity, false, new ProfileGrid.RepairBudget());
        scroll = new ScrollView(activity);
        scroll.addView(grid);
        grid.setViewport(scroll);
        activity.setContentView(scroll);
        tile = new ProfileContent.Tile("one", "Video");
        tile.media = new NativeContentItem(NativeContentItem.KIND_MEDIA, tile.title,
                "https://bunkr.cr/f/profile-test", "", "", "", "");
    }

    @After public void tearDown() {
        grid.close();
        controller.pause().stop().destroy();
        shadowOf(Looper.getMainLooper()).idle();
        Glide.tearDown();
    }

    @Test public void cachedGalleryFrameAppearsWithoutProviderTraffic() throws Exception {
        BunkrMediaPreview.writePreview(activity, tile.media, bitmap(), null);
        show(List.of(tile));
        await(this::hasPoster);
        assertTrue(Posters.results.isEmpty());
        assertTrue(Frames.results.isEmpty());
    }

    @Test public void repairedPosterWhileInactiveIsAppliedOnReturn() throws Exception {
        show(List.of(tile));
        await(() -> Posters.results.size() == 1);
        grid.setActive(false);
        Posters.results.get(0).accept(Uri.fromFile(poster()).toString());
        tick();
        assertFalse(hasPoster());
        grid.setActive(true);
        await(this::hasPoster);
        assertEquals(1, Posters.results.size());
        assertTrue(Frames.results.isEmpty());
    }

    @Test public void missingMetadataSharesExtractionAndCancelsBeforePlayback() throws Exception {
        show(List.of(tile, tile));
        await(() -> Posters.results.size() == 1);
        Posters.results.get(0).accept("");
        await(() -> Frames.results.size() == 1);
        BunkrMediaPreview.Task first = Frames.task;
        grid.setActive(false);
        assertTrue(first.canceled);
        grid.setActive(true);
        await(() -> Frames.results.size() == 2);
        Frames.results.get(0).accept(null); // A stale completion must not finish the resumed request.
        Frames.results.get(1).accept(poster());
        await(() -> hasPoster() && hasPoster(1));
        assertEquals(1, Posters.results.size());
        assertEquals(2, Frames.results.size());
    }

    @Test public void recycledRowIgnoresLatePosterAndReusesItWhenScrolledBack() throws Exception {
        List<ProfileContent.Tile> tiles = new ArrayList<>();
        tiles.add(tile);
        for (int i = 1; i < 50; i++) tiles.add(new ProfileContent.Tile("other" + i, "Other"));
        show(tiles);
        await(() -> Posters.results.size() == 1);
        scroll.scrollTo(0, 1300);
        grid.onViewportChanged();
        Posters.results.get(0).accept(Uri.fromFile(poster()).toString());
        tick();
        assertFalse(hasPoster());
        scroll.scrollTo(0, 0);
        grid.onViewportChanged();
        await(this::hasPoster);
        assertEquals(1, Posters.results.size());
        assertTrue(Frames.results.isEmpty());
    }

    private void show(List<ProfileContent.Tile> tiles) {
        grid.build(tiles, ignored -> {});
        grid.setActive(true);
        tick();
    }

    private Bitmap bitmap() {
        Bitmap bitmap = Bitmap.createBitmap(96, 128, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.CYAN);
        return bitmap;
    }

    private File poster() throws Exception {
        File file = File.createTempFile("profile-", ".jpg", activity.getCacheDir());
        Bitmap bitmap = bitmap();
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out));
        } finally { bitmap.recycle(); }
        return file;
    }

    private boolean hasPoster() { return hasPoster(0); }
    private boolean hasPoster(int column) {
        ViewGroup row = (ViewGroup) grid.getChildAt(0);
        ViewGroup cell = (ViewGroup) row.getChildAt(column);
        ImageView image = (ImageView) ((ViewGroup) cell.getChildAt(0)).getChildAt(0);
        return image.getScaleType() == ImageView.ScaleType.CENTER_CROP && image.getDrawable() instanceof BitmapDrawable;
    }

    private void tick() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40));
    }

    private void await(BooleanSupplier ready) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(6).toNanos();
        do {
            tick();
            if (ready.getAsBoolean()) return;
            Thread.sleep(5);
        } while (System.nanoTime() < deadline);
        fail("Profile artwork timed out. Metadata requests " + Posters.results.size()
                + ", frame requests " + Frames.results.size());
    }
}
