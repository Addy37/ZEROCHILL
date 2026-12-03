package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SharedContentNavigationTest {
    @Test public void albumAndCreatorCardsOpenExistingNativeGalleries() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        assertGallery(host, "series", "https://bunkr.cr/a/TestAlbum", "bunkr");
        assertGallery(host, "series", "https://www.erome.com/a/TestAlbum", "erome");
        assertGallery(host, "series", "https://efukt.com/series/weekly/", "efukt");
        SharedContentReference creator = reference("creator", "https://fapello.com/sample-creator/");
        Intent gallery = SocialContentNavigator.sharedDestination(host, creator);
        assertEquals(NativeFeedBrowserActivity.class.getName(), gallery.getComponent().getClassName());
        assertEquals(creator.url, gallery.getStringExtra(NativeFeedBrowserActivity.EXTRA_FAPELLO_PROFILE_URL));
    }

    @Test public void collectionLinkOpensTheProfileWithOnlyTheRequestedIds() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        SharedContentReference reference = SharedContentReference.member(
                SharedContentReferenceTest.MEMBER, SharedContentReferenceTest.COLLECTION);
        Intent intent = SocialContentNavigator.sharedDestination(host, reference);
        assertEquals(ZeroChillPublicProfileActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(SharedContentReferenceTest.MEMBER,
                intent.getStringExtra(ZeroChillPublicProfileActivity.EXTRA_USER_ID));
        assertEquals(SharedContentReferenceTest.COLLECTION,
                intent.getStringExtra(ZeroChillPublicProfileActivity.EXTRA_SHARED_COLLECTION));
        assertEquals(2, intent.getExtras().size());
    }

    @Test public void recipientCannotOpenACollectionAfterAccessIsRevokedOrBlocked() throws Exception {
        String id = SharedContentReferenceTest.COLLECTION;
        org.json.JSONObject video = SocialVideoReference.fromItem(
                SharedContentReferenceTest.item("media", "https://efukt.com/watch/clip/", "")).toJson();
        org.json.JSONObject collection = new org.json.JSONObject().put("id", id).put("name", "Available collection")
                .put("videos", new org.json.JSONArray().put(video));
        ZeroChillSocialRepository.PublicProfile profile = new ZeroChillSocialRepository.PublicProfile(
                new org.json.JSONObject().put("shared_collections", new org.json.JSONArray().put(collection)), false);
        assertNull(ZeroChillPublicProfileActivity.availableSharedCollection(profile, null, id));
        assertNull(ZeroChillPublicProfileActivity.availableSharedCollection(profile, audience(false, false), id));
        assertNull(ZeroChillPublicProfileActivity.availableSharedCollection(profile, audience(true, true), id));
        assertNull(ZeroChillPublicProfileActivity.availableSharedCollection(profile, audience(true, false), "gone"));
        assertEquals(id, ZeroChillPublicProfileActivity.availableSharedCollection(
                profile, audience(true, false), id).id);
    }

    private static MemberProfileRepository.State audience(boolean allowed, boolean blocked) throws Exception {
        return new MemberProfileRepository.State(new org.json.JSONObject().put("blocked", blocked)
                .put("section_access", new org.json.JSONObject().put("collections", allowed)));
    }

    @Test public void photoAndVideoKeepTheirMediaTypeAndRecipientAccount() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        SharedContentReference photo = reference("image", "https://bunkr.cr/f/picture-token");
        SharedContentReference video = reference("media", "https://bunkr.cr/f/video-token");
        CrazyShitRepository.StreamInfo still = new CrazyShitRepository.StreamInfo(
                "https://cdn.cr/photo.jpg", photo.url, "Photo", photo.url);
        CrazyShitRepository.StreamInfo clip = new CrazyShitRepository.StreamInfo(
                "https://cdn.cr/clip.mp4", video.url, "Video", video.url);
        assertFalse(SocialContentNavigator.matchesSharedMedia(video, still));
        assertFalse(SocialContentNavigator.matchesSharedMedia(photo, clip));
        assertFalse(SocialContentNavigator.matchesSharedMedia(photo, null));
        assertTrue(SocialContentNavigator.matchesSharedMedia(photo, still));
        assertTrue(SocialContentNavigator.matchesSharedMedia(video, clip));
        Intent intent = SocialContentNavigator.sharedGalleryIntent(host, photo.item(), "recipient", still);
        String id = intent.getStringExtra(BunkrGalleryActivity.EXTRA_SESSION_ID);
        try {
            assertEquals(BunkrGalleryActivity.class.getName(), intent.getComponent().getClassName());
            assertEquals("recipient", intent.getStringExtra(ProfileMediaViewer.ACCOUNT));
            assertFalse(intent.getBooleanExtra(BunkrGalleryActivity.EXTRA_SHARED_MESSAGE_VIDEO, false));
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(id);
            assertTrue(snapshot.items.get(0).isImage());
            assertEquals(still.mediaUrl, snapshot.resolvedUrls.get(photo.url));
        } finally {
            BunkrGallerySessionStore.discardProfile(id);
        }
    }

    @Test public void unavailableMediaKeepsTheConversationOpen() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        SocialContentNavigator.Session session = SocialContentNavigator.session;
        SocialContentNavigator.Resolver resolver = SocialContentNavigator.resolver;
        java.util.concurrent.Executor executor = SocialContentNavigator.executor;
        try {
            SocialContentNavigator.session = activity -> "recipient";
            SocialContentNavigator.executor = Runnable::run;
            SocialContentNavigator.resolver = (activity, url, cached) -> null;
            SocialContentNavigator.openSharedContent(host, reference("media", "https://efukt.com/watch/clip/"), null, "");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNull(Shadows.shadowOf(host).getNextStartedActivity());
        } finally {
            SocialContentNavigator.session = session;
            SocialContentNavigator.resolver = resolver;
            SocialContentNavigator.executor = executor;
        }
    }

    @Test public void shitShowPermalinkResolvesInRecipientGalleryAndKeepsHeaders() {
        Activity host = Robolectric.buildActivity(FocusedActivity.class).setup().get();
        SocialContentNavigator.Session session = SocialContentNavigator.session;
        SocialContentNavigator.Resolver resolver = SocialContentNavigator.resolver;
        java.util.concurrent.Executor executor = SocialContentNavigator.executor;
        String url = "https://www.crazyshit.com/shitshow/sample-story/";
        String media = "https://stream.example/story.m3u8";
        String referer = "https://crazyshit.com/shitshow/sample-story/";
        SharedContentReference reference = reference("media", url);
        String id = null;
        try {
            SocialContentNavigator.session = activity -> "recipient";
            SocialContentNavigator.executor = Runnable::run;
            SocialContentNavigator.resolver = (activity, page, cached) -> {
                assertEquals(url, page);
                return new CrazyShitRepository.StreamInfo(media, page, "Story", referer);
            };
            SocialContentNavigator.openSharedContent(host, reference, null, "story-message");
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Intent intent = Shadows.shadowOf(host).getNextStartedActivity();
            assertNotNull(intent);
            assertEquals(BunkrGalleryActivity.class.getName(), intent.getComponent().getClassName());
            assertEquals("recipient", intent.getStringExtra(ProfileMediaViewer.ACCOUNT));
            id = intent.getStringExtra(BunkrGalleryActivity.EXTRA_SESSION_ID);
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(id);
            assertEquals(media, snapshot.resolvedUrls.get(url));
            assertEquals(referer, snapshot.videoReferers.get(url));
        } finally {
            if (id != null) BunkrGallerySessionStore.discardProfile(id);
            SocialContentNavigator.session = session;
            SocialContentNavigator.resolver = resolver;
            SocialContentNavigator.executor = executor;
            host.finish();
        }
    }

    public static class FocusedActivity extends Activity {
        @Override public boolean hasWindowFocus() { return true; }
    }

    private static void assertGallery(Activity host, String kind, String url, String source) {
        Intent intent = SocialContentNavigator.sharedDestination(host, reference(kind, url));
        assertEquals(NativeFeedBrowserActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(url, intent.getStringExtra(NativeFeedBrowserActivity.EXTRA_BASE_URL));
        assertEquals(source, intent.getStringExtra(NativeFeedBrowserActivity.EXTRA_SOURCE));
    }

    private static SharedContentReference reference(String kind, String url) {
        SharedContentReference reference = SharedContentReference.fromItem(
                SharedContentReferenceTest.item(kind, url, ""));
        assertNotNull(reference);
        return reference;
    }
}
