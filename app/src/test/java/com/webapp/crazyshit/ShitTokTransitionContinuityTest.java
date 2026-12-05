package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.widget.FrameLayout;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static com.webapp.crazyshit.ShitTokCategoryStrip.Tab;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class ShitTokTransitionContinuityTest {
    @Test public void restoresIndexedGalleryFromDiskAndUsesPreparedFilesWithoutReordering() throws Exception {
        Context app = cacheFixtureContext();
        CreatorGallerySpec spec = creator("Creator disk fixture");
        String id = commit(app, spec);
        app.getSharedPreferences("gallery_index_queue_v1", 0).edit().putString(spec.sessionKey,
                new JSONObject().put("session", id).put("items", 2).toString()).commit();
        Map<?, ?> sessions = ReflectionHelpers.getStaticField(BunkrGallerySessionStore.class, "SESSIONS");
        sessions.remove(id);
        File prepared = PreparedGalleryThumbnails.file(app, item(2));
        Files.createDirectories(prepared.getParentFile().toPath());
        Files.write(prepared.toPath(), new byte[]{1});
        assertNull(BunkrGallerySessionStore.snapshot(id));

        var restored = ShitTokCreatorGalleryPreloader.restorePreview(app, spec);
        assertEquals(id, restored.sessionId);
        assertEquals(List.of(item(1).url, item(2).url),
                restored.tiles.stream().map(i -> i.url).toList());
        assertEquals(Map.of(item(2).url, prepared), restored.files);
        assertEquals(2, restored.pictures);
        assertNotNull(BunkrGallerySessionStore.snapshot(id));
    }

    @Test public void warmGalleryReusesTheSessionAndUncachedGalleryRemainsEmpty() throws Exception {
        Context app = cacheFixtureContext();
        CreatorGallerySpec spec = creator("Creator warm fixture");
        String id = commit(app, spec);
        var warm = ShitTokCreatorGalleryPreloader.restorePreview(app, spec);
        assertEquals(id, warm.sessionId);
        assertEquals(2, warm.tiles.size());
        assertTrue(warm.files.isEmpty());
        var missing = ShitTokCreatorGalleryPreloader.restorePreview(app, creator("Missing fixture"));
        assertEquals("", missing.sessionId);
        assertTrue(missing.tiles.isEmpty());
    }

    @Test public void staleGenerationOrDifferentClipCannotReplaceVisibleGallery() {
        assertTrue(ChaosFeedView.acceptsGalleryPreview(3, 3, "clip A", "clip A"));
        assertFalse(ChaosFeedView.acceptsGalleryPreview(4, 3, "clip A", "clip A"));
        assertFalse(ChaosFeedView.acceptsGalleryPreview(3, 3, "clip A", "clip B"));
    }

    @Test public void galleryAndCategoryGeometryAreIndependentOfParentTranslation() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout viewport = new FrameLayout(host);
        FrameLayout layer = new FrameLayout(host);
        View surface = new View(host);
        host.setContentView(viewport);
        viewport.addView(layer);
        layer.addView(surface);
        viewport.layout(16, 22, 376, 752);
        layer.layout(0, 0, 360, 680);
        surface.layout(10, 245, 350, 435);
        assertEquals(new Rect(10, 245, 350, 435),
                ShitTokTransitionSnapshotStore.relativeBounds(viewport, surface));
        viewport.setTranslationX(150f);
        assertEquals(new Rect(10, 245, 350, 435),
                ShitTokTransitionSnapshotStore.relativeBounds(viewport, surface));
    }

    @Test public void controlsFollowSettleProgressAndStayUnclickableUntilCommit() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        var strip = new ShitTokCategoryStrip(host);
        strip.driveTransitions(() -> {});
        View next = strip.findViewWithTag("shittok_following_refresh");
        View previous = strip.findViewWithTag("shittok_your_mix");
        strip.setCategoryDrag(Tab.CHAOS, Tab.FOLLOWING, .72f);
        assertEquals(View.INVISIBLE, next.getVisibility());
        strip.setCategoryDrag(Tab.CHAOS, Tab.FOLLOWING, .72f, true);
        assertTrue(next.getAlpha() > 0f && next.getAlpha() < 1f);
        assertFalse(next.isClickable());
        assertFalse(next.isFocusable());
        assertEquals(.28f, previous.getAlpha(), .01f);
        strip.setCategoryDrag(null, null, 0f);
        assertEquals(View.INVISIBLE, next.getVisibility());
        assertEquals(1f, previous.getAlpha(), 0f);
        ContentPreference.prefs(host).edit().putBoolean("immersive_motion_enabled", false).apply();
        strip.setCategoryDrag(Tab.CHAOS, Tab.FOLLOWING, .95f, true);
        assertEquals(View.INVISIBLE, next.getVisibility());
        assertEquals(1f, previous.getAlpha(), 0f);
    }

    @Test public void galleryHandoffUsesActualFeedAndGalleryFramesWithoutAHeaderMask() {
        NativeFeedBrowserActivity host = Robolectric.buildActivity(NativeFeedBrowserActivity.class).get();
        FrameLayout outgoing = new FrameLayout(host);
        outgoing.layout(0, 0, 360, 720);
        String token = ShitTokTransitionSnapshotStore.beginCapture(host, outgoing, null);
        ShitTokTransitionSnapshotStore.captureGalleryPreview(token, outgoing);
        ReflectionHelpers.setField(host, "shitTokReturnTransition", token);
        FrameLayout destination = new FrameLayout(host);
        ReflectionHelpers.callInstanceMethod(host, "installShitTokReturnSurface",
                ReflectionHelpers.ClassParameter.from(View.class, destination));
        FrameLayout transition = ReflectionHelpers.getField(host, "shitTokTransitionHost");
        View cover = ReflectionHelpers.getField(host, "creatorHandoffPreview");
        assertEquals(3, transition.getChildCount());
        assertSame(destination, transition.getChildAt(1));
        assertTrue(cover.getElevation() > destination.getElevation());
        ReflectionHelpers.callInstanceMethod(host, "clearCreatorHandoffPreview");
        assertEquals(2, transition.getChildCount());
        ShitTokTransitionSnapshotStore.remove(token);
        ((java.util.concurrent.ExecutorService) ReflectionHelpers.getField(host, "io")).shutdownNow();
    }

    @Test public void galleryReturnWaitsForTheFittedAspectInAnyOrientation() {
        assertTrue(ChaosFeedView.galleryFrameFits(new Rect(0, 0, 360, 640), 9f / 16));
        assertTrue(ChaosFeedView.galleryFrameFits(new Rect(0, 219, 360, 421), 16f / 9));
        assertTrue(ChaosFeedView.galleryFrameFits(new Rect(0, 140, 360, 500), 1f));
        assertFalse(ChaosFeedView.galleryFrameFits(new Rect(0, 0, 360, 640), 16f / 9));
        assertFalse(ChaosFeedView.galleryFrameFits(new Rect(), 1f));
        assertTrue(ChaosFeedView.galleryBoundsMatch(new Rect(0, 219, 360, 421), new Rect(0, 220, 360, 422)));
        assertFalse(ChaosFeedView.galleryBoundsMatch(new Rect(0, 219, 360, 421), new Rect(0, 230, 360, 432)));
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void preparedThumbnailsAreDecodedBeforeBindingAndSharedOnlyWithTheirSession() throws Exception {
        Context app = cacheFixtureContext();
        CreatorGallerySpec spec = creator("Decoded cached gallery fixture");
        String session = commit(app, spec);
        File file = PreparedGalleryThumbnails.file(app, item(1));
        Files.createDirectories(file.getParentFile().toPath());
        android.graphics.Bitmap thumbnail = android.graphics.Bitmap.createBitmap(120, 80,
                android.graphics.Bitmap.Config.ARGB_8888);
        try (java.io.OutputStream output = Files.newOutputStream(file.toPath())) {
            assertTrue(thumbnail.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, output));
        }
        var prepared = ShitTokCreatorGalleryPreloader.restorePreview(app, spec);
        assertEquals(1, prepared.artwork.size());
        assertEquals(120, prepared.artwork.get(item(1).url).getWidth());
        assertEquals(item(1).url, prepared.banner.url);
        assertEquals(2, prepared.tiles.size());

        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        View source = new View(host);
        source.layout(0, 0, 360, 640);
        String token = ShitTokTransitionSnapshotStore.beginCapture(host, source, null);
        ShitTokTransitionSnapshotStore.keepGalleryArtwork(token, prepared);
        assertSame(prepared, ShitTokTransitionSnapshotStore.galleryArtwork(token, session));
        android.widget.ImageView banner = new android.widget.ImageView(host);
        CreatorGalleryHero hero = new CreatorGalleryHero(banner, new android.widget.ImageView(host));
        hero.seed(prepared.artwork.get(item(1).url), prepared.banner);
        hero.active(true);
        hero.items(List.of(item(2)), false);
        assertSame(prepared.artwork.get(item(1).url),
                ((android.graphics.drawable.BitmapDrawable) banner.getDrawable()).getBitmap());
        assertNull(ReflectionHelpers.getField(hero, "pending"));
        hero.close();
        assertNull(ShitTokTransitionSnapshotStore.galleryArtwork(token, "other-session"));
        ShitTokTransitionSnapshotStore.remove(token);
        assertNull(ShitTokTransitionSnapshotStore.galleryArtwork(token, session));
    }

    @Test public void fastSettleFinishesSoonerAndNoDistanceCompletesImmediately() {
        assertTrue(ShitTokHorizontalSwipe.settleDuration(240, 5300, 2)
                < ShitTokHorizontalSwipe.settleDuration(240, 100, 2));
        assertEquals(0L, ShitTokHorizontalSwipe.settleDuration(0, 0, 2));
    }

    private Context cacheFixtureContext() {
        return new android.content.ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public Context getApplicationContext() { return this; }

            @Override public File getNoBackupFilesDir() {
                return new File(super.getNoBackupFilesDir().getPath()) {
                    @Override public long getUsableSpace() { return 2 * SmartCacheStorage.RESERVE; }
                };
            }
        };
    }

    private String commit(Context app, CreatorGallerySpec spec) throws Exception {
        String id = BunkrGallerySessionStore.createCreator(spec.item.title, "", spec.sessionKey);
        BunkrGallerySessionStore.recordCreatorBatch(app, id, List.of(item(1), item(2)),
                true, new JSONObject().put("query", spec.sessionKey));
        assertTrue(BunkrGallerySessionStore.persistForIndex(app, id));
        return id;
    }

    private CreatorGallerySpec creator(String title) {
        return CreatorGallerySpec.from(new NativeContentItem(NativeContentItem.KIND_CREATOR,
                title, "", "", "", "", "", "", title));
    }

    private NativeContentItem item(int index) {
        return new NativeContentItem(NativeContentItem.KIND_IMAGE, "Fixture",
                "https://example.invalid/photo/" + index, "", "", "", "", "");
    }
}
