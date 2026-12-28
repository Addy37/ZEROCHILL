package com.webapp.crazyshit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Provider metadata and already-recorded playback only. Never probes the media. */
final class GalleryDuration {
    private static final long MAX_MS = 100L * 60 * 60 * 1000 - 1;
    private static final Pattern HOURS = Pattern.compile("^(\\d{1,2}):([0-5]\\d):([0-5]\\d)$");
    private static final Pattern MINUTES = Pattern.compile("^(\\d{1,3}):([0-5]\\d)$");

    private GalleryDuration() {}

    /** YouTube-style label, or empty when this item has no duration metadata. */
    static String label(NativeContentItem item) {
        return label(item, 0);
    }

    static String label(NativeContentItem item, long watchedDurationMs) {
        if (item == null || !item.isVideo()) return "";
        long duration = item.galleryPost.durationMs;
        if (duration <= 0) {
            String clock = format(item.description);
            if (!clock.isEmpty()) return clock;
            duration = watchedDurationMs;
        }
        if (duration <= 0 || duration > MAX_MS) return "";
        long seconds = Math.max(1, duration / 1000);
        long minutes = seconds / 60;
        return (minutes >= 60 ? minutes / 60 + ":" + two(minutes % 60) : Long.toString(minutes))
                + ":" + two(seconds % 60);
    }

    private static String two(long number) {
        return number < 10 ? "0" + number : Long.toString(number);
    }

    /** For explicit duration fields only. Bare numbers are seconds unless the field specifies ms. */
    static long parseMillis(String raw, boolean milliseconds) {
        if (raw == null || raw.length() > 40) return 0;
        String value = raw.trim();
        if (value.isEmpty()) return 0;
        try {
            long millis;
            if (value.startsWith("PT")) {
                millis = java.time.Duration.parse(value).toMillis();
            } else if (value.contains(":")) {
                if (format(value).isEmpty()) return 0;
                long seconds = 0;
                for (String part : value.split(":")) seconds = seconds * 60 + Integer.parseInt(part);
                millis = seconds * 1000;
            } else {
                double number = Double.parseDouble(value);
                millis = Math.round(milliseconds ? number : number * 1000);
            }
            return millis > 0 && millis <= MAX_MS ? millis : 0;
        } catch (RuntimeException invalid) {
            return 0;
        }
    }

    /** Accepts MM:SS and H:MM:SS. Anything else, including captions, is not a duration. */
    static String format(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        Matcher hours = HOURS.matcher(value);
        if (hours.matches()) {
            int hour = Integer.parseInt(hours.group(1));
            return hour + ":" + hours.group(2) + ":" + hours.group(3);
        }
        Matcher minutes = MINUTES.matcher(value);
        if (minutes.matches()) {
            int minute = Integer.parseInt(minutes.group(1));
            return minute + ":" + minutes.group(2);
        }
        return "";
    }
}
