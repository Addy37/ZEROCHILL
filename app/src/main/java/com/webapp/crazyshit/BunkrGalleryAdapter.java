package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.load.resource.bitmap.DrawableTransformation;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import com.bumptech.glide.request.target.Target;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Dense mixed-media grid used for Bunkr albums. */
final class BunkrGalleryAdapter extends RecyclerView.Adapter<BunkrGalleryAdapter.Holder> {
    private static final Object PAYLOAD_FAVORITE = new Object();
    private static final Object PAYLOAD_DURATION = new Object();
    private static final BunkrThumbnailMatte BUNKR_MATTE = new BunkrThumbnailMatte();
    private static final com.bumptech.glide.load.Transformation<BitmapDrawable> BUNKR_MATTE_DRAWABLE =
            new DrawableTransformation(BUNKR_MATTE, false).asBitmapDrawable();
    private final java.util.Set<String> favoriteUrls = new java.util.HashSet<>();
    private final java.util.LinkedHashMap<String, Integer> normalOrder = new java.util.LinkedHashMap<>();
    private CreatorGalleryFilter creatorFilter = CreatorGalleryFilter.DEFAULT;
    private final Map<String, NativeContentItem> filteredOut = new java.util.LinkedHashMap<>();
    private Map<String, Long> playbackDurations = java.util.Collections.emptyMap();
    private static final Object PAYLOAD_OVERLAY_DENSITY = new Object();
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    interface Listener {
        void onOpen(int position, NativeContentItem item, View transitionAnchor);

        void onLongPress(NativeContentItem item, View anchor);

        default void onOmittedImage(NativeContentItem item) { }
        default void onBatchPublished() { }
    }

    private final ArrayList<NativeContentItem> items = new ArrayList<>();
    private final java.util.Set<String> omittedBlackImages = new java.util.HashSet<>();
    private int galleryGeneration;
    private GalleryThumbnailPipeline thumbnailPipeline;
    private final java.util.LinkedHashMap<String, NativeContentItem> pendingTiles = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashSet<String> batchInFlight = new java.util.LinkedHashSet<>();
    private final java.util.LinkedHashMap<String, GalleryThumbnailPipeline.Result> batchResults = new java.util.LinkedHashMap<>();
    private final android.os.Handler batchUi = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean batchEnabled, batchActive = true;
    private boolean usedContinuousPreparation;
    private int firstVisible, lastVisible;
    private boolean viewportAcceleration, lowRam;
    private long memoryPressureUntil;
    private int scrollDirection = 1;
    private float scrollScreensPerSecond;
    private boolean preparationUpdatePosted;
    private int plannedFirst = -1, plannedLast = -1, plannedDirection, plannedAhead;
    private int plannedItemCount = -1, plannedPendingCount = -1;
    private long sampleBudgetNs = 16_666_667L;
    private long nextGallerySample;
    private int cachedArtworkDeliveries, remoteArtworkDeliveries;
    private long longestReadyToRevealMs;
    private boolean lastFrameConstrained;
    private final LinkedHashSet<String> recentViewport = new LinkedHashSet<>();
    private final Runnable prepareViewport = this::prepareViewportArtwork;

    void setViewportAcceleration(boolean enabled) {
        viewportAcceleration = enabled;
        if (!enabled) return;
        android.app.ActivityManager memory = context.getSystemService(android.app.ActivityManager.class);
        lowRam = memory != null && memory.isLowRamDevice();
    }

    boolean usesViewportAcceleration() { return viewportAcceleration; }

    private boolean preparationConstrained() {
        return constrained() || lowRam || android.os.SystemClock.uptimeMillis() < memoryPressureUntil;
    }

    void onGalleryMemoryPressure() {
        if (!viewportAcceleration) return;
        memoryPressureUntil = android.os.SystemClock.uptimeMillis() + 15_000L;
        recentViewport.clear();
        plannedFirst = -1;
        updatePreparationBudget();
        scheduleViewportPreparation();
    }

    private long batchPublishDelay() {
        return viewportAcceleration && !constrained() ? 12L : BATCH_PUBLISH_MS;
    }

    private void scheduleViewportPreparation() {
        if (!viewportAcceleration || previewViewport == null || !batchActive || !previewsActive
                || thumbnailPipeline == null || preparationUpdatePosted) return;
        preparationUpdatePosted = true;
        previewViewport.postOnAnimation(prepareViewport);
    }

    private void resetViewportPreparation() {
        if (!viewportAcceleration) return;
        if (previewViewport != null) previewViewport.removeCallbacks(prepareViewport);
        preparationUpdatePosted = false;
        plannedFirst = plannedLast = -1;
        if (thumbnailPipeline != null) thumbnailPipeline.clearViewport(this);
    }

    private void prepareViewportArtwork() {
        preparationUpdatePosted = false;
        if (previewViewport == null || !batchActive || !previewsActive || thumbnailPipeline == null) return;
        updatePreparationBudget();
        int visible = Math.min(40, estimatedVisibleTiles());
        int ahead = GalleryWorkload.lookAhead(gridColumns, visible, scrollScreensPerSecond,
                thumbnailPipeline.preparationMs(), preparationConstrained());
        boolean changed = plannedFirst != firstVisible || plannedLast != lastVisible || plannedAhead != ahead
                || plannedDirection != scrollDirection || plannedItemCount != items.size()
                || plannedPendingCount != pendingTiles.size();
        int behind = Math.min(visible, 12);
        int from = Math.max(0, firstVisible - (scrollDirection < 0 ? ahead : behind));
        int end = Math.min(items.size(), lastVisible + 1 + (scrollDirection > 0 ? ahead : behind));
        if (changed) {
            plannedFirst = firstVisible;
            plannedLast = lastVisible;
            plannedAhead = ahead;
            plannedDirection = scrollDirection;
            plannedItemCount = items.size();
            plannedPendingCount = pendingTiles.size();
            Map<String, Integer> priorities = new java.util.LinkedHashMap<>();
            // A tall staggered tile can span many adapter positions. Only rank the
            // attached viewport and bounded ranges outside it, never the entire gap.
            for (Holder holder : previewHolders) {
                NativeContentItem bound = holder.boundItem;
                if (bound == null || !previewVisible(holder)) continue;
                priorities.put(bound.url, 0);
                recentViewport.remove(bound.url);
                recentViewport.add(bound.url);
                if (recentViewport.size() > 60) recentViewport.remove(recentViewport.iterator().next());
            }
            for (int i = from; i < Math.min(items.size(), firstVisible); i++)
                addLookAheadPriority(priorities, i, ahead, behind);
            for (int i = lastVisible + 1; i < end; i++)
                addLookAheadPriority(priorities, i, ahead, behind);
            int position = items.size();
            for (NativeContentItem item : pendingTiles.values()) {
                if (position > lastVisible + ahead + behind) break;
                priorities.put(item.url, GalleryWorkload.viewportPriority(position++, firstVisible,
                        lastVisible, scrollDirection, ahead, behind));
            }
            thumbnailPipeline.setViewport(this, priorities, this::scheduleViewportPreparation);
        }

        // Submit nearest upcoming artwork first. Bound tiles already have their display request.
        if (scrollDirection > 0) {
            for (int i = lastVisible + 1; i < end; i++) enqueueViewportArtwork(items.get(i));
            for (int i = Math.min(items.size(), firstVisible) - 1; i >= from; i--)
                if (recentViewport.contains(items.get(i).url)) enqueueViewportArtwork(items.get(i));
        } else {
            for (int i = Math.min(items.size(), firstVisible) - 1; i >= from; i--)
                enqueueViewportArtwork(items.get(i));
            for (int i = lastVisible + 1; i < end; i++)
                if (recentViewport.contains(items.get(i).url)) enqueueViewportArtwork(items.get(i));
        }
        scheduleBatch();
        thumbnailPipeline.drain();
    }

    private void addLookAheadPriority(Map<String, Integer> priorities, int position, int ahead, int behind) {
        String url = items.get(position).url;
        int priority = GalleryWorkload.viewportPriority(position, firstVisible, lastVisible,
                scrollDirection, ahead, behind);
        if (priority < 200 || recentViewport.contains(url)) priorities.putIfAbsent(url, priority);
    }

    private void enqueueViewportArtwork(NativeContentItem item) {
        if (!thumbnailPipeline.hasSpeculativeRoom() || GalleryThumbnailPipeline.supports(item))
            return; // Checked artwork uses the validated batch.
        String artwork = PreparedGalleryThumbnails.artwork(item);
        if (artwork.isEmpty() || artwork.equals(item.url)) return;
        thumbnailPipeline.enqueueArtwork(item, artwork + "\n" + imageReferer(item), () ->
                artworkRequest(Glide.with(context), item, withHeaders(artwork, imageReferer(item)), adaptiveAspectRatios));
    }

    // Share the grid's request keys, headers and transformations with the viewer.
    static RequestBuilder<Drawable> artworkRequest(com.bumptech.glide.RequestManager glide,
            NativeContentItem item, GlideUrl artwork, boolean adaptive) {
        RequestBuilder<Drawable> request = glide.load(artwork)
                .override(GalleryThumbnailPipeline.SIZE, GalleryThumbnailPipeline.SIZE)
                .diskCacheStrategy(DiskCacheStrategy.ALL);
        return formatThumbnail(request, item, adaptive);
    }

    private boolean batchFlushPosted;
    private static final long BATCH_PUBLISH_MS = 45L;
    private static final int SKELETON_TYPE = 1;
    private final Runnable flushBatch = this::publishPreparedBatch;
    private final PreparedGalleryThumbnails.Listener preparedListener=this::onPreparedFiles;
    private void onPreparedFiles(Map<String,File> files){
        if(previewViewport==null||files.isEmpty()||!previewsActive)return;
        for(Map.Entry<String,File> entry:files.entrySet()){
            String url=entry.getKey();File file=entry.getValue();
            if(!file.isFile())continue;
            if(pendingTiles.containsKey(url)){
                if(thumbnailPipeline!=null)thumbnailPipeline.acceptPrepared(url,file);
                batchInFlight.remove(url);
                batchResults.put(url,new GalleryThumbnailPipeline.Result(file));
            }
        }
        if(!batchResults.isEmpty()&&!batchFlushPosted){
            batchFlushPosted=true;batchUi.postDelayed(flushBatch,batchPublishDelay());
        }
        if(!previewsActive||!batchActive)return;
        for(Holder holder:new ArrayList<>(previewHolders)){
            NativeContentItem item=holder.boundItem;
            if(item!=null&&files.containsKey(item.url))refreshPreparedHolder(holder);
        }
    }
    private boolean refreshPreparedHolder(Holder holder){
        if(holder.boundItem==null||holder.preparedFile!=null)return false;
        NativeContentItem item=holder.boundItem;
        File file=PreparedGalleryThumbnails.cached(context,item);
        if(file==null)return false;
        holder.bindGeneration++;holder.artworkRequest++;
        if(thumbnailPipeline!=null)thumbnailPipeline.unsubscribe(holder);
        cancelPreview(holder);cancelReveal(holder,false);
        holder.needsRepair=false;holder.repairPending=false;holder.wantsMediaPreview=false;
        holder.preparing.setVisibility(View.GONE);holder.unavailable.setVisibility(View.GONE);
        holder.preparedFile=file;loadMediaPreview(holder,item,file);
        return true;
    }
    private final GalleryWorkload.FramePressure framePressure = new GalleryWorkload.FramePressure();
    private boolean frameSamplePosted;
    private final android.view.Choreographer.FrameCallback frameSample = this::sampleRevealFrame;

    private boolean constrained() {
        return framePressure.constrained(android.os.SystemClock.uptimeMillis());
    }

    private int estimatedVisibleTiles() {
        RecyclerView list = previewViewport;
        int actual = Math.max(0, lastVisible - firstVisible + 1);
        if (viewportAcceleration && actual > gridColumns * 2) return Math.min(40, actual);
        return Math.max(actual, GalleryWorkload.estimatedScreenTiles(gridColumns,
                        list == null ? 0 : list.getWidth(),
                        list == null ? 0 : list.getHeight()));
    }

    private int revealCapacity(int visible) {
        return GalleryWorkload.revealCapacity(gridColumns, visible, constrained());
    }

    private void updatePreparationBudget() {
        if (batchActive && previewsActive && thumbnailPipeline != null)
            thumbnailPipeline.setPreparationBudget(gridColumns, preparationConstrained());
    }

    private void sampleRevealFrame(long nanos) {
        frameSamplePosted = false;
        if (!sampleFrames()) {
            framePressure.idle();
            updatePreparationBudget();
            return;
        }
        boolean before = constrained();
        long now = android.os.SystemClock.uptimeMillis();
        if (viewportAcceleration) framePressure.sample(nanos, now, sampleBudgetNs * 3L / 2L);
        else framePressure.sample(nanos, now);
        boolean constrainedNow = constrained();
        boolean pressureChanged = viewportAcceleration ? lastFrameConstrained != constrainedNow
                : before != constrainedNow;
        lastFrameConstrained = constrainedNow;
        if (pressureChanged) {
            updatePreparationBudget();
            scheduleViewportPreparation();
            if (viewportAcceleration && constrained()) {
                for (Holder holder : previewHolders) {
                    if (holder.revealAnimator != null) {
                        cancelReveal(holder, false);
                        finishReveal(holder);
                    }
                }
            }
        }
        requestFrameSample();
    }

    private boolean sampleFrames() {
        return previewsActive && batchActive && previewViewport != null && (activeReveals > 0
                || viewportAcceleration && previewViewport.getScrollState() != RecyclerView.SCROLL_STATE_IDLE);
    }

    private void requestFrameSample() {
        if (!frameSamplePosted && sampleFrames()) {
            frameSamplePosted = true;
            android.view.Choreographer.getInstance().postFrameCallback(frameSample);
        }
    }

