package com.webapp.crazyshit;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackFailureHistoryTest {
    @Test public void runtimeFingerprintContainsOnlyCodeSiteNotPrivateMessage() {
        IllegalStateException root = new IllegalStateException("https://private.invalid/?token=secret");
        root.setStackTrace(new StackTraceElement[] {
                new StackTraceElement("androidx.media3.exoplayer.DefaultLoadControl", "onPrepared", "DefaultLoadControl.java", 711)
        });
        String site = PlaybackFailureHistory.runtimeSite(new RuntimeException("wrapper secret", root));
        assertTrue(site.contains("IllegalStateException"));
        assertTrue(site.contains("DefaultLoadControl.onPrepared:711"));
        assertFalse(site.contains("private.invalid"));
        assertFalse(site.contains("secret"));
    }

    @Test public void navigationCannotEvictFailuresAndBothRingsAreBounded() {
        PlaybackFailureHistory.History history = new PlaybackFailureHistory.History(2);
        history.add(PlaybackFailureHistory.Event.FEED_FINAL_FAILURE, "first-failure");
        for (int i = 0; i < 20; i++)
            history.add(PlaybackFailureHistory.Event.CREATOR_GRID_TAP, "navigation-" + i + "!");
        assertTrue(history.report().contains("first-failure"));
        assertFalse(history.report().contains("navigation-0!"));
        assertTrue(history.report().contains("navigation-19!"));
        history.add(PlaybackFailureHistory.Event.RECOVERY_FAILED, "second-failure");
        history.add(PlaybackFailureHistory.Event.GALLERY_SELECTION_MISSING, "third-failure");
        assertFalse(history.report().contains("first-failure"));
        assertTrue(history.report().contains("second-failure"));
        assertTrue(history.report().contains("third-failure"));
    }

    @Test public void itemTokenCorrelatesWithinProcessWithoutExposingUrl() {
        String url = "https://example.com/private?token=secret";
        String token = PlaybackFailureHistory.token(url);
        assertEquals(token, PlaybackFailureHistory.token(url));
        assertNotEquals(token, PlaybackFailureHistory.token(url + "2"));
        assertFalse(token.contains("private"));
        assertFalse(token.contains("secret"));
        assertEquals("none", PlaybackFailureHistory.token(null));
    }
}
