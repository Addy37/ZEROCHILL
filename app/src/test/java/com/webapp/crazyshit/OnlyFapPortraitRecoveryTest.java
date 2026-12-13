package com.webapp.crazyshit;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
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
        String key = CreatorGallerySpec.from(FIRST).sessionKey;
        String session = BunkrGallerySessionStore.createCreator(FIRST.title, FIRST.url, key);
        BunkrGallerySessionStore.recordCreatorBatch(app, session, Collections.singletonList(photo),
                true, new JSONObject().put("query", key));

        // FutureTarget keeps bitmap decode off this test's looper, just as in production.
        File cover = java.util.concurrent.CompletableFuture.supplyAsync(() -> resolve(app, FIRST)).get();
        assertNotNull(cover);
        assertTrue(cover.isFile());
        assertTrue(thumbnail.delete());
        assertEquals(cover, resolve(app, FIRST));
        assertNull(resolve(app, SECOND));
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
