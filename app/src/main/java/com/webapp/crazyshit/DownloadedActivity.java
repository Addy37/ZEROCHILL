package com.webapp.crazyshit;

import android.app.Activity;
import android.app.DownloadManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.google.android.material.card.MaterialCardView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/** Local view of videos queued through Android's download service. */
public final class DownloadedActivity extends Activity {
    private static final long REFRESH_MS = 750L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private androidx.recyclerview.widget.RecyclerView recycler;
    private DownloadsAdapter downloadsAdapter;
    private GridLayoutManager galleryLayout;
    private final Map<Long, Boolean> portraitDownloads = new HashMap<>();
    private final java.util.concurrent.ExecutorService loader = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService fileChecks = java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> reconciliation;
    private boolean checkCompleted;
    private boolean reading;
    private boolean loaded;
    private android.os.Parcelable restoredScroll;
    private EditText input;
    private LibraryDestinationChrome.SearchController inlineSearch;
    private TextView count;
    private TextView empty;
    private List<VideoDownloadStore.Entry> currentEntries = new ArrayList<>();
    private boolean polling;
    private String renderedState = "";

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (!polling) return;
            renderDownloads();
            main.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LibraryDestinationChrome.prepareWindow(this);
        LibraryPrivacy.protectDestination(this);
        buildUi();
        if (state != null) {
            restoredScroll = state.getParcelable("scroll");
            input.setText(state.getString("query", ""));
            input.setSelection(input.length());
            inlineSearch.restore(state);
            LibraryGridGesture.apply(recycler, state.getInt("grid_columns", 2));
        }
        loader.execute(() -> VideoDownloadStore.recoverInterrupted(this));
    }

    @Override
    protected void onResume() {
        super.onResume();
        polling = true;
        checkCompleted = true;
        renderedState = "";
        main.removeCallbacks(refresh);
        refresh.run();
    }

    @Override
    protected void onPause() {
        polling = false;
        if (reconciliation != null) reconciliation.cancel(true);
        reconciliation = null;
        main.removeCallbacks(refresh);
        super.onPause();
    }

    private void buildUi() {
        LinearLayout root = BrowseUi.screen(this);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        TextView back = SecondaryScreenChrome.iconAction(this,
                R.drawable.ic_player_back, "Back", false, v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = BrowseUi.text(this, "Downloads", 20, Color.WHITE);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        LibraryDestinationChrome.attachHeader(root, header, title);

        input = new ZeroChillEditText(this);
        input.setHint("Search Downloads");
        inlineSearch = LibraryDestinationChrome.attachInlineSearch(this, header, title, input);

        count = BrowseUi.text(this, "", 12, BrowseUi.MUTED);
        count.setPadding(dp(16), dp(4), dp(16), dp(8));
        LibraryDestinationChrome.attachSummary(root, count, R.drawable.ic_library_offline, null,
                () -> LibraryGridGesture.apply(recycler, LibraryGridGesture.next(galleryLayout.getSpanCount())));

        empty = new TextView(this);
        empty.setText("Loading downloads…");
        ZeroChillUi.styleEmpty(empty);
        LibraryDestinationChrome.decorateEmpty(empty, R.drawable.ic_library_offline);
        androidx.core.view.ViewCompat.setAccessibilityLiveRegion(empty,
                androidx.core.view.ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout.LayoutParams emptyParams = new LinearLayout.LayoutParams(-1, -2);
        emptyParams.setMargins(dp(16), dp(16), dp(16), dp(8));
        root.addView(empty, emptyParams);

        recycler = new androidx.recyclerview.widget.RecyclerView(this);
        galleryLayout = new GridLayoutManager(this, 2);
        galleryLayout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) {
                return galleryLayout.getSpanCount() > 2 || downloadsAdapter != null && downloadsAdapter.isPortrait(position)
                        ? 1 : galleryLayout.getSpanCount();
            }
        });
        recycler.setLayoutManager(galleryLayout);
        recycler.setItemAnimator(null);
        recycler.setPadding(dp(10), dp(2), dp(10), dp(20));
        recycler.setClipToPadding(false);
        downloadsAdapter = new DownloadsAdapter();
        recycler.setAdapter(downloadsAdapter);
        recycler.addOnItemTouchListener(new LibraryGridGesture(this,
                () -> LibraryGridGesture.apply(recycler, galleryLayout.getSpanCount() + 1),
                () -> LibraryGridGesture.apply(recycler, galleryLayout.getSpanCount() - 1)));
        root.addView(recycler, new LinearLayout.LayoutParams(-1, 0, 1f));

        setContentView(root);
        input.addTextChangedListener(BrowseUi.onText(value -> {
            if (loaded) showDownloads(currentEntries);
        }));
        getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                        | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        );
    }

    private void renderDownloads() {
        if (reading || isFinishing() || isDestroyed()) return;
        reading = true;
        loader.execute(() -> {
            List<VideoDownloadStore.Entry> entries = VideoDownloadStore.entries(this);
            main.post(() -> {
                reading = false;
                if (!polling || isFinishing() || isDestroyed()) return;
                loaded = true;
                showDownloads(entries);
                if (checkCompleted) {
                    // One scan of the published snapshot per return. Slow storage providers
                    // must not hold up progress updates or trigger more scans on every poll.
                    checkCompleted = false;
                    android.content.Context app = getApplicationContext();
                    reconciliation = fileChecks.submit(() -> {
                        for (VideoDownloadStore.Entry entry : entries) {
                            if (Thread.currentThread().isInterrupted()) break;
                            VideoDownloadStore.reconcileCompleted(app, entry);
                        }
                    });
                }
            });
        });
    }

    private void showDownloads(List<VideoDownloadStore.Entry> entries) {
        currentEntries = entries == null
                ? new ArrayList<>()
                : new ArrayList<>(entries);

        String query = input == null ? "" : input.getText().toString();
        String state = stateOf(currentEntries) + "|query=" + LibrarySearch.normalize(query);
        if (state.equals(renderedState)) return;
        renderedState = state;

        List<VideoDownloadStore.Entry> filtered = new ArrayList<>();
        for (VideoDownloadStore.Entry entry : currentEntries) {
            if (LibrarySearch.matches(
                    query,
                    entry.title,
                    entry.content == null ? "" : OnlyFapVideoMetadata.displayTitle(entry.content),
                    entry.pageUrl,
                    entry.mediaUrl,
                    VideoDownloadStore.statusText(entry)
            )) {
                filtered.add(entry);
            }
        }
        downloadsAdapter.replace(filtered);

        int active = 0;
        int ready = 0;
        int failed = 0;
        for (VideoDownloadStore.Entry entry : currentEntries) {
            if (entry.status == DownloadManager.STATUS_SUCCESSFUL) ready++;
            else if (entry.status == DownloadManager.STATUS_FAILED) failed++;
            else active++;
        }

        boolean searching = !LibrarySearch.normalize(query).isEmpty();
        if (searching) {
            count.setText(filtered.size() + " of " + currentEntries.size()
                    + (currentEntries.size() == 1 ? " download" : " downloads")
                    + " · Search results");
        } else {
            String summary = currentEntries.size()
                    + (currentEntries.size() == 1 ? " download" : " downloads");
            if (!currentEntries.isEmpty()) {
                summary += " · " + ready + " saved";
                if (active > 0) summary += " · " + active + " active";
                if (failed > 0) summary += " · " + failed + " failed";
            }
            count.setText(summary);
        }

        if (currentEntries.isEmpty()) {
            empty.setText("No downloads yet\n\nSave a video from its menu to keep it available offline.");
            empty.setVisibility(View.VISIBLE);
            recycler.setVisibility(View.GONE);
        } else if (filtered.isEmpty()) {
            empty.setText("No matching downloads. Try another title or keyword.");
            empty.setVisibility(View.VISIBLE);
            recycler.setVisibility(View.GONE);
        } else {
            empty.setVisibility(View.GONE);
            recycler.setVisibility(View.VISIBLE);
        }

        if (restoredScroll != null && recycler.getVisibility() == View.VISIBLE) {
            recycler.getLayoutManager().onRestoreInstanceState(restoredScroll);
            restoredScroll = null;
        }
    }

    private final class DownloadsAdapter extends androidx.recyclerview.widget.RecyclerView.Adapter<DownloadHolder> {
        private List<VideoDownloadStore.Entry> entries = new java.util.ArrayList<>();
        void replace(List<VideoDownloadStore.Entry> next) {
            List<VideoDownloadStore.Entry> old = entries;
            androidx.recyclerview.widget.DiffUtil.DiffResult diff = androidx.recyclerview.widget.DiffUtil.calculateDiff(
                    new androidx.recyclerview.widget.DiffUtil.Callback() {
                        public int getOldListSize() { return old.size(); }
                        public int getNewListSize() { return next.size(); }
                        public boolean areItemsTheSame(int a, int b) { return old.get(a).id == next.get(b).id; }
                        public boolean areContentsTheSame(int a, int b) {
                            return stateOf(java.util.Collections.singletonList(old.get(a)))
                                    .equals(stateOf(java.util.Collections.singletonList(next.get(b))));
                        }
                    });
            entries = new java.util.ArrayList<>(next);
            diff.dispatchUpdatesTo(this);
        }
        boolean isPortrait(int position) {
            return position >= 0 && position < entries.size()
                    && Boolean.TRUE.equals(portraitDownloads.get(entries.get(position).id));
        }
        int positionOf(long id) {
            for (int i = 0; i < entries.size(); i++)
                if (entries.get(i).id == id) return i;
            return -1;
        }
        public int getItemCount() { return entries.size(); }
        public DownloadHolder onCreateViewHolder(android.view.ViewGroup parent, int type) {
            FrameLayout frame = new FrameLayout(DownloadedActivity.this);
            androidx.recyclerview.widget.RecyclerView.LayoutParams params =
                    new androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, -2);
            params.setMargins(dp(5), dp(5), dp(5), dp(8));
            frame.setLayoutParams(params);
            return new DownloadHolder(frame);
        }
        public void onBindViewHolder(DownloadHolder holder, int position) {
            holder.frame.removeAllViews();
            holder.frame.addView(downloadCard(entries.get(position)), new FrameLayout.LayoutParams(-1, -2));
        }
    }

    private static final class DownloadHolder extends androidx.recyclerview.widget.RecyclerView.ViewHolder {
        final FrameLayout frame;
        DownloadHolder(FrameLayout frame) { super(frame); this.frame = frame; }
    }

    @Override public void onBackPressed() {
        if (inlineSearch == null || !inlineSearch.close()) super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putParcelable("scroll", recycler.getLayoutManager().onSaveInstanceState());
        state.putString("query", input == null ? "" : input.getText().toString());
        state.putInt("grid_columns", galleryLayout.getSpanCount());
        inlineSearch.save(state);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        loader.shutdownNow();
        fileChecks.shutdownNow();
        super.onDestroy();
    }

    private View downloadCard(VideoDownloadStore.Entry entry) {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);
        wrapper.setBackground(LibraryDestinationChrome.panel(this, 16, false));
        wrapper.setContentDescription(entry.title + ". " + VideoDownloadStore.statusText(entry));
        wrapper.setOnClickListener(v -> VideoDownloadStore.open(this, entry));
        ZeroChillMotion.installPressFeedback(wrapper);

        LibraryAspectMediaCard card = new LibraryAspectMediaCard(this);
        card.setPortrait(Boolean.TRUE.equals(portraitDownloads.get(entry.id)));
        card.setUniform(galleryLayout != null && galleryLayout.getSpanCount() > 2);
        card.setCardBackgroundColor(UiPalette.SURFACE);
        card.setCardElevation(0f);
        LibraryDestinationChrome.styleMediaCard(this, card);
        card.setRadius(dp(14));
        card.setClipToOutline(true);
        card.setPreventCornerOverlap(false);
        card.setUseCompatPadding(false);

        FrameLayout media = new FrameLayout(this);
        card.addView(media, new MaterialCardView.LayoutParams(-1, -1));
        media.addView(thumbnail(entry), new FrameLayout.LayoutParams(-1, -1));

        View shade = new View(this);
        shade.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {
                        Color.TRANSPARENT,
                        Color.argb(28, 0, 0, 0),
                        Color.argb(225, 0, 0, 0)
                }
        ));
        media.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        int statusColor = entry.status == DownloadManager.STATUS_FAILED
                ? Color.rgb(255, 130, 120)
                : entry.status == DownloadManager.STATUS_SUCCESSFUL
                ? androidx.core.graphics.ColorUtils.blendARGB(AppearanceTheme.accent(this), Color.WHITE, .44f)
                : Color.WHITE;
        TextView status = overlayPill(VideoDownloadStore.statusText(entry), statusColor);
        FrameLayout.LayoutParams statusParams =
                new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        statusParams.setMargins(dp(10), dp(10), dp(46), 0);
        media.addView(status, statusParams);

        TextView more = LibraryOverlayActionCard.overflow(this, "Download options for " + entry.title);
        more.setOnClickListener(v -> showDownloadMenu(v, entry));

        TextView title = text(OnlyFapVideoMetadata.displayTitle(entry.content == null
                ? OnlyFapVideoMetadata.basic(entry.title, entry.pageUrl, entry.imageUrl) : entry.content), galleryLayout.getSpanCount() > 2 ? 13 : 16, Color.WHITE, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams titleParams =
                new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        titleParams.setMargins(dp(12), 0, dp(10), dp(16));
        media.addView(title, titleParams);

        if (entry.status == DownloadManager.STATUS_RUNNING ||
                entry.status == DownloadManager.STATUS_PENDING ||
                entry.status == DownloadManager.STATUS_PAUSED) {
            if (entry.totalBytes > 0) {
                View track = new View(this);
                track.setTag("library-download-progress");
                android.graphics.drawable.ClipDrawable fill = new android.graphics.drawable.ClipDrawable(
                        rounded(AppearanceTheme.accent(this), dp(2)), Gravity.START,
                        android.graphics.drawable.ClipDrawable.HORIZONTAL);
                track.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                        rounded(0x65ffffff, dp(2)), fill}));
                fill.setLevel((int) Math.max(0, Math.min(10000, entry.downloadedBytes * 10000d / entry.totalBytes)));
                FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(-1, dp(4), Gravity.BOTTOM);
                size.setMargins(dp(12), 0, dp(12), dp(7));
                media.addView(track, size);
            } else if (entry.status == DownloadManager.STATUS_RUNNING && ZeroChillMotion.animationsEnabled(this)) {
                android.widget.ProgressBar loading = new android.widget.ProgressBar(this, null,
                        android.R.attr.progressBarStyleHorizontal);
                loading.setIndeterminate(true);
                loading.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(AppearanceTheme.accent(this)));
                media.addView(loading, new FrameLayout.LayoutParams(-1, dp(8), Gravity.BOTTOM));
            }
        }

        wrapper.addView(card, new LinearLayout.LayoutParams(-1, -2));

        TextView details = new TextView(this);
        details.setText(detailText(entry));
        ZeroChillTypography.apply(details, ZeroChillTypography.Role.META);
        details.setMaxLines(1);
        details.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(-1, -2);
        detailParams.setMargins(dp(12), dp(8), dp(12), dp(10));
        wrapper.addView(details, detailParams);
        return LibraryOverlayActionCard.wrap(this, wrapper, more);
    }

    private TextView overlayPill(String value, int textColor) {
        TextView view = text(value, 11, textColor, true);
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(9), dp(5), dp(9), dp(5));
        view.setBackground(rounded(Color.argb(185, 0, 0, 0), dp(12)));
        return view;
    }

    private void showDownloadMenu(View anchor, VideoDownloadStore.Entry entry) {
        if (entry.status == DownloadManager.STATUS_SUCCESSFUL) {
            NativeContentItem content = entry.content == null
                    ? OnlyFapVideoMetadata.basic(entry.title, entry.pageUrl, entry.imageUrl) : entry.content;
            ShitTokShareSheet.share(this, content, null, VideoActionSheet.section("DOWNLOADS",
                    VideoActionSheet.action(R.drawable.ic_player_play, "Play", "", () -> VideoDownloadStore.open(this, entry)),
                    VideoActionSheet.action(R.drawable.ic_library_offline, "Remove from list", "Keep the file on this device",
                            () -> confirmForget(entry)),
                    VideoActionSheet.action(android.R.drawable.ic_menu_delete, "Remove", "", () -> confirmRemove(entry))));
            return;
        }
        ZeroChillMenu menu = new ZeroChillMenu(this, anchor);
        if (entry.status == DownloadManager.STATUS_FAILED) {
            menu.getMenu().add("Retry");
        } else if (entry.id < 0L && entry.status == DownloadManager.STATUS_PAUSED) {
            menu.getMenu().add("Resume");
        } else if (entry.id < 0L) {
            menu.getMenu().add("Pause");
        }
        menu.getMenu().add("Remove");

        menu.setOnMenuItemClickListener(item -> {
            String action = item.getTitle().toString();
            ZeroChillUi.tap(anchor);
            if ("Retry".equals(action) || "Resume".equals(action)) {
                VideoDownloadStore.retry(this, entry);
            } else if ("Pause".equals(action)) {
                VideoDownloadStore.pause(this, entry);
            } else if ("Remove".equals(action)) {
                confirmRemove(entry);
            }
            return true;
        });
        menu.show();
    }

    private View thumbnail(VideoDownloadStore.Entry entry) {
        // The outer media card owns rounding; a second rounded card leaves inset corners.
        FrameLayout frame = new FrameLayout(this);
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(LibraryDestinationChrome.panel(this, 14, true));
        frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
        if (!entry.imageUrl.isEmpty()) {
            Glide.with(this)
                    .load(entry.imageUrl)
                    .dontTransform()
                    .downsample(com.bumptech.glide.load.resource.bitmap.DownsampleStrategy.AT_MOST)
                    .override(dp(512), dp(512))
                    .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                        @Override public boolean onLoadFailed(com.bumptech.glide.load.engine.GlideException error,
                                Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                                boolean first) { return false; }
                        @Override public boolean onResourceReady(android.graphics.drawable.Drawable drawable,
                                Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                                com.bumptech.glide.load.DataSource source, boolean first) {
                            if (drawable.getIntrinsicHeight() > 0 && drawable.getIntrinsicWidth() > 0) {
                                boolean portrait = drawable.getIntrinsicHeight() > drawable.getIntrinsicWidth();
                                image.post(() -> {
                                    if (!isFinishing() && !isDestroyed() && image.isAttachedToWindow())
                                        onThumbnailOrientation(entry.id, portrait);
                                });
                            }
                            return false;
                        }
                    })
                    .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                    .transition(SharedArtworkReveal.artwork("downloads", entry.pageUrl, false))
                    .into(image);
        } else {
            image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            image.setImageResource(entry.status == DownloadManager.STATUS_SUCCESSFUL
                    ? R.drawable.ic_library_offline : R.drawable.ic_action_download);
            image.setColorFilter(AppearanceTheme.accent(this));
            image.setPadding(dp(12), dp(12), dp(12), dp(12));
        }
        return frame;
    }

    private void onThumbnailOrientation(long id, boolean portrait) {
        Boolean previous = portraitDownloads.put(id, portrait);
        if (previous != null && previous == portrait) return;
        if (downloadsAdapter == null || galleryLayout == null || recycler == null) return;
        int position = downloadsAdapter.positionOf(id);
        if (position < 0) return;
        galleryLayout.getSpanSizeLookup().invalidateSpanIndexCache();
        downloadsAdapter.notifyItemChanged(position);
    }

    private void confirmForget(VideoDownloadStore.Entry entry) {
        new ZeroChillDialog.Builder(this)
                .setTitle("Remove from Downloads?")
                .setMessage("Only the Library entry will be removed. Any saved file will stay in its folder.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove from list", (dialog, which) ->
                        VideoDownloadStore.forgetCompletedAsync(this, entry))
                .show();
    }

    private void confirmRemove(VideoDownloadStore.Entry entry) {
        String message = entry.status == DownloadManager.STATUS_SUCCESSFUL
                ? "Remove this downloaded video from the device?"
                : "Cancel and remove this download?";
        new ZeroChillDialog.Builder(this).destructive()
                .setTitle("Remove download")
                .setMessage(message)
                .setNegativeButton("Keep", null)
                .setPositiveButton("Remove", (dialog, which) -> {
                    VideoDownloadStore.remove(this, entry);
                    renderedState = "";
                    renderDownloads();
                })
                .show();
    }

    private String stateOf(List<VideoDownloadStore.Entry> entries) {
        StringBuilder state = new StringBuilder();
        for (VideoDownloadStore.Entry entry : entries) {
            state.append(entry.id).append(':')
                    .append(entry.status).append(':')
                    .append(entry.downloadedBytes).append(':')
                    .append(entry.totalBytes).append(':')
                    .append(entry.localUri).append(';');
        }
        return state.toString();
    }

    private String detailText(VideoDownloadStore.Entry entry) {
        String date = entry.createdAt <= 0L
                ? ""
                : DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(new Date(entry.createdAt));
        long bytes = entry.status == DownloadManager.STATUS_SUCCESSFUL
                ? Math.max(entry.totalBytes, entry.downloadedBytes)
                : entry.downloadedBytes;
        String size = bytes > 0L ? Formatter.formatShortFileSize(this, bytes) : "";
        if (date.isEmpty()) return size;
        if (size.isEmpty()) return date;
        return size + "  •  " + date;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, 0, 0, dp(10));
        return params;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable rounded(int color, float radius) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.RECTANGLE);
        background.setColor(color);
        background.setCornerRadius(radius);
        return background;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
