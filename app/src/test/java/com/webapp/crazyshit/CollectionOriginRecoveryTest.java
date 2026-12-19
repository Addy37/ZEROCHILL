package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class CollectionOriginRecoveryTest {
    private static final String WEEK = "https://fapello.com/video/week/12345/";
    private static final String PROFILE = "https://fapello.com/fixture-creator-2/";
    private static final String FILE = "https://bunkr.cr/f/legacy-fixture";
    private static final String ALBUM = "https://bunkr.cr/a/ActualAlbum";
    private final Context app = RuntimeEnvironment.getApplication();

    @Test public void legacySaveCanUseTheSocialStoresHashedRecordAndKeepItAfterEviction() throws Exception {
        FavoriteStore.Item saved = sparse(WEEK, "");
        FavoriteStore.setMediaFavorite(app, OnlyFapVideoMetadata.basic(saved.title, WEEK, ""), true);
        SocialContentContextStore.remember(app, new NativeContentItem(NativeContentItem.KIND_MEDIA,
                "Saved video", WEEK, "", "", "Fixture Creator", "", "OnlyFap", PROFILE));
        assertFalse(SocialContentContextStore.knownVideos(app, "").containsKey(WEEK));
        CollectionOrigin.Result result = visible(new CollectionOriginRecovery(app), saved);
        assertEquals(PROFILE, result.creator().url());
        assertEquals("Fixture Creator · Gallery", CollectionOriginActions.description(saved, result));
        app.getSharedPreferences(SocialContentContextStore.PREFS, 0).edit().clear().commit();
        assertEquals(PROFILE, visible(new CollectionOriginRecovery(app), saved).creator().url());
        assertTrue(FavoriteStore.mediaFavorites(app).get(0).content.creatorProfileUrls.isEmpty());
    }

    @Test public void olderDownloadsWithoutAnEncodedItemCanIdentifyAPostButNeverStoreDeliveryTokens() throws Exception {
        String asset = "https://video.fapello.com/content/f/c/fixture-creator-2/fixture-creator-2_12345.mp4?secret=fixture";
        download(1, WEEK, asset, null);
        assertTrue(VideoDownloadStore.savedContent(app).isEmpty());
        CollectionOrigin.Result result = visible(new CollectionOriginRecovery(app), sparse(WEEK, ""));
        assertEquals(PROFILE, result.creator().url());
        assertFalse(MediaCollectionStore.originCache(app).getAll().toString().contains("secret=fixture"));
    }

    @Test public void aliasMatchSurvivesSparseFavoriteAndCompetingProfilesDoNotWinByOrder() throws Exception {
        FavoriteStore.setMediaFavorite(app, OnlyFapVideoMetadata.basic("Saved video", FILE, ""), true);
        String mirror = "https://bunkr.fi/v/legacy-fixture";
        download(1, mirror, "", OnlyFapVideoMetadata.basic("Mirror file", mirror, "")
                .withOriginCreatorProfile(PROFILE).withSourceMedia("", ALBUM));
        CollectionOrigin.Result single = new CollectionOriginLibrary(app, "").find(FILE);
        assertEquals(PROFILE, single.creator().url());
        assertEquals(ALBUM, single.album().url());
        download(2, FILE, "", OnlyFapVideoMetadata.basic("Saved video", FILE, "")
                .withOriginCreatorProfile("https://fapello.com/different-creator/"));
        CollectionOrigin.Result conflict = new CollectionOriginLibrary(app, "").find(FILE);
        assertFalse(conflict.creator().present());
        assertTrue(conflict.ambiguous());
        assertEquals(ALBUM, conflict.album().url());
    }

    @Test public void matchingCachedGalleryRefreshesTheCardAndPersistsEvenWithoutAProfileHint() throws Exception {
        String query = "Legacy Gallery";
        CreatorGallerySpec gallery = CreatorGallerySpec.from(new NativeContentItem(NativeContentItem.KIND_CREATOR,
                query, "", "", "", "", "", "", query));
        NativeContentItem clip = OnlyFapVideoMetadata.basic("Saved video", FILE, "").withSourceMedia("", ALBUM);
        JSONObject data = new JSONObject().put("query", gallery.sessionKey)
                .put("cursor", new JSONObject().put("query", query))
                .put("items", new JSONArray().put(ContentItemCodec.encode(clip)));
        String id = ScreenSnapshotStore.newId();
        assertTrue(ScreenSnapshotStore.saveChecked(app, id, data));
        FavoriteStore.Item old = sparse(FILE, "");
        CollectionOriginRecovery recovery = new CollectionOriginRecovery(app);
        AtomicReference<CollectionOrigin.Result> match = new AtomicReference<>();
        recovery.bind(List.of(old), () -> recovery.visible(old, match::set));
        visible(recovery, old);
        CollectionOrigin.Result result = await(match);
        assertEquals(ALBUM, result.album().url());
        assertEquals(gallery.sessionKey, result.creator().gallery().sessionKey);
        assertEquals("Legacy Gallery · Album", CollectionOriginActions.description(old, result));
        assertEquals(gallery.sessionKey, visible(new CollectionOriginRecovery(app), old).creator().gallery().sessionKey);
        recovery.close();
    }

    @Test public void unverifiedQueryIsLabelledAsSearchAndNeverShownAsACreator() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        FavoriteStore.Item old = sparse(FILE, "Stored Query");
        CollectionOrigin.Result origin = CollectionOrigin.saved(old);
        assertEquals("Gallery search · Stored Query", CollectionOriginActions.description(old, origin));
        List<VideoActionSheet.Action> actions = CollectionOriginActions.actions(host, null, old, origin);
        assertEquals("Reopen Gallery Search", actions.get(0).title);
        assertEquals("Open Original Source", actions.get(1).title);
        assertEquals("", CollectionOriginActions.savedQuery(sparse(FILE, "creator-gallery:v3:opaque")));
        assertEquals("", CollectionOriginActions.savedQuery(sparse(FILE, "https://example.invalid")));
        FavoriteStore.Item item = sparse(FILE, "");
        assertEquals("Origin unknown", CollectionOriginActions.description(item, origin));
        assertEquals("Bunkr · No verified creator or album", CollectionOriginActions.status(item, origin, false));
    }

    private void download(int id, String page, String asset, NativeContentItem item) throws Exception {
        JSONObject row = new JSONObject().put("id", id).put("page", page).put("media", asset);
        if (item != null) row.put("content", ContentItemCodec.encode(item));
        app.getSharedPreferences("native_video_downloads", 0).edit().putString("entry_" + id, row.toString()).commit();
    }

    private static FavoriteStore.Item sparse(String url, String key) {
        return new FavoriteStore.Item("Saved video", url, 1, null, true, false, key);
    }

    private static CollectionOrigin.Result visible(CollectionOriginRecovery recovery, FavoriteStore.Item item)
            throws Exception {
        AtomicReference<CollectionOrigin.Result> result = new AtomicReference<>();
        assertTrue(recovery.visible(item, result::set));
        return await(result);
    }

    private static CollectionOrigin.Result await(AtomicReference<CollectionOrigin.Result> result)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (result.get() == null && System.nanoTime() < deadline) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertNotNull(result.get());
        return result.get();
    }
}
