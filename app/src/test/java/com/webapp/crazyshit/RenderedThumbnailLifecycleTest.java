package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class RenderedThumbnailLifecycleTest {
    @Test public void directHexEncodingStillFindsExistingUtf8ThumbnailCacheFiles() throws Exception {
        Application app = org.robolectric.RuntimeEnvironment.getApplication();
        String page = "https://fixture.invalid/library/café";
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(page.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder oldKey = new StringBuilder();
        for (byte value : digest) oldKey.append(String.format(Locale.US, "%02x", value));
        java.io.File directory = new java.io.File(app.getCacheDir(), "native_thumbnails");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        java.io.File cached = new java.io.File(directory, oldKey + ".jpg");
        java.nio.file.Files.write(cached.toPath(), new byte[1025]);
        assertEquals(android.net.Uri.fromFile(cached).toString(), RenderedThumbnailResolver.cachedArtwork(app, page));
    }

    @Test public void profileCacheMissRejectsBothFailedPostersAndQueuesFreshResolution() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String page = "https://fixture.invalid/library/video";
        String expired = "https://fixture.invalid/expired.jpg";
        String preferred = "https://fixture.invalid/preferred.jpg";
        activity.getSharedPreferences("native_thumbnail_cache", 0).edit().putString(page, expired).apply();
        List<String> results = new ArrayList<>();
        RenderedThumbnailResolver resolver = new RenderedThumbnailResolver(activity,
                (url, poster) -> results.add(poster), false);
        ExecutorService original = ReflectionHelpers.getField(resolver, "io");
        original.shutdownNow();
        ManualExecutor io = new ManualExecutor();
        ReflectionHelpers.setField(resolver, "io", io);
        try {
            resolver.requestAfterCacheMiss(page, preferred, expired);
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(results.isEmpty());
            assertEquals(1, io.tasks.size());
            Map<String, Set<String>> rejected = ReflectionHelpers.getField(resolver, "rejectedUrls");
            assertEquals(Set.of(expired, preferred), rejected.get(page));
            finish(resolver, ReflectionHelpers.getField(resolver, "generation"), expired);
            assertEquals(List.of(""), results);
        } finally { resolver.close(); }
    }

    @Test public void pausedResolverKeepsRequestsAndRejectsOldResultsAfterResume() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        List<String> results = new ArrayList<>();
        RenderedThumbnailResolver resolver = new RenderedThumbnailResolver(activity, (page, image) -> results.add(image));
        ExecutorService original = ReflectionHelpers.getField(resolver, "io"); original.shutdownNow();
        ManualExecutor io = new ManualExecutor(); ReflectionHelpers.setField(resolver, "io", io);
        try {
            resolver.setActive(false);
            resolver.request("https://fixture.invalid/library/video");
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue(io.tasks.isEmpty());
            resolver.setActive(true);
            assertEquals(1, io.tasks.size());
            int stale = ReflectionHelpers.getField(resolver, "generation");
            resolver.setActive(false);
            assertFalse((boolean) ReflectionHelpers.getField(resolver, "busy"));
            resolver.setActive(true);
            assertEquals(2, io.tasks.size());
            int current = ReflectionHelpers.getField(resolver, "generation");
            finish(resolver, stale, "https://fixture.invalid/stale.jpg");
            assertTrue(results.isEmpty());
            assertTrue((boolean) ReflectionHelpers.getField(resolver, "busy"));
            finish(resolver, current, "https://fixture.invalid/current.jpg");
            assertEquals(Collections.singletonList("https://fixture.invalid/current.jpg"), results);
            resolver.close();
            finish(resolver, current, "https://fixture.invalid/after-close.jpg");
            assertEquals(1, results.size());
        } finally { resolver.close(); }
    }

    private void finish(RenderedThumbnailResolver resolver, int token, String image) {
        ReflectionHelpers.callInstanceMethod(resolver, "finish",
                ReflectionHelpers.ClassParameter.from(int.class, token),
                ReflectionHelpers.ClassParameter.from(String.class, "https://fixture.invalid/library/video"),
                ReflectionHelpers.ClassParameter.from(String.class, image));
    }
    private static final class ManualExecutor extends AbstractExecutorService {
        final List<Runnable> tasks = new ArrayList<>();
        public void execute(Runnable r) { tasks.add(r); }
        public void shutdown() { }
        public List<Runnable> shutdownNow() { return Collections.emptyList(); }
        public boolean isShutdown() { return false; }
        public boolean isTerminated() { return false; }
        public boolean awaitTermination(long t, TimeUnit u) { return true; }
    }
}