    private void stopFrameSampleIfIdle() {
        if (sampleFrames()) return;
        if (frameSamplePosted) android.view.Choreographer.getInstance().removeFrameCallback(frameSample);
        frameSamplePosted = false;
        framePressure.idle();
    }
    private final java.util.Set<String> locallyRevealed = new java.util.HashSet<>();

    private boolean hasRevealed(String url) {
        return thumbnailPipeline != null ? thumbnailPipeline.hasRevealed(url)
                : locallyRevealed.contains(url);
    }
    private int activeReveals;
    private long lastFastScroll = -GalleryRevealImageView.SETTLE_MS;
    private long lastRevealStart = -GalleryRevealImageView.STAGGER_MS;
    private long lastScrollEvent;
    private final Rect revealBounds = new Rect();
    private final Runnable revealTick = this::pumpReveals;
    private boolean revealTickPosted;
    private static final long QUALITY_SETTLE_MS = 220L;
    private final Runnable qualityTick = this::upgradeVisibleArtwork;
    private boolean qualityTickPosted;
    private final RecyclerView.OnScrollListener revealScroll = new RecyclerView.OnScrollListener() {
        @Override public void onScrolled(@NonNull RecyclerView list, int dx, int dy) {
            if (dx == 0 && dy == 0) return;
            long now = android.os.SystemClock.uptimeMillis();
            long elapsed = lastScrollEvent == 0 ? 16L : Math.max(8L, Math.min(50L, now - lastScrollEvent));
            lastScrollEvent = now;
            if (viewportAcceleration && dy != 0) {
                scrollDirection = dy < 0 ? -1 : 1;
                scrollScreensPerSecond = Math.abs(dy) * 1000f / Math.max(1, list.getHeight()) / elapsed;
                scheduleViewportPreparation();
            }
            float density = list.getResources().getDisplayMetrics().density;
            if (!viewportAcceleration && (list.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING
                    || Math.hypot(dx, dy) / Math.max(1f, density) > elapsed * .7f))
                lastFastScroll = now;
            scheduleRevealTick(0L);
            if (wideLandscapeRows && gridColumns == 2 && list.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) {
                stopQualityRequests(false);
                scheduleQuality();
            }
        }
        @Override public void onScrollStateChanged(@NonNull RecyclerView list, int state) {
            if (viewportAcceleration) {
                if (state == RecyclerView.SCROLL_STATE_IDLE) {
                    scrollScreensPerSecond = 0f;
                    stopFrameSampleIfIdle();
                } else {
                    android.view.Display display = list.getDisplay();
                    float hz = display == null ? 60f : Math.max(30f, display.getRefreshRate());
                    sampleBudgetNs = (long) (1_000_000_000d / hz);
                    requestFrameSample();
                }
                scheduleViewportPreparation();
            } else if (state == RecyclerView.SCROLL_STATE_SETTLING) {
                lastFastScroll = android.os.SystemClock.uptimeMillis();
            }
            scheduleRevealTick(0L);
            if (state == RecyclerView.SCROLL_STATE_IDLE) scheduleQuality();
            else stopQualityRequests(false);
        }
    };

    private boolean qualityIdle() {
        return wideLandscapeRows && adaptiveAspectRatios && gridColumns == 2 && previewsActive
                && batchActive && previewViewport != null
                && previewViewport.getScrollState() == RecyclerView.SCROLL_STATE_IDLE;
    }

    private void scheduleQuality() {
        if (!qualityIdle() || qualityTickPosted) return;
        qualityTickPosted = true;
        batchUi.postDelayed(qualityTick, QUALITY_SETTLE_MS);
    }

    private void stopQualityRequests(boolean restore) {
        if (qualityTickPosted) batchUi.removeCallbacks(qualityTick);
        qualityTickPosted = false;
        if (!wideLandscapeRows && !restore) return;
        for (Holder holder : previewHolders) cancelQuality(holder, restore);
    }

    private void cancelQuality(Holder holder, boolean restore) {
        if (holder.qualityRequest != null) {
            holder.qualityRequest.cancel();
            holder.qualityRequest = null;
            holder.qualityAttempted = false;
        }
        if (restore) {
            if (holder.baseArtwork != null) holder.image.setImageDrawable(holder.baseArtwork);
            holder.baseArtwork = null;
            holder.qualityAttempted = false;
        }
    }

    private void resetQuality(Holder holder) {
        cancelQuality(holder, true);
        holder.artworkReady = false;
    }

    private boolean qualityVisible(Holder holder) {
        ViewGroup.LayoutParams params = holder.tile.getLayoutParams();
        return qualityIdle() && holder.artworkReady && !holder.revealPending
                && holder.boundItem != null && fullWidthLandscape(holder.tile.aspectRatio)
                && params instanceof StaggeredGridLayoutManager.LayoutParams
                && ((StaggeredGridLayoutManager.LayoutParams) params).isFullSpan()
                && revealVisible(holder);
    }

    private void upgradeVisibleArtwork() {
        qualityTickPosted = false;
        if (!qualityIdle()) return;
        if (constrained()) { scheduleQuality(); return; }
        for (Holder holder : previewHolders) {
            if (holder.qualityAttempted || !qualityVisible(holder)
                    || !GalleryLandscapeArtwork.eligible(holder.boundItem)) continue;
            Drawable preview = holder.image.getDrawable();
            if (preview == null || preview instanceof android.graphics.drawable.Animatable) continue;
            int previewWidth = holder.preparedFile != null ? GalleryThumbnailPipeline.SIZE
                    : preview instanceof BitmapDrawable ? ((BitmapDrawable) preview).getBitmap().getWidth()
                    : preview.getIntrinsicWidth();
            if (previewWidth >= GalleryLandscapeArtwork.SIZE) continue;
            NativeContentItem item = holder.boundItem;
            int binding = holder.bindGeneration;
            int generation = galleryGeneration;
            holder.qualityRequest = GalleryLandscapeArtwork.request(context, item, bitmap -> {
                holder.qualityRequest = null;
                if (bitmap != null) {
                    if (bitmap.getWidth() > previewWidth
                            && binding == holder.bindGeneration && generation == galleryGeneration
                            && holder.boundItem == item && qualityVisible(holder)
                            && holder.image.getDrawable() == preview
                            && holder.image.replaceThumbnail(bitmap, preview)) {
                        holder.baseArtwork = preview;
                    } else bitmap.recycle();
                }
                scheduleQuality();
            });
            if (holder.qualityRequest == null) {
                scheduleQuality();
                return;
            }
            holder.qualityAttempted = true;
        }
    }

    private boolean revealVisible(Holder holder) {
        return previewVisible(holder) && holder.image.getHeight() > 0
                && holder.image.getGlobalVisibleRect(revealBounds)
                && revealBounds.height() >= holder.image.getHeight() * .55f
                && revealBounds.width() >= holder.image.getWidth() * .55f;
    }

    private void scheduleRevealTick(long delay) {
        if (viewportAcceleration || !batchActive || !previewsActive || previewViewport == null
                || revealTickPosted) return;
        revealTickPosted = true;
        batchUi.postDelayed(revealTick, Math.max(0L, delay));
    }

    private void stopRevealTick() {
        batchUi.removeCallbacks(revealTick);
        revealTickPosted = false;
    }

