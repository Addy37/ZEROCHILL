package com.webapp.crazyshit;

import android.app.DownloadManager;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArraySet;

/** Process-local signals only; the download store remains the source of truth. */
final class DownloadIndicatorState {
    private static final int MAX_TRACKED = 64;
    private static final LinkedHashMap<Long, Long> pending = new LinkedHashMap<>();
    private static final CopyOnWriteArraySet<Runnable> listeners = new CopyOnWriteArraySet<>();
    private static long sequence;

    private DownloadIndicatorState() {}

    static void accepted(long id) {
        synchronized (DownloadIndicatorState.class) {
            pending.remove(id);
            pending.put(id, ++sequence);
            while (pending.size() > MAX_TRACKED) pending.remove(pending.keySet().iterator().next());
        }
        for (Runnable listener : listeners) listener.run();
    }

    static synchronized void restore(long id) {
        if (!pending.containsKey(id) && pending.size() < MAX_TRACKED)
            pending.put(id, ++sequence);
    }

    static synchronized Map<Long, Long> snapshot() {
        return new LinkedHashMap<>(pending);
    }

    static synchronized boolean current(long id, long token) {
        Long value = pending.get(id);
        return value != null && value == token;
    }

    static synchronized boolean finish(long id, long token) {
        if (!current(id, token)) return false;
        pending.remove(id);
        return true;
    }

    static void listen(Runnable listener) { listeners.add(listener); }
    static void unlisten(Runnable listener) { listeners.remove(listener); }

    static boolean active(long id, int status) {
        return status == DownloadManager.STATUS_PENDING || status == DownloadManager.STATUS_RUNNING
                || (id >= 0 && status == DownloadManager.STATUS_PAUSED);
    }

    /** 100 is reserved for a successfully published file, not a completed network copy. */
    static int percent(int status, long bytes, long total) {
        if (status == DownloadManager.STATUS_SUCCESSFUL) return 100;
        if (total <= 0) return -1;
        return (int) Math.max(0, Math.min(99, Math.floor(100.0 * bytes / total)));
    }

    static String label(long id, int status, long bytes, long total, int count) {
        String message;
        if (status == DownloadManager.STATUS_PENDING) message = "Preparing download…";
        else if (id >= 0 && status == DownloadManager.STATUS_PAUSED) message = "Waiting for connection…";
        else if (total > 0 && bytes >= total) message = "Saving video…";
        else {
            int progress = percent(status, bytes, total);
            message = progress < 0 ? "Downloading…" : progress + "%  Downloading…";
        }
        return count > 1 ? message + " (" + count + ")" : message;
    }
}
