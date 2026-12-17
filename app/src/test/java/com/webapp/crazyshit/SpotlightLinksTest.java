package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SpotlightLinksTest {
    @Test public void approvedPageShapesUseExistingNativeProviders() {
        for (String url : new String[] {
                "https://www.erome.com/a/Coast12", "https://bunkr.cr/a/Coast12",
                "https://fapello.com/coast-pilot/", "https://cum.st/creators/fansly/42",
                "https://pawchive.pw/patreon/user/123", "https://wikifeetx.com/Coast_Pilot",
                "https://kaotic.com/category/test/",
                "https://efukt.com/series/weekly/", "https://efukt.com/12345_Clip.html",
                "https://crazyshit.com/cnt/medias/123/clip", "https://kaotic.com/video/test",
                "https://www.xmegadrive.com/videos/free-clip/", "https://baddiehub.com/sample/"}) {
            assertTrue(url, SpotlightLinks.looksLikeLink(url));
            assertTrue(url, SpotlightLinks.supports(url));
        }
        assertFalse(SpotlightLinks.looksLikeLink("Coast Pilot"));
        assertFalse(SpotlightLinks.looksLikeLink("Coast Pilot 2.0"));
        assertFalse(SpotlightLinks.looksLikeLink("@coast.pilot"));
    }

    @Test public void unsupportedOrAmbiguousLinksStayOutOfSearchAndNeverLaunchAnything() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        for (String url : new String[] {
                "http://kaotic.com/video/clip", "//kaotic.com/video/clip", "kaotic.com/video/clip",
                "file:///tmp/clip", "content://example/media", "javascript:alert(1)",
                "Watch https://kaotic.com/video/clip", "https://kaotic.com.example.org/video/clip",
                "https://evil.kaotic.com/video/clip", "https://kaotic.com@evil.org/video/clip",
                "https://user@kaotic.com/video/clip", "https://kaotic.com:443/video/clip",
                "https://kaotic.com/video/clip?token=secret", "https://kaotic.com/video/clip#key",
                "https://kaotic.com/video/../admin", "https://kaotic.com/video/%2e%2e%2fadmin",
                "https://kaotic.com\\@evil.org/video/clip", "https://kaotic.com/video/clip.mp4",
                "https://www.xmegadrive.com/videos/premium-user-request-1/", "https://baddiehub.com/login/",
                "https://efukt.com/search/coast", "https://www.erome.com/a/short#img-123",
                "https://wikifeet.com/Coast_Pilot", "https://fapello.com/login/"}) {
            assertTrue(url, SpotlightLinks.looksLikeLink(url));
            assertFalse(url, SpotlightLinks.supports(url));
            SpotlightLinks.open(host, url);
            assertNull(url, shadowOf(host).getNextStartedActivity());
        }
    }

    @Test public void albumAndCreatorOpenOnlyOnTapAndDoNotStoreThePastedLink() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        String album = "https://www.erome.com/a/Coast12";
        String creator = "https://fapello.com/coast-pilot/";
        assertTrue(SpotlightLinks.supports(creator));
        assertNull(shadowOf(host).getNextStartedActivity());
        SpotlightLinks.open(host, creator);
        Intent profile = shadowOf(host).getNextStartedActivity();
        assertEquals(NativeFeedBrowserActivity.class.getName(), profile.getComponent().getClassName());
        assertEquals(creator, profile.getStringExtra(NativeFeedBrowserActivity.EXTRA_FAPELLO_PROFILE_URL));
        assertEquals("coast-pilot", profile.getStringExtra(NativeFeedBrowserActivity.EXTRA_BUNKR_CREATOR_QUERY));
        SpotlightLinks.open(host, album);
        Intent details = shadowOf(host).getNextStartedActivity();
        assertTrue(details.getBooleanExtra(NativeFeedBrowserActivity.EXTRA_SHOW_DETAILS, false));
        assertEquals(NativeFeedBrowserActivity.SOURCE_EROME, details.getStringExtra(NativeFeedBrowserActivity.EXTRA_SOURCE));
        assertEquals(album, details.getStringExtra(NativeFeedBrowserActivity.EXTRA_BASE_URL));
        assertTrue(RecentSearchStore.load(host).isEmpty());
    }

    @Test public void videoTapEntersExistingPlayerWithTheCanonicalPage() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        String link = "https://kaotic.com/video/clip";
        LibraryPlayback.Playable resolver = LibraryPlayback.playable;
        Executor worker = LibraryPlayback.playbackIo;
        AtomicInteger calls = new AtomicInteger();
        try {
            LibraryPlayback.playbackIo = Runnable::run;
            LibraryPlayback.playable = (context, item) -> {
                calls.incrementAndGet();
                assertEquals(link, item.url);
                return new CrazyShitRepository.StreamInfo("https://example.invalid/test.mp4", item.url, item.title);
            };
            assertTrue(SpotlightLinks.supports(link));
            assertEquals(0, calls.get());
            SpotlightLinks.open(host, link);
            assertEquals(1, calls.get());
            Intent player = shadowOf(host).getNextStartedActivity();
            assertEquals(VideoDetailActivity.class.getName(), player.getComponent().getClassName());
            assertEquals(link, player.getStringExtra(PlayerActivity.EXTRA_PAGE_URL));
            assertEquals(NativeFeedBrowserActivity.SOURCE_KAOTIC, player.getStringExtra(VideoDetailActivity.EXTRA_SOURCE));
        } finally {
            LibraryPlayback.playable = resolver;
            LibraryPlayback.playbackIo = worker;
        }
    }
}
