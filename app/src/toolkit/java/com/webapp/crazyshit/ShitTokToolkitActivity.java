package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import androidx.activity.ComponentActivity;
import androidx.media3.common.Player;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Two local creators reaching the real Following feed in waves. The manifest removes INTERNET. */
@androidx.media3.common.util.UnstableApi
public final class ShitTokToolkitActivity extends ComponentActivity {
    private static final String TAG = "ShitTokToolkit";
    private static final String FIRST = "https://example.invalid/clip/0";
    private ChaosFeedView feed;
    private ViewPager2 pager;
    private ShitTokPlaybackOwner owner;
    private final List<NativeContentItem> clips = new ArrayList<>();
    private long start = -1, leaving = -1;
    private boolean seeded;
    private boolean checkNextCreator;

    // The offline Application omits the normal lifecycle callbacks. Run the same gallery
    // chrome and system-inset handling without installing analytics, push or network startup.
    private final Application.ActivityLifecycleCallbacks galleryUi = new Application.ActivityLifecycleCallbacks() {
        @Override public void onActivityCreated(Activity a, Bundle state) {}
        @Override public void onActivityStarted(Activity a) {}
        @Override public void onActivityResumed(Activity a) {
            if (a instanceof NativeFeedBrowserActivity) UiFoundationCoordinator.onActivityResumed(a);
        }
        @Override public void onActivityPaused(Activity a) {
            if (a instanceof NativeFeedBrowserActivity) UiFoundationCoordinator.onActivityPaused(a);
        }
        @Override public void onActivityStopped(Activity a) {}
        @Override public void onActivitySaveInstanceState(Activity a, Bundle state) {}
        @Override public void onActivityDestroyed(Activity a) {
            if (a instanceof NativeFeedBrowserActivity) UiFoundationCoordinator.onActivityDestroyed(a);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getApplication().registerActivityLifecycleCallbacks(galleryUi);
        SmartCacheGuide.markIntroduced(this); // Keep the optional first-visit tooltip off gallery tiles.
        ShitTokCategoryStrip.Tab.select(this, ShitTokCategoryStrip.Tab.FOLLOWING);
        feed = new ChaosFeedView(this, item -> {}, false);
        pager = field(feed, "pager");
        owner = field(feed, "playbackOwner");
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(this);
        feed.bindCategoryStrip(strip);
        FrameLayout root = new FrameLayout(this);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        root.addView(feed);
        root.addView(strip, new FrameLayout.LayoutParams(-1, BrowseUi.dp(this, 48), Gravity.TOP));
        setContentView(root);
        new Thread(this::prepareFixtures, "ShitTokFixtures").start();
    }

    private void prepareFixtures() {
        try {
            // The toolkit uses android.app.Application. Supply the bundled snapshot that the
            // normal Application initializes, with the gallery's optional online hero off.
            RemoteSourceConfigManager.initialize(this);
            SourceConfig local = RemoteSourceConfigManager.snapshot();
            if (local.onlyHaven.enabled) {
                JSONObject offline = new JSONObject(local.serialized());
                offline.put("configVersion", local.configVersion + 1);
                offline.getJSONObject("sources").getJSONObject("onlyhaven").put("enabled", false);
                RemoteSourceConfigManager.applyRemoteForTests(this, offline.toString());
            }
            String[] names = {"Nova Arc", "Nova Arc", "Blue Ridge"};
            for (int i = 0; i < names.length; i++) {
                SearchShitTokProbeActivity.seedVideoCache(this, media(i));
                // Following records the creator independently of the media provider. Use an
                // enabled source for every clip, with the real 240 x 480 test video geometry.
                NativeContentItem clip = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                        names[i], "https://example.invalid/clip/" + i, "", "", "Bunkr", "", "", names[i], 0L, .5f);
                if (!FollowingInventory.available(FollowingInventory.source(clip))
                        || !ShitTokOrientation.eligible(clip.aspectRatioHint))
                    throw new AssertionError("Ineligible Following fixture at index " + i);
                clips.add(clip);
                if (i == 1) continue; // Both Nova Arc clips share the first gallery.
                CreatorGallerySpec spec = spec(clip);
                String id = BunkrGallerySessionStore.createCreator(spec.query, clip.url, spec.sessionKey);
                List<NativeContentItem> photos = new ArrayList<>();
                for (int tile = 0; tile < 3; tile++) {
                    NativeContentItem photo = new NativeContentItem(NativeContentItem.KIND_IMAGE,
                            names[i] + " " + (tile + 1), clip.url + "/photo/" + tile, "", "", "", "");
                    File file = PreparedGalleryThumbnails.file(this, photo);
                    file.getParentFile().mkdirs();
                    Bitmap art = Bitmap.createBitmap(192, 288, Bitmap.Config.ARGB_8888);
                    art.eraseColor(new int[]{0xff184867, 0xff5843a5, 0xff18847c}[tile]);
                    try (FileOutputStream out = new FileOutputStream(file)) {
                        art.compress(Bitmap.CompressFormat.JPEG, 90, out);
                    } finally { art.recycle(); }
                    photos.add(photo);
                }
                BunkrGallerySessionStore.recordCreatorBatch(this, id, photos, true,
                        new JSONObject().put("query", spec.query));
            }
            runOnUiThread(this::startFeed);
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to seed ShitTok fixtures", failure);
        }
    }

