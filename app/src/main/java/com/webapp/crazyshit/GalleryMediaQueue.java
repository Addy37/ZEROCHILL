package com.webapp.crazyshit;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Same two gallery workers. Move a queued lookup to the front when its page becomes visible. */
final class GalleryMediaQueue extends ThreadPoolExecutor {
    private final LinkedBlockingDeque<Runnable> work;

    GalleryMediaQueue() { this(new LinkedBlockingDeque<>()); }

    private GalleryMediaQueue(LinkedBlockingDeque<Runnable> work) {
        super(2, 2, 0L, TimeUnit.MILLISECONDS, work);
        this.work = work;
    }

    private record Lookup(String url, Runnable task) implements Runnable {
        @Override public void run() { task.run(); }
    }

    static void resolve(ExecutorService pool, String url, boolean prefetch, Runnable task) {
        Lookup lookup = new Lookup(url, task);
        pool.execute(lookup);
        if (!prefetch) promote(pool, url);
    }

    static void promote(ExecutorService pool, String url) {
        if (!(pool instanceof GalleryMediaQueue queue)) return;
        // Removal succeeds only if neither worker has taken the request yet.
        for (Runnable job : queue.work) {
            if (job instanceof Lookup lookup && url.equals(lookup.url())) {
                if (queue.work.remove(job)) queue.work.addFirst(job);
                return;
            }
        }
    }
}
