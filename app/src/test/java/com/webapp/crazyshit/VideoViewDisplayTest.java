package com.webapp.crazyshit;

import android.app.Application;
import java.time.Duration;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class VideoViewDisplayTest {
    private static final String VIDEO = "https://crazyshit.com/cnt/medias/view-display";

    @Before public void clearViewCounts() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(ZeroChillSocialRepository.class, "VIEW_COUNTS").clear();
    }

    private void cacheViews(long count) {
        ReflectionHelpers.callStaticMethod(ZeroChillSocialRepository.class, "cacheViewCount",
                ReflectionHelpers.ClassParameter.from(String.class, ZeroChillSocialRepository.videoViewKey(VIDEO)),
                ReflectionHelpers.ClassParameter.from(long.class, count));
    }

    @Test public void visibleHeartsProvideMinimumWithoutChangingCachedPlaybackCount() {
        cacheViews(2L);
        assertEquals("2 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 2));
        assertEquals("3 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 3));
        assertEquals("2 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO));
        assertEquals("2 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 2));
    }

    @Test public void largerPlaybackCountKeepsItsValueAndLongPrecision() {
        cacheViews(4_300_000_000L);
        String expected = java.text.NumberFormat.getIntegerInstance().format(4_300_000_000L) + " views";
        assertEquals(expected, ZeroChillSocialRepository.videoViewsLabel(VIDEO, 3));
    }

    @Test public void missingAndExpiredViewsUseOnlyPositiveVisibleHearts() {
        assertEquals("", ZeroChillSocialRepository.videoViewsLabel(VIDEO));
        assertEquals("", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 0));
        assertEquals("", ZeroChillSocialRepository.videoViewsLabel(VIDEO, -1));
        assertEquals("1 view", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 1));
        assertEquals("", ZeroChillSocialRepository.videoViewsLabel(VIDEO));

        cacheViews(9L);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(121));
        assertEquals("", ZeroChillSocialRepository.videoViewsLabel(VIDEO));
        assertEquals("3 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 3));
    }

    @Test public void staleViewResponseCannotUndercutVisibleHearts() {
        cacheViews(2L);
        assertEquals("3 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 3));
        cacheViews(1L);
        assertEquals("3 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 3));

        ShadowSystemClock.advanceBy(Duration.ofSeconds(121));
        cacheViews(1L);
        assertEquals("1 view", ZeroChillSocialRepository.videoViewsLabel(VIDEO));
        assertEquals("3 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 3));
    }

    @Test public void zeroIsKnownAndNegativePlaybackCountStaysUnknown() {
        cacheViews(-1L);
        assertEquals("", ZeroChillSocialRepository.videoViewsLabel(VIDEO));
        cacheViews(0L);
        assertEquals("0 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 0));
        assertEquals("1 view", ZeroChillSocialRepository.videoViewsLabel(VIDEO, 1));
        assertEquals("0 views", ZeroChillSocialRepository.videoViewsLabel(VIDEO));
    }

    @Test public void unsupportedAndImageKeysStayHiddenEvenWithHearts() {
        for (String page : new String[] {null, "", "content://downloads/42",
                "https://crazyshit.com/category/example", "https://erome.com/a/album",
                "https://bunkr.cr/a/album", "https://bunkr.cr/i/image"}) {
            assertEquals("Unsupported page: " + page, "",
                    ZeroChillSocialRepository.videoViewsLabel(page, 42));
        }
    }
}
