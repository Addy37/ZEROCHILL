package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import android.webkit.CookieManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Compact Shows detail hero; only the artwork rotates, never the collection metadata. */
final class ShowDetailsHeader extends FrameLayout {
    interface Listener {
        void onBrowseVideos();
    }

    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    private final ImageView artwork;
    private final ImageView[] episodeArtwork = new ImageView[2];
    private final Handler rotation = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final List<NativeContentItem> candidates = new ArrayList<>();
    private final boolean category;
    private int showing = -1;
    private int activeLayer;
    private int generation;
    private boolean active = true;
    private com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> preloadTarget;
    private static final long ROTATION_MS = 13_000L;
    private final TextView count;
    private final TextView heading;
    private final ImageView titleLogo;
    private final TextView descriptionView;
    private String officialEpisodes = "", officialViews = "", officialLogo = "";
    private final TextView action;
    private final String collectionUrl;
    private String fallbackImageUrl;
    private final boolean official;
    private final LinearLayout identity;
    private boolean loadingEpisode;

    ShowDetailsHeader(
            Context context,
            String title,
            String sourceLabel,
            String description,
            String collectionUrl,
            String imageUrl,
            Listener listener
    ) {
        super(context);
        this.collectionUrl = collectionUrl == null ? "" : collectionUrl;
        official = SeriesArtwork.applies(this.collectionUrl);
        fallbackImageUrl = official ? new SeriesArtwork("", "", "", "").cover(imageUrl) : imageUrl;
        setBackgroundColor(Color.BLACK);

        artwork = new ImageView(context);
        artwork.setScaleType(official ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        artwork.setBackground(new ColorDrawable(Color.rgb(14, 16, 19)));
        addView(artwork, new FrameLayout.LayoutParams(-1, -1));

        category = !official && clean(sourceLabel, "SHOW")
                .toUpperCase(java.util.Locale.US)
                .contains("CATEGORY");
        FrameLayout imageHost = new FrameLayout(context);
        if (category) addView(imageHost, new FrameLayout.LayoutParams(-1, -1));
        if (category) for (int i = 0; i < episodeArtwork.length; i++) {
            episodeArtwork[i] = new ImageView(context);
            episodeArtwork[i].setScaleType(ImageView.ScaleType.CENTER_CROP);
            episodeArtwork[i].setAlpha(0f);
            episodeArtwork[i].setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            imageHost.addView(episodeArtwork[i], new FrameLayout.LayoutParams(-1, -1));
        }

        View shade = new View(context);
        shade.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {
                        Color.argb(12, 0, 0, 0),
                        Color.argb(115, 0, 0, 0),
                        Color.argb(220, 0, 0, 0),
                        Color.BLACK
                }
        ));
        addView(shade, new FrameLayout.LayoutParams(-1, -1));
        if (official) {
            // A catalogue poster belongs on the shelf. This surface is for the title graphic.
            artwork.setVisibility(GONE);
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] {AppearanceTheme.raised(context), AppearanceTheme.surface(context), Color.BLACK}));
        }

        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.BOTTOM);
        copy.setPadding(dp(18), dp(64), dp(18), dp(8));
        // Leave the collapsed strip to the toolbar, even when scaled text needs a taller hero.
        if (!official) copy.setMinimumHeight(dp(252));
        addView(copy, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        identity = new LinearLayout(context);
        identity.setOrientation(LinearLayout.VERTICAL);
        copy.addView(identity, new LinearLayout.LayoutParams(-1, -2));
        identity.setGravity(Gravity.CENTER_HORIZONTAL);
        if (!official) {
            TextView source = text(clean(sourceLabel, "SHOW")
                    .replace(" CATEGORY", "").replace(" SERIES", "").replace(" SHOW", ""),
                    11f, AppearanceTheme.accent(context));
            source.setTypeface(null, android.graphics.Typeface.BOLD);
            source.setLetterSpacing(0.14f);
            source.setGravity(Gravity.CENTER);
            source.setShadowLayer(dp(3), 0, dp(1), Color.BLACK);
            identity.addView(source);
        }

        heading = new ShowsWordmark.Label(context);
        heading.setText(clean(title, "Show"));
        heading.setTextSize(28f);
        heading.setTextColor(Color.WHITE);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setMaxLines(2);
        if (official) {
            heading.setIncludeFontPadding(false);
            if ("always-be-prepared_30".equals(SeriesArtwork.key(this.collectionUrl))
                    && "Always Be Prepared".equalsIgnoreCase(title))
                ((ShowsWordmark.Label) heading).design(R.drawable.show_prepared_wide);
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                    heading, 12, 28, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, official ? dp(56) : -2);
        headingParams.topMargin = dp(4);
        identity.addView(heading, headingParams);
        if (!official && (category || "EFUKT SERIES".equals(sourceLabel)))
            ShowsTitleArt.header(heading, clean(title, "Show"), true, 28f, this.collectionUrl, false);
        heading.setGravity(Gravity.CENTER);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        titleLogo = new ImageView(context);
        titleLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        titleLogo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        titleLogo.setContentDescription(clean(title, "Show"));
        titleLogo.setVisibility(View.GONE);
        identity.addView(titleLogo, new LinearLayout.LayoutParams(-1, dp(60)));

        String cleanDescription = description == null ? "" : description.trim();
        if (cleanDescription.equalsIgnoreCase(title)) cleanDescription = "";
        descriptionView = new TextView(context) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(width, height);
                android.text.Layout layout = getLayout();
                boolean more = layout != null && layout.getLineCount() > 0
                        && layout.getEllipsisCount(layout.getLineCount() - 1) > 0;
                setClickable(more);
                setFocusable(more);
                if (more == (getCompoundDrawablesRelative()[2] != null)) return;
                android.graphics.drawable.Drawable arrow = more
                        ? context.getDrawable(R.drawable.ic_more_chevron).mutate() : null;
                if (arrow != null) arrow.setTint(AppearanceTheme.accent(context));
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, arrow, null);
                setMinHeight(more ? dp(48) : 0);
                setContentDescription(more ? "Read full description" : null);
                super.onMeasure(width, height);
            }
        };
        descriptionView.setTextSize(14f);
        descriptionView.setTextColor(AppearanceTheme.secondaryText(context));
        descriptionView.setText(cleanDescription);
        descriptionView.setMaxLines(3);
        descriptionView.setGravity(Gravity.CENTER);
        descriptionView.setLineSpacing(dp(2), 1.05f);
        descriptionView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        descriptionView.setVisibility(cleanDescription.isEmpty() ? View.GONE : View.VISIBLE);
        // Expand into a scrollable sheet: expanding the collapsing app bar itself can put
        // Play off screen and fade long copy before it can be read.
        descriptionView.setOnClickListener(v -> new ZeroChillDialog.Builder(context).bottom()
                .setTitle(heading.getText()).setMessage(descriptionView.getText())
                .setPositiveButton("Close", null).show());
        LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(-1, -2);
        descriptionParams.topMargin = dp(4);
        identity.addView(descriptionView, descriptionParams);

        count = text("Loading episodes…", 13f, AppearanceTheme.primaryText(context));
        count.setGravity(Gravity.CENTER);
        count.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-1, -2);
        countParams.topMargin = dp(6);
        copy.addView(count, countParams);

        action = text("PLAY FIRST", 14f, AppearanceTheme.onAccent(context));
        action.setTypeface(null, android.graphics.Typeface.BOLD);
        action.setGravity(Gravity.CENTER);
        action.setContentDescription("Play first episode");
        action.setEnabled(false);
        action.setAlpha(.45f);
        GradientDrawable actionBackground = new GradientDrawable();
        actionBackground.setColor(AppearanceTheme.accent(context));
        actionBackground.setCornerRadius(dp(16));
        action.setBackground(actionBackground);
        action.setClickable(true);
        action.setFocusable(true);
        ZeroChillMotion.installPressFeedback(action);
        action.setOnClickListener(v -> {
            if (listener != null) listener.onBrowseVideos();
        });
        action.setMinHeight(dp(48));
        action.setMinWidth(dp(168));
        action.setLetterSpacing(.045f);
        action.setPadding(dp(14), dp(6), dp(20), dp(6));
        android.graphics.drawable.Drawable play = context.getDrawable(R.drawable.ic_player_play).mutate();
        play.setTint(AppearanceTheme.onAccent(context));
        play.setBounds(0, 0, dp(24), dp(24));
        action.setCompoundDrawablesRelative(play, null, null, null);
        LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(-2, -2);
        button.gravity = Gravity.CENTER_HORIZONTAL;
        button.topMargin = dp(10);
        copy.addView(action, button);
    }

    @Override protected void onMeasure(int width, int height) {
        int side = Math.max(dp(18), (MeasureSpec.getSize(width) - dp(520)) / 2);
        View copy = (View) identity.getParent();
        if (copy.getPaddingLeft() != side) copy.setPadding(side, dp(64), side, dp(8));
        // AppBarLayout measures wrap-content with an unbounded height. A late portrait
        // bitmap must not expand the entire header to the drawable's intrinsic height.
        if (MeasureSpec.getMode(height) != MeasureSpec.EXACTLY) {
            copy.measure(width, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            height = MeasureSpec.makeMeasureSpec(resolveSize(copy.getMeasuredHeight(), height), MeasureSpec.EXACTLY);
        }
        super.onMeasure(width, height);
    }

    void setCategoryItems(java.util.List<NativeContentItem> items) {
        if (!category) return;
        List<NativeContentItem> next = ShowsDetailHeroSelector.candidates(items, random);
        // The browser calls this for playback-history refreshes as well as new pages.
        if (sameCandidates(next)) return;
        String currentImage = showing < 0 || showing >= candidates.size()
                ? "" : candidates.get(showing).imageUrl;
        candidates.clear();
        candidates.addAll(next);
        clearPreload();
        generation++;
        loadingEpisode = false;
        pendingIndex = -1;
        showing = -1;
        for (int i = 0; i < candidates.size(); i++) {
            if (currentImage.equals(candidates.get(i).imageUrl)) showing = i;
        }
        for (ImageView image : episodeArtwork) image.animate().cancel();
        if (showing >= 0) {
            episodeArtwork[activeLayer].setAlpha(1f);
            ImageView pending = episodeArtwork[1 - activeLayer];
            pending.setAlpha(0f);
            Glide.with(pending).clear(pending);
        }
        if (candidates.size() < 2) {
            rotation.removeCallbacksAndMessages(null);
            generation++;
            loadingEpisode = false;
            showing = -1;
            for (ImageView image : episodeArtwork) {
                image.animate().cancel();
                image.setAlpha(0f);
                Glide.with(image).clear(image);
            }
            return;
        }
        if (active && isAttachedToWindow() && getWindowVisibility() == VISIBLE) {
            if (showing < 0) showNext();
            else {
                if (ZeroChillMotion.animationsEnabled(getContext())) preloadNext();
                scheduleRotation();
            }
        }
    }

    private boolean sameCandidates(List<NativeContentItem> next) {
        if (next.size() != candidates.size()) return false;
        java.util.HashSet<String> images = new java.util.HashSet<>();
        for (NativeContentItem item : candidates) images.add(item.imageUrl);
        for (NativeContentItem item : next) if (!images.contains(item.imageUrl)) return false;
        return true;
    }

    private void scheduleRotation() {
        rotation.removeCallbacksAndMessages(null);
        if (active && isAttachedToWindow() && getWindowVisibility() == VISIBLE && candidates.size() >= 2) {
            if (ZeroChillMotion.animationsEnabled(getContext()))
                rotation.postDelayed(this::showNext, ROTATION_MS);
        }
    }

    private void showNext() {
        if (!active || !isAttachedToWindow() || getWindowVisibility() != VISIBLE || candidates.size() < 2) return;
        if (loadingEpisode) return;
        loadingEpisode = true;
        int next = pendingIndex >= 0 && pendingIndex < candidates.size()
                && pendingIndex != showing ? pendingIndex
                : ShowsDetailHeroSelector.next(showing, candidates.size(), random);
        pendingIndex = -1;
        NativeContentItem item = candidates.get(next);
        int layer = showing < 0 && episodeArtwork[activeLayer].getAlpha() == 0f
                ? activeLayer : 1 - activeLayer;
        ImageView incoming = episodeArtwork[layer];
        int request = ++generation;
        incoming.animate().cancel();
        incoming.setAlpha(0f);
        incoming.bringToFront();
        // A repeated A → B → A must install the current generation listener.
        Glide.with(incoming).clear(incoming);
        episodeRequest(item)
                .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                    @Override public boolean onLoadFailed(com.bumptech.glide.load.engine.GlideException e,
                            Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                            boolean first) {
                        if (request == generation) { loadingEpisode = false; scheduleRotation(); }
                        return false;
                    }
                    @Override public boolean onResourceReady(android.graphics.drawable.Drawable resource,
                            Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target,
                            com.bumptech.glide.load.DataSource source, boolean first) {
                        incoming.post(() -> {
                            if (request != generation) return;
                            loadingEpisode = false;
                            if (!active || !isAttachedToWindow()
                                    || getWindowVisibility() != VISIBLE) return;
                            int old = activeLayer;
                            if (ZeroChillMotion.animationsEnabled(getContext())) {
                                incoming.animate().alpha(1f).setDuration(550L).withEndAction(() -> {
                                    if (request == generation && old != layer) episodeArtwork[old].setAlpha(0f);
                                }).start();
                            } else {
                                incoming.setAlpha(1f);
                                if (old != layer) episodeArtwork[old].setAlpha(0f);
                            }
                            activeLayer = layer;
                            showing = next;
                            if (ZeroChillMotion.animationsEnabled(getContext())) preloadNext();
                            scheduleRotation();
                        });
                        return false;
                    }
                }).into(incoming);
    }

    private void preloadNext() {
        if (candidates.size() < 2) return;
        // Keep the next choice random but fixed until the next rotation.
        pendingIndex = ShowsDetailHeroSelector.next(showing, candidates.size(), random);
        clearPreload();
        if (getWidth() > 0 && getHeight() > 0)
            preloadTarget = episodeRequest(candidates.get(pendingIndex))
                    .priority(com.bumptech.glide.Priority.LOW).preload(getWidth(), getHeight());
    }

    private com.bumptech.glide.RequestBuilder<android.graphics.drawable.Drawable> episodeRequest(NativeContentItem item) {
        return Glide.with(this).load(episodeUrl(item)).centerCrop()
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC).disallowHardwareConfig();
    }

    private void clearPreload() {
        if (preloadTarget != null) {
            Glide.with(getContext()).clear(preloadTarget);
            preloadTarget = null;
        }
    }

    void setActive(boolean active) {
        this.active = active;
        if (!active) {
            generation++;
            loadingEpisode = false;
            rotation.removeCallbacksAndMessages(null);
            clearPreload();
            pendingIndex = -1;
            for (ImageView image : episodeArtwork) if (image != null) image.animate().cancel();
            if (showing >= 0) {
                episodeArtwork[activeLayer].setAlpha(1f);
                ImageView pending = episodeArtwork[1 - activeLayer];
                pending.setAlpha(0f);
                Glide.with(pending).clear(pending);
            } else for (ImageView image : episodeArtwork) if (image != null) Glide.with(image).clear(image);
        } else if (showing < 0 && candidates.size() >= 2) showNext();
        else {
            if (showing >= 0 && ZeroChillMotion.animationsEnabled(getContext())) preloadNext();
            scheduleRotation();
        }
    }

    private int pendingIndex = -1;

    private GlideUrl episodeUrl(NativeContentItem item) {
        String imageUrl = item.imageUrl.trim();
        String pageUrl = item.url == null ? "" : item.url.trim();
        String agent = USER_AGENT;
        if (XMegaDriveRepository.isXMegaDriveUrl(imageUrl) || XMegaDriveRepository.isXMegaDriveUrl(pageUrl)) {
            String session = XMegaDriveBrowserFetch.sessionUserAgent();
            if (session != null && !session.trim().isEmpty()) agent = session.trim();
        }
        LazyHeaders.Builder headers = new LazyHeaders.Builder().addHeader("User-Agent", agent)
                .addHeader("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8");
        if (!pageUrl.isEmpty()) headers.addHeader("Referer", pageUrl);
        try {
            String cookies = CookieManager.getInstance().getCookie(imageUrl);
            if ((cookies == null || cookies.isEmpty()) && !pageUrl.isEmpty())
                cookies = CookieManager.getInstance().getCookie(pageUrl);
            if (cookies != null && !cookies.isEmpty()) headers.addHeader("Cookie", cookies);
        } catch (Exception ignored) { }
        return new GlideUrl(imageUrl, headers.build());
    }

    void setPlaybackAction(boolean resumable, boolean available) {
        action.setText(resumable ? "RESUME" : "PLAY FIRST");
        action.setContentDescription(resumable ? "Resume episode" : "Play first episode");
        action.setEnabled(available);
        action.setAlpha(available ? 1f : 0.45f);
    }

    void setSeriesMetadata(SeriesArtwork metadata) {
        if (metadata == null || !official) return;
        if (!metadata.poster.isEmpty() && !metadata.poster.equals(fallbackImageUrl)) {
            fallbackImageUrl = metadata.poster;
        }
        String logo = officialLogo.isEmpty() ? SeriesArtwork.titleLogo(collectionUrl, metadata.logo) : metadata.logo;
        if (!logo.isEmpty() && !logo.equals(officialLogo)) {
            officialLogo = logo;
            if (isAttachedToWindow()) SeriesArtwork.bindLogo(titleLogo, heading, officialLogo, collectionUrl);
        }
        if (!metadata.episodes.isEmpty()) officialEpisodes = metadata.episodes;
        if (!metadata.views.isEmpty()) officialViews = metadata.views;
        if (!metadata.description.isEmpty() && !metadata.description.equalsIgnoreCase(heading.getText().toString())
                && !metadata.description.contentEquals(descriptionView.getText())) {
            descriptionView.setText(metadata.description);
            // The new copy can truncate even if three lines occupied the same height before.
            descriptionView.requestLayout();
            descriptionView.setVisibility(View.VISIBLE);
        }
        if (!officialEpisodes.isEmpty()) setItemCount(0);
    }

    void setItemCount(int itemCount) {
        setItemCount(itemCount, true, false);
    }

    void setItemCount(int itemCount, boolean allLoaded, boolean loading) {
        if (!officialEpisodes.isEmpty()) {
            count.setText(officialEpisodes + ("1".equals(officialEpisodes) ? " episode" : " episodes")
                    + (officialViews.isEmpty() ? "" : " · " + officialViews + " views"));
            return;
        }
        if (itemCount <= 0) {
            count.setText(loading ? "Loading episodes…" : category ? "No videos loaded" : "No episodes loaded");
            return;
        }
        String noun = category ? "video" : "episode";
        count.setText(itemCount + " " + noun + (itemCount == 1 ? "" : "s") + (allLoaded ? "" : " loaded"));
    }

    void setAlbumItemCount(int total, int videos, int images) {
        count.setText(total + " items · " + videos + " videos · " + images + " pictures");
    }

    void setAlbumArtwork(String imageUrl) {
        if (imageUrl != null && !imageUrl.isEmpty() && !imageUrl.equals(artwork.getTag())) {
            artwork.setTag(imageUrl);
            fallbackImageUrl = imageUrl;
            if (isAttachedToWindow()) loadArtwork(imageUrl);
        }
    }

    private void loadArtwork(String imageUrl) {
        if (official) return;
        if (EmbeddedBrowseArtwork.deferUntilLoaded(artwork, new ColorDrawable(Color.rgb(14, 16, 19)),
                () -> loadArtwork(imageUrl))) return;
        byte[] embedded = EmbeddedBrowseArtwork.get(collectionUrl);
        if (embedded != null && embedded.length >= 512) {
            Glide.with(artwork)
                    .load(embedded)
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .skipMemoryCache(false)
                    .centerCrop()
                    .dontAnimate()
                    .transition(ThumbnailFades.hero())
                    .placeholder(new ColorDrawable(Color.rgb(14, 16, 19)))
                    .error(new ColorDrawable(Color.rgb(14, 16, 19)))
                    .into(artwork);
            return;
        }

        String cleanImage = imageUrl == null ? "" : imageUrl.trim();
        if (cleanImage.isEmpty()) return;

        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("User-Agent", USER_AGENT);
        if (collectionUrl.startsWith("http")) {
            headers.addHeader("Referer", collectionUrl);
        }

        com.bumptech.glide.RequestBuilder<android.graphics.drawable.Drawable> remote = Glide.with(artwork)
                .load(new GlideUrl(cleanImage, headers.build()))
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .centerCrop()
                .dontAnimate()
                .transition(ThumbnailFades.hero())
                .placeholder(new ColorDrawable(Color.rgb(14, 16, 19)))
                .error(new ColorDrawable(Color.rgb(14, 16, 19)));
        remote.into(artwork);
    }

    @Override
    protected void onDetachedFromWindow() {
        rotation.removeCallbacksAndMessages(null);
        clearPreload();
        pendingIndex = -1;
        generation++;
        for (ImageView image : episodeArtwork) if (image != null) {
            image.animate().cancel();
            Glide.with(image).clear(image);
        }
        showing = -1;
        loadingEpisode = false;
        EmbeddedBrowseArtwork.cancel(artwork);
        Glide.with(artwork).clear(artwork);
        SeriesArtwork.bindLogo(titleLogo, heading, "", "");
        super.onDetachedFromWindow();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!official) loadArtwork(fallbackImageUrl);
        if (!officialLogo.isEmpty()) SeriesArtwork.bindLogo(titleLogo, heading, officialLogo, collectionUrl);
        if (active && candidates.size() >= 2) showNext();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (active && visibility == VISIBLE) {
            if (showing < 0 && candidates.size() >= 2) showNext();
            else scheduleRotation();
        } else rotation.removeCallbacksAndMessages(null);
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private String clean(String value, String fallback) {
        String clean = value == null ? "" : value.trim();
        return clean.isEmpty() ? fallback : clean;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
