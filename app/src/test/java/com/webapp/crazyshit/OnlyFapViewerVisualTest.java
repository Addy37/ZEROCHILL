package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.media3.common.Player;
import com.bumptech.glide.Glide;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h780dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class OnlyFapViewerVisualTest {
    private int hides, lookups, jumps, selected;
    private final OnlyFapViewerChrome.Actions actions = new OnlyFapViewerChrome.Actions() {
        public void close() { }
        public void favorite() { }
        public void playback() { }
        public void fullscreen() { }
        public boolean canMinimize() { return true; }
        public void more(View anchor) { }
        public void hide() { hides++; }
    };

    private NativeContentItem item(int index) {
        return new NativeContentItem(index % 2 == 0 ? NativeContentItem.KIND_IMAGE : NativeContentItem.KIND_MEDIA,
                "After the rain", "https://gallery.fixture/art-" + index, "", "", "", "", "");
    }

    private View find(View view, String description) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (description.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), description);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void assertActionsFit(OnlyFapViewerChrome chrome, String fullscreen) {
        for (String action : new String[]{"Close viewer", "Unfavorite media", "Play video", fullscreen,
                "More options", "Minimize to Live Dock", "Show filmstrip, 2 of 10000"}) {
            View target = find(chrome, action);
            assertTrue(action, target.getWidth() >= 48 && target.getHeight() >= 48);
            assertTrue(action, target.getRight() <= ((View) target.getParent()).getWidth());
        }
    }

    private Player player() {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class[]{Player.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getDuration": return 165000L;
                case "getCurrentPosition": return 64000L;
                case "isCommandAvailable": return true;
                case "getPlaybackState": return Player.STATE_READY;
            }
            if (method.getReturnType() == boolean.class) return false;
            return null;
        });
    }

    private static void capture(View root, String name, int width, int height) throws Exception {
        render(root, width, height);
        root.getViewTreeObserver().dispatchOnPreDraw();
        ZeroChillPublicProfileUiTest.capture(root, name, width, height);
    }

    private static void render(View root, int width, int height) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    @Test public void cachedFilmstripIsLazyDismissibleAndNavigatesWithoutReopeningTheGallery() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            AppearanceTheme.setAccent(host, AppearanceTheme.Accent.PURPLE);
            FrameLayout root = new FrameLayout(host);
            ImageView media = new ImageView(host);
            media.setScaleType(ImageView.ScaleType.CENTER_CROP);
            media.setImageBitmap(ShowsPosterGalleryTest.artwork(1, true));
            root.addView(media, new FrameLayout.LayoutParams(-1, -1));
            OnlyFapViewerChrome chrome = new OnlyFapViewerChrome(host, actions);
            root.addView(chrome, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
            host.setContentView(root);
            chrome.setFilmstrip(this::item, index -> { jumps++; selected = index; },
                    task -> { lookups++; task.run(); });
            for (int i = 0; i < 10; i++) {
                File file = PreparedGalleryThumbnails.file(host, item(i));
                assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
                try (FileOutputStream out = new FileOutputStream(file)) {
                    assertTrue(ShowsPosterGalleryTest.artwork(i % 6, true).compress(Bitmap.CompressFormat.JPEG, 90, out));
                }
            }
            chrome.updateMedia(item(1).url, "Sunset from the west trail", 2, 10000, true);
            chrome.updateOrientation(true, false);
            chrome.updatePlayer(player());
            chrome.updateFavorite(true);
            capture(root, "onlyfap-viewer-video.png", 320, 696);
            assertTrue(find(chrome, "Fullscreen").getWidth() >= 48);
            assertTrue(find(chrome, "Show filmstrip, 2 of 10000").getWidth() >= 48);
            media.setImageBitmap(ShowsPosterGalleryTest.artwork(2, false));
            chrome.updateOrientation(true, true);
            capture(root, "onlyfap-viewer-landscape.png", 760, 360);
            assertActionsFit(chrome, "Exit fullscreen");
            capture(root, "onlyfap-viewer-compact-landscape.png", 480, 320);
            assertActionsFit(chrome, "Exit fullscreen");
            chrome.updateOrientation(true, false);
            render(root, 320, 696);
            assertActionsFit(chrome, "Fullscreen");
            chrome.updateOrientation(false, false);
            chrome.updatePlayer(null);
            chrome.updateMedia(item(2).url, "Mountain air", 3, 10000, false);
            chrome.artworkReady();
            media.setImageBitmap(ShowsPosterGalleryTest.artwork(2, true));
            capture(root, "onlyfap-viewer-photo.png", 360, 780);
            assertNull(find(chrome, "Minimize to Live Dock"));
            assertEquals(0, lookups);
            assertTrue(find(chrome, "Show filmstrip, 3 of 10000").performClick());
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            OnlyFapFilmstrip strip = (OnlyFapFilmstrip) find(chrome, "Gallery filmstrip");
            do {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                render(root, 360, 780);
                int visible = 0, ready = 0;
                for (int i = 0; i < strip.getChildCount(); i++) {
                    ViewGroup cell = (ViewGroup) strip.getChildAt(i);
                    ImageView thumbnail = (ImageView) cell.getChildAt(0);
                    // RecyclerView can attach an extra cell wholly inside the clipped gutter.
                    if (cell.getLeft() >= strip.getWidth() - strip.getPaddingRight()
                            || cell.getRight() <= strip.getPaddingLeft()) {
                        assertNull(thumbnail.getDrawable());
                        continue;
                    }
                    visible++;
                    if (thumbnail.getDrawable() != null) ready++;
                }
                if (visible > 0 && ready == visible) break;
                if (System.nanoTime() >= deadline) fail("Cached thumbnails did not render");
                Thread.sleep(5);
            } while (true);
            capture(root, "onlyfap-viewer-strip.png", 360, 780);
            assertTrue(lookups > 0 && lookups < 20);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(4, TimeUnit.SECONDS);
            assertEquals(0, hides);
            assertTrue(find(chrome, "Photo 3 of 10000").isSelected());
            assertTrue(find(chrome, "Video 4 of 10000").performClick());
            assertEquals(1, jumps);
            assertEquals(3, selected);
            assertNull(strip.getAdapter());
            assertFalse(chrome.collapseFilmstrip());
            chrome.updateMedia(item(3).url, "After the rain", 4, 10000, true);
            assertTrue(find(chrome, "Show filmstrip, 4 of 10000").performClick());
            assertTrue(chrome.collapseFilmstrip());
            assertEquals(1, jumps);
            chrome.updateMedia(item(0).url, "Album", 1, 1, false);
            assertNull(find(chrome, "Show filmstrip, 1 of 1"));
            chrome.dispose();
        } finally {
            Glide.tearDown();
        }
    }
}
