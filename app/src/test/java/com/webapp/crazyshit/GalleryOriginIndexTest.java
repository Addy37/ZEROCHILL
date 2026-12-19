package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class GalleryOriginIndexTest {
    private static final String FILE = "https://bunkr.cr/f/StableFile-ID";
    private static final String ALBUM = "https://bunkr.cr/a/SourceAlbum";
    private static final String PROFILE = "https://fapello.com/gallery-creator/";
    private final Context app = RuntimeEnvironment.getApplication();

    @Test public void keylessMirrorSaveFindsPreparedGalleryAndAlbumEvenAfterColdRestart() throws Exception {
        CreatorGallerySpec gallery = spec("Gallery Creator", PROFILE);
        String id = ScreenSnapshotStore.newId();
        JSONObject record = new JSONObject().put("session", id).put("key", gallery.sessionKey)
                .put("title", gallery.item.title).put("query", gallery.query)
                .put("profile", gallery.profileHint).put("favorite", gallery.cacheKey);
        app.getSharedPreferences("gallery_index_queue_v1", 0).edit()
                .putString(gallery.sessionKey, record.toString()).commit();
        ArrayList<NativeContentItem> media = new ArrayList<>();
        for (int i = 0; i < 3105; i++) media.add(video("https://bunkr.cr/f/Different-" + i));
        media.add(video(FILE).withSourceMedia("", ALBUM));
        write(id, true, creatorSnapshot(gallery, media));
        String legacy = "https://bunkr.fi/v/StableFile-ID?download=1";
        String wrongSlug = legacy.replace("Stable", "stable");
        GalleryOriginIndex index = new GalleryOriginIndex(app);
        index.scan(List.of(legacy, wrongSlug));
        CollectionOrigin.Result result = index.find(legacy);
        assertEquals(gallery.sessionKey, result.creator().gallery().sessionKey);
        assertEquals("Gallery Creator", result.creator().title());
        assertEquals(ALBUM, result.album().url());
        assertEquals(CollectionOrigin.Association.UNRESOLVED, index.find(wrongSlug).association());
        assertNull(BunkrGallerySessionStore.snapshot(id));
        assertEquals(record.toString(), app.getSharedPreferences("gallery_index_queue_v1", 0)
                .getString(gallery.sessionKey, ""));
    }

    @Test public void individualProviderMetadataBeatsTheSurroundingGallery() throws Exception {
        CreatorGallerySpec group = spec("Another gallery", "");
        String post = "https://fapello.com/video/week/12345/";
        String asset = "https://cdn.cum.st/media/B8u9z/clip.mp4";
        String owner = "https://cum.st/creators/patreon/123";
        NativeContentItem fapello = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                "Gallery Creator #12345", post, "", "", PROFILE, "");
        NativeContentItem haven = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                "Post title", asset, "", "", owner, "", "patreon · OnlyHaven", "Haven Creator");
        write("recent", false, creatorSnapshot(group, List.of(fapello, haven)));
        String variant = asset.replace("clip.mp4", "stream.m3u8");
        GalleryOriginIndex index = new GalleryOriginIndex(app);
        index.scan(List.of(post, variant));
        assertEquals(PROFILE, index.find(post).creator().url());
        assertEquals("Gallery Creator", index.find(post).creator().title());
        assertEquals(owner, index.find(variant).creator().url());
        assertEquals("Haven Creator", index.find(variant).creator().title());
    }

    @Test public void competingGalleriesDoNotHideAnIndependentlyVerifiedAlbum() throws Exception {
        write("one", true, creatorSnapshot(spec("Group A", ""), List.of(video(FILE))));
        write("two", false, creatorSnapshot(spec("Group B", ""), List.of(video(FILE))));
        write("album", false, new JSONObject().put("title", "Actual album").put("album", ALBUM)
                .put("query", "").put("items", ContentItemCodec.encodeList(List.of(video(FILE)), 1)));
        GalleryOriginIndex index = new GalleryOriginIndex(app);
        index.scan(List.of(FILE));
        CollectionOrigin.Result match = index.find(FILE);
        assertTrue(match.ambiguous());
        assertFalse(match.creator().present());
        assertEquals(ALBUM, match.album().url());
        assertEquals("Actual album", match.album().title());
    }

    @Test public void previewAndDamagedSnapshotsNeverConferMembership() throws Exception {
        String id = BunkrGallerySessionStore.create("Not yet committed", ALBUM);
        String other = "https://bunkr.cr/f/Committed";
        BunkrGallerySessionStore.replace(id, List.of(video(other)), 1, false);
        BunkrGallerySessionStore.appendPreview(id, List.of(video(FILE)));
        JSONObject bad = creatorSnapshot(spec("Gallery Creator", ""), List.of(video(FILE)));
        File file = write("damaged", false, bad);
        Files.write(file.toPath(), bad.toString().substring(0, bad.toString().length() - 1)
                .getBytes(StandardCharsets.UTF_8));
        GalleryOriginIndex index = new GalleryOriginIndex(app);
        index.scan(List.of(FILE, other));
        assertEquals(CollectionOrigin.Association.UNRESOLVED, index.find(FILE).association());
        assertEquals(ALBUM, index.find(other).album().url());
        assertEquals(1, BunkrGallerySessionStore.committedItemCount(id));
        assertEquals(2, BunkrGallerySessionStore.snapshot(id).items.size());
    }

    @Test public void persistedPinnedFavoritesDoNotCountAsProviderGalleryItems() throws Exception {
        String confirmed = "https://bunkr.cr/f/ProviderItem";
        CreatorGallerySpec gallery = spec("Actual gallery", "");
        JSONObject snapshot = creatorSnapshot(gallery, List.of(video(FILE), video(confirmed)));
        snapshot.getJSONObject("cursor").put("media", new org.json.JSONArray().put(confirmed));
        write("pinned", false, snapshot);
        GalleryOriginIndex index = new GalleryOriginIndex(app);
        index.scan(List.of(FILE, confirmed));
        assertFalse(index.find(FILE).creator().present());
        assertEquals(gallery.sessionKey, index.find(confirmed).creator().gallery().sessionKey);
    }

    @Test public void cursorAlbumListAndAnUnrelatedGalleryKeyAreNotOriginProof() throws Exception {
        JSONObject snapshot = creatorSnapshot(spec("Unrelated", ""), List.of(video(FILE)));
        snapshot.getJSONObject("cursor").put("query", "Other").put("albums", new org.json.JSONArray().put(ALBUM));
        write("conflict", true, snapshot);
        GalleryOriginIndex index = new GalleryOriginIndex(app);
        index.scan(List.of(FILE));
        assertEquals(CollectionOrigin.Association.UNRESOLVED, index.find(FILE).association());
    }

    private static CreatorGallerySpec spec(String query, String profile) {
        return CreatorGallerySpec.from(new NativeContentItem(NativeContentItem.KIND_CREATOR,
                query, profile, "", "", "", "", "", query));
    }

    private static NativeContentItem video(String url) {
        return OnlyFapVideoMetadata.basic("Saved video", url, "");
    }

    private static JSONObject creatorSnapshot(CreatorGallerySpec spec, List<NativeContentItem> items)
            throws Exception {
        return new JSONObject().put("title", spec.item.title).put("album", BunkrRepository.searchUrl(spec.query))
                .put("query", spec.sessionKey).put("cursor", new JSONObject().put("query", spec.query))
                .put("items", ContentItemCodec.encodeList(items, GalleryIndexQueue.MAX_ITEMS));
    }

    private File write(String id, boolean prepared, JSONObject snapshot) throws Exception {
        File directory = prepared ? new File(app.getNoBackupFilesDir(), "prepared_gallery_indexes")
                : new File(app.getCacheDir(), "screen_snapshots");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        File file = new File(directory, id + ".json");
        Files.write(file.toPath(), snapshot.toString().getBytes(StandardCharsets.UTF_8));
        return file;
    }
}
