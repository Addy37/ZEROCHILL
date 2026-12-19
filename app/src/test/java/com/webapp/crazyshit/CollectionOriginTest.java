package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.jsoup.Jsoup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class CollectionOriginTest {
    private static final String EROME = "https://www.erome.com/a/Album123";
    private static final String FILE = "https://bunkr.cr/f/collection-fixture.mp4";
    private static final String ALBUM = "https://bunkr.cr/a/FixtureAlbum";
    private static final String PROFILE = "https://fapello.com/fixture-creator/";

    @Test public void legacyEromeLinkAndAssetRecoverSameExactAlbum() {
        CollectionOrigin.Result link = CollectionOrigin.inspect(video("Saved", EROME + "#clip"));
        assertEquals(EROME, link.album().url());
        assertEquals(EROME + "#clip", link.source());
        assertFalse(link.creator().present());
        CollectionOrigin.Result asset = CollectionOrigin.inspect(
                video("Saved", "https://v1.erome.com/18/Album123/clip_720p.mp4"));
        assertEquals(EROME, asset.album().url());
        assertEquals(EROME + "#clip", asset.source());
        assertFalse(CollectionOrigin.inspect(video("Saved", "https://v1.erome.com/uploads/clip.mp4")).album().present());
    }

    @Test public void actualCreatorAlbumAndSourceCanAllBeOpened() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_MEDIA, "Clip", FILE, "",
                "", PROFILE, "", "", "").withSourceMedia("", ALBUM);
        FavoriteStore.Item saved = saved(item);
        CollectionOrigin.Result origin = CollectionOrigin.saved(saved);
        assertEquals(PROFILE, origin.creator().url());
        assertEquals(ALBUM, origin.album().url());
        assertEquals(FILE, origin.source());
        FrameLayout anchor = new FrameLayout(host);
        host.setContentView(anchor);
        List<VideoActionSheet.Action> actions = CollectionOriginActions.actions(host, anchor, saved, origin);
        assertEquals(List.of("View Creator Gallery", "View Original Album", "Open Original Source"),
                actions.stream().map(value -> value.title).collect(java.util.stream.Collectors.toList()));
        actions.get(1).run.run();
        Intent openedAlbum = shadowOf(host).getNextStartedActivity();
        assertNotNull(openedAlbum);
        assertEquals(ALBUM, openedAlbum.getStringExtra(NativeFeedBrowserActivity.EXTRA_BASE_URL));
        actions.get(2).run.run();
        assertEquals(FILE, shadowOf(host).getNextStartedActivity().getDataString());
    }

    @Test public void similarNamesAndConflictingProfilesDoNotAuthorizeAGallery() {
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_MEDIA, "Fixture Creator",
                "https://fapello.com/video/12345", "", "", "Fixture Creator", "", "", "Fixture Creator");
        assertFalse(CollectionOrigin.inspect(item).creator().present());
        NativeContentItem conflicting = new NativeContentItem(NativeContentItem.KIND_MEDIA, item.title, item.url,
                "", "", "https://fapello.com/other-creator/", "", "", PROFILE);
        assertEquals(CollectionOrigin.Association.AMBIGUOUS, CollectionOrigin.inspect(conflicting).association());
        String page = "<a href='/fixture-creator/'>View all content of Fixture Creator</a>"
                + "<a href='/other-creator/'>See content from Other Creator</a>";
        assertFalse(CollectionOrigin.inspect(new FapelloRepository()
                .parseVideoMetadata(Jsoup.parse(page, item.url), item)).creator().present());
        assertEquals(PROFILE, CollectionOrigin.inspect(
                video("Saved", PROFILE + "12345")).creator().url());
        assertEquals("https://cum.st/creators/onlyfans/example123", CollectionOrigin.inspect(
                video("Saved", "https://cum.st/onlyfans/user/example123/post/94")).creator().url());
    }

    @Test public void onlyBunkrParentEvidenceCanRecoverAssociation() throws Exception {
        String page = "<main><h1>Fixture</h1><a href='/a/FixtureAlbum' title='Fixture Collection'>Back to album</a>"
                + "<aside><a href='/a/Recommended'>Recommended album</a></aside></main>";
        CollectionOrigin.Result origin = BunkrRepository.fileOrigin(Jsoup.parse(page, FILE), FILE);
        assertEquals(ALBUM, origin.album().url());
        assertEquals("Fixture Collection", origin.album().title());
        String recommendations = "<main><h1>Fixture</h1><a href='/a/Recommended'>Recommended album</a></main>";
        assertEquals(CollectionOrigin.Association.UNRESOLVED,
                BunkrRepository.fileOrigin(Jsoup.parse(recommendations, FILE), FILE).association());
        String conflicting = page + "<a href='/a/OtherAlbum'>Return to album</a>";
        assertEquals(CollectionOrigin.Association.AMBIGUOUS,
                BunkrRepository.fileOrigin(Jsoup.parse(conflicting, FILE), FILE).association());
    }

    @Test public void legacyRecordsAndBackupsKeepMembershipAndOriginalBytes() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        String id = MediaCollectionStore.create(host, "Existing saved media");
        NativeContentItem item = video("Clip", FILE);
        MediaCollectionStore.assign(host, item, "Unverified legacy search", Set.of(id));
        MediaCollectionStore.assignAlbum(host, new NativeContentItem(NativeContentItem.KIND_SERIES,
                "Fixture Album", ALBUM, "", "", "", ""), Set.of(id), null);
        String session = BunkrGallerySessionStore.create("Fixture Album", ALBUM);
        BunkrGallerySessionStore.replace(session, List.of(item), 1, true);
        String original = AppBackupStore.export(host).toString();
        FavoriteStore.Item existing = MediaCollectionStore.items(host, id, true).stream()
                .filter(saved -> saved.url.equals(FILE)).findFirst().orElseThrow();
        AtomicReference<CollectionOrigin.Result> found = new AtomicReference<>();
        assertTrue(new CollectionOriginRecovery(host).visible(existing, found::set));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (found.get() == null && System.nanoTime() < deadline) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertNotNull(found.get());
        assertEquals(ALBUM, found.get().album().url());
        assertFalse(found.get().creator().present());
        assertEquals("Fixture Album", found.get().album().title());
        assertFalse(MediaCollectionStore.originCache(host).getAll().isEmpty());
        org.json.JSONObject backup = AppBackupStore.export(host);
        org.json.JSONObject before = new org.json.JSONObject(original);
        assertEquals(before.getJSONArray("watchLater").toString(), backup.getJSONArray("watchLater").toString());
        assertEquals(before.getJSONArray("collections").toString(), backup.getJSONArray("collections").toString());
        AppBackupStore.restore(host, backup);
        assertEquals(2, MediaCollectionStore.items(host, id, true).size());
    }

    @Test public void standaloneAndRetiredPagesHaveDifferentStates() {
        assertEquals(CollectionOrigin.Association.STANDALONE,
                CollectionOrigin.inspect(video("Video", "https://kaotic.com/video/fixture")).association());
        CollectionOrigin.Result retired = CollectionOrigin.inspect(video("Old", "https://www.wikifeet.com/Example"));
        assertEquals(CollectionOrigin.Association.UNRESOLVED, retired.association());
        assertTrue(retired.source().isEmpty());
        assertTrue(CollectionOrigin.inspect(video("Unknown", "https://example.invalid/fixture")).source().isEmpty());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void bothGridDensitiesKeepTheBadgeInsideTheThumbnail() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        for (int columns : new int[]{2, 5}) {
            FrameLayout tile = new FrameLayout(host);
            TextView badge = CollectionOriginActions.addBadge(tile, CollectionOrigin.Provider.BUNKR, columns);
            CollectionOriginActions.updateBadge(badge, true);
            int width = BrowseUi.dp(host, columns == 2 ? 166 : 65);
            int height = BrowseUi.dp(host, 90);
            tile.measure(android.view.View.MeasureSpec.makeMeasureSpec(width, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(height, android.view.View.MeasureSpec.EXACTLY));
            tile.layout(0, 0, width, height);
            assertTrue(badge.getLeft() >= 0 && badge.getRight() <= width);
            assertTrue(badge.getMeasuredHeight() > 0);
            assertEquals(height - BrowseUi.dp(host, columns >= 4 ? 3 : 5), badge.getBottom());
            assertEquals("Bunkr, origin available", badge.getContentDescription());
        }
    }

    private static NativeContentItem video(String title, String url) {
        return OnlyFapVideoMetadata.basic(title, url, "");
    }

    private static FavoriteStore.Item saved(NativeContentItem item) {
        return new FavoriteStore.Item(item.title, item.url, 1, item, true, false);
    }
}
