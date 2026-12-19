package com.webapp.crazyshit;

import android.app.Application;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class VideoDetailLikeRaceTest {
    @Before public void clearViewCounts() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(ZeroChillSocialRepository.class, "VIEW_COUNTS").clear();
    }

    private VideoDetailActivity shell(ArrayList<ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.VideoLikeState>> requests) {
        VideoDetailActivity activity = Robolectric.buildActivity(VideoDetailActivity.class).get();
        ReflectionHelpers.setField(activity, "pageUrl", "https://example.com/video/one");
        ReflectionHelpers.setField(activity, "videoLikeOwner", "");
        ReflectionHelpers.setField(activity, "videoLikeButton", new TextView(activity));
        ReflectionHelpers.setField(activity, "uploader", "");
        ReflectionHelpers.setField(activity, "metaView", new TextView(activity));
        ReflectionHelpers.setField(activity, "videoLikeLoader", (VideoDetailActivity.VideoLikeLoader)
                (context, page, callback) -> requests.add(callback));
        return activity;
    }
    private void refresh(VideoDetailActivity activity) {
        ReflectionHelpers.callInstanceMethod(activity, "refreshVideoLikeState",
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
    }
    private void begin(VideoDetailActivity activity) {
        ReflectionHelpers.callInstanceMethod(activity, "beginVideoLikeWrite",
                ReflectionHelpers.ClassParameter.from(String.class, "https://example.com/video/one"));
    }
    private String viewLabel(VideoDetailActivity activity) {
        return ((TextView) ReflectionHelpers.getField(activity, "metaView")).getText().toString();
    }
    private void cacheViews(long count) {
        ReflectionHelpers.callStaticMethod(ZeroChillSocialRepository.class, "cacheViewCount",
                ReflectionHelpers.ClassParameter.from(String.class,
                        ZeroChillSocialRepository.videoViewKey("https://example.com/video/one")),
                ReflectionHelpers.ClassParameter.from(long.class, count));
    }
    @Test public void preWriteReadCannotUndoOptimisticHeartOrReenablePendingWrite() {
        ArrayList<ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.VideoLikeState>> requests = new ArrayList<>();
        VideoDetailActivity activity = shell(requests);
        cacheViews(7L);
        refresh(activity); assertEquals(1, requests.size());
        begin(activity);
        ReflectionHelpers.setField(activity, "videoLiked", true);
        ReflectionHelpers.setField(activity, "videoLikeCount", 8);
        ReflectionHelpers.callInstanceMethod(activity, "updateVideoLikeButton");
        assertEquals("8 views", viewLabel(activity));
        requests.get(0).complete(new ZeroChillSocialRepository.VideoLikeState(7, false), null);
        assertTrue((Boolean) ReflectionHelpers.getField(activity, "videoLiked"));
        assertEquals(8, (int) ReflectionHelpers.<Integer>getField(activity, "videoLikeCount"));
        assertEquals("8 views", viewLabel(activity));
        assertFalse(((TextView) ReflectionHelpers.getField(activity, "videoLikeButton")).isEnabled());
        refresh(activity); assertEquals("Resume cannot start a competing read during the write", 1, requests.size());
    }
    @Test public void changingContentClearsPendingUiStateAndAllowsNewRead() {
        ArrayList<ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.VideoLikeState>> requests = new ArrayList<>();
        VideoDetailActivity activity = shell(requests);
        begin(activity);
        ReflectionHelpers.setField(activity, "pageUrl", "https://example.com/video/two");
        refresh(activity); assertEquals(1, requests.size());
        assertEquals("", ReflectionHelpers.getField(activity, "pendingVideoLikeUrl"));
        requests.get(0).complete(new ZeroChillSocialRepository.VideoLikeState(2, false), null);
        assertTrue(((TextView) ReflectionHelpers.getField(activity, "videoLikeButton")).isEnabled());
        assertEquals("2 views", viewLabel(activity));
    }
    @Test public void failedSummaryRefreshKeepsTheVisibleHeartMinimum() {
        ArrayList<ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.VideoLikeState>> requests = new ArrayList<>();
        VideoDetailActivity activity = shell(requests);
        cacheViews(2L);
        ReflectionHelpers.setField(activity, "videoLiked", true);
        ReflectionHelpers.setField(activity, "videoLikeCount", 3);
        ReflectionHelpers.callInstanceMethod(activity, "updateVideoLikeButton");
        refresh(activity);
        requests.get(0).complete(null, new java.io.IOException("offline"));
        assertEquals(3, (int) ReflectionHelpers.<Integer>getField(activity, "videoLikeCount"));
        assertEquals("3 views", viewLabel(activity));
    }
    @Test public void rollbackAndAccountResetRemoveOnlyTheLocalHeartMinimum() {
        ArrayList<ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.VideoLikeState>> requests = new ArrayList<>();
        VideoDetailActivity activity = shell(requests);
        cacheViews(2L);
        ReflectionHelpers.setField(activity, "videoLiked", true);
        ReflectionHelpers.setField(activity, "videoLikeCount", 3);
        ReflectionHelpers.callInstanceMethod(activity, "updateVideoLikeButton");
        assertEquals("3 views", viewLabel(activity));

        ReflectionHelpers.setField(activity, "videoLiked", false);
        ReflectionHelpers.setField(activity, "videoLikeCount", 2);
        ReflectionHelpers.callInstanceMethod(activity, "updateVideoLikeButton");
        assertEquals("2 views", viewLabel(activity));

        ReflectionHelpers.setField(activity, "videoLikeOwner", "previous-account");
        ReflectionHelpers.setField(activity, "videoLikeCount", 3);
        ReflectionHelpers.callInstanceMethod(activity, "updateVideoLikeButton");
        refresh(activity);
        assertEquals(0, (int) ReflectionHelpers.<Integer>getField(activity, "videoLikeCount"));
        assertEquals("2 views", viewLabel(activity));
        assertEquals("2 views", ZeroChillSocialRepository.videoViewsLabel("https://example.com/video/one"));
    }
}
