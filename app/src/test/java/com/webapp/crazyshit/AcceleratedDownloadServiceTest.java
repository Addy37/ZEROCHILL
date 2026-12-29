package com.webapp.crazyshit;

import android.app.Application;
import android.app.DownloadManager;
import android.app.ForegroundServiceStartNotAllowedException;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Looper;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class AcceleratedDownloadServiceTest {
    private static final long ID = -125L;
    private static final Class<AcceleratedDownloadService> TYPE = AcceleratedDownloadService.class;
    private final Set<Long> starting = ReflectionHelpers.getStaticField(TYPE, "STARTING");
    private final Set<Long> pauses = ReflectionHelpers.getStaticField(TYPE, "PAUSES");
    private final Map<Long, AtomicBoolean> jobs = ReflectionHelpers.getStaticField(TYPE, "CANCELLATIONS");
    private final Map<Long, Set<HttpURLConnection>> sockets = ReflectionHelpers.getStaticField(TYPE, "CONNECTIONS");

    @After public void reset() {
        starting.remove(ID);
        pauses.remove(ID);
        jobs.remove(ID);
        sockets.remove(ID);
    }

    @Test public void timeoutStopsBeforeDisconnectAndQueuedProgressCannotPromoteAgain() throws Exception {
        AcceleratedDownloadService service = Robolectric.setupService(TYPE);
        AtomicBoolean cancelled = new AtomicBoolean();
        jobs.put(ID, cancelled);
        CountDownLatch closed = new CountDownLatch(1);
        AtomicReference<Thread> disconnectThread = new AtomicReference<>();
        HttpURLConnection socket = new HttpURLConnection(new URL("https://example.invalid/movie")) {
            @Override public void connect() { fail("Fixture must stay offline"); }
            @Override public boolean usingProxy() { return false; }
            @Override public void disconnect() {
                disconnectThread.set(Thread.currentThread());
                closed.countDown();
            }
        };
        sockets.put(ID, Collections.singleton(socket));
        ReflectionHelpers.callInstanceMethod(service, "showForeground",
                from(String.class, "Test"), from(long.class, 0L), from(long.class, 100L));
        int notice = shadowOf(service).getLastForegroundNotificationId();
        assertTrue(shadowOf(service).isLastForegroundNotificationAttached());
        ReflectionHelpers.callInstanceMethod(service, "reportProgress", from(long.class, ID),
                from(String.class, "Test"), from(long.class, 10L), from(long.class, 100L));
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        assertTrue(shadowOf(service).isStoppedBySelf());
        assertTrue(shadowOf(service).isForegroundStopped());
        assertTrue(cancelled.get());
        assertTrue(pauses.contains(ID));
        assertTrue(closed.await(2, TimeUnit.SECONDS));
        assertNotSame(Looper.getMainLooper().getThread(), disconnectThread.get());
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(shadowOf(service.getSystemService(NotificationManager.class)).getNotification(notice));
        starting.add(ID);
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(request(), 0, 2));
        assertFalse(starting.contains(ID));
        assertEquals(2, shadowOf(service).getStopSelfId());
    }

    @Test public void exhaustedDataSyncBudgetPausesWithoutReopeningDownloads() throws Exception {
        AcceleratedDownloadService service = Robolectric.setupService(TYPE);
        service.getSharedPreferences("native_video_downloads", 0).edit()
                .putStringSet("ids", Collections.singleton(Long.toString(ID)))
                .putString("entry_" + ID, "{\"id\":" + ID + ",\"downloaded\":72,\"total\":100,"
                        + "\"local\":\"content://fixture/partial\",\"destinationTree\":\"content://fixture/tree\"}")
                .apply();
        starting.add(ID);
        shadowOf(service).setThrowInStartForeground(new ForegroundServiceStartNotAllowedException("quota"));
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(request(), 0, 1));
        assertTrue(shadowOf(service).isStoppedBySelf());
        assertFalse(AcceleratedDownloadService.isActive(ID));
        // The open Downloads screen must not rely on a subsequent Activity.onCreate.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (VideoDownloadStore.entry(service, ID).status == DownloadManager.STATUS_PENDING
                && System.nanoTime() < deadline) Thread.sleep(10);
        VideoDownloadStore.Entry saved = VideoDownloadStore.entry(service, ID);
        assertEquals(DownloadManager.STATUS_PAUSED, saved.status);
        assertFalse(DownloadIndicatorState.active(saved.id, saved.status));
        assertEquals("Interrupted · Tap Resume", VideoDownloadStore.statusText(saved));
        assertEquals(72L, saved.downloadedBytes);
        assertEquals(100L, saved.totalBytes);
        assertEquals("content://fixture/partial", saved.localUri);
        assertEquals("content://fixture/tree", saved.destinationTree);
    }

    @Test public void lateDenialDoesNotPauseANewerAttemptOrOverwriteCompletionOrRemoval() {
        AcceleratedDownloadService service = Robolectric.setupService(TYPE);
        android.content.SharedPreferences prefs = service.getSharedPreferences("native_video_downloads", 0);
        prefs.edit().putString("entry_" + ID, "{\"id\":" + ID + "}").apply();
        starting.add(ID);
        VideoDownloadStore.pauseInterruptedStart(service, ID);
        assertEquals(DownloadManager.STATUS_PENDING, VideoDownloadStore.entry(service, ID).status);
        starting.remove(ID);
        VideoDownloadStore.updateCustom(service, ID, DownloadManager.STATUS_SUCCESSFUL,
                100L, 100L, "content://fixture/finished", 0);
        VideoDownloadStore.pauseInterruptedStart(service, ID);
        assertEquals(DownloadManager.STATUS_SUCCESSFUL, VideoDownloadStore.entry(service, ID).status);
        assertEquals("content://fixture/finished", VideoDownloadStore.entry(service, ID).localUri);
        prefs.edit().remove("entry_" + ID).apply();
        VideoDownloadStore.pauseInterruptedStart(service, ID);
        assertNull(VideoDownloadStore.entry(service, ID));
    }

    @Test public void staleStartCannotReopenAPublishedDownload() {
        AcceleratedDownloadService service = Robolectric.setupService(TYPE);
        service.getSharedPreferences("native_video_downloads", 0).edit()
                .putString("entry_" + ID, "{\"id\":" + ID + "}").apply();
        VideoDownloadStore.updateCustom(service, ID, DownloadManager.STATUS_SUCCESSFUL,
                100L, 100L, "content://media/external/downloads/42", 0);
        starting.add(ID);
        shadowOf(service).setThrowInStartForeground(new IllegalStateException("must not start"));
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(request(), 0, 1));
        assertTrue(shadowOf(service).isStoppedBySelf());
        assertFalse(AcceleratedDownloadService.isActive(ID));
        assertEquals("content://media/external/downloads/42", VideoDownloadStore.entry(service, ID).localUri);
        assertEquals(DownloadManager.STATUS_SUCCESSFUL, VideoDownloadStore.entry(service, ID).status);
    }

    @Implements(NotificationManager.class)
    public static class DeniedAlerts extends org.robolectric.shadows.ShadowNotificationManager {
        static int attempts;
        @Implementation public void notify(int id, android.app.Notification notification) {
            attempts++;
            throw new SecurityException("Notification access denied");
        }
    }

    @Test @Config(shadows = DeniedAlerts.class)
    public void deniedOptionalAlertsDoNotFailTheTransferOrCrashTheProgressCallback() {
        AcceleratedDownloadService service = Robolectric.setupService(TYPE);
        DeniedAlerts.attempts = 0;
        ReflectionHelpers.callInstanceMethod(service, "updateNotification",
                from(String.class, "Test"), from(long.class, 1L), from(long.class, 2L));
        ReflectionHelpers.callInstanceMethod(service, "showCompleted", from(String.class, "Test"));
        assertEquals(2, DeniedAlerts.attempts);
    }

    @Test public void timeoutWhileQueuedPreservesPreviousDestinationAndProgress() {
        AcceleratedDownloadService service = Robolectric.setupService(TYPE);
        service.getSharedPreferences("native_video_downloads", 0).edit()
                .putString("entry_" + ID, "{\"id\":" + ID + ",\"downloaded\":72,\"total\":100,"
                        + "\"local\":\"content://fixture/partial\",\"destinationTree\":\"content://fixture/tree\"}")
                .apply();
        AtomicBoolean cancellation = new AtomicBoolean();
        jobs.put(ID, cancellation);
        java.util.concurrent.atomic.AtomicInteger active = ReflectionHelpers.getField(service, "activeJobs");
        active.set(1);
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        ReflectionHelpers.callInstanceMethod(service, "runDownload", from(long.class, ID),
                from(String.class, "Test"), from(String.class, "Test.mp4"),
                from(String.class, "https://example.invalid/movie.mp4"), from(String.class, "video/mp4"),
                from(Map.class, Collections.emptyMap()), from(AtomicBoolean.class, cancellation));
        shadowOf(Looper.getMainLooper()).idle();
        VideoDownloadStore.Entry saved = VideoDownloadStore.entry(service, ID);
        assertEquals(DownloadManager.STATUS_PAUSED, saved.status);
        assertEquals(72L, saved.downloadedBytes);
        assertEquals(100L, saved.totalBytes);
        assertEquals("content://fixture/partial", saved.localUri);
        assertEquals("content://fixture/tree", saved.destinationTree);
        assertFalse(AcceleratedDownloadService.isActive(ID));
        assertEquals(0, active.get());
    }

    private static Intent request() {
        return new Intent().putExtra("id", ID).putExtra("url", "https://example.invalid/movie.mp4");
    }
}
