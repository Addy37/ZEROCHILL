package com.webapp.crazyshit;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One settled, on-screen category at a time. Never resolve a playable URL to choose a cover. */
final class ShowsBaddieCovers {
    interface Host {
        NativeContentItem category(int position);
        RequestBuilder<Drawable> request(NativeContentItem choice);
        void resolved(int position);
    }

    private final RecyclerView rail;
    private final Host host;
    private final Map<String, NativeContentItem> checked = new HashMap<>();
    private final Set<String> claimed = new HashSet<>();
    private final List<int[]> samples = new ArrayList<>();
    private final Map<String, Long> retryAt = new HashMap<>();
    private boolean loadFailed;
    private final Rect visible = new Rect();
    private final Runnable settle = this::next;
    private CustomTarget<Drawable> target;
    private int generation;
    private boolean busy;

    ShowsBaddieCovers(RecyclerView rail, Host host) {
        this.rail = rail;
        this.host = host;
    }

    NativeContentItem verified(NativeContentItem item) {
        NativeContentItem result = checked.get(item.url);
        return result == null || result.imageUrl.isEmpty() ? null : result;
    }

    NativeContentItem display(NativeContentItem item) {
        NativeContentItem result = checked.get(item.url);
        return result != null ? result : item.withCategoryCover("");
    }

    void stop(boolean reset) {
        generation++;
        busy = false;
        rail.removeCallbacks(settle);
        clearTarget();
        if (reset) {
            checked.clear();
            claimed.clear();
            samples.clear();
            retryAt.clear();
        }
    }

    private void clearTarget() {
        if (target != null) Glide.with(rail.getContext().getApplicationContext()).clear(target);
        target = null;
    }

    void schedule() {
        if (busy) return;
        rail.removeCallbacks(settle);
        rail.postDelayed(settle, 140);
    }

    private boolean visible(View child) {
        return child != null && child.isShown() && child.getGlobalVisibleRect(visible)
                && visible.width() >= child.getWidth() / 3 && visible.height() >= child.getHeight() / 4;
    }

    private void next() {
        if (!rail.isAttachedToWindow() || rail.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) return;
        for (int i = 0; i < rail.getChildCount(); i++) {
            View child = rail.getChildAt(i);
            int pos = rail.getChildAdapterPosition(child);
            if (pos == RecyclerView.NO_POSITION || !visible(child)) continue;
            NativeContentItem category = host.category(pos);
            if (checked.containsKey(category.url) || BaddieHubRepository.categorySlug(category.url).isEmpty()) continue;
            Long retry = retryAt.get(category.url);
            if (retry != null && SystemClock.elapsedRealtime() < retry) continue;
            busy = true;
            int token = ++generation;
            ShowsCollectionWarmCache.request(rail.getContext(), category, (url, page) -> {
                if (token != generation) return;
                loadFailed = page.isEmpty();
                List<String> choices = BaddieHubRepository.coverChoices(category, !page.isEmpty(), claimed);
                tryImage(token, category, pos, choices, 0);
            });
            return;
        }
    }

    private void tryImage(int token, NativeContentItem category, int pos, List<String> choices, int index) {
        if (token != generation) return;
        clearTarget();
        RecyclerView.ViewHolder holder = rail.findViewHolderForAdapterPosition(pos);
        if (holder == null || !visible(holder.itemView)) {
            busy = false;
            schedule();
            return;
        }
        if (index >= choices.size()) {
            finish(category.withCategoryCover(""), pos);
            return;
        }
        NativeContentItem choice = category.withCategoryCover(choices.get(index));
        target = new CustomTarget<Drawable>() {
            @Override public void onResourceReady(@NonNull Drawable art, Transition<? super Drawable> transition) {
                boolean tall = portrait(art);
                int[] pixels = tall ? sample(art) : null;
                // Glide forbids clearing/replacing a target inside its callback.
                rail.post(() -> {
                    if (token != generation) return;
                    if (tall && claim(choice.imageUrl, pixels)) finish(choice, pos);
                    else tryImage(token, category, pos, choices, index + 1);
                });
            }
            @Override public void onLoadFailed(Drawable error) {
                rail.post(() -> {
                    if (token != generation) return;
                    loadFailed = true;
                    tryImage(token, category, pos, choices, index + 1);
                });
            }
            @Override public void onLoadCleared(Drawable placeholder) {}
        };
        host.request(choice).priority(Priority.LOW).into(target);
    }

    static boolean portrait(Drawable art) {
        return art != null && art.getIntrinsicWidth() >= 48 &&
                BaddieHubRepository.isPortraitDimensions(art.getIntrinsicWidth(), art.getIntrinsicHeight(), 0);
    }

    // Different CDN URLs can still serve the same thumbnail. Retain 24 RGB samples per
    // accepted cover, never a drawable or a Glide-owned bitmap. Read only on portrait decode.
    private static int[] sample(Drawable art) {
        if (!(art instanceof BitmapDrawable)) return null;
        Bitmap bitmap = ((BitmapDrawable) art).getBitmap();
        if (bitmap == null || bitmap.isRecycled() || bitmap.getConfig() == Bitmap.Config.HARDWARE) return null;
        int[] pixels = new int[24];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = bitmap.getPixel((2 * (i % 4) + 1) * bitmap.getWidth() / 8,
                    (2 * (i / 4) + 1) * bitmap.getHeight() / 12);
        }
        return pixels;
    }

    private boolean claim(String url, int[] pixels) {
        if (!claimed.add(BaddieHubRepository.coverKey(url))) return false;
        if (pixels == null) return true;
        boolean blank = true;
        for (int pixel : pixels) {
            if (Color.alpha(pixel) > 16 && pixel != pixels[0]) {
                blank = false;
                break;
            }
        }
        if (blank) return false;
        for (int[] other : samples) {
            // Tolerate minor JPEG and scale differences while keeping similar palettes distinct.
            int limit = pixels.length * 3 * 7;
            for (int i = 0; i < pixels.length && limit >= 0; i++) {
                limit -= Math.abs(Color.red(other[i]) - Color.red(pixels[i]))
                        + Math.abs(Color.green(other[i]) - Color.green(pixels[i]))
                        + Math.abs(Color.blue(other[i]) - Color.blue(pixels[i]));
            }
            if (limit >= 0) return false;
        }
        samples.add(pixels);
        return true;
    }

    private void finish(NativeContentItem choice, int pos) {
        busy = false;
        boolean ready = !choice.imageUrl.isEmpty();
        // An empty warm-cache callback or transient decode failure gets one more chance
        // on a later visible pass. A real lack of portraits remains a title-only card.
        if (!ready && loadFailed && !retryAt.containsKey(choice.url)) {
            retryAt.put(choice.url, SystemClock.elapsedRealtime() + 30_000L);
        } else {
            retryAt.remove(choice.url);
            checked.put(choice.url, choice);
        }
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHOWS,
                ready ? ZeroChillDiagnostics.Event.ARTWORK_READY : ZeroChillDiagnostics.Event.ARTWORK_OMITTED,
                SmartCacheDiagnostics.Provider.BADDIEHUB, 1);
        if (ready) host.resolved(pos);
        clearTarget();
        schedule();
    }
}
