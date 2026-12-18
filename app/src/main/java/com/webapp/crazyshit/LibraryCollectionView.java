package com.webapp.crazyshit;

import android.app.DownloadManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import java.util.ArrayList;
import java.util.List;

/** Local Library summaries. A shortcut never resolves a page or initiates a network fetch. */
final class LibraryCollectionView extends LinearLayout {
    private final List<Shortcut> tiles = new ArrayList<>(4);

    LibraryCollectionView(Context context, Runnable watchLater, Runnable downloads,
            Runnable history, Runnable favorites) {
        super(context);
        setOrientation(VERTICAL);
        setTag("library-collection");
        setPadding(0, 0, 0, dp(10));
        LinearLayout top = row();
        tile(top, "Watch Later", "watch-later", R.drawable.ic_nav_saved, watchLater);
        tile(top, "Favorites", "favorites", R.drawable.ic_action_heart_filled, favorites);
        LinearLayout bottom = row();
        ((LayoutParams) bottom.getLayoutParams()).topMargin = dp(8);
        tile(bottom, "History", "history", R.drawable.ic_library_history, history);
        tile(bottom, "Downloads", "downloads", R.drawable.ic_action_download, downloads);
        applyTheme();
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        addView(row, new LayoutParams(-1, -2));
        return row;
    }

    private void tile(LinearLayout row, String title, String tag, int drawable, Runnable open) {
        Shortcut tile = new Shortcut(getContext(), title, tag, drawable, open);
        LayoutParams cell = new LayoutParams(0, -1, 1);
        if (row.getChildCount() > 0) cell.setMarginStart(dp(8));
        row.addView(tile, cell);
        tiles.add(tile);
    }

    void bind(List<FavoriteStore.Item> later, List<FavoriteStore.Item> favorites,
              List<PlaybackHistoryStore.Item> history, List<VideoDownloadStore.Entry> downloads,
              int laterCount, int favoriteCount) {
        bindBookmarks(tiles.get(0), later, laterCount);
        bindBookmarks(tiles.get(1), favorites, favoriteCount);
        PlaybackHistoryStore.Item recent = history.isEmpty() ? null : history.get(0);
        tiles.get(2).bind(String.valueOf(history.size()), recent == null || recent.complete
                || recent.durationMs <= 0 ? -1 : recent.progressPercent(),
                recent == null ? "" : recent.posterUrl, recent == null ? "" : recent.pageUrl);
        bindDownloads(downloads);
    }

    private void bindBookmarks(Shortcut tile, List<FavoriteStore.Item> bookmarks, int count) {
        for (FavoriteStore.Item saved : bookmarks) {
            if (saved.content != null && !saved.content.imageUrl.isEmpty()) {
                tile.bind(String.valueOf(count), -1, saved.content.imageUrl, saved.url);
                return;
            }
        }
        tile.bind(String.valueOf(count), -1, "", "");
    }

    private void bindDownloads(List<VideoDownloadStore.Entry> downloads) {
        int running = 0, queued = 0, paused = 0, failed = 0;
        boolean known = true, measured = true;
        long received = 0, total = 0, saved = 0;
        VideoDownloadStore.Entry sample = null;
        for (VideoDownloadStore.Entry entry : downloads) {
            if (!entry.imageUrl.isEmpty() && (sample == null || entry.status == DownloadManager.STATUS_RUNNING))
                sample = entry;
            switch (entry.status) {
                case DownloadManager.STATUS_RUNNING:
                    running++;
                    known &= entry.downloadedBytes >= 0 && entry.totalBytes > 0;
                    received += entry.downloadedBytes;
                    total += entry.totalBytes;
                    break;
                case DownloadManager.STATUS_PAUSED: paused++; break;
                case DownloadManager.STATUS_PENDING: queued++; break;
                case DownloadManager.STATUS_FAILED: failed++; break;
                case DownloadManager.STATUS_SUCCESSFUL:
                    long size = entry.downloadedBytes > 0 ? entry.downloadedBytes : entry.totalBytes;
                    measured &= size > 0;
                    saved += Math.max(0, size);
                    break;
            }
        }
        String value = String.valueOf(downloads.size());
        int percent = -1;
        if (running > 0) {
            value = running + " active";
            if (known && total > 0) {
                percent = Math.min(100, (int) (received * 100d / total));
                value += " · " + percent + "%";
            }
        } else if (paused > 0) value = paused + " paused";
        else if (queued > 0) value = queued + " queued";
        else if (failed > 0) value = failed + " failed";
        else if (measured && saved > 0) value += " · " + Formatter.formatShortFileSize(getContext(), saved);
        tiles.get(3).bind(value, percent, sample == null ? "" : sample.imageUrl, sample == null ? "" : sample.pageUrl);
    }

    void clear() {
        for (Shortcut tile : tiles) tile.bind("", -1, "", "");
    }

    void applyTheme() {
        int accent = AppearanceTheme.accent(getContext());
        for (Shortcut tile : tiles) tile.tint(accent);
    }

    private final class Shortcut extends FrameLayout {
        final ImageView icon, artwork;
        final TextView title, detail;
        final String label;
        final View bar;
        String image = "", page = "";

