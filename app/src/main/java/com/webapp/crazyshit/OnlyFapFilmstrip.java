package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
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
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.engine.DiskCacheStrategy;

import java.io.File;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** On-demand viewer navigation. Missing previews remain numbered, tappable stops. */
final class OnlyFapFilmstrip extends RecyclerView {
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
        if (getAdapter() == null) setAdapter(new StripAdapter());
        else if (resized) getAdapter().notifyDataSetChanged();
        else {
            if (current == old) return;
            getAdapter().notifyItemChanged(old);
            getAdapter().notifyItemChanged(current);
        }
        int width = ((View) getParent()).getWidth();
        layout.scrollToPositionWithOffset(current, Math.max(0, (width - dp(52)) / 2 - dp(5)));
    }

    void clear() {
        stopScroll();
        setAdapter(null);
        main.removeCallbacksAndMessages(null);
    }

    private final class StripAdapter extends Adapter<Frame> {
        @Override public int getItemCount() { return count; }
        @Override public Frame onCreateViewHolder(ViewGroup parent, int type) { return new Frame(); }
        @Override public void onViewRecycled(Frame frame) { frame.clear(); }
        @Override public void onBindViewHolder(Frame frame, int index) {
            frame.clear();
            NativeContentItem item = itemAt.apply(index);
            if (item == null) return;
            boolean video = item.isVideo();
            boolean active = index == current;
            frame.itemView.setSelected(active);
            frame.itemView.setContentDescription((video ? "Video " : "Photo ") + (index + 1) + " of " + count);
            frame.number.setText(Integer.toString(index + 1));
            frame.chip.setColor(active ? accent : 0xd4070710);
            frame.number.setTextColor(active ? AppearanceTheme.onAccent(getContext()) : Color.WHITE);
            frame.rim.setStroke(dp(2), active ? accent : Color.TRANSPARENT);
            frame.video.setVisibility(video ? VISIBLE : GONE);
            frame.preview(item);
        }
    }

    private final class Frame extends ViewHolder {
        final ImageView image, video;
        final TextView number;
        final GradientDrawable rim, chip;
        volatile int binding;

        Frame() {
            super(new FrameLayout(OnlyFapFilmstrip.this.getContext()));
            FrameLayout cell = (FrameLayout) itemView;
            Context context = cell.getContext();
            cell.setLayoutParams(new LayoutParams(dp(52), -1));
            cell.setPadding(dp(2), 0, dp(2), 0);
            image = new ImageView(context);
            image.setBackground(BrowseUi.rounded(context, 0xff262634, 12));
            image.setClipToOutline(true);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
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

        void clear() {
            binding++;
            glide.clear(image);
            image.setImageDrawable(null);
        }

        void preview(NativeContentItem item) {
            int token = binding;
            Context context = image.getContext().getApplicationContext();
            io.execute(() -> {
                if (token != binding) return;
                File file = PreparedGalleryThumbnails.cached(context, item);
                if (file == null) file = BunkrMediaPreview.cached(context, item);
                String artwork = file == null ? PreparedGalleryThumbnails.artwork(item) : "";
                if (file == null && artwork.isEmpty()) return;
                Object model = file != null ? file
                        : BunkrGalleryAdapter.withHeaders(artwork, BunkrGalleryAdapter.imageReferer(item));
                main.post(() -> {
                    if (token != binding || getBindingAdapterPosition() == NO_POSITION || !isAttachedToWindow()) return;
                    glide.asBitmap().load(model).onlyRetrieveFromCache(!(model instanceof File))
                            .diskCacheStrategy(model instanceof File ? DiskCacheStrategy.NONE : DiskCacheStrategy.ALL)
                            .priority(Priority.LOW).override(Math.min(dp(52), 156), Math.min(dp(64), 192))
                            .dontAnimate().into(image);
                });
            });
        }
    }

    private int dp(int value) { return BrowseUi.dp(getContext(), value); }
}
