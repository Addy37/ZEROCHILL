package com.webapp.crazyshit;

import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
        if (reset) checked.clear();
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
            busy = true;
            int token = ++generation;
            ShowsCollectionWarmCache.request(rail.getContext(), category, (url, page) -> {
                if (token != generation) return;
                tryImage(token, category, pos, BaddieHubRepository.coverChoices(category, !page.isEmpty()), 0);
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
                boolean accepted = portrait(art);
                // Glide forbids clearing/replacing a target inside its callback.
                rail.post(() -> {
                    if (token != generation) return;
                    if (accepted) finish(choice, pos);
                    else tryImage(token, category, pos, choices, index + 1);
                });
            }
            @Override public void onLoadFailed(Drawable error) {
                rail.post(() -> tryImage(token, category, pos, choices, index + 1));
            }
            @Override public void onLoadCleared(Drawable placeholder) {}
        };
        host.request(choice).priority(Priority.LOW).into(target);
    }

    static boolean portrait(Drawable art) {
        return art != null && art.getIntrinsicWidth() >= 48 &&
                BaddieHubRepository.isPortraitDimensions(art.getIntrinsicWidth(), art.getIntrinsicHeight(), 0);
    }

    private void finish(NativeContentItem choice, int pos) {
        checked.put(choice.url, choice);
        busy = false;
        boolean ready = !choice.imageUrl.isEmpty();
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.SHOWS,
                ready ? ZeroChillDiagnostics.Event.ARTWORK_READY : ZeroChillDiagnostics.Event.ARTWORK_OMITTED,
                SmartCacheDiagnostics.Provider.BADDIEHUB, 1);
        if (ready) host.resolved(pos);
        clearTarget();
        schedule();
    }
}
