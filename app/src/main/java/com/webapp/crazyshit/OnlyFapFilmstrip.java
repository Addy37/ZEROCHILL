package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import java.io.File;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/** On-demand viewer navigation. Missing previews remain numbered, tappable stops. */
final class OnlyFapFilmstrip extends RecyclerView {
    // 62 x 82 dp inside the existing 4 dp gutter and 5 dp outer padding.
    static final int HEIGHT_DP = 92;
    private static final int CELL_DP = 66;
    private final Consumer<String> playbackReady = url -> refreshVisible(url::equals);
    private final PreparedGalleryThumbnails.Listener prepared = files -> refreshVisible(files::containsKey);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IntFunction<NativeContentItem> itemAt;
    private final IntConsumer jump;
    private final Executor io;
    private final RequestManager glide;
    private final LinearLayoutManager layout;
    private final int accent;
    private int count, current;

    OnlyFapFilmstrip(Context context, IntFunction<NativeContentItem> itemAt, IntConsumer jump, Executor io) {
        super(context);
        this.itemAt = itemAt;
        this.jump = jump;
        this.io = io;
        accent = AppearanceTheme.accent(context);
        glide = Glide.with(context);
        layout = new LinearLayoutManager(context, HORIZONTAL, false);
        layout.setItemPrefetchEnabled(false);
        setLayoutManager(layout);
        setItemAnimator(null);
        setItemViewCacheSize(0);
        setBackground(OnlyFapViewerChrome.watchGlass(context, 18));
        setPadding(dp(5), dp(5), dp(5), dp(5));
        setOverScrollMode(OVER_SCROLL_NEVER);
        setContentDescription("Gallery filmstrip");
    }

    void show(int selected, int size) {
        int old = current;
        boolean resized = count != size;
        current = selected;
        count = size;
        boolean opening = getAdapter() == null;
        if (opening) {
            setAdapter(new StripAdapter());
            BunkrMediaPreview.addPlaybackPreviewListener(playbackReady);
            PreparedGalleryThumbnails.addListener(prepared);
        } else if (resized) {
            getAdapter().notifyDataSetChanged();
        } else {
            // A session can replace artwork or reorder items without changing its size.
            for (int i = 0; i < getChildCount(); i++) {
                Frame frame = (Frame) getChildViewHolder(getChildAt(i));
                int index = frame.getBindingAdapterPosition();
                if (index == NO_POSITION) continue;
                if (frame.item != itemAt.apply(index)) getAdapter().notifyItemChanged(index);
                else frame.select(index == current);
            }
        }
        if (opening || current != old) center(((View) getParent()).getWidth());
    }