    private static CreatorGallerySpec spec(NativeContentItem clip) {
        return CreatorGallerySpec.from(new NativeContentItem(NativeContentItem.KIND_CREATOR,
                clip.title, "", "", "", clip.url, "", "ShitTok creator", clip.searchQuery));
    }

    private static String media(int index) { return "https://example.invalid/fixture-" + index + ".mp4"; }

    private void startFeed() {
        if (isDestroyed() || isFinishing()) return;
        admit(0, 2);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageScrollStateChanged(int state) {
                if (!checkNextCreator) return;
                int position = pager.getCurrentItem();
                Log.i(TAG, "Following after return state=" + state + " page=" + position);
                if (state != ViewPager2.SCROLL_STATE_IDLE || position == 0) return;
                List<NativeContentItem> items = field(feed, "items");
                if (position != 1 || !items.get(position).url.equals(clips.get(2).url))
                    throw new AssertionError("Following skipped the second creator after Back");
                checkNextCreator = false;
                Log.i(TAG, "PASS Following swipe to second creator");
            }
        });
        seeded = true;
        feed.setActive(true);
        observeFrame(SystemClock.uptimeMillis() + 15000);
    }

    private void admit(int first, int end) {
        Map<String, CreatorGallerySpec> creators = field(feed, "followingCreators");
        Map<String, CrazyShitRepository.StreamInfo> cache = field(feed, "streamCache");
        for (int i = first; i < end; i++) {
            NativeContentItem clip = clips.get(i);
            creators.put(clip.url, i == 1 ? creators.get(FIRST) : spec(clip));
            cache.put(clip.url, new CrazyShitRepository.StreamInfo(media(i), clip.url, clip.title));
        }
        try {
            Method append = ChaosFeedView.class.getDeclaredMethod("appendUnique", List.class);
            append.setAccessible(true);
            append.invoke(feed, clips.subList(first, end));
            List<NativeContentItem> items = field(feed, "items");
            if (items.size() != end) throw new AssertionError("Following fixture lost an admitted clip");
            Method publish = ChaosFeedView.class.getDeclaredMethod("publishAdmission", int.class, int.class);
            publish.setAccessible(true);
            publish.invoke(feed, first, end - first);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private void observeFrame(long deadline) {
        if (isFinishing() || isDestroyed()) return;
        RecyclerView.ViewHolder holder = ((RecyclerView) pager.getChildAt(0)).findViewHolderForAdapterPosition(0);
        PlayerView screen = holder == null ? null : field(holder, "playerView");
        Player player = owner.player(FIRST);
        View bar = holder == null ? null : holder.itemView.findViewWithTag("shittok_progress_row");
        Rect bounds = new Rect();
        if (player == null || screen == null || !owner.hasRenderedFrame(FIRST, screen)
                || player.getPlaybackState() != Player.STATE_READY
                || (start < 0 && !player.isPlaying()) || bar == null || !bar.getGlobalVisibleRect(bounds)) {
            if (SystemClock.uptimeMillis() > deadline) throw new AssertionError("Missing rendered clip or scrubber");
            feed.postDelayed(() -> observeFrame(deadline), 100);
            return;
        }
        if (start < 0) {
            // Pause via the production tap handler so CLI startup time cannot skew the relative seek.
            screen.performClick();
            start = player.getCurrentPosition();
            // A second creator arrives after A0 has rendered and A1 is already queued.
            admit(2, 3);
            List<NativeContentItem> items = field(feed, "items");
            if (!items.equals(Arrays.asList(clips.get(0), clips.get(2), clips.get(1)))
                    || pager.getCurrentItem() != 0 || !owner.isUserPaused(FIRST) || owner.player(FIRST) != player)
                throw new AssertionError("Expected A0, B, A1 with A0 still paused");
            Log.i(TAG, "PASS Following rotation A0 B A1");
            int height = getWindowManager().getCurrentWindowMetrics().getBounds().height();
            // Start below any overlapping caption hitboxes and above the visible line.
            int y = Math.round(100f * (bounds.bottom - bounds.height() / 3f) / height);
            Log.i(TAG, "READY startMs=" + start + " scrubY=" + y);
        } else if (leaving >= 0) {
            long position = player.getCurrentPosition();
            if (!owner.isUserPaused(FIRST) || player.getPlayWhenReady() || pager.getCurrentItem() != 0
                    || Math.abs(position - leaving) > 500) throw new AssertionError("Lost pause or position on Back");
            if (!pager.isUserInputEnabled()) throw new AssertionError("Pager stayed locked after Back");
            checkNextCreator = true;
            Log.i(TAG, "PASS paused returnMs=" + position);
            leaving = -1;
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        // A short swipe must actually engage the pull, then release without navigating.
        View pull = event.getActionMasked() == MotionEvent.ACTION_UP && pager.getCurrentItem() == 0
                ? feed.findViewWithTag("shittok_creator_pull") : null;
        boolean pulling = pull != null && pull.isShown();
        boolean result = super.dispatchTouchEvent(event);
        if (pulling && !pull.isShown() && pager.isUserInputEnabled()
                && !Boolean.TRUE.equals(field(feed, "creatorGalleryHandoff"))) {
            Log.i(TAG, "PASS cancelled pull");
        }
        return result;
    }

    @Override protected void onPause() {
        if (seeded && pager.getCurrentItem() == 0 && Boolean.TRUE.equals(field(feed, "creatorGalleryHandoff"))) {
            Player player = owner.player(FIRST);
            leaving = player.getCurrentPosition();
            // A 30%-width drag on the 40-second clip should move ~12s. An absolute seek to 75% fails.
            if (!owner.isUserPaused(FIRST) || leaving - start < 8000 || leaving - start > 16000)
                throw new AssertionError("Wrong relative seek from " + start + " to " + leaving);
            Log.i(TAG, "PASS relative seekMs=" + (leaving - start));
        }
        feed.onHostPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (seeded) {
            feed.onHostResume();
            if (leaving >= 0) observeFrame(SystemClock.uptimeMillis() + 15000);
        }
    }

    @Override protected void onDestroy() {
        getApplication().unregisterActivityLifecycleCallbacks(galleryUi);
        feed.close();
        super.onDestroy();
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object feed, String name) {
        try {
            Field field = feed.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return (T) field.get(feed);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }
}