        Shortcut(Context context, String titleText, String tag, int drawable, Runnable open) {
            super(context);
            label = titleText;
            setTag("library-collection-" + tag);
            setContentDescription("Open " + label);
            setFocusable(true);
            setClickable(true);
            setClipToOutline(true);
            setMinimumHeight(dp(72));
            setOnClickListener(v -> open.run());
            ZeroChillMotion.installPressFeedback(this);
            icon = new ImageView(context);
            icon.setImageResource(drawable);
            icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams symbol = new LayoutParams(dp(21), dp(21), Gravity.START | Gravity.TOP);
            symbol.setMarginStart(dp(12));
            symbol.topMargin = dp(11);
            addView(icon, symbol);

            title = new TextView(context);
            ZeroChillTypography.apply(title, ZeroChillTypography.Role.BODY);
            title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
            AppearanceFont.body(title);
            title.setPadding(dp(12), 0, dp(9), dp(11));
            title.setShadowLayer(dp(3), 0, dp(1), Color.BLACK);
            title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams text = new LayoutParams(-1, -2, Gravity.BOTTOM);
            text.topMargin = dp(39);
            addView(title, text);
            title.setText(label);

            artwork = new ImageView(context) {
                private final Path mask = new Path();

                @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
                    super.onSizeChanged(width, height, oldWidth, oldHeight);
                    mask.rewind();
                    int inset = dp(1);
                    mask.addRoundRect(inset, inset, width - inset, height - inset,
                            dp(15), dp(15), Path.Direction.CW);
                }

                // Include the scrim in the same clip on both hardware and software canvases.
                @Override public void draw(Canvas canvas) {
                    int save = canvas.save();
                    canvas.clipPath(mask);
                    super.draw(canvas);
                    canvas.restoreToCount(save);
                }

                // Keep the row height tied to its text, independent of poster size or cache hits.
                @Override protected void onMeasure(int widthSpec, int heightSpec) {
                    setMeasuredDimension(MeasureSpec.getSize(widthSpec), resolveSize(0, heightSpec));
                }
            };
            artwork.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
            artwork.setVisibility(GONE);
            artwork.setAlpha(.68f);
            addView(artwork, new LayoutParams(-1, -1));
            // The static scrim keeps both labels readable even with a bright cached poster.
            artwork.setForeground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0xf010141b, 0xbb090b10, 0x5807090c}));
            icon.setTranslationZ(dp(1));
            title.setTranslationZ(dp(1));

            detail = new TextView(context);
            detail.setTag("library-summary-" + tag);
            detail.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            detail.setTextSize(12);
            detail.setSingleLine(true);
            detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            detail.setShadowLayer(dp(2), 0, dp(1), Color.BLACK);
            detail.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams value = new LayoutParams(-1, dp(30), Gravity.TOP);
            value.setMarginStart(dp(37));
            value.setMarginEnd(dp(12));
            value.topMargin = dp(6);
            addView(detail, value);

            bar = new View(context);
            bar.setPivotX(0);
            bar.setVisibility(GONE);
            LayoutParams line = new LayoutParams(-1, dp(2), Gravity.BOTTOM);
            line.setMargins(dp(12), 0, dp(12), dp(3));
            addView(bar, line);
        }

        void tint(int accent) {
            GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{ColorUtils.blendARGB(0xff1b2630, accent, .04f),
                            ColorUtils.blendARGB(0xff0d1118, accent, .07f), 0xff0c1016});
            surface.setCornerRadius(dp(16));
            surface.setStroke(dp(1), ColorUtils.setAlphaComponent(accent,
                    Math.round(18 + 38 * AppearanceTheme.glassEdge(getContext()))));
            setBackground(surface);
            icon.setColorFilter(ColorUtils.blendARGB(accent, Color.WHITE, .21f));
            title.setTextColor(AppearanceTheme.primaryText(getContext()));
            detail.setTextColor(ColorUtils.blendARGB(AppearanceTheme.secondaryText(getContext()), Color.WHITE, .45f));
            bar.setBackground(BrowseUi.rounded(getContext(), accent, 1));
        }

        void bind(String value, int percent, String source, String url) {
            if (!value.contentEquals(detail.getText())) {
                detail.setText(value);
                setContentDescription("Open " + label + (value.isEmpty() ? "" : ", " + value));
            }
            bar.setVisibility(percent >= 0 ? VISIBLE : GONE);
            if (percent >= 0) bar.setScaleX(percent / 100f);
            if (image.equals(source) && page.equals(url)) return;
            Glide.with(artwork).clear(artwork);
            artwork.setImageDrawable(null);
            image = source;
            page = url;
            artwork.setVisibility(image.isEmpty() ? GONE : VISIBLE);
            if (image.isEmpty()) return;
            boolean local = image.startsWith("file:");
            Object model = local ? image : LibraryHubView.remoteImage(image, page);
            Glide.with(artwork).asBitmap().load(model).onlyRetrieveFromCache(!local)
                    .override(Math.min(dp(176), 420), Math.min(dp(80), 192)).centerCrop()
                    .priority(Priority.LOW).dontAnimate().into(artwork);
        }
    }

    private int dp(int value) { return BrowseUi.dp(getContext(), value); }
}
