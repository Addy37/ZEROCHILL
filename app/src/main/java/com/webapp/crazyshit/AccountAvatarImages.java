package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;

import com.bumptech.glide.Glide;

import java.util.WeakHashMap;

/** Binds uploaded avatars and refreshes displayed account images after a local update. */
final class AccountAvatarImages {
    private static final WeakHashMap<ImageView, String> displayed = new WeakHashMap<>();

    static void bind(ImageView view, String userId, String path) {
        bind(view, userId, path, AppearanceTheme.accent(view.getContext()));
    }

    static void bind(ImageView view, String userId, String path, int accent) {
        bindUrl(view, userId, ZeroChillAccountRepository.avatarUrl(path), accent);
    }

    static void track(ImageView view, String userId) {
        if (userId == null || userId.isEmpty()) displayed.remove(view);
        else displayed.put(view, userId);
    }

    static void bindUrl(ImageView view, String userId, String url) {
        bindUrl(view, userId, url, AppearanceTheme.accent(view.getContext()));
    }

    private static void bindUrl(ImageView view, String userId, String url, int accent) {
        track(view, userId);
        Glide.with(view).clear(view);
        view.clearColorFilter();
        view.setPadding(0, 0, 0, 0);
        Drawable fallback = new MascotPlaceholder(view.getContext(), accent);
        if (url.isEmpty()) {
            view.setImageDrawable(fallback);
        } else {
            Glide.with(view).load(url).circleCrop().transition(ThumbnailFades.avatar())
                    .placeholder(fallback).error(fallback).into(view);
        }
    }

    static void changed(String userId, String path) {
        Runnable update = () -> {
            for (java.util.Map.Entry<ImageView, String> item : new java.util.ArrayList<>(displayed.entrySet())) {
                ImageView view = item.getKey();
                if (view == null || !userId.equals(item.getValue())) continue;
                Context context = view.getContext();
                if (context instanceof android.app.Activity
                        && (((android.app.Activity) context).isDestroyed()
                        || ((android.app.Activity) context).isFinishing())) continue;
                bind(view, userId, path);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) update.run();
        else new Handler(Looper.getMainLooper()).post(update);
    }

    private static final class MascotPlaceholder extends Drawable {
        private final WizardMascotArt art;
        private int opacity = 255;

        MascotPlaceholder(Context context, int accent) { art = new WizardMascotArt(context, accent); }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float size = Math.min(bounds.width(), bounds.height()) * .93f;
            int layer = opacity < 255
                    ? canvas.saveLayerAlpha(bounds.left, bounds.top, bounds.right, bounds.bottom, opacity) : 0;
            art.draw(canvas, bounds.exactCenterX() - size / 2f, bounds.exactCenterY() - size / 2f,
                    size, WizardMascotArt.POPCORN, .7f);
            if (layer != 0) canvas.restoreToCount(layer);
        }

        @Override public void setAlpha(int alpha) { opacity = alpha; invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter colorFilter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
