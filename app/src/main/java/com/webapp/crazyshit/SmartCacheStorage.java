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
        if (files != null) for (File file : files) total += file.length();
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
        if (free < RESERVE || needed > free - RESERVE) return "Device storage reserve reached";
        long cap = limit(context);
        if (cap != 0 && used(context) - target.length() + bytes > cap) return "Smart Cache storage limit reached";
        return "";
    }

    static void record(long previous, long current) {
        if (used >= 0) used = Math.max(0, used - previous + current);
    }
}
