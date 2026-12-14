package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

/** Local observations only. Never infer availability from a name or a search listing. */
final class CreatorProfileAvailability {
    private static final String PREFS = "creator_profile_availability_v1";
    static final int MAX_RECORDS = 512;
    static final long MISSING_TTL = 7L * 24 * 60 * 60 * 1000;
    static final long LOADED_TTL = 24L * 60 * 60 * 1000;
    enum Status { UNKNOWN, LOADED, MISSING }
    private static final Object LOCK = new Object();

    private CreatorProfileAvailability() {}

    static String key(String url) {
        String profile = OnlyFapCreatorResults.profileKey(url);
        if (profile.isEmpty()) return "";
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(profile.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : bytes) hex.append(Character.forDigit((b & 255) >>> 4, 16))
                    .append(Character.forDigit(b & 15, 16));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) { return ""; }
    }

    static Status status(Object value, long now) {
        if (!(value instanceof Long)) return Status.UNKNOWN;
        long stored = (Long) value;
        if (stored == Long.MIN_VALUE || stored == 0) return Status.UNKNOWN;
        long at = Math.abs(stored);
        long ttl = stored < 0 ? MISSING_TTL : LOADED_TTL;
        if (at > now || now - at >= ttl) return Status.UNKNOWN;
        return stored < 0 ? Status.MISSING : Status.LOADED;
    }

    static Map<String, Status> snapshot(Context context) {
        if (context == null) return Collections.emptyMap();
        try {
            Map<String, Status> result = new HashMap<>();
            long now = System.currentTimeMillis();
            for (Map.Entry<String, ?> entry : preferences(context).getAll().entrySet()) {
                Status state = status(entry.getValue(), now);
                if (state != Status.UNKNOWN) result.put(entry.getKey(), state);
            }
            return Collections.unmodifiableMap(result);
        } catch (RuntimeException unavailable) { return Collections.emptyMap(); }
    }

    static boolean hidden(Map<String, Status> observations, NativeContentItem item) {
        if (observations.isEmpty() || !FapelloRepository.isModelUrl(item.url)
                || status(observations, item.url) != Status.MISSING) return false;
        for (String url : item.creatorProfileUrls) {
            if ((BunkrRepository.isAlbumUrl(url) || !SmartCacheIdentity.providerKey(url).isEmpty())
                    && status(observations, url) != Status.MISSING) return false;
        }
        return true;
    }

    // Watch only local observations. Batch preference callbacks and wake at the next expiry.
    static final class Watch implements SharedPreferences.OnSharedPreferenceChangeListener {
        private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        private final Runnable changed;
        private SharedPreferences prefs;
        private final Runnable refresh = this::refresh;

        Watch(Runnable changed) { this.changed = changed; }

        void start(Context context) {
            prefs = preferences(context);
            prefs.registerOnSharedPreferenceChangeListener(this);
            scheduleExpiry();
        }

        void stop() {
            if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(this);
            prefs = null;
            main.removeCallbacks(refresh);
        }

        @Override public void onSharedPreferenceChanged(SharedPreferences source, String key) {
            if (source != prefs) return;
            main.removeCallbacks(refresh);
            main.post(refresh);
        }

        private void refresh() {
            if (prefs == null) return;
            scheduleExpiry();
            changed.run();
        }

        private void scheduleExpiry() {
            main.removeCallbacks(refresh);
            long now = System.currentTimeMillis();
            long delay = Long.MAX_VALUE;
            for (Object value : prefs.getAll().values()) {
                Status state = status(value, now);
                if (state != Status.MISSING) continue;
                delay = Math.min(delay, MISSING_TTL - (now - Math.abs((Long) value)));
            }
            if (delay != Long.MAX_VALUE) main.postDelayed(refresh, delay);
        }
    }

    static boolean confirmedMissing(Context context, String url) {
        if (context == null || !FapelloRepository.isModelUrl(url)) return false;
        String key = key(url);
        if (key.isEmpty()) return false;
        try {
            return status(preferences(context).getLong(key, 0L), System.currentTimeMillis()) == Status.MISSING;
        } catch (RuntimeException unavailable) { return false; }
    }

    static Status status(Map<String, Status> observations, String profileUrl) {
        return observations.getOrDefault(key(profileUrl), Status.UNKNOWN);
    }

    static void record(Context context, String url, Status state) {
        if (context == null || state == Status.UNKNOWN || Thread.currentThread().isInterrupted()) return;
        String key = key(url);
        if (key.isEmpty()) return;
        synchronized (LOCK) {
            try {
                long now = System.currentTimeMillis();
                SharedPreferences prefs = preferences(context);
                Map<String, ?> old = prefs.getAll();
                SharedPreferences.Editor edit = prefs.edit();
                ArrayList<Map.Entry<String, ?>> retained = new ArrayList<>();
                for (Map.Entry<String, ?> entry : old.entrySet()) {
                    if (entry.getKey().equals(key)) continue;
                    if (status(entry.getValue(), now) == Status.UNKNOWN) edit.remove(entry.getKey());
                    else retained.add(entry);
                }
                retained.sort(Comparator.comparingLong(entry -> Math.abs((Long) entry.getValue())));
                for (int i = 0; i < retained.size() - MAX_RECORDS + 1; i++)
                    edit.remove(retained.get(i).getKey());
                edit.putLong(key, state == Status.MISSING ? -now : now).apply();
            } catch (RuntimeException ignored) {
                // Availability observations never block a gallery or change user data.
            }
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
