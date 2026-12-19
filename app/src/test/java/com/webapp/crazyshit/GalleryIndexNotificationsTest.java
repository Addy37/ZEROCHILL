package com.webapp.crazyshit;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.service.notification.StatusBarNotification;
import androidx.work.ForegroundInfo;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class GalleryIndexNotificationsTest {
    private Context app;
    private NotificationManager manager;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        manager = app.getSystemService(NotificationManager.class);
        reset();
    }

    @After public void cleanup() {
        reset();
        manager.cancelAll();
        SmartCachePolicy.set(app, SmartCachePolicy.PAUSED, false);
    }

    private static void reset() {
        ScheduledFuture<?> future = ReflectionHelpers.getStaticField(GalleryIndexNotifications.class, "scheduled");
        if (future != null) future.cancel(false);
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "scheduled", null);
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "lastPost", -1L);
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "lastActive", false);
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "requestKnown", false);
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "requestActive", false);
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "urgent", false);
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "lastSignature", "");
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "lastBatch", "");
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "terminal", null);
    }

    private static JSONObject task(String key, String status, String detail) throws Exception {
        return new JSONObject().put("key", key).put("title", "Private " + key)
                .put("status", status).put("detail", detail).put("items", 8232)
                .put("ready", 4).put("total", 10).put("token", "token-" + key);
    }

    private void update(JSONObject changed, JSONObject... tasks) throws Exception {
        ReflectionHelpers.setStaticField(GalleryIndexNotifications.class, "lastPost", -1L);
        GalleryIndexNotifications.update(app, changed, List.of(tasks));
        for (int i = 0; i < 100; i++) {
            java.util.concurrent.ExecutorService io = ReflectionHelpers.getStaticField(GalleryIndexNotifications.class, "IO");
            io.submit(() -> {}).get();
            if (ReflectionHelpers.getStaticField(GalleryIndexNotifications.class, "scheduled") == null) return;
            Thread.sleep(20);
        }
        fail("Notification did not publish");
    }

    private Notification summary() {
        for (StatusBarNotification posted : manager.getActiveNotifications())
            if (posted.getId() == GalleryIndexNotifications.SUMMARY_ID) return posted.getNotification();
        return null;
    }

    @Test public void waitingAndPausedQueueRemainVisibleWithoutForegroundChildren() throws Exception {
        JSONObject waiting = task("waiting", "Waiting", "Waiting for Android to retry preparation");
        update(null, waiting);
        Notification first = summary();
        assertNotNull(first);
        assertEquals(GalleryIndexNotifications.PROGRESS_GROUP, first.getGroup());
        assertEquals(0, first.flags & Notification.FLAG_GROUP_SUMMARY);
        assertEquals("Waiting to prepare galleries", first.extras.getString(Notification.EXTRA_TITLE));
        assertEquals(1, manager.getActiveNotifications().length);
        SmartCachePolicy.set(app, SmartCachePolicy.PAUSED, true);
        update(null, waiting);
        assertEquals("Smart Cache paused", summary().extras.getString(Notification.EXTRA_TITLE));
        assertEquals(1, manager.getActiveNotifications().length);
    }

    @Test public void foregroundIsPrivateAndStableAcrossCreatorSnapshots() throws Exception {
        int firstId = GalleryIndexNotifications.foregroundId(UUID.randomUUID());
        int secondId = GalleryIndexNotifications.nextForegroundId(firstId);
        ForegroundInfo first = GalleryIndexNotifications.foreground(app, firstId);
        ForegroundInfo same = GalleryIndexNotifications.foreground(app, firstId);
        assertEquals(firstId, first.getNotificationId());
        assertEquals(first.getNotification().extras.getString(Notification.EXTRA_TITLE),
                same.getNotification().extras.getString(Notification.EXTRA_TITLE));
        assertEquals(first.getNotification().extras.getString(Notification.EXTRA_TEXT),
                same.getNotification().extras.getString(Notification.EXTRA_TEXT));
        assertEquals("Smart Cache", first.getNotification().extras.getString(Notification.EXTRA_TITLE));
        assertEquals(0L, first.getNotification().when);
        assertTrue((first.getNotification().flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0);
        assertNotEquals(first.getNotification().getGroup(), GalleryIndexNotifications.PROGRESS_GROUP);
        manager.notify(firstId, first.getNotification());
        manager.notify(secondId, GalleryIndexNotifications.foreground(app, secondId).getNotification());
        assertEquals(2, manager.getActiveNotifications().length);
    }

    @Test public void unchangedProgressDoesNotRepostSummary() throws Exception {
        JSONObject running = task("one", "Fetching", "");
        java.util.Map<String, Integer> claims = ReflectionHelpers.getStaticField(GalleryIndexWorker.class, "LIVE_TOKENS");
        claims.put("token-one", 123);
        try {
            update(null, running);
            Notification original = summary();
            assertNotNull(original);
            update(null, task("one", "Fetching", ""));
            assertSame(original, summary());
            update(null, task("one", "Preparing thumbnails", ""));
            assertNotSame(original, summary());
            assertTrue(java.util.Arrays.toString(summary().extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES))
                    .contains("Preparing thumbnails"));
            JSONObject failed = task("one", "Failed", "Source unavailable");
            update(failed, failed);
            assertEquals("Gallery preparation failed", summary().extras.getString(Notification.EXTRA_TITLE));
            update(null, running);
            JSONObject stopped = task("one", "Cancelled", "Stopped");
            update(stopped, stopped);
            assertNull(summary());
        } finally { claims.remove("token-one"); }
    }

    @Test public void restBetweenPageWindowsKeepsProductiveOwnerOnlyWithoutCompetition() throws Exception {
        JSONObject current = task("one", "Fetching", "").put("progressVersion", 3);
        java.util.Map<String, Integer> claims = ReflectionHelpers.getStaticField(GalleryIndexWorker.class, "LIVE_TOKENS");
        claims.put("token-one", 123);
        try {
            assertTrue(GalleryIndexWorker.canRestInPlace(app, current, 2, 6000));
            assertFalse(GalleryIndexWorker.canRestInPlace(app, current, 3, 6000));
            assertFalse(GalleryIndexWorker.canRestInPlace(app, current, 2, 2500));
            SmartCachePolicy.set(app, SmartCachePolicy.PAUSED, true);
            assertFalse(GalleryIndexWorker.canRestInPlace(app, current, 2, 6000));
            SmartCachePolicy.set(app, SmartCachePolicy.PAUSED, false);
            GalleryIndexWorker.preferences(app).edit().putString("two", task("two", "Waiting", "").toString()).commit();
            assertFalse(GalleryIndexWorker.canRestInPlace(app, current, 2, 6000));
        } finally { claims.remove("token-one"); }
    }

    @Test public void summarySurvivesTurnoverAndTerminalStateReplacesIt() throws Exception {
        JSONObject first = task("one", "Fetching", "");
        JSONObject second = task("two", "Preparing thumbnails", "");
        java.util.Map<String, Integer> claims = ReflectionHelpers.getStaticField(GalleryIndexWorker.class, "LIVE_TOKENS");
        int childId = GalleryIndexNotifications.foregroundId(UUID.randomUUID());
        claims.put("token-one", childId);
        claims.put("token-two", GalleryIndexNotifications.nextForegroundId(childId));
        try {
            update(null, first, second);
            assertNotNull(summary());
            assertTrue(summary().extras.getString(Notification.EXTRA_TEXT).contains("2 galleries"));
            manager.notify(childId, GalleryIndexNotifications.foreground(app, childId).getNotification());
            claims.remove("token-one");
            update(null, task("one", "Waiting", "Waiting for Android to retry preparation"), second);
            assertNotNull(summary());
            assertEquals(2, manager.getActiveNotifications().length);
            manager.cancel(childId); // WorkManager ends the old request.
            claims.remove("token-two");
            update(null, task("one", "Waiting", "Waiting for Android to retry preparation"));
            assertNotNull(summary());
            assertEquals(1, manager.getActiveNotifications().length);
            JSONObject done = task("one", "Ready", "Gallery ready");
            claims.put("token-one", childId);
            update(done, done);
            assertEquals("Gallery ready to browse", summary().extras.getString(Notification.EXTRA_TITLE));
            assertEquals(0, summary().flags & Notification.FLAG_ONGOING_EVENT);
        } finally {
            claims.remove("token-one");
            claims.remove("token-two");
        }
    }
}