    private void pumpReveals() {
        revealTickPosted = false;
        RecyclerView list = previewViewport;
        if (!batchActive || !previewsActive || list == null) return;
        ArrayList<Holder> candidates = new ArrayList<>();
        for (Holder holder : previewHolders)
            if (holder.revealPending && holder.revealAnimator == null
                    && holder.boundItem != null && revealVisible(holder)) candidates.add(holder);
        if (candidates.isEmpty()) return;
        if (!ZeroChillMotion.animationsEnabled(context)) {
            for (Holder holder : candidates) finishReveal(holder);
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (!GalleryRevealImageView.canStart(list.getScrollState(), now - lastFastScroll)) {
            if (list.getScrollState() != RecyclerView.SCROLL_STATE_SETTLING)
                scheduleRevealTick(GalleryRevealImageView.SETTLE_MS);
            return;
        }
        int visible = 0;
        for (Holder holder : previewHolders) if (revealVisible(holder)) visible++;
        if (activeReveals >= revealCapacity(visible)) return;
        long stagger = GalleryWorkload.staggerMs(gridColumns, constrained());
        long wait = stagger - (now - lastRevealStart);
        if (wait > 0L) { scheduleRevealTick(wait); return; }
        candidates.sort(java.util.Comparator.comparingInt((Holder h) -> h.itemView.getTop())
                .thenComparingInt(h -> h.itemView.getLeft()));
        Holder holder = candidates.get(0);
        if (hasRevealed(holder.boundItem.url)) {
            finishReveal(holder);
            scheduleRevealTick(0L);
            return;
        }
        lastRevealStart = now;
        startReveal(holder, 0f);
        scheduleRevealTick(stagger);
    }

    private void startReveal(Holder holder, float start) {
        activeReveals++;
        holder.image.setRevealProgress(start);
        android.animation.ValueAnimator animation = android.animation.ValueAnimator.ofFloat(start, 1f);
        holder.revealAnimator = animation;
        animation.setDuration(GalleryRevealImageView.DURATION_MS);
        animation.setInterpolator(new android.view.animation.PathInterpolator(.25f, .1f, .25f, 1f));
        animation.addUpdateListener(value ->
                holder.image.setRevealProgress((float) value.getAnimatedValue()));
        animation.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator ignored) {
                if (holder.revealAnimator != animation) return;
                holder.revealAnimator = null;
                activeReveals--;
                stopFrameSampleIfIdle();
                finishReveal(holder);
                scheduleRevealTick(0L);
            }
        });
        animation.start();
        requestFrameSample();
    }

    private void presentReadyArtwork(Holder holder) {
        if (!holder.revealPending || holder.revealAnimator != null || holder.boundItem == null) return;
        if (holder.revealReadyAt != 0L) {
            longestReadyToRevealMs = Math.max(longestReadyToRevealMs,
                    android.os.SystemClock.uptimeMillis() - holder.revealReadyAt);
            holder.revealReadyAt = 0L;
        }
        int capacity = Math.min(10, revealCapacity(estimatedVisibleTiles()));
        if (constrained() || activeReveals >= capacity || hasRevealed(holder.boundItem.url)
                || !ZeroChillMotion.animationsEnabled(context)) {
            finishReveal(holder);
        } else {
            // Moving tiles open with the soft edge already visible. Idle tiles keep
            // the full sweep. Over-budget tiles display immediately.
            startReveal(holder, previewViewport.getScrollState() == RecyclerView.SCROLL_STATE_IDLE ? 0f : .40f);
        }
    }

    private void finishReveal(Holder holder) {
        holder.revealPending = false;
        holder.revealReadyAt = 0L;
        holder.image.setRevealProgress(1f);
        if (holder.boundItem != null) {
            if (thumbnailPipeline != null) thumbnailPipeline.markRevealed(holder.boundItem.url);
            else locallyRevealed.add(holder.boundItem.url);
        }
        if (fullWidthLandscape(holder.tile.aspectRatio)) scheduleQuality();
    }

    private void cancelReveal(Holder holder, boolean preservePending) {
        android.animation.ValueAnimator animation = holder.revealAnimator;
        if (animation != null) {
            holder.revealAnimator = null;
            activeReveals--;
            animation.cancel();
            stopFrameSampleIfIdle();
        }
        holder.revealPending &= preservePending;
        if (viewportAcceleration && animation != null && preservePending) finishReveal(holder);
        else holder.image.setRevealProgress(holder.revealPending && !viewportAcceleration ? 0f : 1f);
    }

    private void queueReveal(Holder holder, NativeContentItem item, DataSource source) {
        if (viewportAcceleration && ShitTokPoolDiagnostics.isEnabled()) {
            if (source == DataSource.REMOTE) remoteArtworkDeliveries++;
            else cachedArtworkDeliveries++;
        }
        holder.artworkReady = true;
        if (swipePreview || PreparedGalleryThumbnails.cached(context, item) != null || hasRevealed(item.url) || !ZeroChillMotion.animationsEnabled(context)) {
            cancelReveal(holder, false);
            finishReveal(holder);
            return;
        }
        // Multiple ready callbacks for the same bound tile must not restart a reveal.
        if (holder.revealPending) {
            scheduleRevealTick(0L);
            return;
        }
        holder.revealPending = true;
        if (viewportAcceleration) {
            // Measure the visible handoff only. Artwork staged offscreen has no presentation deadline yet.
            holder.revealReadyAt = ShitTokPoolDiagnostics.isEnabled() && previewVisible(holder)
                    ? android.os.SystemClock.uptimeMillis() : 0L;
            return;
        }
        holder.image.setRevealProgress(0f);
        scheduleRevealTick(0L);
    }

    private boolean swipePreview;
    private java.util.Map<String, Bitmap> handoffArtwork = java.util.Collections.emptyMap();

    void setHandoffArtwork(java.util.Map<String, Bitmap> artwork) {
        handoffArtwork = artwork;
    }

    private boolean bindHandoffArtwork(Holder holder, NativeContentItem item) {
        Bitmap image = handoffArtwork.get(item.url);
        if (image == null) return false;
        Glide.with(holder.image).clear(holder.image);
        holder.image.setImageBitmap(image);
        if (adaptiveAspectRatios) applyAspectRatio(holder, item, holder.image.getDrawable());
        holder.artworkReady = true;
        holder.image.setRevealProgress(1f);
        return true;
    }
    private Runnable onSwipePreviewArtwork;
    private java.util.Map<String, File> swipePreviewFiles = java.util.Collections.emptyMap();

    void setSwipePreviewArtworkListener(Runnable listener) {
        onSwipePreviewArtwork = listener;
    }

    void setSwipePreviewFiles(java.util.Map<String, File> files) {
        swipePreview = true;
        swipePreviewFiles = files;
    }

    private void bindSwipePreview(Holder holder, NativeContentItem item) {
        File file = swipePreviewFiles.get(item.url);
        if (file != null) {
            holder.preparedFile = file;
            loadMediaPreview(holder, item, file);
            return;
        }
        String artwork = PreparedGalleryThumbnails.artwork(item);
        if (artwork.isEmpty()) {
            Glide.with(holder.image).clear(holder.image);
            holder.image.setImageDrawable(new ColorDrawable(GalleryRevealImageView.MATTE));
        } else {
            int binding = holder.bindGeneration;
            RequestBuilder<Drawable> request = Glide.with(holder.image).load(withHeaders(artwork, imageReferer(item)))
                    .onlyRetrieveFromCache(true).disallowHardwareConfig().override(384, 384).dontAnimate()
                    .placeholder(new ColorDrawable(GalleryRevealImageView.MATTE))
                    .listener(new RequestListener<Drawable>() {
                        @Override public boolean onLoadFailed(GlideException failure, Object model,
                                Target<Drawable> target, boolean first) { return false; }
                        @Override public boolean onResourceReady(Drawable drawable, Object model,
                                Target<Drawable> target, DataSource source, boolean first) {
                            if (binding == holder.bindGeneration) {
                                applyAspectRatio(holder, item, drawable);
                                if (onSwipePreviewArtwork != null) onSwipePreviewArtwork.run();
                            }
                            return false;
                        }
                    });
            formatThumbnail(request, item).into(holder.image);
        }
    }

    void setThumbnailPipeline(GalleryThumbnailPipeline pipeline) { thumbnailPipeline = pipeline; }
    void setPawchiveVideoPreviews(boolean enabled) { pawchiveVideoPreviews = enabled; }
    void setBatchEnabled(boolean enabled) { batchEnabled = enabled; }
    void setBatchActive(boolean active) {
        if (viewportAcceleration && batchActive == active) return;
        batchActive = active;
        if (active) {
            updatePreparationBudget();
            scheduleViewportPreparation();
            scheduleBatch();
            scheduleRevealTick(0L);
            scheduleQuality();
            if(previewsActive)for(Holder holder:new ArrayList<>(previewHolders))refreshPreparedHolder(holder);
        } else {
            suspendViewportPreparation();
            stopFrameSampleIfIdle();
            stopRevealTick();
            stopQualityRequests(false);
            for (Holder holder : previewHolders) cancelReveal(holder, true);
        }
    }
    private void suspendViewportPreparation() {
        if (!viewportAcceleration) return;
        resetViewportPreparation();
        if (thumbnailPipeline != null) thumbnailPipeline.unsubscribe(this);
        batchInFlight.clear();
    }

    boolean hasPendingThumbnails() { return !pendingTiles.isEmpty(); }
    boolean awaitingTile(int position) { return hasPendingThumbnails() && position >= items.size(); }
    boolean shouldPrefetchNextPage() {
        if (!batchActive || !previewsActive || previewViewport == null) return false;
        if (viewportAcceleration) return GalleryWorkload.shouldPrefetchCreatorPage(items.size(),
                pendingTiles.size(), lastVisible, gridColumns, estimatedVisibleTiles());
        return usedContinuousPreparation && GalleryWorkload.shouldPrefetchNextPage(
                items.size(), lastVisible, gridColumns, hasPendingThumbnails());
    }
    static int skeletonCount(int pending, int columns) {
        return Math.min(Math.max(0, pending), 2 * GalleryWorkload.columns(columns));
    }
    private int skeletonCount() { return skeletonCount(pendingTiles.size(), gridColumns); }
    private void resetBatch() {
        resetViewportPreparation();
        recentViewport.clear();
        batchUi.removeCallbacks(flushBatch);
        batchFlushPosted = false;
        if (thumbnailPipeline != null) thumbnailPipeline.unsubscribe(this);
        pendingTiles.clear(); batchInFlight.clear(); batchResults.clear();
        firstVisible = lastVisible = 0;
        usedContinuousPreparation = false;
    }
    private void scheduleBatch() {
        if (!batchEnabled || !batchActive || !previewsActive || thumbnailPipeline == null
                || pendingTiles.isEmpty()) return;
        updatePreparationBudget();
        usedContinuousPreparation = true;
        int remaining = GalleryWorkload.continuousPreparationSlots(gridColumns,
                estimatedVisibleTiles(), batchInFlight.size() + batchResults.size(), preparationConstrained());
        int priorityEnd = Math.max(firstVisible + estimatedVisibleTiles(),
                lastVisible + 1 + gridColumns * 2);
        int queuedPosition = items.size();
        if (remaining <= 0) return;
        int generation = galleryGeneration;
        for (NativeContentItem item : pendingTiles.values()) {
            if (remaining <= 0) break;
            if (batchInFlight.contains(item.url) || batchResults.containsKey(item.url)) {
                queuedPosition++;
                continue;
            }
            remaining--;
            batchInFlight.add(item.url);
            // Visible and near-visible work takes priority; prepare the rest continuously.
            requestPreparedThumbnail(item, queuedPosition++ < priorityEnd, this, result -> {
                if (generation != galleryGeneration || !batchInFlight.remove(item.url)) return;
                if (pendingTiles.containsKey(item.url)) batchResults.put(item.url, result);
                // A rolling window: publish ready items promptly, even if earlier requests stall.
                if (!batchFlushPosted) {
                    batchFlushPosted = true;
                    batchUi.postDelayed(flushBatch, batchPublishDelay());
                }
                if (batchInFlight.isEmpty()) {
                    batchUi.removeCallbacks(flushBatch);
                    batchUi.post(flushBatch);
                }
            });
        }
    }

    private void publishPreparedBatch() {
        batchFlushPosted = false;
        if (batchResults.isEmpty()) { scheduleBatch(); return; }
        int oldSkeletons = skeletonCount();
        int oldSize = items.size();
        ArrayList<NativeContentItem> rejected = new ArrayList<>();
        ArrayList<NativeContentItem> sorted = creatorFilter.active() ? new ArrayList<>() : null;
        for (Map.Entry<String, GalleryThumbnailPipeline.Result> entry : batchResults.entrySet()) {
            NativeContentItem item = pendingTiles.remove(entry.getKey());
            if (item == null) continue;
            if (entry.getValue().state == GalleryThumbnailPipeline.State.OMIT) {
                omittedBlackImages.add(item.url);
                rejected.add(item);
            } else if (sorted == null) items.add(item);
            else sorted.add(item);
        }
        batchResults.clear();
        if (oldSkeletons > 0) notifyItemRangeRemoved(oldSize, oldSkeletons);
        if (sorted != null) {
            // Thumbnail completion order can differ from both source and publication order.
            java.util.Comparator<NativeContentItem> order = creatorFilter.comparator(normalOrder, favoriteUrls);
            for (NativeContentItem item : sorted) {
                int index = java.util.Collections.binarySearch(items, item, order);
                if (index < 0) index = -1 - index;
                items.add(index, item);
                notifyItemInserted(index);
            }
        } else if (items.size() > oldSize) notifyItemRangeInserted(oldSize, items.size() - oldSize);
        int skeletons = skeletonCount();
        if (skeletons > 0) notifyItemRangeInserted(items.size(), skeletons);
        for (NativeContentItem item : rejected) listener.onOmittedImage(item);
        listener.onBatchPublished();
        scheduleViewportPreparation();
        scheduleBatch();
    }

    void omitBlackImages(Collection<String> urls) {
        int oldSkeletons = skeletonCount();
        omittedBlackImages.addAll(urls);
        for (String url : urls) {
            pendingTiles.remove(url);
            batchResults.remove(url);
            filteredOut.remove(url);
        }
        int newSkeletons = skeletonCount();
        if (oldSkeletons > newSkeletons)
            notifyItemRangeRemoved(items.size() + newSkeletons, oldSkeletons - newSkeletons);
        stopFavoriteMoves();
        for (int end = items.size() - 1; end >= 0;) {
            if (!items.get(end).isImage() || !omittedBlackImages.contains(items.get(end).url)) {
                end--; continue;
            }
            int start = end;
            while (start > 0 && items.get(start - 1).isImage()
                    && omittedBlackImages.contains(items.get(start - 1).url)) start--;
            items.subList(start, end + 1).clear();
            notifyItemRangeRemoved(start, end - start + 1);
            end = start - 1;
        }
    }

    void resetBlackImageOmissions() {
        galleryGeneration++;
        if (wideLandscapeRows) stopQualityRequests(true);
        omittedBlackImages.clear();
        resetBatch();
    }

    void omitBlackImage(String url) {
        if (url == null || url.isEmpty()) return;
        omittedBlackImages.add(url);
        filteredOut.remove(url);
        int position = indexOfUrl(url);
        if (position < 0 || !items.get(position).isImage()) return;
        stopFavoriteMoves();
        items.remove(position);
        notifyItemRemoved(position);
    }
    private final Map<String, Float> aspectRatios = new HashMap<>();
    private final LinkedHashSet<String> highlightedUrls = new LinkedHashSet<>();
    private final Context context;
    private final Listener listener;
    private final boolean adaptiveAspectRatios;
    private boolean wideLandscapeRows;
    private boolean creatorBadges;
    private final SparseArray<Bitmap> sourceMarks = new SparseArray<>(5);
    private int mediaBadgeFill, mediaBadgeEdge;
    private int gridColumns = 2;
    private RecyclerView previewViewport;
    private androidx.core.view.OneShotPreDrawListener pendingFavoriteMove;
    private final LinkedHashSet<View> favoriteMovingTiles = new LinkedHashSet<>();
    private int favoriteMoveGeneration;
    private boolean previewsActive = true;
    private boolean pawchiveVideoPreviews;
    private final java.util.function.Consumer<String> playbackPreviewListener = this::showPlaybackPreview;
    private final LinkedHashSet<Holder> previewHolders = new LinkedHashSet<>();
    private final Rect previewBounds = new Rect();
    private final android.view.ViewTreeObserver.OnPreDrawListener previewVisibility = () -> {
        RecyclerView viewport = previewViewport;
        if (viewport == null) return true;
        boolean sample = viewportAcceleration && ShitTokPoolDiagnostics.isEnabled()
                && android.os.SystemClock.uptimeMillis() >= nextGallerySample && batchActive && previewsActive
                && viewport.getScrollState() != RecyclerView.SCROLL_STATE_IDLE;
        int visibleCount = 0, readyCount = 0;
        for (int i = 0; i < viewport.getChildCount(); i++) {
            RecyclerView.ViewHolder raw = viewport.getChildViewHolder(viewport.getChildAt(i));
            if (!(raw instanceof Holder)) continue;
            Holder holder = (Holder) raw;
            boolean visible = previewVisible(holder);
            if (sample && visible && holder.boundItem != null) {
                visibleCount++;
                if (holder.artworkReady) readyCount++;
            }
            if (viewportAcceleration && batchActive && previewsActive) {
                if (visible) presentReadyArtwork(holder);
                else {
                    holder.revealReadyAt = 0L;
                    if (holder.revealAnimator != null) cancelReveal(holder, true);
                }
            }
            if (!visible) {
                if (holder.qualityRequest != null) cancelQuality(holder, false);
                cancelPreview(holder);
                holder.previewAttempted = false;
            } else if (holder.boundItem != null) {
                if (holder.wantsMediaPreview) requestMediaPreview(holder, holder.boundItem);
                else if (holder.needsRepair) repairArtwork(holder, holder.boundItem, holder.boundItem.imageUrl);
            }
        }
        if (sample) {
            nextGallerySample = android.os.SystemClock.uptimeMillis() + 1000L;
            GalleryDiagnostics.viewport(visibleCount, readyCount, thumbnailPipeline == null ? 0 : thumbnailPipeline.outstanding(),
                    thumbnailPipeline == null ? 0L : thumbnailPipeline.preparationMs(), activeReveals,
                    constrained(), cachedArtworkDeliveries, remoteArtworkDeliveries, longestReadyToRevealMs);
            longestReadyToRevealMs = 0L;
        }
        if (!viewportAcceleration && batchActive && previewsActive) {
            for (Holder holder : previewHolders) {
                if (holder.revealAnimator != null && !previewVisible(holder))
                    cancelReveal(holder, true);
                if (holder.revealPending && holder.revealAnimator == null
                        && activeReveals < revealCapacity(estimatedVisibleTiles()) && revealVisible(holder)
                        && viewport.getScrollState() != RecyclerView.SCROLL_STATE_SETTLING)
                    scheduleRevealTick(0L);
            }
        }
        return true;
    };
    private final PreloadRequestTracker imagePreloads =
            new PreloadRequestTracker(320);

    BunkrGalleryAdapter(Context context, Listener listener) {
        this(context, listener, false);
    }

    BunkrGalleryAdapter(Context context, Listener listener, boolean adaptiveAspectRatios) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.adaptiveAspectRatios = adaptiveAspectRatios;
        setHasStableIds(true);
    }

    void replace(List<NativeContentItem> incoming) {
        replace(incoming, true);
    }

    void replace(List<NativeContentItem> incoming, boolean preloadAhead) {
        stopFavoriteMoves();
        galleryGeneration++;
        resetBatch();
        items.clear();
        normalOrder.clear();
        filteredOut.clear();
        addUnique(incoming);
        if (incoming != null) for (NativeContentItem item : incoming)
            if (item != null) normalOrder.putIfAbsent(item.url, normalOrder.size());
        rememberAndSort();
        notifyDataSetChanged();
        if (preloadAhead) {
            scheduleViewportPreparation();
            if (!viewportAcceleration) preloadRange(0, Math.min(items.size(), GalleryWorkload.preparationWindow(gridColumns, estimatedVisibleTiles())));
            scheduleBatch();
        }
    }

    void append(List<NativeContentItem> incoming) {
        append(incoming, true);
    }

    void append(List<NativeContentItem> incoming, boolean preloadAhead) {
        int start = items.size();
        int oldSkeletons = skeletonCount();
        addUnique(incoming);
        if (oldSkeletons > 0) notifyItemRangeRemoved(start, oldSkeletons);
        if (incoming != null) for (NativeContentItem item : incoming)
            if (item != null) normalOrder.putIfAbsent(item.url, normalOrder.size());
        int added = items.size() - start;
        if (added > 0) {
            notifyItemRangeInserted(start, added);
            if (preloadAhead && !viewportAcceleration && (!batchEnabled || batchActive))
                preloadRange(start, Math.min(items.size(), start
                        + GalleryWorkload.preparationWindow(gridColumns, estimatedVisibleTiles())));
        }
        if (skeletonCount() > 0) notifyItemRangeInserted(items.size(), skeletonCount());
        reorderFavorites();
        if (preloadAhead) {
            scheduleViewportPreparation();
            scheduleBatch();
        }
    }

    void appendPinned(List<NativeContentItem> incoming) {
        int start = items.size();
        int oldSkeletons = skeletonCount();
        addUnique(incoming);
        if (oldSkeletons > 0) notifyItemRangeRemoved(start, oldSkeletons);
        if (items.size() > start) notifyItemRangeInserted(start, items.size() - start);
        if (skeletonCount() > 0) notifyItemRangeInserted(items.size(), skeletonCount());
        reorderFavorites();
        scheduleBatch();
    }

    private void rememberAndSort() {
        items.sort(creatorFilter.comparator(normalOrder, favoriteUrls));
    }

    void setCreatorFilter(CreatorGalleryFilter filter) {
        if (creatorFilter.order == filter.order && creatorFilter.query.equals(filter.query)) return;
        creatorFilter = filter;
        if (fullSize() == 0) return;
        ArrayList<NativeContentItem> all = sourceSnapshot();
        int normalCount = all.size();
        while (normalCount > 0 && !normalOrder.containsKey(all.get(normalCount - 1).url)) normalCount--;
        replace(all.subList(0, normalCount), batchActive);
        if (normalCount < all.size()) appendPinned(all.subList(normalCount, all.size()));
    }

    void setFavoriteUrls(java.util.Set<String> urls) {
        if (favoriteUrls.equals(urls)) return;
        java.util.Set<String> changed = new java.util.HashSet<>(favoriteUrls);
        for (String url : urls) if (!changed.add(url)) changed.remove(url);
        favoriteUrls.clear(); favoriteUrls.addAll(urls);
        reorderFavorites(changed);
        for (int i = 0; i < items.size(); i++) if (changed.contains(items.get(i).url))
            notifyItemChanged(i, PAYLOAD_FAVORITE);
    }

    /** Update the clock on return from the viewer without reloading the shared artwork. */
    void setPlaybackDurations(Map<String, Long> durations) {
        if (durations.equals(playbackDurations)) return;
        Map<String, Long> previous = playbackDurations;
        playbackDurations = durations;
        for (int i = 0; i < items.size(); i++) {
            NativeContentItem item = items.get(i);
            if (item.isVideo() && item.galleryPost.durationMs == 0
                    && !java.util.Objects.equals(previous.get(item.url), durations.get(item.url)))
                notifyItemChanged(i, PAYLOAD_DURATION);
        }
    }

    private void reorderFavorites() { reorderFavorites(java.util.Collections.emptySet()); }

    private void reorderFavorites(java.util.Set<String> changed) {
        ArrayList<NativeContentItem> before = snapshot();
        rememberAndSort();
        if (before.equals(items)) return;
        RecyclerView list = previewViewport;
        java.util.Map<String, android.graphics.PointF> locations = new HashMap<>();
        String anchorUrl = ""; int anchorOffset = 0;
        if (list != null) for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            int position = list.getChildAdapterPosition(child);
            if (position < 0 || position >= before.size()) continue;
            String url = before.get(position).url;
            locations.put(url, new android.graphics.PointF(child.getX(), child.getY()));
            if (anchorUrl.isEmpty() && !changed.contains(url) && child.getBottom() > list.getPaddingTop()) {
                anchorUrl = url; anchorOffset = child.getTop() - list.getPaddingTop();
            }
        }
        stopFavoriteMoves();
        if (list != null) for (int i = 0; i < list.getChildCount(); i++)
            resetTileTransform(list.getChildAt(i));
        androidx.recyclerview.widget.DiffUtil.calculateDiff(new androidx.recyclerview.widget.DiffUtil.Callback() {
            public int getOldListSize() { return before.size(); }
            public int getNewListSize() { return items.size(); }
            public boolean areItemsTheSame(int oldIndex, int newIndex) { return before.get(oldIndex).url.equals(items.get(newIndex).url); }
            public boolean areContentsTheSame(int oldIndex, int newIndex) { return true; }
        }).dispatchUpdatesTo(this);
        if (list == null) return;
        if (!anchorUrl.isEmpty() && list.getLayoutManager() instanceof androidx.recyclerview.widget.StaggeredGridLayoutManager)
            ((androidx.recyclerview.widget.StaggeredGridLayoutManager) list.getLayoutManager())
                    .scrollToPositionWithOffset(indexOfUrl(anchorUrl), anchorOffset);
        if (!previewsActive) return;
        final int moveGeneration = favoriteMoveGeneration;
        pendingFavoriteMove = androidx.core.view.OneShotPreDrawListener.add(list, () -> {
            if (moveGeneration != favoriteMoveGeneration || previewViewport != list) return;
            pendingFavoriteMove = null;
            if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                int position = list.getChildAdapterPosition(child);
                if (position < 0 || position >= items.size()) continue;
                android.graphics.PointF old = locations.get(items.get(position).url);
                if (old == null) continue;
                favoriteMovingTiles.add(child);
                child.setTranslationX(old.x - child.getLeft()); child.setTranslationY(old.y - child.getTop());
                child.animate().translationX(0).translationY(0).setDuration(240)
                        .setInterpolator(new android.view.animation.PathInterpolator(.20f, 0f, .05f, 1f))
                        .withEndAction(() -> favoriteMovingTiles.remove(child)).start();
            }
        });
    }

    // RecyclerView has no ItemAnimator here: it cannot retire our ViewPropertyAnimator
    // transforms. A canceled/detached move otherwise survives in a recycled tile and
    // draws outside the bounds used by the staggered layout manager.
    private void resetTileTransform(View tile) {
        favoriteMovingTiles.remove(tile);
        tile.animate().cancel();
        tile.setTranslationX(0f);
        tile.setTranslationY(0f);
        tile.setScaleX(1f);
        tile.setScaleY(1f);
    }

    private void stopFavoriteMoves() {
        favoriteMoveGeneration++;
        if (pendingFavoriteMove != null) pendingFavoriteMove.removeListener();
        pendingFavoriteMove = null;
        for (View tile : new ArrayList<>(favoriteMovingTiles)) resetTileTransform(tile);
    }

    void setHighlightedUrls(Collection<String> urls) {
        highlightedUrls.clear();
        if (urls != null) {
            for (String url : urls) {
                if (url != null && !url.trim().isEmpty()) highlightedUrls.add(url.trim());
            }
        }
        if (!items.isEmpty()) notifyDataSetChanged();
    }


    void preloadVisible(int first, int last) {
        firstVisible = Math.max(0, first);
        lastVisible = Math.max(firstVisible, last);
        if (!batchActive || !previewsActive) return;
        if (viewportAcceleration) {
            scheduleViewportPreparation();
            return;
        }
        scheduleBatch();
        int from = firstVisible;
        int lookAhead = Math.max(adaptiveAspectRatios ? 6 : 12, gridColumns * 2 + 1);
        int to = Math.min(items.size(), Math.max(from, lastVisible + lookAhead));
        preloadRange(from, to);
    }

    ArrayList<NativeContentItem> snapshot() {
        return new ArrayList<>(items);
    }

    ArrayList<NativeContentItem> normalSnapshot() {
        ArrayList<NativeContentItem> result = sourceSnapshot();
        result.removeIf(item -> !normalOrder.containsKey(item.url));
        return result;
    }

    /** Includes filtered posts and in-flight tiles. Extra pins come after provider records. */
    ArrayList<NativeContentItem> sourceSnapshot() {
        ArrayList<NativeContentItem> result = snapshot();
        result.addAll(pendingTiles.values());
        result.addAll(filteredOut.values());
        result.sort(java.util.Comparator.comparingInt(item -> normalOrder.getOrDefault(item.url, Integer.MAX_VALUE)));
        return result;
    }

    int indexOfUrl(String url) {
        if (url == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (url.equals(items.get(i).url)) return i;
        }
        return -1;
    }

    int size() {
        return items.size() + pendingTiles.size();
    }

    int fullSize() { return size() + filteredOut.size(); }

    /** Opt in only from the adaptive creator-gallery and mixed-album screens. */
    void setWideLandscapeRows(boolean enabled) {
        if (wideLandscapeRows == enabled) return;
        wideLandscapeRows = enabled;
        if (!enabled) stopQualityRequests(true);
        if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), PAYLOAD_OVERLAY_DENSITY);
    }

    static boolean fullWidthLandscape(boolean enabled, boolean adaptive, int columns, float ratio) {
        // Nearly square artwork stays alongside its neighbors. Unknown ratios start single-span.
        return enabled && adaptive && columns == 2 && Float.isFinite(ratio) && ratio >= 1.15f;
    }

    private boolean fullWidthLandscape(float ratio) {
        return fullWidthLandscape(wideLandscapeRows, adaptiveAspectRatios, gridColumns, ratio);
    }

    private void applyTileSpan(Holder holder, float ratio) {
        ViewGroup.LayoutParams raw = holder.tile.getLayoutParams();
        if (!(raw instanceof StaggeredGridLayoutManager.LayoutParams)) return;
        StaggeredGridLayoutManager.LayoutParams params = (StaggeredGridLayoutManager.LayoutParams) raw;
        boolean full = fullWidthLandscape(ratio);
        if (params.isFullSpan() != full) {
            params.setFullSpan(full);
            holder.tile.requestLayout();
        }
        if (full && !swipePreview) scheduleQuality();
        else if (holder.qualityAttempted) cancelQuality(holder, true);
    }

    void setGridColumns(int columns) {
        int next = Math.max(1, columns);
        if (gridColumns == next) return;
        int oldSkeletons = skeletonCount();
        gridColumns = next;
        if (wideLandscapeRows && next != 2) stopQualityRequests(true);
        int newSkeletons = skeletonCount();
        if (oldSkeletons > newSkeletons) notifyItemRangeRemoved(items.size() + newSkeletons, oldSkeletons - newSkeletons);
        else if (newSkeletons > oldSkeletons) notifyItemRangeInserted(items.size() + oldSkeletons, newSkeletons - oldSkeletons);
        if (!items.isEmpty()) {
            notifyItemRangeChanged(0, items.size(), PAYLOAD_OVERLAY_DENSITY);
        }
        updatePreparationBudget();
        scheduleBatch();
        scheduleRevealTick(0L);
    }

    static float overlayScaleForColumns(int columns) {
        if (columns <= 2) return 1f;
        if (columns == 3) return 0.82f;
        if (columns == 4) return 0.68f;
        if (columns == 5) return 0.58f;
        return Math.max(0.46f, 0.58f - ((columns - 5) * 0.05f));
    }

    void pulseGridMorph(RecyclerView list) {
        if (list == null || !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        for (int index = 0; index < list.getChildCount(); index++) {
            View child = list.getChildAt(index);
            RecyclerView.ViewHolder raw = list.getChildViewHolder(child);
            if (!(raw instanceof Holder)) continue;
            View pulse = ((Holder) raw).morphPulse;
            pulse.animate().cancel();
            pulse.setAlpha(0f);
            pulse.animate()
                    .alpha(0.58f)
                    .setDuration(55L)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .withEndAction(() -> pulse.animate()
                            .alpha(0f)
                            .setDuration(115L)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator())
                            .start())
                    .start();
        }
    }

    @Override
    public long getItemId(int position) {
        return position < items.size() ? items.get(position).url.hashCode()
                : Long.MIN_VALUE + position - items.size();
    }

    @Override public int getItemViewType(int position) {
        return position < items.size() ? 0 : SKELETON_TYPE;
    }

    void setCreatorBadges(boolean enabled) {
        creatorBadges = enabled;
        if (!enabled) return;
        mediaBadgeFill = Color.argb(Math.round(178 + 62 * AppearanceTheme.menuTint(context)), 13, 10, 22);
        mediaBadgeEdge = Color.argb(Math.round(92 * AppearanceTheme.glassEdge(context)), 255, 255, 255);
    }

    // Keep the shadow on the silhouette. Rasterize each of the five local vectors
    // once per gallery at its display density, never the underlying media.
    private Bitmap sourceMark(ImageView icon, int resId) {
        Bitmap cached = sourceMarks.get(resId);
        int size = dp(icon, 26);
        if (cached != null && cached.getWidth() == size) return cached;
        int inset = dp(icon, 3);
        Drawable glyph = icon.getContext().getDrawable(resId);
        Bitmap mask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        glyph.setBounds(inset, inset, size - inset, size - inset);
        glyph.draw(new Canvas(mask));
        Paint shadow = new Paint();
        shadow.setMaskFilter(new BlurMaskFilter(size * .06f, BlurMaskFilter.Blur.NORMAL));
        int[] offset = new int[2];
        Bitmap alpha = mask.extractAlpha(shadow, offset);
        Bitmap mark = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(mark);
        canvas.drawBitmap(alpha, offset[0], offset[1] + size * .025f, null);
        canvas.drawBitmap(mask, 0, 0, null);
        alpha.recycle();
        mask.recycle();
        sourceMarks.put(resId, mark);
        return mark;
    }

    private GradientDrawable mediaBadge(View parent) {
        GradientDrawable badge = BrowseUi.rounded(parent.getContext(), mediaBadgeFill, 18);
        badge.setStroke(dp(parent, 1), mediaBadgeEdge);
        return badge;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        AspectRatioFrameLayout tile = new AspectRatioFrameLayout(parent.getContext());
        tile.setBackgroundColor(Color.rgb(20, 20, 23));
        RecyclerView.LayoutParams tileParams = wideLandscapeRows && adaptiveAspectRatios
                ? new StaggeredGridLayoutManager.LayoutParams(-1, -2)
                : new RecyclerView.LayoutParams(-1, -2);
        int gap = dp(parent, 1);
        // Artwork fills the tile; the narrow gutter is the only separator.
        tile.setClipToOutline(false);
        tile.setHapticFeedbackEnabled(false);
        tileParams.setMargins(gap, gap, gap, gap);
        tile.setLayoutParams(tileParams);

        GalleryRevealImageView image = new GalleryRevealImageView(parent.getContext());
        image.setBackgroundColor(Color.rgb(20, 20, 23));
        tile.addView(image, new FrameLayout.LayoutParams(-1, -1));

        android.widget.ProgressBar preparing = new android.widget.ProgressBar(parent.getContext());
        preparing.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(
                AppearanceTheme.accent(parent.getContext())));
        FrameLayout.LayoutParams preparingParams = new FrameLayout.LayoutParams(dp(parent, 22), dp(parent, 22),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        preparingParams.topMargin = dp(parent, 12);
        preparing.setVisibility(View.GONE);
        tile.addView(preparing, preparingParams);

        TextView unavailable = new TextView(parent.getContext());
        unavailable.setText(R.string.media_preview_unavailable);
        unavailable.setTextColor(Color.LTGRAY);
        unavailable.setTextSize(12);
        unavailable.setGravity(Gravity.CENTER);
        unavailable.setVisibility(View.GONE);
        tile.addView(unavailable, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout source = new FrameLayout(parent.getContext());
        if (!creatorBadges) {
            source.setBackground(BrowseUi.rounded(parent.getContext(), Color.argb(215, 0, 0, 0), 7));
            source.setElevation(dp(parent, 5));
            source.setAlpha(0.85f);
        }
        FrameLayout.LayoutParams sourceParams = new FrameLayout.LayoutParams(
                dp(parent, 26),
                dp(parent, 26)
        );
        sourceParams.gravity = Gravity.BOTTOM | Gravity.START;
        sourceParams.setMargins(dp(parent, 6), 0, 0, dp(parent, 6));
        tile.addView(source, sourceParams);

        ImageView sourceIcon = new ImageView(parent.getContext());
        if (creatorBadges) {
            sourceIcon.setImageAlpha(194); // 76% opacity, including the silhouette shadow.
        } else {
            sourceIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            sourceIcon.setPadding(dp(parent, 3), dp(parent, 3), dp(parent, 3), dp(parent, 3));
        }
        source.addView(sourceIcon, new FrameLayout.LayoutParams(-1, -1));

        TextView sourceVariant = new TextView(parent.getContext());
        GradientDrawable variantBackground = new GradientDrawable();
        variantBackground.setShape(GradientDrawable.OVAL);
        variantBackground.setColor(Color.rgb(190, 24, 93));
        sourceVariant.setBackground(variantBackground);
        sourceVariant.setGravity(Gravity.CENTER);
        sourceVariant.setIncludeFontPadding(false);
        sourceVariant.setText("X");
        sourceVariant.setTextColor(Color.WHITE);
        sourceVariant.setTextSize(7);
        sourceVariant.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        FrameLayout.LayoutParams variantParams = new FrameLayout.LayoutParams(
                dp(parent, 12),
                dp(parent, 12)
        );
        variantParams.gravity = Gravity.BOTTOM | Gravity.END;
        source.addView(sourceVariant, variantParams);

        ImageView fresh = new ImageView(parent.getContext());
        fresh.setImageResource(R.drawable.ic_new_content);
        fresh.setContentDescription("New content");
        fresh.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        fresh.setVisibility(View.GONE);
        fresh.setElevation(dp(parent, 7));
        FrameLayout.LayoutParams freshParams = new FrameLayout.LayoutParams(
                dp(parent, 26),
                dp(parent, 26)
        );
        freshParams.gravity = Gravity.TOP | Gravity.END;
        freshParams.setMargins(0, dp(parent, 6), dp(parent, 6), 0);
        tile.addView(fresh, freshParams);

        ImageView favorite = new ImageView(parent.getContext());
        favorite.setImageResource(R.drawable.ic_action_heart_filled);
        favorite.setColorFilter(AppearanceTheme.accent(context));
        favorite.setBackground(creatorBadges ? mediaBadge(parent)
                : BrowseUi.rounded(parent.getContext(), Color.argb(160, 0, 0, 0), 16));
        favorite.setPadding(dp(parent, 5), dp(parent, 5), dp(parent, 5), dp(parent, 5));
        favorite.setContentDescription("Favorited media");
        FrameLayout.LayoutParams favoriteParams = new FrameLayout.LayoutParams(dp(parent, 28), dp(parent, 28), Gravity.TOP | Gravity.START);
        favoriteParams.setMargins(dp(parent, 6), dp(parent, 6), 0, 0);
        tile.addView(favorite, favoriteParams);
        BunkrMaintenanceUi.Badge maintenance = BunkrMaintenanceUi.addBadge(
                tile, Gravity.TOP | Gravity.CENTER_HORIZONTAL);

        LinearLayout play = new LinearLayout(parent.getContext());
        play.setOrientation(LinearLayout.HORIZONTAL);
        play.setGravity(Gravity.CENTER);
        play.setBackground(creatorBadges ? mediaBadge(parent)
                : BrowseUi.rounded(parent.getContext(), Color.argb(185, 0, 0, 0), 8));
        play.setElevation(dp(parent, 5));
        FrameLayout.LayoutParams playParams = new FrameLayout.LayoutParams(
                dp(parent, 42),
                dp(parent, 42)
        );
        playParams.gravity = Gravity.BOTTOM | Gravity.END;
        playParams.setMargins(0, 0, dp(parent, 6), dp(parent, 6));
        tile.addView(play, playParams);
        play.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            v.setPivotX(Math.max(1, v.getWidth()));
            v.setPivotY(((FrameLayout.LayoutParams) v.getLayoutParams()).topMargin > 0
                    ? 0 : Math.max(1, v.getHeight()));
        });

        ImageView playIcon = new ImageView(parent.getContext());
        playIcon.setImageResource(R.drawable.ic_player_play);
        playIcon.setColorFilter(Color.WHITE);
        playIcon.setPadding(dp(parent, 11), dp(parent, 11), dp(parent, 9), dp(parent, 11));
        play.addView(playIcon, new LinearLayout.LayoutParams(dp(parent, 42), dp(parent, 42)));

        TextView playDuration = new TextView(parent.getContext());
        playDuration.setTextColor(Color.WHITE);
        playDuration.setTextSize(11);
        playDuration.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        playDuration.setIncludeFontPadding(false);
        playDuration.setSingleLine(true);
        if (creatorBadges) playDuration.setAutoSizeTextTypeUniformWithConfiguration(
                9, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        playDuration.setGravity(Gravity.CENTER_VERTICAL);
        playDuration.setVisibility(View.GONE);
        play.addView(playDuration, new LinearLayout.LayoutParams(-2, -2));

        TextView gif = new TextView(parent.getContext());
        gif.setText("GIF");
        gif.setTextColor(Color.WHITE);
        gif.setTextSize(11);
        gif.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        gif.setIncludeFontPadding(false);
        gif.setGravity(Gravity.CENTER);
        gif.setPadding(dp(parent, 6), dp(parent, 4), dp(parent, 6), dp(parent, 4));
        gif.setBackground(creatorBadges ? mediaBadge(parent)
                : BrowseUi.rounded(parent.getContext(), Color.argb(215, 0, 0, 0), 7));
        gif.setElevation(dp(parent, 5));
        gif.setVisibility(View.GONE);
        FrameLayout.LayoutParams gifParams = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        gifParams.setMargins(0, 0, dp(parent, 6), dp(parent, 6));
        tile.addView(gif, gifParams);

        View morphPulse = new View(parent.getContext());
        GradientDrawable morphPulseBackground = new GradientDrawable();
        morphPulseBackground.setColor(Color.TRANSPARENT);
        morphPulseBackground.setCornerRadius(dp(parent, 10));
        morphPulseBackground.setStroke(dp(parent, 1), AppearanceTheme.accent(context));
        morphPulse.setBackground(morphPulseBackground);
        morphPulse.setAlpha(0f);
        morphPulse.setClickable(false);
        morphPulse.setFocusable(false);
        tile.addView(morphPulse, new FrameLayout.LayoutParams(-1, -1));

        return new Holder(
                tile,
                image,
                source,
                sourceIcon,
                sourceVariant,
                fresh,
                play,
                playIcon,
                playDuration,
                morphPulse,
                unavailable, favorite, maintenance, gif, preparing
        );
    }

    @Override
    public void onBindViewHolder(
            @NonNull Holder holder,
            int position,
            @NonNull List<Object> payloads
    ) {
        if (position >= items.size()) { onBindViewHolder(holder, position); return; }
        boolean duration = payloads.contains(PAYLOAD_DURATION);
        if (duration) {
            NativeContentItem item = items.get(position);
            bindPlayBadge(holder, item, sourceBadge(item), isHighlighted(item));
        }
        if (payloads.contains(PAYLOAD_FAVORITE))
            holder.favorite.setVisibility(favoriteUrls.contains(items.get(position).url) ? View.VISIBLE : View.GONE);
        boolean density = payloads.contains(PAYLOAD_OVERLAY_DENSITY);
        if (density) applyTileSpan(holder, holder.tile.aspectRatio);
        if (duration || density) applyOverlayDensity(holder);
        else if (!payloads.contains(PAYLOAD_FAVORITE)) onBindViewHolder(holder, position);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        resetQuality(holder);
        cancelReveal(holder, false);
        resetTileTransform(holder.itemView);
        holder.morphPulse.animate().cancel();
        holder.morphPulse.setAlpha(0f);
        if (position >= items.size()) {
            holder.bindGeneration++;
            holder.boundItem = null;
            holder.preparedFile=null;
            Glide.with(holder.image).clear(holder.image);
            holder.tile.setAspectRatio(1f);
            applyTileSpan(holder, 1f);
            for (int i = 0; i < holder.tile.getChildCount(); i++)
                holder.tile.getChildAt(i).setVisibility(View.GONE);
            holder.image.setVisibility(View.VISIBLE);
            holder.image.setImageDrawable(new ColorDrawable(Color.rgb(30, 34, 40)));
            holder.itemView.setContentDescription("Preparing media");
            holder.itemView.setOnClickListener(null);
            holder.itemView.setOnLongClickListener(null);
            holder.itemView.setClickable(false);
            holder.itemView.setLongClickable(false);
            return;
        }
        NativeContentItem item = items.get(position);
        holder.favorite.setVisibility(favoriteUrls.contains(item.url) ? View.VISIBLE : View.GONE);
        holder.maintenance.bind(item);
        ViewCompat.setTransitionName(holder.image, GalleryMediaTransition.transitionName(item));
        holder.image.setScaleType(adaptiveAspectRatios && !BunkrRepository.isBunkrUrl(item.url)
                ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        float cachedAspect = aspectRatios.containsKey(item.url) ? aspectRatios.get(item.url) : 0f;
        holder.tile.setAspectRatio(adaptiveAspectRatios
                ? initialTileAspect(item.url, item.aspectRatioHint, cachedAspect,
                        EromeRepository.gridArtwork(item))
                : 1f);
        applyTileSpan(holder, holder.tile.aspectRatio);
        holder.gif.setVisibility(item.isGif() ? View.VISIBLE : View.GONE);
        boolean fresh = isHighlighted(item);
        holder.fresh.setVisibility(fresh ? View.VISIBLE : View.GONE);
        SourceBadge source = sourceBadge(item);
        holder.source.setVisibility(source == null ? View.GONE : View.VISIBLE);
        if (source != null) {
            if (creatorBadges) holder.sourceIcon.setImageBitmap(sourceMark(holder.sourceIcon, source.drawableRes));
            else holder.sourceIcon.setImageResource(source.drawableRes);
            holder.sourceVariant.setVisibility(source.showVariant ? View.VISIBLE : View.GONE);
        } else {
            holder.sourceIcon.setImageDrawable(null);
            holder.sourceVariant.setVisibility(View.GONE);
        }
        bindPlayBadge(holder, item, source, fresh);
        applyOverlayDensity(holder);

        holder.bindGeneration++;
        if (thumbnailPipeline != null) thumbnailPipeline.unsubscribe(holder);
        holder.preparing.setVisibility(View.GONE);
        holder.unavailable.setVisibility(View.GONE);
        cancelPreview(holder);
        holder.boundItem = item;
        holder.preparedFile=null;
        holder.needsRepair = false;
        holder.repairPending = false;
        holder.wantsMediaPreview = false;
        holder.previewAttempted = false;
        holder.failedArtwork.clear();
        boolean seededArtwork = bindHandoffArtwork(holder, item);
        if (swipePreview) {
            if (!seededArtwork) bindSwipePreview(holder, item);
            return;
        }
        boolean pawchiveVideo = pawchiveVideoPreview(item);
        File cachedPreview = BunkrRepository.isBunkrUrl(item.url) || pawchiveVideo
                ? BunkrMediaPreview.cached(context, item) : null;
        String eromeArtwork = EromeRepository.gridArtwork(item);
        File prepared = PreparedGalleryThumbnails.cached(context, item);
        if (seededArtwork) {
            holder.preparedFile = prepared;
        } else if (prepared != null) {
            holder.preparedFile=prepared;
            loadMediaPreview(holder, item, prepared);
        } else if (thumbnailPipeline != null && GalleryThumbnailPipeline.supports(item)) {
            prepareThumbnail(holder, item);
        } else if (!eromeArtwork.isEmpty()) {
            loadArtwork(holder, item, eromeArtwork, true);
        } else if (cachedPreview != null) {
            holder.wantsMediaPreview = true;
            holder.previewAttempted = true;
            loadMediaPreview(holder, item, cachedPreview);
        } else if (item.imageUrl == null || item.imageUrl.isEmpty()
                || (BunkrRepository.isBunkrUrl(item.url) && !BunkrRepository.isUsableArtwork(item.imageUrl))) {
            Glide.with(holder.image).clear(holder.image);
            holder.image.setImageDrawable(new ColorDrawable(Color.rgb(20, 20, 23)));
            if (PawchiveRepository.isDirectMedia(item.url)) {
                if (item.isImage()) holder.unavailable.setVisibility(View.VISIBLE);
                else if (pawchiveVideoPreviews && pawchiveVideo) requestMediaPreview(holder, item);
            } else repairArtwork(holder, item, item.imageUrl);
        } else {
            loadArtwork(holder, item, item.imageUrl, true);
        }

        holder.itemView.setOnClickListener(v -> {
            int current = holder.getBindingAdapterPosition();
            if (current == RecyclerView.NO_POSITION || current >= items.size()) return;
            // A tap during a pending reveal should open the actual artwork, not its matte.
            if (holder.revealPending) {
                cancelReveal(holder, false);
                finishReveal(holder);
                scheduleRevealTick(0L);
            }
            listener.onOpen(current, items.get(current), holder.image);
        });
        holder.itemView.setOnLongClickListener(v -> {
            int current = holder.getBindingAdapterPosition();
            if (current == RecyclerView.NO_POSITION || current >= items.size()) return false;
            listener.onLongPress(items.get(current), v);
            return true;
        });
    }

    private void prepareThumbnail(Holder holder, NativeContentItem item) {
        int binding = holder.bindGeneration;
        int generation = galleryGeneration;
        Glide.with(holder.image).clear(holder.image);
        holder.image.setImageDrawable(new ColorDrawable(GalleryRevealImageView.MATTE));
        // The tail skeleton owns loading. A rare cache miss uses a quiet matte, never a spinner.
        holder.preparing.setVisibility(View.GONE);
        requestPreparedThumbnail(item, true, holder, result -> {
            if (binding != holder.bindGeneration || generation != galleryGeneration) return;
            if(result.local!=null){
                if(result.local.isFile()){holder.preparedFile=result.local;loadMediaPreview(holder,item,result.local);}
                else {thumbnailPipeline.invalidateReady(item.url);holder.unavailable.setVisibility(View.VISIBLE);}
                return;
            }
            if (result.state == GalleryThumbnailPipeline.State.OMIT) {
                listener.onOmittedImage(item);
                return;
            }
            if (result.state == GalleryThumbnailPipeline.State.UNAVAILABLE) {
                holder.preparing.setVisibility(View.GONE);
                holder.image.setImageDrawable(new ColorDrawable(Color.rgb(30, 34, 40)));
                holder.unavailable.setVisibility(item.isVideo() ? View.GONE : View.VISIBLE);
                return;
            }
            RequestBuilder<Drawable> display =
                    GalleryThumbnailPipeline.request(Glide.with(holder.image), result.model, result.signature);
            display.dontAnimate().placeholder(new ColorDrawable(GalleryRevealImageView.MATTE))
                    .listener(new RequestListener<Drawable>() {
                        @Override public boolean onLoadFailed(GlideException error, Object model,
                                Target<Drawable> target, boolean first) {
                            if (binding != holder.bindGeneration || generation != galleryGeneration) return true;
                            thumbnailPipeline.invalidateReady(item.url);
                            cancelReveal(holder, false);
                            holder.preparing.setVisibility(View.GONE);
                            holder.unavailable.setVisibility(View.VISIBLE);
                            return false;
                        }
                        @Override public boolean onResourceReady(Drawable resource, Object model,
                                Target<Drawable> target, DataSource source, boolean first) {
                            if (binding != holder.bindGeneration || generation != galleryGeneration) return true;
                            if (adaptiveAspectRatios) applyAspectRatio(holder, item, resource);
                            holder.preparing.setVisibility(View.GONE);
                            holder.unavailable.setVisibility(View.GONE);
                            queueReveal(holder, item, source);
                            return false;
                        }
                    }).into(holder.image);
        });
    }

    private void requestPreparedThumbnail(NativeContentItem item, boolean visible,
            Object subscriber, java.util.function.Consumer<GalleryThumbnailPipeline.Result> callback) {
        String referer = imageReferer(item);
        GlideUrl original = GalleryBlackImage.eligible(item) ? withHeaders(item.url, referer) : null;
        GlideUrl preview = item.imageUrl.isEmpty() || item.imageUrl.equals(item.url)
                ? null : withHeaders(item.imageUrl, referer);
        thumbnailPipeline.prepare(item, preview, original, visible,
                batchEnabled && subscriber == this, subscriber, callback);
    }

    private void loadArtwork(Holder holder, NativeContentItem item, String url, boolean repair) {
        loadArtwork(holder, item, url, repair, false, false);
    }

    private void loadArtwork(Holder holder, NativeContentItem item, String url,
            boolean repair, boolean verifyOriginal, boolean finalOriginalAttempt) {
        resetQuality(holder);
        int binding = holder.bindGeneration;
        int generation = galleryGeneration;
        int artworkRequest = ++holder.artworkRequest;
        RequestBuilder<Drawable> request = Glide.with(holder.image)
                .load(withHeaders(url, imageReferer(item)))
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .dontAnimate()
                .placeholder(new ColorDrawable(GalleryRevealImageView.MATTE))
                .error(new ColorDrawable(GalleryRevealImageView.MATTE))
                .listener(new RequestListener<Drawable>() {
                    @Override public boolean onLoadFailed(GlideException error, Object model,
                            Target<Drawable> target, boolean firstResource) {
                        if (binding == holder.bindGeneration)
                            GalleryDiagnostics.imageFailure(finalOriginalAttempt ? "grid_original_retry"
                                    : verifyOriginal ? "grid_original_check" : "grid_artwork",
                                    item, url, imageReferer(item), model, error);
                        if (binding == holder.bindGeneration && artworkRequest == holder.artworkRequest)
                            cancelReveal(holder, false);
                        // Glide forbids starting another request synchronously inside its listener.
                        holder.image.post(() -> {
                            if (!currentArtworkRequest(holder, item, binding, generation, artworkRequest)) return;
                            if (handleOriginalFailure(holder, item, url, binding, generation,
                                    artworkRequest, finalOriginalAttempt)) return;
                            if (verifyOriginal) {
                                holder.unavailable.setVisibility(View.VISIBLE);
                                return;
                            }
                            if (PawchiveRepository.isDirectMedia(item.url)) {
                                holder.unavailable.setVisibility(View.VISIBLE);
                                return;
                            }
                            if (EromeRepository.isAlbumUrl(item.url)) {
                                if (!holder.failedArtwork.contains(url)) holder.failedArtwork.add(url);
                                String next = EromeRepository.nextArtwork(item, holder.failedArtwork);
                                if (!next.isEmpty()) {
                                    loadArtwork(holder, item, next, false);
                                    return;
                                }
                            }
                            if (repair) repairArtwork(holder, item, url);
                            else requestMediaPreview(holder, item);
                        });
                        return false;
                    }
                    @Override public boolean onResourceReady(Drawable resource, Object model,
                            Target<Drawable> target, DataSource dataSource, boolean firstResource) {
                        if (binding == holder.bindGeneration)
                            GalleryDiagnostics.imageReady("grid_artwork", item, url,
                                    resource.getIntrinsicWidth(), resource.getIntrinsicHeight());
                        if (adaptiveAspectRatios && binding == holder.bindGeneration)
                            applyAspectRatio(holder, item, resource);
                        if (binding == holder.bindGeneration && artworkRequest == holder.artworkRequest) {
                            holder.unavailable.setVisibility(View.GONE);
                            queueReveal(holder, item, dataSource);
                            inspectBlackImage(holder, item, resource, binding, generation, artworkRequest, verifyOriginal);
                        }
                        return false;
                    }
                });
        int decodeSize = adaptiveAspectRatios ? 384 : 360;
        request = formatThumbnail(request.override(decodeSize, decodeSize), item);
        if (GalleryBlackImage.eligible(item)) request = request.disallowHardwareConfig();
        if (verifyOriginal) request = request.dontTransform().disallowHardwareConfig()
                .skipMemoryCache(true).diskCacheStrategy(DiskCacheStrategy.NONE);
        if (!verifyOriginal && isOnlyHavenImagePreview(item)) {
            RequestBuilder<Drawable> fallback = Glide.with(holder.image)
                    .load(withHeaders(item.url, imageReferer(item)))
                    .diskCacheStrategy(DiskCacheStrategy.ALL).dontAnimate();
            fallback = adaptiveAspectRatios ? fallback.dontTransform().override(384, 384)
                    : fallback.centerCrop().override(360, 360);
            if (GalleryBlackImage.eligible(item)) fallback = fallback.disallowHardwareConfig();
            fallback = fallback.listener(new RequestListener<Drawable>() {
                @Override public boolean onLoadFailed(GlideException error, Object model,
                        Target<Drawable> target, boolean firstResource) {
                    if (binding == holder.bindGeneration)
                        GalleryDiagnostics.imageFailure("grid_original_fallback", item, item.url, imageReferer(item), model, error);
                    if (binding == holder.bindGeneration && artworkRequest == holder.artworkRequest)
                        cancelReveal(holder, false);
                    holder.image.post(() -> {
                        if (!currentArtworkRequest(holder, item, binding, generation, artworkRequest)) return;
                        handleOriginalFailure(holder, item, item.url, binding, generation, artworkRequest, false);
                    });
                    return false;
                }
                @Override public boolean onResourceReady(Drawable resource, Object model,
                        Target<Drawable> target, DataSource source, boolean firstResource) {
                    if (binding == holder.bindGeneration)
                        GalleryDiagnostics.imageReady("grid_original_fallback", item, item.url,
                                resource.getIntrinsicWidth(), resource.getIntrinsicHeight());
                    if (adaptiveAspectRatios && binding == holder.bindGeneration)
                        applyAspectRatio(holder, item, resource);
                    if (binding == holder.bindGeneration && artworkRequest == holder.artworkRequest) {
                        holder.unavailable.setVisibility(View.GONE);
                        queueReveal(holder, item, source);
                        inspectBlackImage(holder, item, resource, binding, generation, artworkRequest, false);
                    }
                    return false;
                }
            });
            request = request.error(fallback);
        }
        request.into(holder.image);
    }

    private boolean currentArtworkRequest(Holder holder, NativeContentItem item,
            int binding, int generation, int request) {
        return binding == holder.bindGeneration && generation == galleryGeneration
                && request == holder.artworkRequest && previewViewport != null
                && holder.boundItem != null && item.url.equals(holder.boundItem.url)
                && indexOfUrl(item.url) >= 0;
    }

    private boolean handleOriginalFailure(Holder holder, NativeContentItem item, String requested,
            int binding, int generation, int request, boolean finalAttempt) {
        GalleryBlackImage.FailureAction action =
                GalleryBlackImage.originalFailureAction(item, requested, finalAttempt);
        if (action == GalleryBlackImage.FailureAction.KEEP) return false;
        holder.unavailable.setVisibility(View.VISIBLE);
        if (action == GalleryBlackImage.FailureAction.RETRY) {
            // One fresh original request, bypassing Glide's caches. Never loop on a server outage.
            holder.image.postDelayed(() -> {
                if (currentArtworkRequest(holder, item, binding, generation, request))
                    loadArtwork(holder, item, item.url, false, true, true);
            }, 650L);
        } else {
            GalleryDiagnostics.unavailableImage(item);
            omitBlackImage(item.url);
            listener.onOmittedImage(item);
        }
        return true;
    }

    private void inspectBlackImage(Holder holder, NativeContentItem item, Drawable resource,
            int binding, int generation, int request, boolean verifiedOriginal) {
        if (!GalleryBlackImage.eligible(item)) return;
        GalleryBlackImage.check(resource, black -> holder.image.post(() -> {
            if (!black || !currentArtworkRequest(holder, item, binding, generation, request)) return;
            if (!verifiedOriginal) {
                // A blank thumbnail alone is not evidence that its original is blank.
                loadArtwork(holder, item, item.url, false, true, false);
                return;
            }
            GalleryDiagnostics.blackImage(item);
            omitBlackImage(item.url);
            listener.onOmittedImage(item);
        }));
    }

    private void repairArtwork(Holder holder, NativeContentItem item, String rejected) {
        if (EromeRepository.isAlbumUrl(item == null ? "" : item.url)) {
            String next = EromeRepository.alternateArtwork(item, rejected);
            if (!next.isEmpty()) loadArtwork(holder, item, next, false);
            return;
        }
        if (!BunkrRepository.isBunkrUrl(item.url)) return;
        holder.needsRepair = true;
        if (!previewVisible(holder) || holder.repairPending) return;
        holder.repairPending = true;
        int binding = holder.bindGeneration;
        boolean accepted = BunkrArtworkResolver.request(context, item.url, rejected == null ? "" : rejected, image -> {
            if (binding != holder.bindGeneration) return;
            holder.maintenance.refresh();
            holder.repairPending = false;
            if (!previewVisible(holder)) return;
            holder.needsRepair = false;
            if (!image.isEmpty()) loadArtwork(holder, item, image, false);
            else requestMediaPreview(holder, item);
        });
        if (!accepted) {
            holder.repairPending = false;
            holder.image.postDelayed(() -> {
                if (binding == holder.bindGeneration && previewVisible(holder)) repairArtwork(holder, item, rejected);
            }, 250L);
        }
    }

    private static boolean pawchiveVideoPreview(NativeContentItem item) {
        return item.isVideo() && !PawchiveRepository.original(item).isEmpty();
    }

    private void requestMediaPreview(Holder holder, NativeContentItem item) {
        boolean pawchive = PawchiveRepository.isNativeVideo(item);
        if (pawchive ? !pawchiveVideoPreviews || !pawchiveVideoPreview(item)
                : !BunkrRepository.isBunkrUrl(item.url) || (!item.isImage() && !item.isVideo())) return;
        holder.wantsMediaPreview = true;
        if (!previewVisible(holder) || holder.previewAttempted) return;
        if (!pawchive && item.isVideo() && BunkrMaintenance.isKnown(item.url)) {
            holder.maintenance.refresh();
            return;
        }
        holder.previewAttempted = true;
        int binding = holder.bindGeneration;
        java.util.function.Consumer<File> ready = file -> {
            if (binding != holder.bindGeneration || !previewVisible(holder)) return;
            holder.preview = null;
            holder.maintenance.refresh();
            if (file == null) {
                if (!pawchive) holder.unavailable.setVisibility(View.VISIBLE);
                else PawchiveMediaRequests.trace(item.url, "tile no poster");
                return;
            }
            loadMediaPreview(holder, item, file);
        };
        holder.preview = pawchive ? BunkrMediaPreview.requestPawchiveVideo(context, item, ready)
                : BunkrMediaPreview.request(context, item, ready);
    }

    private void showPlaybackPreview(String url) {
        for (Holder holder : previewHolders) {
            NativeContentItem item = holder.boundItem;
            if (item == null || !item.url.equals(url) || !previewVisible(holder)) continue;
            File cached = BunkrMediaPreview.cached(context, item);
            if (cached != null) {
                cancelPreview(holder);
                holder.previewAttempted = true;
                loadMediaPreview(holder, item, cached);
            }
        }
    }

    private void loadMediaPreview(Holder holder, NativeContentItem item, File file) {
        resetQuality(holder);
        int binding = holder.bindGeneration;
        RequestBuilder<Drawable> preview = Glide.with(holder.image).load(file).override(384, 384)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .dontAnimate()
                .placeholder(new ColorDrawable(GalleryRevealImageView.MATTE))
                .listener(new RequestListener<Drawable>() {
                    @Override public boolean onLoadFailed(GlideException error, Object model,
                            Target<Drawable> target, boolean firstResource) {
                        if (binding == holder.bindGeneration) {
                            cancelReveal(holder, false);
                            if(file.equals(holder.preparedFile))holder.preparedFile=null;
                            if (!swipePreview) file.delete(); // Regenerate an evicted/corrupt entry on the next attachment.
                            holder.unavailable.setVisibility(View.VISIBLE);
                            if (PawchiveRepository.isDirectMedia(item.url))
                                PawchiveMediaRequests.trace(item.url, "tile Glide failed");
                        }
                        return false;
                    }
                    @Override public boolean onResourceReady(Drawable resource, Object model,
                            Target<Drawable> target, DataSource source, boolean firstResource) {
                        if (binding == holder.bindGeneration && PawchiveRepository.isDirectMedia(item.url))
                            PawchiveMediaRequests.trace(item.url, "tile displayed");
                        if (adaptiveAspectRatios && binding == holder.bindGeneration)
                            applyAspectRatio(holder, item, resource);
                        if (binding == holder.bindGeneration) {
                            holder.unavailable.setVisibility(View.GONE);
                            queueReveal(holder, item, source);
                            if (swipePreview && onSwipePreviewArtwork != null) onSwipePreviewArtwork.run();
                        }
                        return false;
                    }
                });
        if (swipePreview) preview = preview.disallowHardwareConfig();
        formatThumbnail(preview, item).into(holder.image);
    }

    private void cancelPreview(Holder holder) {
        if (holder.preview != null) holder.preview.cancel();
        holder.preview = null;
    }

    private boolean previewVisible(Holder holder) {
        if (!holder.attached || !previewsActive) return false;
        // Retained All/Pictures/Videos pages may be attached beyond the pager's clipped viewport.
        return previewViewport == null || (holder.itemView.isShown()
                && holder.itemView.getGlobalVisibleRect(previewBounds));
    }

    void setPreviewsActive(boolean active) {
        if (previewsActive == active) return;
        previewsActive = active;
        if (!active) {
            suspendViewportPreparation();
            stopFrameSampleIfIdle();
            stopFavoriteMoves();
            stopRevealTick();
            stopQualityRequests(false);
            for (Holder holder : previewHolders) cancelReveal(holder, true);
        } else {
            updatePreparationBudget();
            scheduleViewportPreparation();
            scheduleBatch();
            scheduleRevealTick(0L);
            scheduleQuality();
        }
        for (Holder holder : previewHolders) {
            if (!active) {
                cancelPreview(holder);
                holder.previewAttempted = false;
            } else if (holder.boundItem != null) {
                holder.maintenance.refresh();
                if(refreshPreparedHolder(holder))continue;
                if (holder.wantsMediaPreview) requestMediaPreview(holder, holder.boundItem);
                else if (holder.needsRepair) repairArtwork(holder, holder.boundItem, holder.boundItem.imageUrl);
            }
        }
    }

    @Override public void onAttachedToRecyclerView(@NonNull RecyclerView recycler) {
        super.onAttachedToRecyclerView(recycler);
        previewViewport = recycler;
        if (swipePreview) return;
        updatePreparationBudget();
        BunkrMediaPreview.addPlaybackPreviewListener(playbackPreviewListener);
        PreparedGalleryThumbnails.addListener(preparedListener);
        recycler.getViewTreeObserver().addOnPreDrawListener(previewVisibility);
        recycler.addOnScrollListener(revealScroll);
    }

    @Override public void onDetachedFromRecyclerView(@NonNull RecyclerView recycler) {
        stopFavoriteMoves();
        BunkrMediaPreview.removePlaybackPreviewListener(playbackPreviewListener);
        PreparedGalleryThumbnails.removeListener(preparedListener);
        recycler.getViewTreeObserver().removeOnPreDrawListener(previewVisibility);
        recycler.removeOnScrollListener(revealScroll);
        suspendViewportPreparation();
        stopRevealTick();
        stopQualityRequests(true);
        for (Holder holder : previewHolders) cancelReveal(holder, true);
        for (int i = 0; i < recycler.getChildCount(); i++) {
            RecyclerView.ViewHolder raw = recycler.getChildViewHolder(recycler.getChildAt(i));
            if (raw instanceof Holder) cancelPreview((Holder) raw);
        }
        previewViewport = null;
        stopFrameSampleIfIdle();
        super.onDetachedFromRecyclerView(recycler);
    }

    @Override public void onViewAttachedToWindow(@NonNull Holder holder) {
        super.onViewAttachedToWindow(holder);
        previewHolders.add(holder);
        holder.attached = true;
        if (swipePreview) return;
        if (holder.revealPending) scheduleRevealTick(0L);
        if (viewportAcceleration) {
            plannedFirst = -1;
            scheduleViewportPreparation();
        }
        if (holder.artworkReady && fullWidthLandscape(holder.tile.aspectRatio)) scheduleQuality();
        NativeContentItem item = holder.boundItem;
        if (item == null) return;
        if(previewsActive&&refreshPreparedHolder(holder))return;
        if (holder.wantsMediaPreview) requestMediaPreview(holder, item);
        else if (holder.needsRepair) repairArtwork(holder, item, item.imageUrl);
    }

    @Override public void onViewDetachedFromWindow(@NonNull Holder holder) {
        resetTileTransform(holder.itemView);
        previewHolders.remove(holder);
        holder.attached = false;
        if (viewportAcceleration) {
            plannedFirst = -1;
            scheduleViewportPreparation();
        }
        cancelQuality(holder, true);
        cancelReveal(holder, true);
        cancelPreview(holder);
        holder.previewAttempted = false;
        super.onViewDetachedFromWindow(holder);
    }

    private void applyOverlayDensity(Holder holder) {
        float scale = overlayScaleForColumns(gridColumns);

        holder.source.setPivotX(0f);
        holder.source.setPivotY(dp(holder.source, 26));
        holder.source.setScaleX(scale);
        holder.source.setScaleY(scale);

        holder.fresh.setPivotX(dp(holder.fresh, 26));
        boolean topClock = creatorBadges && holder.playDuration.getVisibility() == View.VISIBLE;
        holder.fresh.setPivotY(topClock ? dp(holder.fresh, 26) : 0);
        holder.fresh.setScaleX(scale);
        holder.fresh.setScaleY(scale);

        holder.favorite.setPivotX(0f); holder.favorite.setPivotY(0f);
        holder.favorite.setScaleX(scale); holder.favorite.setScaleY(scale);

        holder.maintenance.setPivotY(0f);
        holder.maintenance.setScaleX(scale);
        holder.maintenance.setScaleY(scale);

        holder.gif.setPivotX(holder.gif.getWidth());
        holder.gif.setPivotY(holder.gif.getHeight());
        holder.gif.setScaleX(scale);
        holder.gif.setScaleY(scale);

        holder.play.setPivotX(Math.max(1, holder.play.getWidth()));
        holder.play.setPivotY(topClock ? 0 : Math.max(1, holder.play.getHeight()));
        // Leave room for the full clock on narrow tiles, including hour-long videos.
        boolean compact = topClock && gridColumns >= 4;
        holder.playIcon.setVisibility(compact ? View.GONE : View.VISIBLE);
        if (topClock) {
            int horizontal = dp(holder.play, compact ? 4 : 5);
            int vertical = dp(holder.play, compact ? 3 : 5);
            holder.play.setPadding(horizontal, vertical, compact ? horizontal : dp(holder.play, 7), vertical);
            holder.playDuration.setPadding(compact ? 0 : dp(holder.play, 3), 0, 0, 0);
        }
        float clockScale = topClock ? Math.max(.82f, scale) : scale;
        holder.play.setScaleX(clockScale);
        holder.play.setScaleY(clockScale);
    }

    @Override
    public void onViewRecycled(@NonNull Holder holder) {
        resetQuality(holder);
        cancelReveal(holder, false);
        resetTileTransform(holder.itemView);
        previewHolders.remove(holder);
        holder.bindGeneration++;
        if (thumbnailPipeline != null) thumbnailPipeline.unsubscribe(holder);
        holder.preparing.setVisibility(View.GONE);
        cancelPreview(holder);
        holder.boundItem = null;
        holder.preparedFile=null;
        holder.maintenance.bind(null);
        holder.needsRepair = false;
        holder.wantsMediaPreview = false;
        GalleryMediaTransition.clearName(holder.image);
        Glide.with(holder.image).clear(holder.image);
        holder.morphPulse.animate().cancel();
        holder.morphPulse.setAlpha(0f);
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size() + skeletonCount();
    }

    private void addUnique(List<NativeContentItem> incoming) {
        if (incoming == null) return;
        java.util.Set<String> existing = new java.util.HashSet<>();
        for (NativeContentItem item : items) existing.add(item.url);
        existing.addAll(pendingTiles.keySet());
        existing.addAll(filteredOut.keySet());
        for (NativeContentItem candidate : incoming) {
            if (candidate == null || candidate.url == null || candidate.url.isEmpty()) continue;
            if (candidate.isImage() && omittedBlackImages.contains(candidate.url)) continue;
            if (!existing.add(candidate.url)) continue;
            if (!creatorFilter.matches(candidate)) {
                filteredOut.put(candidate.url, candidate);
                continue;
            }
            if (PreparedGalleryThumbnails.cached(context, candidate) != null) {
                items.add(candidate);
            } else if (batchEnabled && thumbnailPipeline != null && GalleryThumbnailPipeline.supports(candidate)) {
                GalleryThumbnailPipeline.Result cached = thumbnailPipeline.cached(candidate.url);
                if (cached == null) {
                    pendingTiles.put(candidate.url, candidate);
                    usedContinuousPreparation = true;
                }
                else if (cached.state != GalleryThumbnailPipeline.State.OMIT) items.add(candidate);
                else omittedBlackImages.add(candidate.url);
            } else items.add(candidate);
        }
    }

    private void preloadRange(int start, int end) {
        for (int i = start; i < end; i++) {
            NativeContentItem item = items.get(i);
            if (PreparedGalleryThumbnails.cached(context, item) != null) continue;
            if (thumbnailPipeline != null && GalleryThumbnailPipeline.supports(item)) {
                if (batchEnabled) continue;
                int generation = galleryGeneration;
                requestPreparedThumbnail(item, false, this, result -> {
                    if (generation == galleryGeneration && result.state == GalleryThumbnailPipeline.State.OMIT)
                        listener.onOmittedImage(item);
                });
                continue;
            }
            String imageUrl = EromeRepository.gridArtwork(item);
            if (imageUrl.isEmpty()) imageUrl = item.imageUrl == null ? "" : item.imageUrl.trim();
            if (imageUrl.isEmpty()) continue;
            if (BunkrRepository.isBunkrUrl(item.url) && !BunkrRepository.isUsableArtwork(item.imageUrl)) continue;
            String referer = imageReferer(item);
            String preloadKey = imageUrl + "\n" + (referer == null ? "" : referer.trim());
            if (!imagePreloads.markIfNew(preloadKey)) continue;
            RequestBuilder<Drawable> request = Glide.with(context)
                    .load(withHeaders(imageUrl, referer))
                    .diskCacheStrategy(DiskCacheStrategy.ALL);
            formatThumbnail(request, item).preload(adaptiveAspectRatios ? 384 : 360,
                    adaptiveAspectRatios ? 384 : 360);
        }
    }

    private RequestBuilder<Drawable> formatThumbnail(RequestBuilder<Drawable> request, NativeContentItem item) {
        return formatThumbnail(request, item, adaptiveAspectRatios);
    }

    static RequestBuilder<Drawable> formatThumbnail(RequestBuilder<Drawable> request,
            NativeContentItem item, boolean adaptiveAspectRatios) {
        if (item.isImage() && BunkrRepository.isBunkrUrl(item.url)) {
            // GIF and other animated drawables keep their existing presentation.
            return request.disallowHardwareConfig()
                    .optionalTransform(Bitmap.class, BUNKR_MATTE)
                    .optionalTransform(BitmapDrawable.class, BUNKR_MATTE_DRAWABLE);
        }
        return adaptiveAspectRatios ? request.dontTransform() : request.centerCrop();
    }

    private void bindPlayBadge(Holder holder, NativeContentItem item, SourceBadge source, boolean fresh) {
        String duration = GalleryDuration.label(item, playbackDurations.getOrDefault(item.url, 0L));
        holder.itemView.setContentDescription(
                (item.isVideo() ? "Video, " : item.isGif() ? "GIF, " : "Photo, ") + item.title +
                        (duration.isEmpty() ? "" : ", " + duration) +
                        (source == null ? "" : ", source " + source.name) +
                        (fresh ? ", new from Updates" : "")
        );
        boolean video = item.isVideo();
        holder.play.setVisibility(video ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams badge = (FrameLayout.LayoutParams) holder.play.getLayoutParams();
        if (creatorBadges) {
            boolean clock = !duration.isEmpty();
            int margin = dp(holder.play, 6);
            badge.gravity = (clock ? Gravity.TOP : Gravity.BOTTOM) | Gravity.END;
            badge.setMargins(0, clock ? margin : 0, margin, clock ? 0 : margin);
            FrameLayout.LayoutParams update = (FrameLayout.LayoutParams) holder.fresh.getLayoutParams();
            update.gravity = (clock ? Gravity.BOTTOM : Gravity.TOP) | Gravity.END;
            update.setMargins(0, clock ? 0 : margin, margin, clock ? margin : 0);
            holder.fresh.setLayoutParams(update);
            FrameLayout.LayoutParams warning = (FrameLayout.LayoutParams) holder.maintenance.getLayoutParams();
            warning.gravity = clock ? Gravity.CENTER : Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            holder.maintenance.setLayoutParams(warning);
        }
        if (!video) {
            holder.playDuration.setVisibility(View.GONE);
            holder.playDuration.setText("");
            return;
        }
        LinearLayout.LayoutParams icon = (LinearLayout.LayoutParams) holder.playIcon.getLayoutParams();
        if (duration.isEmpty()) {
            holder.playDuration.setVisibility(View.GONE);
            holder.playDuration.setText("");
            holder.play.setPadding(0, 0, 0, 0);
            int size = dp(holder.play, creatorBadges ? 30 : 42);
            badge.width = size;
            badge.height = size;
            icon.width = size;
            icon.height = size;
            int inset = dp(holder.play, creatorBadges ? 5 : 11);
            holder.playIcon.setPadding(inset, inset, inset - dp(holder.play, 2), inset);
        } else {
            holder.playDuration.setText(duration);
            holder.playDuration.setVisibility(View.VISIBLE);
            int padV = dp(holder.play, creatorBadges ? 5 : 4);
            holder.play.setPadding(dp(holder.play, 5), padV, dp(holder.play, 7), padV);
            badge.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            badge.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            int iconSize = dp(holder.play, 16);
            icon.width = iconSize;
            icon.height = iconSize;
            holder.playIcon.setPadding(dp(holder.play, 2), dp(holder.play, 2),
                    dp(holder.play, 1), dp(holder.play, 2));
            holder.playDuration.setPadding(dp(holder.play, 3), 0, 0, 0);
        }
        holder.play.setLayoutParams(badge);
        holder.playIcon.setLayoutParams(icon);
    }

    /** First layout pass. A square thumb fallback starts square. The real poster uses the site's shape. */
    static float initialTileAspect(String url, float hint, float cached, String artworkUrl) {
        if (cached > 0f && Float.isFinite(cached)) return cached;
        if (EromeRepository.isAlbumUrl(url) && artworkUrl != null && artworkUrl.contains("/thumbs/")) {
            return 1f;
        }
        if (hint > 0f && Float.isFinite(hint)) return hint;
        return 1f;
    }

    /**
     * Erome tiles follow the artwork that is actually on screen.
     * Other galleries keep their source hint so a square preview cannot flatten a portrait photo.
     */
    static float displayedTileAspect(String url, float hint, int decodedWidth, int decodedHeight) {
        float decoded = 0f;
        if (decodedWidth > 0 && decodedHeight > 0) {
            decoded = (float) decodedWidth / (float) decodedHeight;
            if (!Float.isFinite(decoded) || decoded <= 0.2f || decoded > 5f) decoded = 0f;
        }
        if (EromeRepository.isAlbumUrl(url) && decoded > 0f) return decoded;
        if (hint > 0f && Float.isFinite(hint) && !BunkrRepository.isBunkrUrl(url)) return hint;
        if (decoded > 0f) return decoded;
        return hint > 0f && Float.isFinite(hint) ? hint : 1f;
    }

    private void applyAspectRatio(
            Holder holder,
            NativeContentItem item,
            Drawable resource
    ) {
        if (resource == null || resource.getIntrinsicWidth() <= 0 ||
                resource.getIntrinsicHeight() <= 0) return;
        float ratio = displayedTileAspect(
                item.url,
                item.aspectRatioHint,
                resource.getIntrinsicWidth(),
                resource.getIntrinsicHeight()
        );
        if (!Float.isFinite(ratio) || ratio <= 0f) return;
        aspectRatios.put(item.url, ratio);
        // The request's binding generation is valid even before RecyclerView assigns a position.
        // A delayed decode changes this tile and its neighbors' layout coordinates.
        // An earlier favorite snapshot must not translate those new bounds.
        if (holder.tile.setAspectRatio(ratio)) stopFavoriteMoves();
        // A late decode can reveal landscape artwork. Let RecyclerView invalidate the
        // affected span assignment through a payload instead of mutating attached span
        // bookkeeping during a layout pass or restarting the image request.
        ViewGroup.LayoutParams raw = holder.tile.getLayoutParams();
        if (raw instanceof StaggeredGridLayoutManager.LayoutParams
                && ((StaggeredGridLayoutManager.LayoutParams) raw).isFullSpan() != fullWidthLandscape(ratio)) {
            final int generation = holder.bindGeneration;
            holder.tile.post(() -> {
                if (generation != holder.bindGeneration || holder.boundItem != item) return;
                int position = holder.getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION && position < items.size()
                        && items.get(position) == item) {
                    notifyItemChanged(position, PAYLOAD_OVERLAY_DENSITY);
                }
            });
        }
    }

    static GlideUrl withHeaders(String imageUrl, String pageUrl) {
        if (PawchiveRepository.isArtwork(imageUrl) || PawchiveRepository.isDeliveryFor(pageUrl, imageUrl))
            return new GlideUrl(imageUrl, new LazyHeaders.Builder()
                    .setHeader("User-Agent", USER_AGENT).setHeader("Referer", PawchiveRepository.ORIGIN).build());
        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("User-Agent", USER_AGENT)
                .addHeader("Referer", pageUrl == null
                        ? BunkrRepository.DEFAULT_PAGE_ORIGIN + "/" : pageUrl)
                .addHeader("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8");
        SourceConfig current = RemoteSourceConfigManager.snapshotOrNull();
        if (current != null && BunkrRepository.isBunkrUrl(pageUrl)) {
            SourceConfig.Bunkr config = current.bunkr;
            headers.setHeader("User-Agent", config.userAgent);
            if (!config.refererOverride.isEmpty()) headers.setHeader("Referer", config.refererOverride);
            for (Map.Entry<String, String> header : config.requestHeaders.entrySet())
                headers.setHeader(header.getKey(), header.getValue());
        }
        try {
            String cookies = CookieManager.getInstance().getCookie(imageUrl);
            if ((cookies == null || cookies.isEmpty()) && pageUrl != null) {
                cookies = CookieManager.getInstance().getCookie(pageUrl);
            }
            if (cookies != null && !cookies.isEmpty()) headers.addHeader("Cookie", cookies);
        } catch (Exception ignored) {
        }
        return new GlideUrl(imageUrl, headers.build());
    }

    private boolean isOnlyHavenImagePreview(NativeContentItem item) {
        return item != null && item.isImage() &&
                OnlyHavenRepository.isOnlyHavenUrl(item.uploader) &&
                item.imageUrl != null && !item.imageUrl.isEmpty() &&
                item.url != null && !item.url.equals(item.imageUrl);
    }

    static String imageReferer(NativeContentItem item) {
        String eromeReferer = EromeRepository.imageReferer(item);
        if (!eromeReferer.isEmpty()) return eromeReferer;
        String wikiFeetReferer = WikiFeetRepository.imageReferer(item);
        if (!wikiFeetReferer.isEmpty()) return wikiFeetReferer;
        if (item != null && !FapelloRepository.isPostUrl(item.url) &&
                FapelloRepository.isModelUrl(item.uploader)) return item.uploader;
        if (item != null && OnlyHavenRepository.isOnlyHavenUrl(item.uploader)) {
            return item.uploader;
        }
        return item == null ? null : item.url;
    }

    private SourceBadge sourceBadge(NativeContentItem item) {
        if (item == null) return null;
        if (PawchiveRepository.isDirectMedia(item.url))
            return new SourceBadge(R.drawable.ic_content_pawchive, "Pawchive", false);
        if (FapelloRepository.isFapelloUrl(item.url) ||
                FapelloRepository.isModelUrl(item.uploader)) {
            return new SourceBadge(creatorBadges ? R.drawable.ic_gallery_fapello : R.drawable.ic_source_fapello,
                    "Fapello", false);
        }
        if (OnlyHavenRepository.isOnlyHavenUrl(item.url) ||
                OnlyHavenRepository.isOnlyHavenUrl(item.uploader) ||
                containsIgnoreCase(item.description, "OnlyHaven")) {
            return new SourceBadge(R.drawable.ic_source_onlyhaven, "OnlyHaven", false);
        }
        if (WikiFeetRepository.isXItem(item)) {
            return new SourceBadge(creatorBadges ? R.drawable.ic_gallery_wikifeet_x : R.drawable.ic_source_wikifeet,
                    "WikiFeet X", !creatorBadges);
        }
        if (BunkrRepository.isBunkrUrl(item.url)) {
            return new SourceBadge(creatorBadges ? R.drawable.ic_gallery_bunkr : R.drawable.ic_source_bunkr,
                    "Bunkr", false);
        }
        return null;
    }

    private boolean isHighlighted(NativeContentItem item) {
        if (item == null || highlightedUrls.isEmpty()) return false;
        for (String raw : highlightedUrls) if (CreatorUpdateIdentity.matches(item, raw)) return true;
        return false;
    }

    private String canonicalHighlightUrl(String value) {
        if (value == null) return "";
        String clean = value.trim();
        int fragment = clean.indexOf('#');
        if (fragment >= 0) clean = clean.substring(0, fragment);
        int query = clean.indexOf('?');
        if (query >= 0) clean = clean.substring(0, query);
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        return clean.toLowerCase(Locale.US);
    }

    private boolean containsIgnoreCase(String value, String query) {
        return value != null && value.toLowerCase(Locale.US).contains(query);
    }

    private static final class SourceBadge {
        final int drawableRes;
        final String name;
        final boolean showVariant;

        SourceBadge(int drawableRes, String name, boolean showVariant) {
            this.drawableRes = drawableRes;
            this.name = name;
            this.showVariant = showVariant;
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        int bindGeneration;
        int artworkRequest;
        boolean revealPending;
        long revealReadyAt;
        android.animation.ValueAnimator revealAnimator;
        boolean attached, needsRepair, repairPending, wantsMediaPreview, previewAttempted;
        NativeContentItem boundItem;
        File preparedFile;
        boolean artworkReady, qualityAttempted;
        GalleryLandscapeArtwork.Request qualityRequest;
        Drawable baseArtwork;
        final ArrayList<String> failedArtwork = new ArrayList<>();
        BunkrMediaPreview.Task preview;
        final AspectRatioFrameLayout tile;
        final GalleryRevealImageView image;
        final FrameLayout source;
        final ImageView sourceIcon;
        final TextView sourceVariant;
        final ImageView fresh;
        final LinearLayout play;
        final ImageView playIcon;
        final TextView playDuration;
        final View morphPulse;
        final TextView unavailable;
        final ImageView favorite;
        final BunkrMaintenanceUi.Badge maintenance;
        final TextView gif;
        final android.widget.ProgressBar preparing;

        Holder(
                AspectRatioFrameLayout itemView,
                GalleryRevealImageView image,
                FrameLayout source,
                ImageView sourceIcon,
                TextView sourceVariant,
                ImageView fresh,
                LinearLayout play,
                ImageView playIcon,
                TextView playDuration,
                View morphPulse,
                TextView unavailable, ImageView favorite, BunkrMaintenanceUi.Badge maintenance,
                TextView gif, android.widget.ProgressBar preparing
        ) {
            super(itemView);
            this.tile = itemView;
            this.image = image;
            this.source = source;
            this.sourceIcon = sourceIcon;
            this.sourceVariant = sourceVariant;
            this.fresh = fresh;
            this.play = play;
            this.playIcon = playIcon;
            this.playDuration = playDuration;
            this.morphPulse = morphPulse;
            this.unavailable = unavailable;
            this.favorite = favorite;
            this.maintenance = maintenance;
            this.gif = gif;
            this.preparing = preparing;
        }
    }

    private static final class AspectRatioFrameLayout extends FrameLayout {
        private float aspectRatio = 1f;

        AspectRatioFrameLayout(Context context) {
            super(context);
        }

        boolean setAspectRatio(float next) {
            float safe = Float.isFinite(next) && next > 0f ? next : 1f;
            if (Math.abs(aspectRatio - safe) < 0.01f) return false;
            aspectRatio = safe;
            requestLayout();
            return true;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            if (width <= 0) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                return;
            }
            int height = Math.max(1, Math.round(width / aspectRatio));
            super.onMeasure(
                    widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            );
        }
    }

    private static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }
}
