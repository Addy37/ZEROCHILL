package com.webapp.crazyshit;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class OnlyFapPortraitRecoveryTest {
    private static final NativeContentItem FIRST = creator("fixture-first");
    private static final NativeContentItem SECOND = creator("fixture-second");

    private static NativeContentItem creator(String slug) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, "Same title",
                "https://fapello.com/" + slug + "/", "", "", "", "", "", "same title");
    }

    private static OnlyFapPortraitRecovery.Demand demand(NativeContentItem creator, boolean visible) {
        return new OnlyFapPortraitRecovery.Demand(creator, visible);
    }

    private static final class Fixture {
        final ArrayDeque<Runnable> jobs = new ArrayDeque<>();
        final ArrayDeque<Runnable> main = new ArrayDeque<>();
        final List<String> requests = new ArrayList<>();
        final List<String> delivered = new ArrayList<>();
        final File file = new File("verified-cover.jpg");
        long time = 1;
        boolean connected = true;
        boolean succeeds;
        final OnlyFapPortraitRecovery recovery = new OnlyFapPortraitRecovery(
                jobs::add, main::add, () -> time, () -> connected, (creator, online) -> {
                    requests.add(CreatorAvatarFallback.homeProfile(creator) + ":" + online);
                    return succeeds ? file : null;
                }, (profile, found) -> delivered.add(profile));

        void drain() {
            while (!jobs.isEmpty() || !main.isEmpty()) {
                if (!jobs.isEmpty()) jobs.remove().run();
                if (!main.isEmpty()) main.remove().run();
            }
        }
    }

    @Test public void duplicateCardsUseOneRequestAndReuseOneVerifiedResult() {
        Fixture f = new Fixture();
        f.succeeds = true;
        f.recovery.prioritize(List.of(demand(FIRST, true), demand(FIRST, true), demand(FIRST, false)));
        assertEquals(1, f.jobs.size());
        f.drain();
        assertEquals(List.of("fapello.com/fixture-first:true"), f.requests);
        assertSame(f.file, f.recovery.ready(FIRST));
        assertNull(f.recovery.ready(SECOND));

        f.recovery.stop();
        f.recovery.refreshLocal();
        f.recovery.prioritize(List.of(demand(FIRST, true)));
        f.drain();
        assertEquals(1, f.requests.size());
        assertEquals(List.of("fapello.com/fixture-first"), f.delivered);
    }

    @Test public void scrollingDropsQueuedRecoveryAndAnOldResultCannotReachTheNewCard() {
        Fixture f = new Fixture();
        f.succeeds = true;
        f.recovery.prioritize(List.of(demand(FIRST, true), demand(creator("obsolete"), false)));
        f.jobs.remove().run();
        f.recovery.stop();
        f.recovery.prioritize(List.of(demand(SECOND, true)));
        f.drain();
        assertEquals(List.of("fapello.com/fixture-first:true", "fapello.com/fixture-second:true"), f.requests);
        assertEquals(List.of("fapello.com/fixture-second"), f.delivered);
        assertSame(f.file, f.recovery.ready(FIRST));
    }

    @Test public void galleryReturnAllowsLocalRecoveryDuringNetworkCooldown() {
        Fixture f = new Fixture();
        f.recovery.prioritize(List.of(demand(FIRST, false)));
        f.drain();
        f.recovery.prioritize(List.of(demand(FIRST, true)));
        f.drain();
        f.recovery.prioritize(List.of(demand(FIRST, true)));
        f.drain();
        assertEquals(List.of("fapello.com/fixture-first:false", "fapello.com/fixture-first:true"), f.requests);

        f.succeeds = true;
        f.recovery.refreshLocal();
        f.recovery.prioritize(List.of(demand(FIRST, true)));
        f.drain();
        assertEquals(3, f.requests.size());
        assertEquals("fapello.com/fixture-first:false", f.requests.get(2));
        assertSame(f.file, f.recovery.ready(FIRST));
    }

    @Test public void disconnectedRecoveryStaysLocalAndPrimaryRetryIsBounded() {
        Fixture f = new Fixture();
        f.connected = false;
        f.recovery.prioritize(List.of(demand(FIRST, true)));
        f.drain();
        assertEquals(List.of("fapello.com/fixture-first:false"), f.requests);
        f.recovery.primaryFailed("first");
        assertTrue(f.recovery.primaryCoolingDown("first"));
        assertFalse(f.recovery.primaryCoolingDown("second"));
        f.time += 120_000L;
        f.connected = true;
        f.recovery.prioritize(List.of(demand(FIRST, true)));
        f.drain();
        assertEquals(2, f.requests.size());
        assertEquals("fapello.com/fixture-first:true", f.requests.get(1));
        assertFalse(f.recovery.primaryCoolingDown("first"));
    }

    @Test public void offlineCheckDoesNotSpendProviderCooldownAndRechecksAreBounded() {
        Fixture f = new Fixture();
        List<Long> wakeups = new ArrayList<>();
        f.recovery.onRecheck(wakeups::add);
        f.connected = false;
        for (int i = 0; i < 4; i++) {
            f.recovery.prioritize(List.of(demand(FIRST, true)));
            f.drain();
            if (i < 3) f.time += wakeups.get(i);
        }
        assertEquals(List.of(5_000L, 15_000L, 45_000L), wakeups);
        f.connected = true;
        f.time += 45_000L;
        f.recovery.prioritize(List.of(demand(FIRST, true)));
        f.drain();
        assertEquals("fapello.com/fixture-first:true", f.requests.get(f.requests.size() - 1));
    }

    @Test public void transientPrimaryGetsOneRetryButRateLimitDoesNot() {
        Fixture f = new Fixture();
        List<Long> wakeups = new ArrayList<>();
        f.recovery.onRecheck(wakeups::add);
        f.recovery.primaryFailed("timeout", new com.bumptech.glide.load.engine.GlideException(
                "fixture", new java.net.SocketTimeoutException()));
        f.recovery.primaryFailed("limited", new com.bumptech.glide.load.engine.GlideException(
                "fixture", new com.bumptech.glide.load.HttpException(429)));
        assertFalse(f.recovery.takePrimaryRetry("timeout"));
        assertEquals(List.of(15_000L), wakeups);
        f.time += 15_000L;
        assertTrue(f.recovery.takePrimaryRetry("timeout"));
        assertFalse(f.recovery.takePrimaryRetry("timeout"));
        assertFalse(f.recovery.takePrimaryRetry("limited"));
        assertTrue(f.recovery.primaryCoolingDown("limited"));
    }

    @Test public void havenGalleryOriginalUsesOnlyItsOwnReducedPreview() {
        String profile = "https://cum.st/creators/onlyfans/100";
        String url = "https://cdn.cum.st/media/fixture-123/original.jpg";
        NativeContentItem image = new NativeContentItem(NativeContentItem.KIND_IMAGE,
                "Photo", url, url, "", profile, "");
        assertEquals("https://img.cum.st/thumbnail/fixture-123/preview.webp",
                CreatorAvatarFallback.homeGalleryThumbnail(image, true));
        NativeContentItem unsupported = new NativeContentItem(NativeContentItem.KIND_IMAGE,
                "Photo", "https://example.invalid/other.jpg", url, "", profile, "");
        assertEquals("", CreatorAvatarFallback.homeGalleryThumbnail(unsupported, true));
    }

    @Test public void onlyVerifiedReducedGalleryRenditionsCanBeDownloaded() {
        String profile = CreatorAvatarFallback.homeProfile(FIRST);
        NativeContentItem photo = media(FIRST.url, "https://fapello.com/content/photo_300px.jpg");
        NativeContentItem sameNameDifferentProfile = media(SECOND.url, photo.imageUrl);
        NativeContentItem full = media(FIRST.url, "https://fapello.com/content/photo.jpg");
        assertTrue(CreatorAvatarFallback.ownedHomeGalleryMedia(profile, photo));
        assertFalse(CreatorAvatarFallback.ownedHomeGalleryMedia(profile, sameNameDifferentProfile));
        assertTrue(CreatorAvatarFallback.homePreviewUrl(photo));
        assertFalse(CreatorAvatarFallback.homePreviewUrl(full));
        assertFalse(CreatorAvatarFallback.homePortraitUrl(""));
        assertFalse(CreatorAvatarFallback.homePortraitUrl("https://fapello.com/data/avatars/default/user.png"));
        assertTrue(CreatorAvatarFallback.homePortraitUrl("https://pawchive.pw/icons/patreon/123"));
    }

    @Test public void justVisitedGallerySuppliesSmallPersistentArtworkWithoutNetwork() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        NativeContentItem photo = media(FIRST.url, "");
        File thumbnail = PreparedGalleryThumbnails.file(app, photo);
        assertTrue(thumbnail.getParentFile().isDirectory() || thumbnail.getParentFile().mkdirs());
        Bitmap tile = Bitmap.createBitmap(100, 140, Bitmap.Config.ARGB_8888);
        tile.eraseColor(Color.CYAN);
        try (FileOutputStream bytes = new FileOutputStream(thumbnail)) {
            assertTrue(tile.compress(Bitmap.CompressFormat.JPEG, 90, bytes));
        }
        String key = "previous-exact-profile-session";
        JSONObject task = new JSONObject().put("key", key).put("profile", FIRST.url);
        String sessionKey = CreatorGallerySpec.from(FIRST).sessionKey;
        assertNotEquals(sessionKey, key);
        String session = BunkrGallerySessionStore.createCreator(FIRST.title, FIRST.url, key);
        task.put("session", session);
        GalleryIndexWorker.preferences(app).edit().putString(key, task.toString()).apply();
        // Misses in Glide must not consume the three remote attempts before a prepared tile.
        List<NativeContentItem> gallery = new ArrayList<>();
        for (int i = 2; i <= 4; i++) {
            gallery.add(new NativeContentItem(NativeContentItem.KIND_IMAGE, "Not cached",
                    FIRST.url + i + "/", "https://fapello.com/content/" + i + "_300px.jpg", "", FIRST.url, ""));
        }
        gallery.add(photo);
        BunkrGallerySessionStore.recordCreatorBatch(app, session, gallery,
                true, new JSONObject().put("query", key));

        // FutureTarget keeps bitmap decode off this test's looper, just as in production.
        File cover = java.util.concurrent.CompletableFuture.supplyAsync(() -> resolve(app, FIRST)).get();
        assertNotNull(cover);
        assertTrue(cover.isFile());
        assertTrue(thumbnail.delete());
        assertEquals(cover, resolve(app, FIRST));
        assertNull(resolve(app, SECOND));
        JSONObject retained = GalleryIndexWorker.record(app, key);
        assertEquals(session, retained.getString("session"));
        assertEquals(FIRST.url, retained.getString("profile"));
    }

    @Test public void localSharedCoverIsReusedOnlyForExactProfile() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        NativeContentItem selected = creator("shared-cover-fixture-1");
        NativeContentItem neighbor = creator("shared-cover-fixture-2");
        File shared = CreatorAvatarFallback.favoriteCoverFile(app,
                CreatorAvatarFallback.favoriteSessionKeys(CreatorGallerySpec.from(selected)));
        writeFixtureCover(shared);
        assertEquals(shared, CreatorAvatarFallback.cachedHomeSharedCover(app, selected));
        assertEquals(shared, resolve(app, selected));
        assertNull(CreatorAvatarFallback.cachedHomeSharedCover(app, neighbor));
    }

    @Test public void localSharedCoverCanFollowExactSavedMetadataRevision() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        NativeContentItem selected = creator("shared-cover-metadata-fixture");
        NativeContentItem saved = selected.withCreatorIdentity(
                List.of("verified-fixture-alias"), List.of(selected.url));
        CreatorCatalog.remember(app, List.of(saved));
        File shared = CreatorAvatarFallback.favoriteCoverFile(app,
                CreatorAvatarFallback.favoriteSessionKeys(CreatorGallerySpec.from(saved)));
        File direct = CreatorAvatarFallback.favoriteCoverFile(app,
                CreatorAvatarFallback.favoriteSessionKeys(CreatorGallerySpec.from(selected)));
        assertNotEquals(direct, shared);
        writeFixtureCover(shared);
        assertEquals(shared, CreatorAvatarFallback.cachedHomeSharedCover(app, selected));
        assertEquals(shared, resolve(app, selected));
        assertTrue(shared.delete());
        assertNull(CreatorAvatarFallback.cachedHomeSharedCover(app, selected));
    }

    private static void writeFixtureCover(File file) throws Exception {
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        Bitmap tile = Bitmap.createBitmap(100, 140, Bitmap.Config.ARGB_8888);
        tile.eraseColor(Color.CYAN);
        try (FileOutputStream bytes = new FileOutputStream(file)) {
            assertTrue(tile.compress(Bitmap.CompressFormat.JPEG, 90, bytes));
        } finally {
            tile.recycle();
        }
    }

    private static File resolve(Application app, NativeContentItem item) {
        try {
            return CreatorAvatarFallback.resolveHomePortrait(app, item, false);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new AssertionError(stopped);
        }
    }

    private static NativeContentItem media(String owner, String thumbnail) {
        return new NativeContentItem(NativeContentItem.KIND_IMAGE, "Photo",
                "https://fapello.com/fixture-first/1/", thumbnail, "", owner, "");
    }
}
