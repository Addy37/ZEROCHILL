package com.webapp.crazyshit;

import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Priority;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Decode at most two nearby home portraits at a time using the display request's cache key. */
final class OnlyFapArtworkQueue {
    static final class Artwork {
        final String key;
        final Supplier<RequestBuilder<Drawable>> request;
        Artwork(String key, Supplier<RequestBuilder<Drawable>> request) {
            this.key = key;
            this.request = request;
        }
    }

    private final RequestManager glide;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, CustomTarget<Drawable>> running = new LinkedHashMap<>();
    private final Map<String, Long> recent = new LinkedHashMap<>(16, .75f, true);
    private List<Artwork> runway = java.util.Collections.emptyList();
    private int limit;
    private long serviceMs;

    OnlyFapArtworkQueue(RequestManager glide) { this.glide = glide; }

    void prioritize(List<Artwork> next, int concurrent) {
        runway = next;
        limit = concurrent;
        pump();
    }

    long serviceMs() { return serviceMs; }

    void clear() {
        runway = java.util.Collections.emptyList();
        for (CustomTarget<Drawable> target : running.values()) glide.clear(target);
        running.clear();
    }

    private void pump() {
        for (Artwork artwork : runway) {
            if (running.size() >= limit) return;
            if (!running.containsKey(artwork.key)
                    && recent.getOrDefault(artwork.key, 0L) <= SystemClock.uptimeMillis()) start(artwork);
        }
    }

    private void start(Artwork artwork) {
        long started = SystemClock.uptimeMillis();
        CustomTarget<Drawable> target = new CustomTarget<Drawable>() {
            @Override public void onResourceReady(@NonNull Drawable resource,
                    @Nullable Transition<? super Drawable> transition) {
                main.post(() -> done(artwork.key, this, started, true));
            }

            @Override public void onLoadFailed(@Nullable Drawable error) {
                main.post(() -> done(artwork.key, this, started, false));
            }

            @Override public void onLoadCleared(@Nullable Drawable placeholder) { }
        };
        running.put(artwork.key, target);
        try {
            artwork.request.get().priority(Priority.LOW).into(target);
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            main.post(() -> done(artwork.key, target, started, false));
        }
    }

    private void done(String key, CustomTarget<Drawable> target, long started, boolean success) {
        if (running.get(key) != target) return;
        running.remove(key);
        long now = SystemClock.uptimeMillis();
        long elapsed = Math.max(1, now - started);
        serviceMs = serviceMs == 0 ? elapsed : (serviceMs * 3 + elapsed) / 4;
        recent.put(key, now + (success ? 120_000L : 20_000L));
        if (recent.size() > 160) recent.remove(recent.keySet().iterator().next());
        glide.clear(target);
        pump();
    }
}
