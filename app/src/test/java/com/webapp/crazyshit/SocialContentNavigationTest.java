package com.webapp.crazyshit;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SocialContentNavigationTest {
    private Object previousCoordinator;
    @org.junit.Before public void isolateLifecycleTracking() throws Exception {
        java.lang.reflect.Field field = SocialActivityCoordinator.class.getDeclaredField("instance"); field.setAccessible(true);
        previousCoordinator = field.get(null); field.set(null, null);
    }
    @org.junit.After public void restoreLifecycleTracking() throws Exception {
        java.lang.reflect.Field field = SocialActivityCoordinator.class.getDeclaredField("instance"); field.setAccessible(true);
        field.set(null, previousCoordinator);
    }
    @Test
    public void nativeRouteAcceptsRecognizedVideoPagesButNotUnknownOrCreatorPages() {
        assertTrue(SocialContentNavigator.supportsNativeVideo("https://crazyshit.com/video/clip"));
        assertTrue(SocialContentNavigator.supportsNativeVideo("https://efukt.com/watch/clip"));
        assertTrue(SocialContentNavigator.supportsNativeVideo(
                "https://fapello.com/video/creator/123/"));
        assertFalse(SocialContentNavigator.supportsNativeVideo("https://fapello.com/creator/"));
        assertFalse(SocialContentNavigator.supportsNativeVideo("https://fakecrazyshit.com/video/clip"));
        assertFalse(SocialContentNavigator.supportsNativeVideo("file:///sdcard/clip.mp4"));
        assertFalse(SocialContentNavigator.supportsNativeVideo("https://unknown.example/watch"));
    }

    @Test
    public void resolvedImagesStayOnCommentFallbackInsteadOfVideoPlayer() {
        assertTrue(SocialContentNavigator.isImageMedia("https://cdn.example/42.jpg?token=abc"));
        assertTrue(SocialContentNavigator.isImageMedia("https://cdn.example/42.webp"));
        assertFalse(SocialContentNavigator.isImageMedia("https://cdn.example/42.mp4?token=abc"));
    }
    @Test public void repeatedVideoSharesHaveDistinctStableTransitionIdentities() {
        String first = GalleryMediaTransition.messageTransitionName("message-one");
        String second = GalleryMediaTransition.messageTransitionName("message-two");
        org.junit.Assert.assertTrue(first.startsWith("zerochill_gallery_media_"));
        org.junit.Assert.assertEquals(first, GalleryMediaTransition.messageTransitionName("message-one"));
        org.junit.Assert.assertNotEquals(first, second);
        org.junit.Assert.assertEquals("", GalleryMediaTransition.messageTransitionName(""));
        assertTrue(GalleryMediaTransition.isMessageTransitionName(first));
        assertFalse(GalleryMediaTransition.isMessageTransitionName("zerochill_gallery_media_123"));
        assertFalse(GalleryMediaTransition.isMessageTransitionName("zerochill_gallery_media_dm_"));
        assertFalse(GalleryMediaTransition.isMessageTransitionName(null));
        assertTrue(GalleryMediaTransition.MESSAGE_RETURN_REFRESH_DELAY_MS
                > GalleryMediaTransition.MESSAGE_RETURN_MS);
    }

    @Test public void legacyActivityRetirementOnlyRevokesExistingDisclosures() {
        org.junit.Assert.assertTrue(ProfileSharingEditor.legacyActivityToDisable(false, false, false, false).isEmpty());
        java.util.Map<String, Object> changes = ProfileSharingEditor.legacyActivityToDisable(true, false, true, true);
        org.junit.Assert.assertEquals(3, changes.size());
        org.junit.Assert.assertEquals(Boolean.FALSE, changes.get("show_comments"));
        org.junit.Assert.assertEquals(Boolean.FALSE, changes.get("show_favorite_creators"));
        org.junit.Assert.assertEquals(Boolean.FALSE, changes.get("share_mutual_creators"));
        org.junit.Assert.assertFalse(changes.containsKey("show_reactions"));
    }

    @Test public void sharedReturnPixelsAreIndependentAndBounded() {
        android.graphics.Bitmap source = android.graphics.Bitmap.createBitmap(1000, 500,
                android.graphics.Bitmap.Config.ARGB_8888);
        source.eraseColor(android.graphics.Color.CYAN);
        android.graphics.drawable.BitmapDrawable drawable = new android.graphics.drawable.BitmapDrawable(null, source);
        drawable.setBounds(2, 3, 12, 13);
        android.graphics.Bitmap result = GalleryMediaTransition.copyReturnPixels(drawable);
        org.junit.Assert.assertNotNull(result);
        org.junit.Assert.assertNotSame(source, result);
        org.junit.Assert.assertEquals(720, result.getWidth());
        org.junit.Assert.assertEquals(360, result.getHeight());
        org.junit.Assert.assertEquals(new android.graphics.Rect(2, 3, 12, 13), drawable.getBounds());
        org.junit.Assert.assertNull(GalleryMediaTransition.copyReturnPixels(null));
        org.junit.Assert.assertNull(GalleryMediaTransition.copyReturnPixels(
                new android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK)));
        result.recycle();
        source.recycle();
    }

    @Test public void sharedVideoUsesSingleAccountScopedGalleryAndResolvedReferer() {
        android.app.Activity host = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get();
        String url = "https://crazyshit.com/cnt/medias/123/clip";
        String poster = "https://crazyshit.com/images/clip.jpg";
        SocialVideoReference video = SocialVideoReference.fromItem(new NativeContentItem(
                NativeContentItem.KIND_MEDIA, "Shared clip", url, poster, "", "", ""));
        org.junit.Assert.assertNotNull(video);
        String media = "https://cdn.example/video.mp4";
        String referer = "https://crazyshit.com/cnt/medias/123/redirected";
        CrazyShitRepository.StreamInfo stream = new CrazyShitRepository.StreamInfo(
                media, referer, "Resolved clip", referer);
        android.content.Intent intent = SocialContentNavigator.sharedGalleryIntent(host, "me", video, stream);
        String id = intent.getStringExtra(BunkrGalleryActivity.EXTRA_SESSION_ID);
        try {
            org.junit.Assert.assertEquals(BunkrGalleryActivity.class.getName(), intent.getComponent().getClassName());
            org.junit.Assert.assertEquals("me", intent.getStringExtra(ProfileMediaViewer.ACCOUNT));
            org.junit.Assert.assertEquals(url, intent.getStringExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL));
            org.junit.Assert.assertEquals(0L, intent.getLongExtra(PlayerActivity.EXTRA_START_POSITION, -1L));
            org.junit.Assert.assertEquals(0, intent.getFlags());
            org.junit.Assert.assertFalse(intent.hasExtra(LibraryPlayback.EXTRA_ENRICH_ALBUM));
            org.junit.Assert.assertTrue(intent.getBooleanExtra(BunkrGalleryActivity.EXTRA_SHARED_MESSAGE_VIDEO, false));
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(id);
            org.junit.Assert.assertNotNull(snapshot);
            org.junit.Assert.assertEquals(1, snapshot.items.size());
            org.junit.Assert.assertTrue(snapshot.endReached);
            org.junit.Assert.assertTrue(snapshot.albumUrl.isEmpty());
            org.junit.Assert.assertTrue(snapshot.creatorQuery.isEmpty());
            NativeContentItem item = snapshot.items.get(0);
            org.junit.Assert.assertTrue(item.isVideo());
            org.junit.Assert.assertEquals(url, item.url);
            org.junit.Assert.assertEquals("Shared clip", item.title);
            org.junit.Assert.assertEquals(poster, item.imageUrl);
            org.junit.Assert.assertEquals(media, snapshot.resolvedUrls.get(url));
            org.junit.Assert.assertEquals(referer, snapshot.videoReferers.get(url));
        } finally {
            BunkrGallerySessionStore.discardProfile(id);
            host.finish();
        }
    }

    @Test public void replyRouteKeepsTheOriginalCanonicalThreadAndTaskStack() {
        android.app.Activity host = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get();
        SocialContentNavigator.Session savedSession = SocialContentNavigator.session;
        SocialContentNavigator.Resolver savedResolver = SocialContentNavigator.resolver;
        java.util.concurrent.Executor savedExecutor = SocialContentNavigator.executor;
        try {
            SocialContentNavigator.session = activity -> "me";
            SocialContentNavigator.executor = Runnable::run;
            SocialContentNavigator.resolver = (activity, url, cached) -> new CrazyShitRepository.StreamInfo(
                    "https://cdn.example/video.mp4", "https://crazyshit.com/video/redirect", "Resolved video", url);
            UpdateInboxStore.Entry entry = new UpdateInboxStore.Entry();
            entry.category = UpdateInboxStore.CATEGORY_SOCIAL; entry.accountId = "me";
            entry.pageUrl = "https://crazyshit.com/video/original"; entry.videoTitle = "Original video";
            entry.commentId = "exact-reply";
            SocialContentNavigator.open(host, entry, true);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            android.content.Intent launched = org.robolectric.Shadows.shadowOf(host).getNextStartedActivity();
            org.junit.Assert.assertNotNull(launched);
            org.junit.Assert.assertEquals(VideoDetailActivity.class.getName(), launched.getComponent().getClassName());
            org.junit.Assert.assertEquals(entry.pageUrl, launched.getStringExtra(PlayerActivity.EXTRA_PAGE_URL));
            org.junit.Assert.assertEquals("exact-reply", launched.getStringExtra(VideoDetailActivity.EXTRA_SOCIAL_FOCUS_COMMENT_ID));
            org.junit.Assert.assertTrue(launched.getBooleanExtra(VideoDetailActivity.EXTRA_SOCIAL_AUTO_REPLY, false));
            org.junit.Assert.assertEquals(0, launched.getFlags());
        } finally {
            SocialContentNavigator.session = savedSession; SocialContentNavigator.resolver = savedResolver;
            SocialContentNavigator.executor = savedExecutor;
        }
    }

    @Test public void switchedAccountCannotPublishDelayedResolutionAndRepeatedTapsResolveOnce() {
        android.app.Activity host = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get();
        SocialContentNavigator.Session savedSession = SocialContentNavigator.session;
        SocialContentNavigator.Resolver savedResolver = SocialContentNavigator.resolver;
        java.util.concurrent.Executor savedExecutor = SocialContentNavigator.executor;
        final String[] account = {"me"};
        java.util.ArrayList<Runnable> work = new java.util.ArrayList<>();
        try {
            SocialContentNavigator.session = activity -> account[0];
            SocialContentNavigator.executor = work::add;
            SocialContentNavigator.resolver = (activity, url, cached) -> new CrazyShitRepository.StreamInfo(
                    "https://cdn.example/video.mp4", url, "Video");
            UpdateInboxStore.Entry entry = new UpdateInboxStore.Entry();
            entry.category = UpdateInboxStore.CATEGORY_SOCIAL; entry.accountId = "me";
            entry.pageUrl = "https://crazyshit.com/video/original"; entry.commentId = "reply";
            SocialContentNavigator.open(host, entry, false); SocialContentNavigator.open(host, entry, false);
            org.junit.Assert.assertEquals(1, work.size());
            account[0] = "another-account";
            work.get(0).run();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            org.junit.Assert.assertNull(org.robolectric.Shadows.shadowOf(host).getNextStartedActivity());
        } finally {
            SocialContentNavigator.session = savedSession; SocialContentNavigator.resolver = savedResolver;
            SocialContentNavigator.executor = savedExecutor;
        }
    }

    @Test public void pausedOriginCannotOpenVideoAfterDelayedResolution() throws Exception {
        android.app.Activity host = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get();
        SocialContentNavigator.Session savedSession = SocialContentNavigator.session;
        SocialContentNavigator.Resolver savedResolver = SocialContentNavigator.resolver;
        java.util.concurrent.Executor savedExecutor = SocialContentNavigator.executor;
        java.util.ArrayList<Runnable> work = new java.util.ArrayList<>();
        SocialActivityCoordinator tracker = new SocialActivityCoordinator(host, (context, callback) -> {}, context -> "me",
                new SocialActivityCoordinator.Presenter() { public void show(android.app.Activity activity,UpdateInboxStore.Entry entry){} public void hide(){} });
        java.lang.reflect.Field field = SocialActivityCoordinator.class.getDeclaredField("instance"); field.setAccessible(true); field.set(null,tracker);
        try {
            tracker.resume(host);
            SocialContentNavigator.session = activity -> "me"; SocialContentNavigator.executor = work::add;
            SocialContentNavigator.resolver = (activity,url,cached) -> new CrazyShitRepository.StreamInfo("https://cdn.example/video.mp4",url,"Video");
            UpdateInboxStore.Entry entry = new UpdateInboxStore.Entry(); entry.category = UpdateInboxStore.CATEGORY_SOCIAL;
            entry.accountId = "me"; entry.pageUrl = "https://crazyshit.com/video/original"; entry.commentId = "reply";
            SocialContentNavigator.open(host,entry,false);
            tracker.pause(host); work.get(0).run();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            org.junit.Assert.assertNull(org.robolectric.Shadows.shadowOf(host).getNextStartedActivity());
        } finally {
            tracker.pause(host); SocialContentNavigator.session = savedSession; SocialContentNavigator.resolver = savedResolver;
            SocialContentNavigator.executor = savedExecutor;
        }
    }

}
