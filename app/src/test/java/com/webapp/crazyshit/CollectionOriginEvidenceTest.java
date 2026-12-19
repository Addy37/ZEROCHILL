package com.webapp.crazyshit;

import android.app.Application;

import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class CollectionOriginEvidenceTest {
    private static final String WEEK = "https://fapello.com/video/week/31142429/";
    private static final String PROFILE = "https://fapello.com/fixture-owner-2/";
    private static final String ASSET = "https://video.fapello.com/content/f/i/fixture-owner-2/100000/fixture-owner-2_31142429.mp4";
    private static final String HAVEN = "https://cum.st/creators/onlyfans/13579";
    private static final String FILE = "https://bunkr.cr/f/saved-file.mp4";
    private static final String ALBUM = "https://bunkr.cr/a/Album123";

    @Test public void aliasesStayWithinTheExactProviderAndContentScope() {
        String week = CollectionOrigin.mediaKey(WEEK);
        assertEquals(week, CollectionOrigin.mediaKey("https://fapello.com/video/new/31142429"));
        assertNotEquals(week, CollectionOrigin.mediaKey("https://unrelated.invalid/video/week/31142429/"));
        assertNotEquals(week, CollectionOrigin.mediaKey(PROFILE + "31142429/"));
        assertEquals(CollectionOrigin.mediaKey(PROFILE + "31142429/"), CollectionOrigin.mediaKey(ASSET));
        assertNotEquals(CollectionOrigin.mediaKey(ASSET), CollectionOrigin.mediaKey("https://fapello.com/other/31142429/"));
        assertEquals(CollectionOrigin.mediaKey(FILE), CollectionOrigin.mediaKey("https://bunkr.fi/v/saved-file.mp4/"));
        assertNotEquals(CollectionOrigin.mediaKey(FILE), CollectionOrigin.mediaKey("https://bunkr.fi/i/saved-file.mp4"));
        assertEquals(CollectionOrigin.mediaKey("https://cdn.cum.st/media/key_a/original.mp4?token=one"),
                CollectionOrigin.mediaKey("https://cdn.cum.st/media/key_a/720p.mp4?token=two"));
        assertNotEquals(CollectionOrigin.mediaKey("https://cdn.cum.st/media/key_a/original.mp4"),
                CollectionOrigin.mediaKey("https://cdn.cum.st/media/key_b/original.mp4"));
        assertEquals(CollectionOrigin.mediaKey("https://www.erome.com/a/Album123#clip"),
                CollectionOrigin.mediaKey("https://v1.erome.com/18/Album123/clip_720p.mp4"));
        assertNotEquals(CollectionOrigin.mediaKey("https://www.erome.com/a/Album123#clip"),
                CollectionOrigin.mediaKey("https://www.erome.com/a/Album123#another"));
        assertEquals("", CollectionOrigin.mediaKey("https://evil.invalid@fapello.com/video/week/31142429/"));
        assertEquals("", CollectionOrigin.mediaKey("file:///private/local.mp4"));
        assertEquals("", FapelloRepository.originPost(OnlyFapVideoMetadata.basic(
                "Saved video", "https://evil.invalid@fapello.com/video/week/31142429/", "")));
    }

    @Test public void aGenericOldVideoCanUseTheActualInlinePlayerWithoutPlaying() {
        for (String markup : new String[]{
                "<video poster='" + ASSET.replace(".mp4", "_300px.th.jpg") + "'></video>",
                "<video data-src='" + ASSET + "'></video>",
                "<video><source src='" + ASSET + "'></video>"}) {
            CollectionOrigin.Result result = resolve(markup);
            assertEquals(PROFILE, result.creator().url());
            assertEquals("fixture-owner-2", CollectionOrigin.creatorLabel(result.creator()));
            assertEquals(WEEK, result.source());
        }
        assertFalse(resolve("<aside><video src='" + ASSET + "'></video></aside>").creator().present());
        assertFalse(resolve("<video src='" + ASSET.replace("31142429", "31415926") + "'></video>").creator().present());
        assertFalse(resolve("<video src='" + ASSET.replace("video.fapello.com", "other.invalid") + "'></video>").creator().present());
        assertFalse(resolve("<link rel=canonical href='/video/week/99/'><video src='" + ASSET + "'></video>").creator().present());
        assertFalse(resolve("<video src='" + ASSET + "' poster='"
                + ASSET.replace("fixture-owner-2", "another") + "'></video>").creator().present());
    }

    @Test public void sourceRecordsRetainTheirOwnerWithoutUsingACaptionAsTheirName() {
        String media = "https://cdn.cum.st/media/abc/clip.mp4";
        NativeContentItem saved = new NativeContentItem(NativeContentItem.KIND_MEDIA, "A caption",
                media, "", "", HAVEN, "", "OnlyHaven", "");
        CollectionOrigin.Link creator = CollectionOrigin.inspect(saved).creator();
        assertEquals(HAVEN, creator.url());
        assertEquals("", creator.title());
        assertEquals("13579", CollectionOrigin.creatorLabel(creator));
        assertEquals(HAVEN, CollectionOrigin.inspect(OnlyFapVideoMetadata.basic("Saved video", media, "")
                .withSourceMedia("", HAVEN)).creator().url());
        assertFalse(CollectionOrigin.inspect(OnlyFapVideoMetadata.basic("13579", media, "")).creator().present());
        assertEquals("fixture-owner-2", CollectionOrigin.creatorLabel(CollectionOrigin.inspect(
                new NativeContentItem(NativeContentItem.KIND_MEDIA, "Saved video", WEEK, "", "", PROFILE, "")).creator()));
        assertEquals(CollectionOrigin.Association.AMBIGUOUS, CollectionOrigin.inspect(
                new NativeContentItem(NativeContentItem.KIND_MEDIA, "Saved video", PROFILE + "123/", "", "",
                        "https://fapello.com/different/", "")).association());
    }

    @Test public void filteredBunkrClipKeepsItsAlbumAndCreatorThroughOrientationAndSaving() throws Exception {
        OnlyHavenRepository.Creator owner = new OnlyHavenRepository.Creator("onlyfans", "13579", "Fixture Owner", HAVEN, "");
        NativeContentItem original = OnlyFapVideoMetadata.basic("Saved video", FILE, "").withSourceMedia("", ALBUM);
        NativeContentItem clip = ShitTokFilteredInventory.bunkrClip(original, owner);
        NativeContentItem restored = ContentItemCodec.decode(ContentItemCodec.encode(ShitTokOrientation.copy(clip, .6f)));
        assertEquals(FILE, restored.url);
        assertEquals(ALBUM, CollectionOrigin.inspect(restored).album().url());
        assertEquals(HAVEN, CollectionOrigin.inspect(restored).creator().url());
        assertEquals("Fixture Owner", CollectionOrigin.inspect(restored).creator().title());
        assertEquals(PROFILE, CollectionOrigin.inspect(ShitTokOrientation.copy(original.withOriginCreatorProfile(PROFILE),
                .7f)).creator().url());
    }

    @Test public void aHarvestedStoryKeepsItsExactPageWithoutChangingThePlayableStream() throws Exception {
        String story = "https://www.crazyshit.com/shitshow/fixture-123/";
        String stream = "https://cdn.fixture.invalid/clip.mp4";
        for (String candidate : new String[]{story, "https://www.crazyshit.com/shitshow/",
                "https://example.invalid/shitshow/fixture-123/"}) {
            ShitShowTapSource source = new ShitShowTapSource();
            String raw = new JSONObject().put("media", stream).put("page", candidate).toString();
            ReflectionHelpers.callInstanceMethod(source, "acceptStory", ReflectionHelpers.ClassParameter.from(String.class, raw));
            NativeContentItem clip = ShitTokOrientation.copy(source.takeReadyBatch(1).get(0), .8f);
            FavoriteStore.Item saved = new FavoriteStore.Item(clip.title, clip.url, 0, clip, true, false);
            assertEquals(stream, saved.url);
            assertEquals(CollectionOrigin.Provider.SHITSHOW, CollectionOrigin.provider(saved));
            CollectionOrigin.Result result = CollectionOrigin.saved(saved);
            assertEquals(story.equals(candidate) ? story : "", result.source());
            assertEquals(story.equals(candidate), result.standalone());
        }
    }

    private static CollectionOrigin.Result resolve(String markup) {
        NativeContentItem old = OnlyFapVideoMetadata.basic("Saved video", WEEK, "");
        return CollectionOrigin.inspect(new FapelloRepository().parseVideoMetadata(Jsoup.parse(markup, WEEK), old));
    }
}
