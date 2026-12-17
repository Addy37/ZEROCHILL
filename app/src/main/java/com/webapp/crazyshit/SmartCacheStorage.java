package com.webapp.crazyshit;

import android.content.Context;
import java.io.File;

/** Shared budget for explicit preview files and prepared metadata, not downloads or other app data. */
final class SmartCacheStorage {
    static final long GB = 1024L * 1024 * 1024;
    static final long DEFAULT_LIMIT = 2 * GB;
    static final long RESERVE = 5 * GB;
    static final Object LOCK = new Object();
    static final long[] LIMITS = {GB / 2, GB, 2 * GB, 5 * GB, 10 * GB, 20 * GB, 0};
    static final String[] LABELS = {"512 MB", "1 GB", "2 GB (default)", "5 GB", "10 GB", "20 GB", "Unlimited"};
    private static long used = -1;
    private static final long RECENT_MS = 10 * 60 * 1000L;

    private SmartCacheStorage() {}

    static long limit(Context context) {
        long value = context.getSharedPreferences("smart_cache_settings", 0).getLong("limit_bytes", DEFAULT_LIMIT);
        for (long option : LIMITS) if (option == value) return value;
        return DEFAULT_LIMIT;
    }

    static int selected(Context context) {
        long limit = limit(context);
        for (int i = 0; i < LIMITS.length; i++) if (LIMITS[i] == limit) return i;
        return 2;
    }

    static void setLimit(Context context, int position) {
        if (position >= 0 && position < LIMITS.length)
            context.getSharedPreferences("smart_cache_settings", 0).edit()
                    .putLong("limit_bytes", LIMITS[position]).apply();
    }

    private static long bytes(File directory, String suffix) {
        File[] files = directory.listFiles((dir, name) -> name.endsWith(suffix));
        long total = 0;
        if (files != null) for (File file : files) if (file.isFile()) total += file.length();
        return total;
    }

    static long used(Context context) {
        synchronized (LOCK) {
            if (used < 0) {
                File root = context.getNoBackupFilesDir();
                used = bytes(new File(root, "prepared_gallery_thumbnails"), ".jpg")
                        + bytes(new File(root, "prepared_gallery_indexes"), ".json");
            }
            return used;
        }
    }

    // Caller holds LOCK for the complete check / publish / record transaction.
    static String blocked(Context context, File target, long bytes, boolean alreadyOnDisk) {
        long free = context.getNoBackupFilesDir().getUsableSpace();
        long needed = alreadyOnDisk ? 0 : bytes;
        if (free < RESERVE || needed > free - RESERVE) {
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.STORAGE, ZeroChillDiagnostics.Event.STORAGE_BLOCK, 1);
            return "Device storage reserve reached";
        }
        long cap = limit(context);
        if (cap != 0 && used(context) - target.length() + bytes > cap) {
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.STORAGE, ZeroChillDiagnostics.Event.STORAGE_BLOCK, 2);
            return "Smart Cache storage limit reached";
        }
        return "";
    }

    static boolean stillBlocked(Context context, String reason, long oldLimit, long oldUsed, long oldFree) {
        if ("Smart Cache storage limit reached".equals(reason)) {
            long current = limit(context);
            return current > 0 && current <= oldLimit && used(context) >= oldUsed;
        }
        return context.getNoBackupFilesDir().getUsableSpace() <= Math.max(RESERVE, oldFree);
    }

    static boolean belowDeviceReserve(Context context) {
        return context.getNoBackupFilesDir().getUsableSpace() < RESERVE;
    }

    static boolean cleanupNeeded(Context context) {
        long cap = limit(context);
        return belowDeviceReserve(context) || (cap > 0 && used(context) >= cap - cap / 10);
    }

    static boolean recentlyUsed(long lastAccess, long now) {
        return lastAccess > 0 && now - lastAccess < RECENT_MS;
    }

    /** Caller serializes queue mutations and confirms that no preparation is active.
     * Retain shared previews and unknown legacy indexes; fail closed on an unreadable index. */
    static boolean removeGallery(Context context, String session) {
        if (session == null || !session.matches("[a-zA-Z0-9_-]{1,100}")) return false;
        synchronized (LOCK) {
            File directory = new File(context.getNoBackupFilesDir(), "prepared_gallery_indexes");
            File target = new File(directory, session + ".json");
            File backup = new File(directory, target.getName() + ".bak");
            if (new File(directory, target.getName() + ".new").exists()) return false;
            if (!target.isFile() && !backup.isFile()) return true;
            File[] entries = directory.listFiles();
            if (entries == null) return false;
            java.util.HashSet<File> indexes = new java.util.HashSet<>();
            for (File entry : entries) {
                String name = entry.getName();
                // An interrupted AtomicFile write may contain references absent from its base.
                if (name.endsWith(".json.new")) return false;
                if (name.endsWith(".json")) indexes.add(entry);
                if (name.endsWith(".json.bak"))
                    indexes.add(new File(directory, name.substring(0, name.length() - 4)));
            }
            java.util.HashSet<String> candidates = new java.util.HashSet<>();
            java.util.HashSet<String> retained = new java.util.HashSet<>();
            try {
                for (File index : indexes) {
                    File indexBackup = new File(directory, index.getName() + ".bak");
                    if (index.length() > 16L * 1024 * 1024
                            || indexBackup.length() > 16L * 1024 * 1024) return false;
                    org.json.JSONObject data = new org.json.JSONObject(new String(
                            new android.util.AtomicFile(index).readFully(), java.nio.charset.StandardCharsets.UTF_8));
                    org.json.JSONArray items = data.optJSONArray("items");
                    if (items == null || items.length() > GalleryIndexQueue.MAX_ITEMS) return false;
                    java.util.Set<String> destination = index.equals(target) ? candidates : retained;
                    for (int i = 0; i < items.length(); i++) {
                        org.json.JSONObject encoded = items.optJSONObject(i);
                        if (encoded == null) return false;
                        NativeContentItem item = ContentItemCodec.decode(encoded);
                        if (PreparedGalleryThumbnails.eligible(item)) {
                            File preview = PreparedGalleryThumbnails.file(context, item);
                            destination.add(preview.getName());
                            destination.add(PreparedGalleryThumbnails.landscapeFile(preview).getName());
                        }
                    }
                }
            } catch (Exception unreadable) { return false; }
            long previous = target.length();
            if (!target.delete()) return false;
            record(previous, 0);
            candidates.removeAll(retained);
            File previews = new File(context.getNoBackupFilesDir(), "prepared_gallery_thumbnails");
            for (String name : candidates) {
                File file = new File(previews, name);
                long size = file.length();
                if (file.isFile() && file.delete()) record(size, 0);
            }
            // AtomicFile may have restored a backup while scanning. Recount on next use.
            used = -1;
            return true;
        }
    }

    static void record(long previous, long current) {
        if (used >= 0) used = Math.max(0, used - previous + current);
    }
}
