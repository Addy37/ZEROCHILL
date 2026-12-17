package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Full-screen horizontal pager for Bunkr photos and videos. */
final class BunkrGalleryPagerAdapter
        extends RecyclerView.Adapter<BunkrGalleryPagerAdapter.Holder> {
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    interface Listener {
        void onMediaTap(int position, NativeContentItem item);

        void onMediaLongPress(int position, NativeContentItem item);

        default void onDownloadTap(int position, NativeContentItem item) { onMediaLongPress(position, item); }

        void onResolvedImageFailed(int position, NativeContentItem item);

        default void onVideoBack() { }
        default void onVideoMenu(View anchor) { }
        default void onVideoFullscreen() { }
        default boolean canMinimize() { return false; }
        default void minimize() { }
        default void onVideoSurfaceTap() { }
        default void onArtworkReady(int position) { }

        default void onSharedElementReady(View target) {
        }
    }

    private final Context context;
    private final Listener listener;
    private final ArrayList<NativeContentItem> items = new ArrayList<>();
    private final Map<String, String> resolvedUrls = new HashMap<>();
    private final Set<String> preloadedImages = new HashSet<>();
    private final Set<String> loading = new HashSet<>();
    private final Set<String> failed = new HashSet<>();
    private final Set<String> retryImages = new HashSet<>();
    private static final Object STATE_PAYLOAD = new Object();
    private boolean activeVideoFrameRendered;
    private boolean activeVideoBuffering;
    private boolean sharedElementOpening;
    private boolean revealsStopped;
    private RecyclerView attachedList;
    private int activeVideoPosition = RecyclerView.NO_POSITION;
    private Player activePlayer;
    private boolean videoFullscreen;
    private boolean viewerActive;
    private boolean pagerMoving;
    private String sharedElementUrl = "";
    private String sharedElementName = "";
    private boolean sharedElementDelivered;
    private boolean sharedMessagePlayback;

    BunkrGalleryPagerAdapter(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        setHasStableIds(true);
    }

    void setSharedMessagePlayback(boolean enabled) { sharedMessagePlayback = enabled; }

    void setInitialSharedElement(String itemUrl, String transitionName) {
        sharedElementUrl = value(itemUrl);
        sharedElementName = value(transitionName);
        sharedElementDelivered = false;
        sharedElementOpening = !sharedElementName.isEmpty();
    }

    void replace(List<NativeContentItem> incoming, Map<String, String> resolved) {
        clearCurrentAmbient();
        items.clear();
        if (incoming != null) items.addAll(incoming);
        resolvedUrls.clear();
        preloadedImages.clear();
        if (resolved != null) resolvedUrls.putAll(resolved);
        loading.clear();
        failed.clear();
        retryImages.clear();
        activeVideoPosition = RecyclerView.NO_POSITION;
        activePlayer = null;
        notifyDataSetChanged();
    }

    int append(List<NativeContentItem> incoming) {
        if (incoming == null || incoming.isEmpty()) return 0;
        int start = items.size();
        for (NativeContentItem candidate : incoming) {
            if (candidate == null || indexOfUrl(candidate.url) >= 0) continue;
            items.add(candidate);
        }
        int added = items.size() - start;
        if (added > 0) notifyItemRangeInserted(start, added);
        return added;
    }

    /**
     * Insert album siblings around the already-playing item. The playing row is not rebound.
     * Returns the kept item's new index, or -1 when the list cannot be extended in place.
     */
    int spliceContext(List<NativeContentItem> ordered, String keepUrl) {
        if (ordered == null || ordered.size() <= 1 || keepUrl == null || keepUrl.isEmpty()) return -1;
        int keep = indexOfUrl(keepUrl);
        if (keep < 0 || items.size() != 1) return -1;
        int target = -1;
        for (int i = 0; i < ordered.size(); i++) {
            NativeContentItem candidate = ordered.get(i);
            if (candidate != null && keepUrl.equals(candidate.url)) {
                target = i;
                break;
            }
        }
        if (target < 0) return -1;
        if (target > 0) {
            ArrayList<NativeContentItem> prefix = new ArrayList<>();
            for (int i = 0; i < target; i++) {
                NativeContentItem candidate = ordered.get(i);
                if (candidate != null && indexOfUrl(candidate.url) < 0) prefix.add(candidate);
            }
            if (!prefix.isEmpty()) {
                items.addAll(0, prefix);
                notifyItemRangeInserted(0, prefix.size());
                if (activeVideoPosition == 0) activeVideoPosition = prefix.size();
                target = prefix.size();
            }
        }
        int before = items.size();
        for (int i = target + 1; i < ordered.size(); i++) {
            NativeContentItem candidate = ordered.get(i);
            if (candidate == null || candidate.url == null || indexOfUrl(candidate.url) >= 0) continue;
            items.add(candidate);
        }
        int added = items.size() - before;
        if (added > 0) notifyItemRangeInserted(target + 1, added);
        return target;
    }

    void noteActiveVideo(int position) {
        if (position >= 0 && position < items.size()) activeVideoPosition = position;
    }

    void toggleVideoControls(int position) {
        RecyclerView.ViewHolder raw = attachedList == null ? null : attachedList.findViewHolderForAdapterPosition(position);
        if (raw instanceof Holder) ((Holder) raw).controls.onVideoTap();
    }

    private boolean unifiedVideoChrome;

    void setUnifiedVideoChrome(boolean enabled) {
        unifiedVideoChrome = enabled;
        Holder holder = attachedHolder(activeVideoPosition);
        if (holder != null) holder.controls.suspend(enabled);
    }
    void showVideoControls(int position) {
        Holder holder = attachedHolder(position);
        if (holder != null) { holder.controls.suspend(false); holder.controls.show(); }
    }
    boolean hideVideoControls(int position) {
        Holder holder = attachedHolder(position);
        if (holder == null || !holder.controls.isVisible()) return false;
        holder.controls.suspend(unifiedVideoChrome); holder.controls.hide(); return true;
    }
    private Holder attachedHolder(int position) {
        RecyclerView.ViewHolder raw = attachedList == null ? null : attachedList.findViewHolderForAdapterPosition(position);
        return raw instanceof Holder ? (Holder) raw : null;
    }

    boolean canDismiss(int position) {
        Holder holder = attachedHolder(position);
        return holder != null && !holder.image.isZoomed() && !holder.controls.isVisible();
    }

    boolean hasUsableArtwork(int position) {
        Holder holder = attachedHolder(position);
        return holder != null && holder.hasUsableImage;
    }

    void setVideoFullscreen(boolean fullscreen) {
        if (videoFullscreen == fullscreen) return;
        videoFullscreen = fullscreen;
        refreshVideoAmbient(activePlayer);
        if (activeVideoPosition != RecyclerView.NO_POSITION) notifyItemChanged(activeVideoPosition, STATE_PAYLOAD);
    }

    void setViewerActive(boolean active) {
        if (viewerActive == active) return;
        viewerActive = active;
        refreshVideoAmbient(activePlayer);
    }

    void setPagerMoving(boolean moving) {
        if (pagerMoving == moving) return;
        pagerMoving = moving;
        refreshVideoAmbient(activePlayer);
    }

    void refreshVideoAmbient(Player player) {
        if (player == null || player != activePlayer) return;
        Holder holder = attachedHolder(activeVideoPosition);
        if (holder != null) updateVideoAmbient(holder);
    }

    private void clearCurrentAmbient() {
        Holder holder = attachedHolder(activeVideoPosition);
        if (holder != null) holder.clearAmbient();
    }

    private void updateVideoAmbient(Holder holder) {
        NativeContentItem item = itemAt(activeVideoPosition);
        Player player = holder.playerView.getPlayer();
        if (item == null || !item.url.equals(holder.boundUrl) || player == null || player != activePlayer
                || revealsStopped || sharedElementOpening || !activeVideoFrameRendered) {
            holder.clearAmbient();
            return;
        }
        if (!GalleryVideoAmbient.hasUnusedSpace(player.getVideoSize(),
                holder.playerView.getWidth(), holder.playerView.getHeight())) {
            if (holder.ambient != null) holder.ambient.hide();
            return;
        }
        if (holder.ambient == null) {
            FrameLayout root = (FrameLayout) holder.itemView;
            holder.ambient = new GalleryVideoAmbient(root.getContext());
            root.addView(holder.ambient, 0, new FrameLayout.LayoutParams(-1, -1));
        }
        View surface = holder.playerView.getVideoSurfaceView();
        TextureView texture = surface instanceof TextureView ? (TextureView) surface : null;
        String posterUrl = value(item.imageUrl);
        holder.ambient.present(player, texture, viewerActive, videoFullscreen, pagerMoving,
                posterUrl, () -> imageModel(item, posterUrl));
    }

    NativeContentItem itemAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position) : null;
    }

    int indexOfUrl(String url) {
        if (url == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (url.equals(items.get(i).url)) return i;
        }
        return -1;
    }

    void setLoading(int position, boolean value) {
        NativeContentItem item = itemAt(position);
        if (item == null) return;
        if (value) {
            failed.remove(item.url);
            loading.add(item.url);
        } else {
            loading.remove(item.url);
        }
        notifyItemChanged(position, STATE_PAYLOAD);
    }

    boolean isLoading(int position) {
        NativeContentItem item = itemAt(position);
        return item != null && loading.contains(item.url);
    }

    void refreshMaintenance(int position) {
        notifyItemChanged(position, STATE_PAYLOAD);
    }

    boolean isFailed(int position) {
        NativeContentItem item = itemAt(position);
        return item != null && failed.contains(item.url);
    }

    void setFailed(int position, boolean value) {
        NativeContentItem item = itemAt(position);
        if (item == null) return;
        if (value) {
            loading.remove(item.url);
            failed.add(item.url);
        } else {
            if (failed.remove(item.url)) retryImages.add(item.url);
        }
        notifyItemChanged(position, value ? STATE_PAYLOAD : null);
    }

    void setResolvedUrl(int position, String mediaUrl) {
        NativeContentItem item = itemAt(position);
        if (item == null || mediaUrl == null) return;
        if (mediaUrl.isEmpty()) resolvedUrls.remove(item.url);
        else resolvedUrls.put(item.url, mediaUrl);
        loading.remove(item.url);
        failed.remove(item.url);
        // Video URLs point at streams. The visible poster is unchanged.
        notifyItemChanged(position, item.isVideo() ? STATE_PAYLOAD : null);
    }

    String resolvedUrl(int position) {
        NativeContentItem item = itemAt(position);
        if (item == null) return "";
        String cached = value(resolvedUrls.get(item.url));
        if (PawchiveRepository.isDirectMedia(item.url) && !PawchiveRepository.isDeliveryFor(item.url, cached))
            return "";
        if (!BunkrRepository.usableCachedPlayable(item.url, cached, System.currentTimeMillis() / 1000L)) {
            resolvedUrls.remove(item.url);
            return "";
        }
        return cached;
    }

    /** Warm one full-screen image with the same Glide model and size used by the pager. */
    void preloadImage(int position) {
        NativeContentItem item = itemAt(position);
        if (item == null || !item.isImage()) return;
        String url = resolvedUrl(position);
        if (url.isEmpty()) url = value(item.imageUrl);
        if (url.isEmpty() || !preloadedImages.add(url)) return;
        Glide.with(context)
                .load(imageModel(item, url))
                .disallowHardwareConfig()
                .fitCenter()
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .override(context.getResources().getDisplayMetrics().widthPixels,
                        context.getResources().getDisplayMetrics().heightPixels)
                .preload();
    }

    void activateVideo(int position, Player player) {
        clearCurrentAmbient();
        int old = activeVideoPosition;
        activeVideoPosition = position;
        activePlayer = player;
        activeVideoFrameRendered = false;
        activeVideoBuffering = true;
        if (old != position) refreshVideoPage(old);
        refreshVideoPage(position);
    }

    // The first page may already be attached while ViewPager2 defers change payloads.
    // Bind its surface before prepare(). A first-frame callback cannot attach its own surface.
    private void refreshVideoPage(int position) {
        NativeContentItem item = itemAt(position);
        if (item == null) return;
        Holder holder = attachedHolder(position);
        if (holder != null && item.url.equals(holder.boundUrl)) {
            updateState(holder, position);
        } else if (attachedList == null || !attachedList.isComputingLayout()) {
            // Offscreen or still laying out. Bind/attach will apply the latest state.
            notifyItemChanged(position, STATE_PAYLOAD);
        }
    }

    private boolean acceptsVideoEvent(String url, Player player) {
        NativeContentItem active = itemAt(activeVideoPosition);
        return !revealsStopped && player != null && player == activePlayer
                && active != null && active.url.equals(url);
    }

    void onVideoFirstFrame(String url, Player player) {
        if (!acceptsVideoEvent(url, player)) return;
        activeVideoFrameRendered = true;
        refreshVideoPage(activeVideoPosition);
        NativeContentItem item = itemAt(activeVideoPosition);
        if (item != null && PawchiveRepository.isDirectMedia(item.url) && attachedList != null) {
            attachedList.postDelayed(() -> {
                NativeContentItem current = itemAt(activeVideoPosition);
                if (activePlayer == player && current != null && item.url.equals(current.url))
                    rememberCurrentPawchiveFrame();
            }, 250L);
        }
    }

    void rememberCurrentPawchiveFrame() {
        if (revealsStopped || attachedList == null || activePlayer == null || !activeVideoFrameRendered) return;
        NativeContentItem item = itemAt(activeVideoPosition);
        if (item == null || !PawchiveRepository.isDirectMedia(item.url)) return;
        RecyclerView.ViewHolder raw = attachedList.findViewHolderForAdapterPosition(activeVideoPosition);
        if (!(raw instanceof Holder) || !item.url.equals(((Holder) raw).boundUrl)) {
            PawchiveMediaRequests.trace(item.url, "capture skipped holder");
            return;
        }
        if (BunkrMediaPreview.cached(attachedList.getContext(), item) != null) return;
        PlayerView view = ((Holder) raw).playerView;
        if (view.getPlayer() != activePlayer) return;
        View surface = view.getVideoSurfaceView();
        if (!(surface instanceof android.view.TextureView) || !((android.view.TextureView) surface).isAvailable()) {
            PawchiveMediaRequests.trace(item.url, "capture skipped texture");
            return;
        }
        androidx.media3.common.VideoSize video = activePlayer.getVideoSize();
        if (video.width <= 0 || video.height <= 0) return;
        float width = video.width * video.pixelWidthHeightRatio;
        if (width <= 0f) return;
        float scale = Math.min(1f, BunkrMediaPreview.SIZE / Math.max(width, video.height));
        android.graphics.Bitmap frame = ((android.view.TextureView) surface).getBitmap(
                Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(video.height * scale)));
        if (frame != null) BunkrMediaPreview.rememberPlaybackFrame(attachedList.getContext(), item, frame);
        else PawchiveMediaRequests.trace(item.url, "capture returned null");
    }

    void onVideoBuffering(String url, Player player, boolean buffering) {
        if (!acceptsVideoEvent(url, player) || activeVideoBuffering == buffering) return;
        activeVideoBuffering = buffering;
        refreshVideoPage(activeVideoPosition);
    }

    void clearActiveVideo() {
        clearCurrentAmbient();
        int old = activeVideoPosition;
        activeVideoPosition = RecyclerView.NO_POSITION;
        activePlayer = null;
        activeVideoFrameRendered = false;
        activeVideoBuffering = false;
        if (!revealsStopped) refreshVideoPage(old);
    }

    void finishOpeningTransition() {
        sharedElementOpening = false;
        int initial = indexOfUrl(sharedElementUrl);
        NativeContentItem openingItem = itemAt(initial);
        // A shared video already has its final poster. A full rebind here can
        // disturb the named ImageView while Android is restoring its visibility.
        if (initial >= 0 && !resolvedUrl(initial).isEmpty()
                && !(sharedMessagePlayback && openingItem != null && openingItem.isVideo())) {
            notifyItemChanged(initial);
        }
        if (attachedList == null) return;
        for (int i = 0; i < attachedList.getChildCount(); i++) {
            RecyclerView.ViewHolder raw = attachedList.getChildViewHolder(attachedList.getChildAt(i));
            if (raw instanceof Holder) {
                Holder holder = (Holder) raw;
                updateState(holder, holder.getBindingAdapterPosition());
            }
        }
    }

    void stopReveals() {
        revealsStopped = true;
        clearCurrentAmbient();
        if (attachedList == null) return;
        for (int i = 0; i < attachedList.getChildCount(); i++) {
            RecyclerView.ViewHolder holder = attachedList.getChildViewHolder(attachedList.getChildAt(i));
            if (holder instanceof Holder) ((Holder) holder).reveal.cancelAndSettle();
        }
    }

    View prepareSharedReturn(ViewPager2 pager, int position) {
        RecyclerView list = (RecyclerView) pager.getChildAt(0);
        RecyclerView.ViewHolder raw = list.findViewHolderForAdapterPosition(position);
        if (!(raw instanceof Holder)) return null;
        Holder holder = (Holder) raw;
        NativeContentItem current = itemAt(position);
        boolean messageReturn = sharedMessagePlayback && current != null
                && current.url.equals(sharedElementUrl) && current.url.equals(holder.boundUrl)
                && GalleryMediaTransition.isMessageTransitionName(sharedElementName);
        if (!messageReturn && (holder.image.getDrawable() == null
                || holder.image.getDrawable() instanceof ColorDrawable
                || !sharedElementName.equals(ViewCompat.getTransitionName(holder.image)))) return null;
        // For a shared message, shrink the last visible video frame rather than
        // flashing its old poster before the return animation.
        if (sharedMessagePlayback && activeVideoFrameRendered
                && activeVideoPosition == position) {
            View surface = holder.playerView.getVideoSurfaceView();
            if (surface instanceof TextureView && ((TextureView) surface).isAvailable()) {
                try {
                    int width = surface.getWidth(), height = surface.getHeight();
                    if (width > 0 && height > 0) {
                        float scale = Math.min(1f, 720f / Math.max(width, height));
                        android.graphics.Bitmap frame = ((TextureView) surface).getBitmap(
                                Math.max(1, Math.round(width * scale)),
                                Math.max(1, Math.round(height * scale)));
                        if (frame != null) holder.image.setImageDrawable(
                                new android.graphics.drawable.BitmapDrawable(holder.image.getResources(), frame));
                    }
                } catch (RuntimeException ignored) { /* Keep the loaded poster as fallback. */ }
            }
        }
        if (holder.image.getDrawable() == null || holder.image.getDrawable() instanceof ColorDrawable) return null;
        if (messageReturn) ViewCompat.setTransitionName(holder.image, sharedElementName);
        // Do not rebind the holder while Android captures the shared return.
        activeVideoPosition = RecyclerView.NO_POSITION;
        activePlayer = null;
        holder.clearAmbient();
        holder.reveal.cancelAndSettle();
        holder.reveal.showPoster();
        holder.controls.release();
        holder.gestures.cancel();
        holder.playerView.setPlayer(null);
        holder.playerView.setVisibility(View.GONE);
        holder.play.setVisibility(View.GONE);
        holder.failure.setVisibility(View.GONE);
        return holder.image;
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).url.hashCode();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        FrameLayout root = new FrameLayout(parent.getContext());
        root.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
        // A photo matte must not promote the whole page into the shared-element transition.
        root.setTransitionGroup(false);

        ZoomableImageView image = new ZoomableImageView(parent.getContext());
        image.setBackground(null);

        // TextureView keeps video in the same composition as the loading poster.
        PlayerView playerView = (PlayerView) LayoutInflater.from(parent.getContext())
                .inflate(R.layout.view_shows_fullscreen_player, root, false);
        playerView.setBackgroundColor(Color.TRANSPARENT);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setUseController(true);
        playerView.setControllerAutoShow(false);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);
        playerView.setVisibility(View.GONE);
        root.addView(playerView, new FrameLayout.LayoutParams(-1, -1));
        ShowsFullscreenControls controls = new ShowsFullscreenControls(playerView);
        FullscreenVideoGestures gestures = new FullscreenVideoGestures(
                playerView, playerView::getPlayer, () -> {
                    if (unifiedVideoChrome) listener.onVideoSurfaceTap();
                    else controls.onVideoTap();
                }, () -> playerView.getPlayer() != null);
        playerView.setOnTouchListener(gestures);
        for (int id : new int[] { R.id.shows_save, R.id.shows_share, R.id.shows_like })
            playerView.findViewById(id).setVisibility(View.GONE);
        playerView.findViewById(androidx.media3.ui.R.id.exo_settings).setVisibility(View.VISIBLE);
        playerView.findViewById(R.id.shows_fullscreen_toggle).setVisibility(View.VISIBLE);
        playerView.findViewById(R.id.shows_fullscreen_toggle).setOnClickListener(v -> listener.onVideoFullscreen());
        playerView.findViewById(R.id.player_back).setOnClickListener(v -> listener.onVideoBack());
        playerView.findViewById(R.id.player_menu).setOnClickListener(listener::onVideoMenu);
        playerView.findViewById(R.id.shows_minimize).setOnClickListener(v -> listener.minimize());
        root.addView(image, new FrameLayout.LayoutParams(-1, -1));

        android.widget.ImageButton play = new android.widget.ImageButton(parent.getContext());
        play.setContentDescription("Play video");
        play.setImageResource(R.drawable.ic_player_play);
        play.setColorFilter(Color.WHITE);
        int inset = dp(parent, 14);
        play.setPadding(inset, inset, inset, inset);
        GradientDrawable playBackground = new GradientDrawable();
        playBackground.setShape(GradientDrawable.OVAL);
        playBackground.setColor(0xc8101018);
        playBackground.setStroke(dp(parent, 1), 0x65ffffff);
        play.setBackground(playBackground);
        FrameLayout.LayoutParams playParams = new FrameLayout.LayoutParams(
                dp(parent, 56),
                dp(parent, 56)
        );
        playParams.gravity = Gravity.CENTER;
        root.addView(play, playParams);

        GalleryVideoLoadingView loadingDots = new GalleryVideoLoadingView(parent.getContext());
        FrameLayout.LayoutParams dotsParams = new FrameLayout.LayoutParams(dp(parent, 60), dp(parent, 32));
        dotsParams.gravity = Gravity.CENTER;
        root.addView(loadingDots, dotsParams);

        TextView failure = new TextView(parent.getContext());
        failure.setText("Couldn't load this item.\nTap to retry or use the menu to open its page.");
        failure.setTextColor(Color.rgb(205, 205, 212));
        failure.setTextSize(14);
        failure.setGravity(Gravity.CENTER);
        failure.setPadding(dp(parent, 28), dp(parent, 28), dp(parent, 28), dp(parent, 28));
        failure.setBackgroundColor(Color.argb(185, 0, 0, 0));
        failure.setVisibility(View.GONE);
        root.addView(failure, new FrameLayout.LayoutParams(-1, -1));

        BunkrMaintenanceUi.Badge maintenance = BunkrMaintenanceUi.addBadge(
                root, Gravity.CENTER_VERTICAL | Gravity.END);
        Holder holder = new Holder(root, image, playerView, play, loadingDots, failure, controls,
                gestures, maintenance);
        playerView.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL || b - t != oldB - oldT) updateVideoAmbient(holder);
        });
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        NativeContentItem item = items.get(position);
        boolean sameItem = item.url.equals(holder.boundUrl);
        if (!sameItem) {
            holder.clearAmbient();
            holder.reveal.cancelAndSettle();
            holder.itemView.setBackground(null);
            holder.boundUrl = item.url;
            holder.requestedImageUrl = "";
            holder.imageLoading = false;
            holder.hasUsableImage = false;
            holder.image.resetZoom();
            holder.reveal.showPoster();
        }
        GalleryMediaTransition.clearName(holder.image);
        holder.image.setZoomEnabled(item.isImage());
        boolean bunkrPhoto = item.isImage() && BunkrRepository.isBunkrUrl(item.url);
        boolean pawchive = PawchiveRepository.isDirectMedia(item.url);
        String resolved = bunkrPhoto || pawchive ? resolvedUrl(position) : value(resolvedUrls.get(item.url));
        boolean opening = sharedElementOpening && item.url.equals(sharedElementUrl)
                && !value(item.imageUrl).isEmpty();
        // The thumbnail owns the shared expansion. Upgrade it once Android finishes.
        String preview = item.isVideo() || resolved.isEmpty() || opening ? value(item.imageUrl) : resolved;
        boolean fullImage = item.isImage() && !resolved.isEmpty() && preview.equals(resolved);
        boolean activeVideo = item.isVideo() && position == activeVideoPosition && activePlayer != null;
        boolean retryImage = retryImages.remove(item.url);
        if (!activeVideo && (!sameItem || retryImage || !preview.equals(holder.requestedImageUrl))) {
            holder.requestedImageUrl = preview;
            int request = ++holder.imageRequest;
            holder.imageLoading = !preview.isEmpty();
            updateState(holder, position);
            if (preview.isEmpty()) {
                if (item.isImage()) GalleryDiagnostics.missingImage(item);
                Glide.with(holder.image).clear(holder.image);
                holder.image.setImageDrawable(new ColorDrawable(Color.BLACK));
            } else {
                // The old request is cleared by into(). Keep only pixels we own while waiting.
                Drawable placeholder = sameItem ? holder.image.ownedPreviewSnapshot() : null;
                RequestBuilder<Drawable> imageRequest = Glide.with(holder.image)
                        .load(imageModel(item, preview))
                        .disallowHardwareConfig()
                        .fitCenter()
                        .diskCacheStrategy(DiskCacheStrategy.ALL)
                        .transition(DrawableTransitionOptions.with((source, first) ->
                                holder.reveal.imageTransition(source, !revealsStopped
                                        && !(sharedElementOpening && item.url.equals(sharedElementUrl)),
                                        fullImage)))
                        .placeholder(placeholder != null ? placeholder : new ColorDrawable(Color.BLACK))
                        .error(new ColorDrawable(Color.BLACK))
                        .listener(new RequestListener<Drawable>() {
                            @Override
                            public boolean onLoadFailed(
                                    GlideException error,
                                    Object model,
                                    Target<Drawable> target,
                                    boolean firstResource
                            ) {
                                if (holder.imageRequest != request || !item.url.equals(holder.boundUrl)) return true;
                                holder.imageLoading = false;
                                GalleryDiagnostics.imageFailure(fullImage ? "viewer_original" : "viewer_preview",
                                        item, preview, imageReferer(item), model, error);
                                if (pawchive) PawchiveMediaRequests.trace(item.url,
                                        (fullImage ? "original" : "preview") + " Glide failed "
                                                + error.getClass().getSimpleName());
                                holder.itemView.post(() -> {
                                    if (holder.imageRequest == request) {
                                        updateState(holder, holder.getBindingAdapterPosition());
                                    }
                                });
                                if (item.isImage()) holder.itemView.post(() -> {
                                    int current = holder.getBindingAdapterPosition();
                                    if (holder.imageRequest != request || revealsStopped ||
                                            current == RecyclerView.NO_POSITION || current >= items.size() ||
                                            !item.url.equals(items.get(current).url)) return;
                                    // A failed thumbnail can race the original during shared entry.
                                    // Only the request using the current original can invalidate it.
                                    String currentOriginal = value(resolvedUrls.get(item.url));
                                    if ((bunkrPhoto || pawchive) && (!fullImage || (!currentOriginal.isEmpty()
                                            && !resolved.equals(currentOriginal)))) {
                                        return;
                                    }
                                    setFailed(current, true);
                                    if (bunkrPhoto || (!resolved.isEmpty() && resolved.equals(currentOriginal))) {
                                        resolvedUrls.remove(item.url);
                                        if (bunkrPhoto) retryImages.add(item.url);
                                        listener.onResolvedImageFailed(current, item);
                                    }
                                    updateState(holder, current);
                                });
                                // Glide must not replace a successful thumbnail/owned snapshot with black.
                                return (item.isImage() || sharedMessagePlayback) && holder.hasUsableImage;
                            }

                            @Override
                            public boolean onResourceReady(
                                    Drawable resource,
                                    Object model,
                                    Target<Drawable> target,
                                    DataSource source,
                                    boolean firstResource
                            ) {
                                if (holder.imageRequest != request || !item.url.equals(holder.boundUrl)) return true;
                                holder.imageLoading = false;
                                holder.hasUsableImage = true;
                                if (item.isImage() && unifiedVideoChrome && !sharedMessagePlayback)
                                    holder.itemView.setBackground(photoMatte(holder.itemView.getContext(), resource));
                                if (sharedMessagePlayback) holder.image.post(() -> deliverSharedElement(holder, item));
                                GalleryDiagnostics.imageReady(fullImage ? "viewer_original" : "viewer_preview",
                                        item, preview, resource.getIntrinsicWidth(), resource.getIntrinsicHeight());
                                listener.onArtworkReady(holder.getBindingAdapterPosition());
                                if (fullImage) {
                                    if (pawchive) PawchiveMediaRequests.trace(item.url,
                                            "original displayed " + resource.getIntrinsicWidth() + "x"
                                                    + resource.getIntrinsicHeight() + " " + source);
                                    failed.remove(item.url);
                                    loading.remove(item.url);
                                }
                                holder.itemView.post(() -> {
                                    if (holder.imageRequest == request) {
                                        updateState(holder, holder.getBindingAdapterPosition());
                                    }
                                });
                                return false;
                            }
                        });
                // Glide owns both resources during the preview/full-resolution handoff.
                if (item.isImage() && !resolved.isEmpty() && !value(item.imageUrl).isEmpty()
                        && !preview.equals(item.imageUrl)) {
                    imageRequest = imageRequest.thumbnail(Glide.with(holder.image)
                            .load(withHeaders(item.imageUrl, imageReferer(item)))
                            .disallowHardwareConfig()
                            .fitCenter().diskCacheStrategy(DiskCacheStrategy.ALL).dontAnimate()
                            .listener(new RequestListener<Drawable>() {
                                @Override public boolean onLoadFailed(GlideException error, Object model,
                                        Target<Drawable> target, boolean first) { return false; }
                                @Override public boolean onResourceReady(Drawable resource, Object model,
                                        Target<Drawable> target, DataSource source, boolean first) {
                                    if (holder.imageRequest != request || !item.url.equals(holder.boundUrl)) return true;
                                    holder.hasUsableImage = true;
                                    listener.onArtworkReady(holder.getBindingAdapterPosition());
                                    holder.itemView.post(() -> {
                                        if (holder.imageRequest == request) updateState(holder, holder.getBindingAdapterPosition());
                                    });
                                    return false;
                                }
                            }));
                }
                imageRequest.into(holder.image);
            }
        }
        updateState(holder, position);

        if (!sharedElementName.isEmpty() && item.url.equals(sharedElementUrl)) {
            ViewCompat.setTransitionName(holder.image, sharedElementName);
            if (!sharedElementDelivered) holder.image.post(() -> deliverSharedElement(holder, item));
        }

        holder.itemView.setContentDescription(
                (item.isVideo() ? "Video, " : "Photo, ") + item.title +
                        ". Long press for media actions."
        );
        View.OnClickListener openItem = v -> {
            int current = holder.getBindingAdapterPosition();
            if (current == RecyclerView.NO_POSITION || current >= items.size()) return;
            listener.onMediaTap(current, items.get(current));
        };
        View.OnLongClickListener contextItem = v -> {
            int current = holder.getBindingAdapterPosition();
            if (current == RecyclerView.NO_POSITION || current >= items.size()) return false;
            listener.onMediaLongPress(current, items.get(current));
            return true;
        };
        holder.itemView.setHapticFeedbackEnabled(false);
        holder.image.setHapticFeedbackEnabled(false);
        holder.playerView.setHapticFeedbackEnabled(false);
        holder.itemView.setOnClickListener(openItem);
        holder.itemView.setOnLongClickListener(contextItem);
        // The preview sits above the page root, so give it the same actions for videos too.
        holder.image.setOnClickListener(openItem);
        holder.image.setOnLongClickListener(contextItem);
        holder.playerView.setOnLongClickListener(contextItem);
        holder.playerView.findViewById(R.id.shows_download).setOnClickListener(v -> {
            int current = holder.getBindingAdapterPosition();
            if (current != RecyclerView.NO_POSITION && current < items.size()) listener.onDownloadTap(current, items.get(current));
        });
        ((TextView) holder.playerView.findViewById(R.id.player_title)).setText(
                item.title + " · " + (position + 1) + " of " + items.size());
        holder.play.setOnClickListener(openItem);
        holder.failure.setOnClickListener(openItem);
    }

    private void deliverSharedElement(Holder holder, NativeContentItem item) {
        int current = holder.getBindingAdapterPosition();
        if (sharedElementDelivered || revealsStopped || !sharedElementOpening
                || current == RecyclerView.NO_POSITION || current >= items.size()
                || !item.url.equals(items.get(current).url)
                || !item.url.equals(sharedElementUrl)
                || !sharedElementName.equals(ViewCompat.getTransitionName(holder.image))) return;
        if (sharedMessagePlayback && !holder.hasUsableImage) return;
        sharedElementDelivered = true;
        listener.onSharedElementReady(holder.image);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && items.get(position).url.equals(holder.boundUrl)) {
            updateState(holder, position);
        } else onBindViewHolder(holder, position);
    }

    private void updateState(Holder holder, int position) {
        NativeContentItem item = itemAt(position);
        if (item == null || !item.url.equals(holder.boundUrl)) return;
        boolean active = item.isVideo() && position == activeVideoPosition && activePlayer != null;
        holder.maintenance.bind(active ? null : item);
        if (active) holder.playerView.setVisibility(View.VISIBLE);
        if (holder.playerView.getPlayer() != (active ? activePlayer : null)) {
            holder.controls.release();
            holder.gestures.cancel();
            holder.playerView.setPlayer(active ? activePlayer : null);
            if (active) {
                holder.controls.bind(activePlayer);
                holder.controls.suspend(unifiedVideoChrome);
                if (ZeroChillDiagnostics.detailed()) {
                    ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.PLAYBACK,
                            ZeroChillDiagnostics.Event.GALLERY_PLAYER_BOUND, SmartCacheDiagnostics.provider(item.url),
                            activePlayer.getPlaybackState());
                }
            }
        }
        holder.playerView.setVisibility(active ? View.VISIBLE : View.GONE);
        holder.playerView.findViewById(R.id.shows_minimize)
                .setVisibility(active && listener.canMinimize() ? View.VISIBLE : View.GONE);
        android.widget.ImageButton fullscreen = holder.playerView.findViewById(R.id.shows_fullscreen_toggle);
        VideoSize size = active ? activePlayer.getVideoSize() : null;
        boolean landscapeVideo = size != null && size.width > 0 && size.height > 0
                && size.width * size.pixelWidthHeightRatio >= size.height;
        fullscreen.setVisibility(landscapeVideo ? View.VISIBLE : View.GONE);
        fullscreen.setImageResource(videoFullscreen ? R.drawable.ic_action_fullscreen_exit : R.drawable.ic_action_fullscreen);
        fullscreen.setContentDescription(videoFullscreen ? "Exit fullscreen" : "Fullscreen");
        if (active && activeVideoFrameRendered) holder.reveal.revealVideo(!revealsStopped);
        else holder.reveal.showPoster();
        updateVideoAmbient(holder);
        boolean failedItem = failed.contains(item.url) && !active;
        boolean previewOnly = failedItem && item.isImage() && holder.hasUsableImage
                && PawchiveRepository.isDirectMedia(item.url);
        boolean showFailure = failedItem && !(item.isImage() && holder.hasUsableImage);
        if (previewOnly) holder.failure.setText("Showing preview · Tap to retry original");
        else if (holder.failure.getLayoutParams().height != ViewGroup.LayoutParams.MATCH_PARENT)
            holder.failure.setText("Couldn't load this item.\nTap to retry or use the menu to open its page.");
        FrameLayout.LayoutParams failurePlacement = (FrameLayout.LayoutParams) holder.failure.getLayoutParams();
        int failureHeight = previewOnly ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
        if (failurePlacement.height != failureHeight) {
            failurePlacement.height = failureHeight;
            failurePlacement.gravity = previewOnly ? Gravity.TOP : Gravity.CENTER;
            holder.failure.setLayoutParams(failurePlacement);
        }
        holder.failure.setVisibility(showFailure || previewOnly ? View.VISIBLE : View.GONE);
        boolean openingPreview = sharedElementOpening && item.url.equals(sharedElementUrl)
                && (item.isVideo() || resolvedUrl(position).isEmpty()
                || !resolvedUrl(position).equals(holder.requestedImageUrl) || holder.imageLoading);
        // Resolution may finish during expansion, but the thumbnail still awaits its full request.
        boolean awaitingFullImage = item.isImage() && !resolvedUrl(position).isEmpty()
                && !resolvedUrl(position).equals(holder.requestedImageUrl);
        boolean videoLoading = item.isVideo() && !revealsStopped && !showFailure
                && (openingPreview || loading.contains(item.url)
                || (active && (!activeVideoFrameRendered || activeVideoBuffering)));
        holder.reveal.setVideoLoading(videoLoading);
        holder.play.setVisibility(item.isVideo() && !active && !videoLoading && !showFailure
                ? View.VISIBLE : View.GONE);
        holder.reveal.setLoading(!(sharedMessagePlayback && item.isVideo())
                && !revealsStopped && !showFailure && (openingPreview
                || awaitingFullImage || loading.contains(item.url)
                || (!active && holder.imageLoading)
                || (active && (!activeVideoFrameRendered || activeVideoBuffering))));
    }

    @Override public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        attachedList = recyclerView;
    }

    @Override public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        stopReveals();
        attachedList = null;
        super.onDetachedFromRecyclerView(recyclerView);
    }

    @Override public void onViewDetachedFromWindow(@NonNull Holder holder) {
        if (holder.ambient != null) holder.ambient.hide();
        holder.reveal.cancelAndSettle();
        super.onViewDetachedFromWindow(holder);
    }

    @Override public void onViewAttachedToWindow(@NonNull Holder holder) {
        super.onViewAttachedToWindow(holder);
        int position = holder.getBindingAdapterPosition();
        if (position != RecyclerView.NO_POSITION) updateState(holder, position);
    }

    @Override
    public void onViewRecycled(@NonNull Holder holder) {
        holder.clearAmbient();
        holder.reveal.cancelAndSettle();
        holder.imageRequest++;
        holder.boundUrl = "";
        holder.maintenance.bind(null);
        holder.requestedImageUrl = "";
        holder.imageLoading = false;
        holder.hasUsableImage = false;
        GalleryMediaTransition.clearName(holder.image);
        holder.controls.release();
        holder.gestures.cancel();
        holder.playerView.setPlayer(null);
        holder.itemView.setOnLongClickListener(null);
        holder.image.setOnClickListener(null);
        holder.image.setOnLongClickListener(null);
        holder.playerView.setOnLongClickListener(null);
        holder.play.setOnClickListener(null);
        holder.failure.setOnClickListener(null);
        holder.image.resetZoom();
        Glide.with(holder.image).clear(holder.image);
        super.onViewRecycled(holder);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    // Use the already decoded still. No second Glide request, live blur or full-size bitmap copy.
    static Drawable photoMatte(Context context, Drawable resource) {
        if (!(resource instanceof android.graphics.drawable.BitmapDrawable image)
                || AppearanceTheme.glassPreset(context) == AppearanceTheme.GlassPreset.OFF) return null;
        android.graphics.Bitmap bitmap = image.getBitmap();
        if (bitmap == null || bitmap.isRecycled() || bitmap.getConfig() == android.graphics.Bitmap.Config.HARDWARE)
            return null;
        int x = bitmap.getWidth() / 2;
        int y = bitmap.getHeight() / 6;
        int upper = bitmap.getPixel(x, y);
        int lower = bitmap.getPixel(x, bitmap.getHeight() - 1 - y);
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                androidx.core.graphics.ColorUtils.blendARGB(Color.BLACK, upper, .23f), Color.BLACK,
                androidx.core.graphics.ColorUtils.blendARGB(Color.BLACK, lower, .18f)});
    }

    private Object imageModel(NativeContentItem item, String url) {
        if (item.isImage() && PawchiveRepository.isDeliveryFor(item.url, url))
            return PawchiveOriginalImageLoader.model(context, item.url, url);
        return withHeaders(url, imageReferer(item));
    }

    private GlideUrl withHeaders(String url, String pageUrl) {
        if (PawchiveRepository.isArtwork(url) || PawchiveRepository.isDeliveryFor(pageUrl, url))
            return new GlideUrl(url, new LazyHeaders.Builder()
                    .setHeader("User-Agent", USER_AGENT).setHeader("Referer", PawchiveRepository.ORIGIN).build());
        LazyHeaders.Builder headers = new LazyHeaders.Builder()
                .addHeader("User-Agent", USER_AGENT)
                .addHeader("Referer", pageUrl == null
                        ? BunkrRepository.DEFAULT_PAGE_ORIGIN + "/" : pageUrl)
                .addHeader("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8");
        SourceConfig sourceConfig = RemoteSourceConfigManager.snapshotOrNull();
        if (sourceConfig != null && (FapelloRepository.isFapelloUrl(url)
                || FapelloRepository.isFapelloUrl(pageUrl))) {
            SourceConfig.Fapello config = sourceConfig.fapello;
            headers.setHeader("User-Agent", config.userAgent);
            if (!config.refererOverride.isEmpty()) headers.setHeader("Referer", config.refererOverride);
            for (Map.Entry<String, String> header : config.requestHeaders.entrySet()) {
                headers.setHeader(header.getKey(), header.getValue());
            }
        }
        try {
            String cookies = CookieManager.getInstance().getCookie(url);
            if ((cookies == null || cookies.isEmpty()) && pageUrl != null) {
                cookies = CookieManager.getInstance().getCookie(pageUrl);
            }
            if (cookies != null && !cookies.isEmpty()) headers.addHeader("Cookie", cookies);
        } catch (Exception ignored) {
        }
        return new GlideUrl(url, headers.build());
    }

    private String imageReferer(NativeContentItem item) {
        String eromeReferer = EromeRepository.imageReferer(item);
        if (!eromeReferer.isEmpty()) return eromeReferer;
        String wikiFeetReferer = WikiFeetRepository.imageReferer(item);
        if (!wikiFeetReferer.isEmpty()) return wikiFeetReferer;
        if (item != null && !FapelloRepository.isPostUrl(item.url) &&
                FapelloRepository.isModelUrl(item.uploader)) return item.uploader;
        return item == null ? null : item.url;
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private static int dp(View view, int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ZoomableImageView image;
        final PlayerView playerView;
        final ShowsFullscreenControls controls;
        final FullscreenVideoGestures gestures;
        final View play;
        final GalleryVideoLoadingView loadingDots;
        final TextView failure;
        final BunkrMaintenanceUi.Badge maintenance;
        final GalleryMediaReveal reveal;
        GalleryVideoAmbient ambient;
        String boundUrl = "";
        String requestedImageUrl = "";
        int imageRequest;
        boolean imageLoading;
        boolean hasUsableImage;

        Holder(
                View root,
                ZoomableImageView image,
                PlayerView playerView,
                View play,
                GalleryVideoLoadingView loadingDots,
                TextView failure,
                ShowsFullscreenControls controls,
                FullscreenVideoGestures gestures,
                BunkrMaintenanceUi.Badge maintenance
        ) {
            super(root);
            this.image = image;
            this.playerView = playerView;
            this.controls = controls;
            this.gestures = gestures;
            this.play = play;
            this.loadingDots = loadingDots;
            this.failure = failure;
            this.maintenance = maintenance;
            this.reveal = new GalleryMediaReveal(image, loadingDots);
        }

        void clearAmbient() {
            if (ambient != null) ambient.clear();
        }
    }
}
