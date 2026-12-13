package com.webapp.crazyshit;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

/** OnlyFap Home recovery, ordered by viewport demand and independent of card lifetime. */
final class OnlyFapPortraitRecovery {
    private static final int MAX_DEMAND = 20;
    private static final long LOCAL_COOLDOWN_MS = 15_000L;
    private static final long ONLINE_COOLDOWN_MS = 120_000L;

    static final class Demand {
        final NativeContentItem creator;
        final boolean visible;

        Demand(NativeContentItem creator, boolean visible) {
            this.creator = creator;
            this.visible = visible;
        }
    }

    interface Loader {
        File load(NativeContentItem creator, boolean online) throws InterruptedException;
    }

    private final Map<String, File> ready = boundedMap();
    private final Map<String, Long> localAttempts = boundedMap();
    private final Map<String, Long> networkAttempts = boundedMap();
    private final Map<String, Long> failedPrimaries = boundedMap();
    private final Executor worker;
    private final Executor ui;
    private final LongSupplier clock;
    private final Loader loader;
    private final BiConsumer<String, File> delivery;
    private final java.util.function.BooleanSupplier online;
    private volatile Map<String, Demand> wanted = new LinkedHashMap<>();
    private boolean working;

    OnlyFapPortraitRecovery(Context context, BiConsumer<String, File> delivery) {
        this(CreatorAvatarFallback.COVER_IO, new Handler(Looper.getMainLooper())::post,
                SystemClock::elapsedRealtime, () -> connected(context),
                (creator, online) -> {
                    long start = SystemClock.elapsedRealtime();
                    File result = CreatorAvatarFallback.resolveHomePortrait(context, creator, online);
                    AppPerformance.record(result == null ? "OnlyFap portrait recovery miss"
                            : "OnlyFap portrait recovery hit", SystemClock.elapsedRealtime() - start);
                    return result;
                }, delivery);
    }

    OnlyFapPortraitRecovery(Executor worker, Executor ui, LongSupplier clock,
            java.util.function.BooleanSupplier online, Loader loader, BiConsumer<String, File> delivery) {
        this.worker = worker;
        this.ui = ui;
        this.clock = clock;
        this.online = online;
        this.loader = loader;
        this.delivery = delivery;
    }

    File ready(NativeContentItem creator) {
        return ready.get(CreatorAvatarFallback.homeProfile(creator));
    }

    void forget(NativeContentItem creator, File file) {
        ready.remove(CreatorAvatarFallback.homeProfile(creator), file);
    }

    void primaryFailed(String key) {
        failedPrimaries.put(key, clock.getAsLong());
    }

    boolean primaryCoolingDown(String key) {
        return !elapsed(failedPrimaries, key, clock.getAsLong(), ONLINE_COOLDOWN_MS);
    }

    void prioritize(List<Demand> demands) {
        Map<String, Demand> next = new LinkedHashMap<>();
        for (Demand demand : demands) {
            if (next.size() >= MAX_DEMAND) break;
            String key = CreatorAvatarFallback.homeProfile(demand.creator);
            if (!key.isEmpty() && !ready.containsKey(key)) next.putIfAbsent(key, demand);
        }
        wanted = next;
        pump();
    }

    void stop() {
        wanted = new LinkedHashMap<>();
    }

    void refreshLocal() {
        localAttempts.clear();
    }

    private void pump() {
        if (working) return;
        long now = clock.getAsLong();
        for (Map.Entry<String, Demand> entry : wanted.entrySet()) {
            String key = entry.getKey();
            Demand demand = entry.getValue();
            if (ready.containsKey(key)) continue;
            boolean remote = demand.visible && elapsed(networkAttempts, key, now, ONLINE_COOLDOWN_MS);
            if (!remote && !elapsed(localAttempts, key, now, LOCAL_COOLDOWN_MS)) continue;
            working = true;
            localAttempts.put(key, now);
            worker.execute(() -> {
                Demand current = wanted.get(key);
                boolean attemptedOnline = remote && current != null && current.visible;
                boolean connected = attemptedOnline && online.getAsBoolean();
                File found = null;
                try {
                    if (current != null) found = loader.load(current.creator, connected);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                } finally {
                    File result = found;
                    ui.execute(() -> complete(key, attemptedOnline, result));
                }
            });
            return;
        }
    }

    private void complete(String key, boolean attemptedOnline, File found) {
        working = false;
        if (attemptedOnline) networkAttempts.put(key, clock.getAsLong());
        if (found != null) {
            ready.put(key, found);
            if (wanted.containsKey(key)) delivery.accept(key, found);
        }
        pump();
    }

    private static boolean elapsed(Map<String, Long> attempts, String key, long now, long cooldown) {
        Long previous = attempts.get(key);
        return previous == null || now - previous >= cooldown;
    }

    private static boolean connected(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null) return false;
        Network network = manager.getActiveNetwork();
        if (network == null) return false;
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
        return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private static <V> Map<String, V> boundedMap() {
        return new LinkedHashMap<String, V>(32, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > 128;
            }
        };
    }
}
