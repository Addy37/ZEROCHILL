package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomViewTarget;
import com.bumptech.glide.request.transition.Transition;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared by Library, the profile editor and member headers. Only confirmed server choices are cached. */
final class LibraryBanner {
    private static final String OWNER = "banner_owner", TOKEN = "banner_token";
    private static final ExecutorService ENCODER = Executors.newSingleThreadExecutor();
    private static String lastOwner = "";
    private static long retryAfter;
    private static volatile int revision;

    private LibraryBanner() {}

    static boolean isPhoto(String id) { return id != null && ProfileBannerUpload.isPhoto(id); }

    static synchronized String selected(Context context, String owner) {
        SharedPreferences cache = AccountProfileCache.preferences(context);
        return !owner.isEmpty() && owner.equals(cache.getString(OWNER, "")) ? cache.getString(TOKEN, "") : "";
    }

    static synchronized void cache(Context context, String owner, String token) {
        if (owner.isEmpty() || !owner.equals(ZeroChillSessionStore.currentUserId(context))
                || token == null || (!isPhoto(token) && !ProfileBannerUpload.isPreset(token))) return;
        AccountProfileCache.preferences(context).edit().putString(OWNER, owner).putString(TOKEN, token).apply();
    }

    static int revision() { return revision; }

    static synchronized void cacheRead(Context context, String owner, String token, int atStart) {
        if (atStart == revision) cache(context, owner, token);
    }

    // A fresh install or another device can change this. Never poll while scrolling.
    static void hydrate(Context context) {
        String owner = ZeroChillSessionStore.currentUserId(context);
        if (owner.isEmpty() || !ZeroChillAccountRepository.isConfigured()) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (owner.equals(lastOwner) && now < retryAfter) return;
        lastOwner = owner;
        retryAfter = now + 30_000L;
        int before = revision;
        Context app = context.getApplicationContext();
        ZeroChillAccountRepository.fetchBanner(app, owner, (token, error) -> {
            if (error != null) return;
            cacheRead(app, owner, token, before);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (owner.equals(lastOwner)) retryAfter = android.os.SystemClock.elapsedRealtime() + 600_000L;
            });
        });
    }

    static void publishPreset(Context context, String owner, String id, ZeroChillSocialRepository.Callback<Boolean> cb) {
        publish(context.getApplicationContext(), owner, id, null, cb);
    }

    static void publishPhoto(Context context, String owner, Bitmap output, ZeroChillSocialRepository.Callback<Boolean> cb) {
        Context app = context.getApplicationContext();
        ENCODER.execute(() -> {
            try {
                byte[] jpeg = compress(output);
                publish(app, owner, null, jpeg, cb);
            } catch (IOException | RuntimeException failure) {
                cb.complete(false, failure);
            } finally { output.recycle(); }
        });
    }

    static byte[] compress(Bitmap crop) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        // Match the existing public profile image bucket limit. Never upload the original or EXIF.
        for (int quality : new int[]{90, 80, 68, 52}) {
            buffer.reset();
            if (!crop.compress(Bitmap.CompressFormat.JPEG, quality, buffer)) break;
            if (buffer.size() <= ProfileBannerUpload.MAX_BYTES) return buffer.toByteArray();
        }
        throw new IOException("Unable to prepare banner.");
    }

    private static void publish(Context app, String owner, String preset, byte[] jpeg,
                                ZeroChillSocialRepository.Callback<Boolean> cb) {
        ZeroChillAccountRepository.saveBanner(app, owner, preset, jpeg, (token, error) -> {
            if (error != null || token == null || !owner.equals(ZeroChillSessionStore.currentUserId(app))) {
                if (error != null) ZeroChillDiagnostics.failure(ZeroChillDiagnostics.Area.LIBRARY,
                        SmartCacheDiagnostics.Provider.UNKNOWN, SmartCacheDiagnostics.Stage.STORAGE, error);
                cb.complete(false, error != null ? error : new IllegalStateException("Account changed."));
                return;
            }
            synchronized (LibraryBanner.class) {
                revision++;
                cache(app, owner, token);
            }
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.LIBRARY,
                    ZeroChillDiagnostics.Event.MODE_CHANGED, isPhoto(token) ? 3 : 4);
            cb.complete(true, null);
        });
    }

    static void bindPublic(LibraryCoverArtwork art, String owner, String token) {
        art.setBanner(token, true);
        bindPhoto(art, owner, token);
    }

    static void bindPhoto(LibraryCoverArtwork art, String owner, String token) {
        String path = isPhoto(token) ? ProfileBannerUpload.path(owner, token) : "";
        if (path.equals(art.bannerRequest)) return;
        clearPublic(art);
        if (path.isEmpty()) return;
        art.bannerRequest = path;
        art.bannerTarget = new CustomViewTarget<LibraryCoverArtwork, Bitmap>(art) {
            @Override protected void onResourceCleared(Drawable placeholder) { art.setPhoto(null); }
            @Override public void onLoadFailed(Drawable error) {
                if (path.equals(art.bannerRequest)) {
                    art.setPhoto(null);
                    art.bannerRequest = "";
                }
            }
            @Override public void onResourceReady(Bitmap photo, Transition<? super Bitmap> transition) {
                if (path.equals(art.bannerRequest)) art.setPhoto(photo);
            }
        };
        // Immutable object names prevent Glide serving an earlier crop on replacement.
        Glide.with(art).asBitmap().load(ZeroChillAccountRepository.avatarUrl(path))
                .disallowHardwareConfig().override(1440, 576).fitCenter().into(art.bannerTarget);
    }

    static void clearPublic(LibraryCoverArtwork art) {
        art.bannerRequest = "";
        if (art.bannerTarget != null) {
            Glide.with(art.getContext().getApplicationContext()).clear(art.bannerTarget);
            art.bannerTarget = null;
        }
        art.setPhoto(null);
    }

    static void draw(Canvas canvas, Bitmap image, int width, int height, float x, float y, float zoom,
                     RectF bounds, Paint paint) {
        float scale = Math.max(width / (float) image.getWidth(), height / (float) image.getHeight()) * zoom;
        float w = scale * image.getWidth(), h = scale * image.getHeight();
        float left = (width - w) * x, top = (height - h) * y;
        bounds.set(left, top, left + w, top + h);
        canvas.drawBitmap(image, null, bounds, paint);
    }
}