    private void center(int width) {
        layout.scrollToPositionWithOffset(current, Math.max(0, (width - dp(CELL_DP)) / 2 - dp(5)));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw && count > 0 && getAdapter() != null) center(w);
    }

    private void refreshVisible(Predicate<String> matches) {
        for (int i = 0; i < getChildCount(); i++) {
            Frame frame = (Frame) getChildViewHolder(getChildAt(i));
            if (frame.item != null && matches.test(frame.item.url) && frame.visible()) {
                frame.cancel();
                frame.preview();
            }
        }
    }

    // LayoutManager may attach extra children during a fling. Only the viewport owns work.
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        updateViewport();
    }

    @Override public void onScrolled(int dx, int dy) {
        super.onScrolled(dx, dy);
        updateViewport();
    }

    private void updateViewport() {
        for (int i = 0; i < getChildCount(); i++) {
            Frame frame = (Frame) getChildViewHolder(getChildAt(i));
            if (frame.visible()) frame.preview();
            else if (frame.lookup != null) frame.cancel();
        }
    }

    void clear() {
        BunkrMediaPreview.removePlaybackPreviewListener(playbackReady);
        PreparedGalleryThumbnails.removeListener(prepared);
        stopScroll();
        setAdapter(null);
        main.removeCallbacksAndMessages(null);
    }

    private final class StripAdapter extends Adapter<Frame> {
        @Override public int getItemCount() { return count; }
        @Override public Frame onCreateViewHolder(ViewGroup parent, int type) { return new Frame(); }
        @Override public void onViewDetachedFromWindow(Frame frame) { frame.cancel(); }
        @Override public void onViewRecycled(Frame frame) {
            frame.cancel();
            frame.item = null;
        }
        @Override public void onBindViewHolder(Frame frame, int index) {
            frame.cancel();
            frame.item = itemAt.apply(index);
            boolean video = frame.item != null && frame.item.isVideo();
            frame.itemView.setContentDescription((video ? "Video " : "Photo ") + (index + 1) + " of " + count);
            frame.number.setText(Integer.toString(index + 1));
            frame.select(index == current);
            frame.video.setVisibility(video ? VISIBLE : GONE);
        }
    }

    private final class Frame extends ViewHolder {
        final ImageView image, video;
        final TextView number;
        final GradientDrawable rim, chip;
        NativeContentItem item;
        FutureTask<Void> lookup;
        int binding;

        Frame() {
            super(new FrameLayout(OnlyFapFilmstrip.this.getContext()));
            FrameLayout cell = (FrameLayout) itemView;
            Context context = cell.getContext();
            cell.setLayoutParams(new LayoutParams(dp(CELL_DP), -1));
            cell.setPadding(dp(2), 0, dp(2), 0);
            image = new ImageView(context);
            image.setBackground(BrowseUi.rounded(context, 0xff262634, 12));
            image.setClipToOutline(true);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            rim = BrowseUi.rounded(context, Color.TRANSPARENT, 12);
            image.setForeground(rim);
            cell.addView(image, new FrameLayout.LayoutParams(-1, -1));
            video = new ImageView(context);
            video.setImageResource(R.drawable.ic_player_play);
            video.setBackground(BrowseUi.rounded(context, 0xb0000000, 10));
            FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.TOP | Gravity.END);
            corner.setMargins(dp(4), dp(4), dp(4), 0);
            cell.addView(video, corner);
            chip = BrowseUi.rounded(context, 0xd4070710, 8);
            number = new TextView(context);
            number.setTextSize(10);
            number.setSingleLine();
            number.setTypeface(Typeface.DEFAULT_BOLD);
            number.setPadding(dp(5), 0, dp(5), 0);
            number.setGravity(Gravity.CENTER);
            number.setBackground(chip);
            FrameLayout.LayoutParams caption = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            caption.bottomMargin = dp(4);
            cell.addView(number, caption);
            cell.setOnClickListener(v -> {
                int index = getBindingAdapterPosition();
                if (index != NO_POSITION) jump.accept(index);
            });
            ZeroChillMotion.installPressFeedback(cell);
        }

        void select(boolean active) {
            itemView.setSelected(active);
            chip.setColor(active ? accent : 0xd4070710);
            number.setTextColor(active ? AppearanceTheme.onAccent(getContext()) : Color.WHITE);
            rim.setStroke(dp(2), active ? accent : Color.TRANSPARENT);
        }

        boolean visible() {
            return itemView.getRight() > getPaddingLeft() && itemView.getLeft() < getWidth() - getPaddingRight()
                    && getBindingAdapterPosition() != NO_POSITION;
        }

        void cancel() {
            binding++;
            if (lookup != null) lookup.cancel(false);
            lookup = null;
            glide.clear(image);
            image.setImageDrawable(null);
            number.setVisibility(VISIBLE);
        }

        void preview() {
            if (lookup != null || item == null) return;
            int token = binding;
            NativeContentItem media = item;
            Context context = image.getContext().getApplicationContext();
            lookup = new FutureTask<>(() -> {
                File local = PreparedGalleryThumbnails.cached(context, media);
                File frame = media.isVideo() || local == null ? BunkrMediaPreview.cached(context, media) : null;
                // Header resolution can consult CookieManager. Keep it with the file lookups.
                String artwork = PreparedGalleryThumbnails.artwork(media);
                GlideUrl poster = posterModel(media, artwork);
                GlideUrl alternate = poster == null ? null
                        : posterModel(media, EromeRepository.alternateArtwork(media, artwork));
                main.post(() -> {
                    if (token != binding || !visible() || !isAttachedToWindow()) return;
                    RequestBuilder<Drawable> request = poster == null ? null : poster(media, poster, token);
                    if (request != null && alternate != null) request = request.error(poster(media, alternate, token));
                    if (frame != null) request = cached(frame, token).error(request);
                    if (local != null) request = cached(local, token).error(request);
                    if (request != null) request.into(image);
                });
                return null;
            });
            io.execute(lookup);
        }

        private RequestBuilder<Drawable> cached(File file, int token) {
            RequestBuilder<Drawable> request = glide.load(file)
                    .override(GalleryThumbnailPipeline.SIZE, GalleryThumbnailPipeline.SIZE)
                    .diskCacheStrategy(DiskCacheStrategy.NONE);
            return display(BunkrGalleryAdapter.formatThumbnail(request, item, true), token, "");
        }

        private GlideUrl posterModel(NativeContentItem media, String url) {
            if (!BunkrRepository.isUsableArtwork(url)) return null;
            // Some records put the stream itself in the artwork field.
            if (media.isVideo() && (url.equals(media.url) || url.equals(media.sourceMediaUrl)
                    || !SocialContentNavigator.isImageMedia(url))) return null;
            return BunkrGalleryAdapter.withHeaders(url, BunkrGalleryAdapter.imageReferer(media));
        }

        private RequestBuilder<Drawable> poster(NativeContentItem media, GlideUrl model, int token) {
            String url = model.toStringUrl();
            boolean original = url.equals(media.url) || url.equals(media.sourceMediaUrl);
            RequestBuilder<Drawable> request = GalleryThumbnailPipeline.supports(media)
                    ? GalleryThumbnailPipeline.request(glide, model, "")
                    : BunkrGalleryAdapter.artworkRequest(glide, media, model, true);
            return display(request.onlyRetrieveFromCache(original), token, original ? "" : url);
        }

        private RequestBuilder<Drawable> display(RequestBuilder<Drawable> request, int token, String artwork) {
            return request.priority(Priority.LOW).dontAnimate().listener(new RequestListener<Drawable>() {
                @Override public boolean onLoadFailed(GlideException error, Object model,
                        Target<Drawable> target, boolean first) {
                    if (token != binding) return true;
                    if (!artwork.isEmpty()) GalleryDiagnostics.imageFailure("filmstrip", item, artwork,
                            BunkrGalleryAdapter.imageReferer(item), model, error);
                    return false;
                }
                @Override public boolean onResourceReady(Drawable resource, Object model,
                        Target<Drawable> target, DataSource source, boolean first) {
                    if (token != binding) return true;
                    number.setVisibility(GONE);
                    return false;
                }
            });
        }
    }

    private int dp(int value) { return BrowseUi.dp(getContext(), value); }
}
