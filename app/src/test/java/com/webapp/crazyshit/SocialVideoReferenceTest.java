package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Looper;
import android.widget.LinearLayout;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SocialVideoReferenceTest {
    @Test public void sharesOnlyTheStablePageAndPublicArtwork() throws Exception {
        NativeContentItem item = video("https://erome.com/a/Album9#clip_02", "https://s1.erome.com/cover.jpg")
                .withSourceMedia("https://media.invalid/video.mp4?token=private", "https://erome.com/a/Album9");
        SocialVideoReference share = SocialVideoReference.fromItem(item);
        assertNotNull(share);
        assertEquals("erome", share.source);
        assertEquals(item.url, share.pageUrl);
        assertEquals(item.imageUrl, share.thumbnailUrl);
        JSONObject encoded = share.toJson();
        assertEquals(4, encoded.length());
        assertFalse(encoded.toString().contains("token"));
        assertEquals(item.url, SocialVideoReference.fromJson(encoded).pageUrl);
    }

    @Test public void rejectsDirectCredentialedOrUnrecognizedReferences() throws Exception {
        for (String page : new String[]{
                "file:///data/clip.mp4", "https://efukt.com.evil.invalid/clip",
                "https://user@efukt.com/clip", "https://www.efukt.com:444/clip",
                "https://efukt.com/clip?signature=secret", "https://efukt.com/clip.mp4",
                "https://erome.com/a/Album9", "https://bunkr.cr/a/Album9"
        }) {
            assertNull(page, SocialVideoReference.fromItem(video(page, "")));
        }
        SocialVideoReference reference = SocialVideoReference.fromItem(
                video("https://bunkr.cr/f/clip-token.mp4", "https://unknown.invalid/cover.jpg"));
        assertNotNull(reference);
        assertEquals("", reference.thumbnailUrl);
        assertNull(SocialVideoReference.fromJson(reference.toJson().put("source", "erome")));
    }

    @Test public void legacyAndNewRowsRemainReadableAndPrivateInPreview() throws Exception {
        String fallback = "Shared a video\nhttps://efukt.com/123.html\n\nPrivate note";
        ZeroChillSocialRepository.DirectMessage oldReader = new ZeroChillSocialRepository.DirectMessage(
                new JSONObject().put("body", fallback));
        assertNull(oldReader.sharedVideo);
        assertEquals(fallback, oldReader.body);
        assertEquals("Shared a video", ZeroChillPushNotificationPresenter.cleanMessagePreview(fallback));
        SocialVideoReference video = SocialVideoReference.fromItem(video("https://efukt.com/123.html", ""));
        ZeroChillSocialRepository.DirectMessage updated = new ZeroChillSocialRepository.DirectMessage(
                new JSONObject().put("body", fallback).put("shared_video", video.toJson())
                        .put("shared_note", "Private note"));
        assertEquals(video.pageUrl, updated.sharedVideo.pageUrl);
        assertEquals("Private note", updated.sharedNote);
        assertEquals("Ordinary text", ZeroChillVideoCard.preview("Ordinary text"));
    }

    @Test public void richCardOpensNativePlayerAndMissingVideoKeepsConversation() {
        FocusedActivity activity = Robolectric.buildActivity(FocusedActivity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        LinearLayout messages = new LinearLayout(activity);
        activity.setContentView(messages);
        ZeroChillVideoCard.Rich card = new ZeroChillVideoCard.Rich(activity);
        messages.addView(card, new LinearLayout.LayoutParams(-2, -2));
        SocialVideoReference video = SocialVideoReference.fromItem(video("https://efukt.com/123.html", ""));
        SocialContentNavigator.Resolver originalResolver = SocialContentNavigator.resolver;
        SocialContentNavigator.Session originalSession = SocialContentNavigator.session;
        java.util.concurrent.Executor originalExecutor = SocialContentNavigator.executor;
        try {
            SocialContentNavigator.session = host -> "account";
            SocialContentNavigator.executor = Runnable::run;
            SocialContentNavigator.resolver = (host, page, cached) ->
                    new CrazyShitRepository.StreamInfo("https://media.invalid/clip.mp4", page, "", "https://efukt.com/");
            card.bind(video, 280);
            assertTrue(card.getContentDescription().toString().contains("Play Clip"));
            card.performClick();
            shadowOf(Looper.getMainLooper()).idle();
            Intent player = shadowOf(activity).getNextStartedActivity();
            assertNotNull(player);
            assertEquals(BunkrGalleryActivity.class.getName(), player.getComponent().getClassName());
            assertEquals(video.pageUrl, player.getStringExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL));
            assertTrue(player.getBooleanExtra(BunkrGalleryActivity.EXTRA_SHARED_MESSAGE_VIDEO, false));
            assertEquals("account", player.getStringExtra(ProfileMediaViewer.ACCOUNT));
            String gallery = player.getStringExtra(BunkrGalleryActivity.EXTRA_SESSION_ID);
            assertNotNull(gallery);
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.snapshot(gallery);
            assertNotNull(snapshot);
            assertEquals(1, snapshot.items.size());
            assertEquals(video.pageUrl, snapshot.items.get(0).url);
            assertEquals("https://media.invalid/clip.mp4", snapshot.resolvedUrls.get(video.pageUrl));
            assertEquals("https://efukt.com/", snapshot.videoReferers.get(video.pageUrl));
            BunkrGallerySessionStore.discardProfile(gallery);

            SocialContentNavigator.resolver = (host, page, cached) -> null;
            card.performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertNull(shadowOf(activity).getNextStartedActivity());
            card.bind(null, 280);
            assertEquals(android.view.View.GONE, card.getVisibility());
        } finally {
            SocialContentNavigator.resolver = originalResolver;
            SocialContentNavigator.session = originalSession;
            SocialContentNavigator.executor = originalExecutor;
            activity.finish();
        }
    }

    private static NativeContentItem video(String page, String poster) {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, "Clip", page, poster, "", "", "");
    }

    public static class FocusedActivity extends Activity {
        @Override public boolean hasWindowFocus() { return true; }
    }
}
