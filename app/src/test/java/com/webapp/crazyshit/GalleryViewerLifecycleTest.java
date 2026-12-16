package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.transition.Fade;
import android.view.View;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import androidx.viewpager2.widget.ViewPager2;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Collections;

import static org.junit.Assert.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class GalleryViewerLifecycleTest {
    @Test public void imageAndVideoLaunchDelegateToAndroidForEitherAutoRotateSetting() {
        android.content.ContentResolver resolver = RuntimeEnvironment.getApplication().getContentResolver();
        int original = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0);
        try {
            for (int autoRotate : new int[]{0, 1}) {
                Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, autoRotate);
                for (String kind : new String[]{NativeContentItem.KIND_IMAGE, NativeContentItem.KIND_MEDIA}) {
                    ActivityController<BunkrGalleryActivity> controller = viewer(kind);
                    BunkrGalleryActivity activity = controller.get();
                    assertFalse(activity.isFinishing());
                    assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, activity.getRequestedOrientation());
                    // Global creation/resume policy must not replace USER with a fixed lock or fullSensor.
                    PhoneOrientationPolicy.applyBrowsingOrientation(activity);
                    assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, activity.getRequestedOrientation());
                    assertEquals(autoRotate, Settings.System.getInt(resolver,
                            Settings.System.ACCELEROMETER_ROTATION, -1));
                    BunkrGalleryPagerAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
                    assertNotNull(adapter);
                    assertEquals(1, adapter.getItemCount());
                    controller.destroy();
                    PhoneOrientationPolicy.onActivityDestroyed(activity);
                }
            }
        } finally {
            Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, original);
        }
    }

    @Test public void configurationChangesRetainViewerMediaAndSharedReturnTarget() {
        for (String kind : new String[]{NativeContentItem.KIND_IMAGE, NativeContentItem.KIND_MEDIA}) {
            ActivityController<BunkrGalleryActivity> controller = viewer(kind);
            BunkrGalleryActivity activity = controller.get();
            ViewPager2 pager = ReflectionHelpers.getField(activity, "pager");
            BunkrGalleryPagerAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
            String transitionName = ReflectionHelpers.getField(activity, "sharedElementName");
            String initialUrl = ReflectionHelpers.getField(activity, "initialUrl");
            for (int orientation : new int[]{Configuration.ORIENTATION_LANDSCAPE,
                    Configuration.ORIENTATION_PORTRAIT}) {
                Configuration config = new Configuration(activity.getResources().getConfiguration());
                config.orientation = orientation;
                activity.onConfigurationChanged(config);
                PhoneOrientationPolicy.applyBrowsingOrientation(activity);
                assertFalse(activity.isFinishing());
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, activity.getRequestedOrientation());
                assertSame(pager, ReflectionHelpers.getField(activity, "pager"));
                assertSame(adapter, ReflectionHelpers.getField(activity, "adapter"));
                assertEquals(0, pager.getCurrentItem());
                assertTrue(BunkrGalleryActivity.canReturnWithSharedElement(
                        transitionName, initialUrl, adapter.itemAt(0)));
            }
            controller.destroy();
            PhoneOrientationPolicy.onActivityDestroyed(activity);
        }
    }

    @Test public void recreationKeepsUserPolicyAndClosingRestoresBrowsingPortrait() {
        ActivityController<BunkrGalleryActivity> controller = viewer(NativeContentItem.KIND_IMAGE);
        BunkrGalleryActivity activity = controller.get();
        Bundle saved = new Bundle();
        controller.saveInstanceState(saved).destroy();
        PhoneOrientationPolicy.onActivityDestroyed(activity);
        ActivityController<BunkrGalleryActivity> recreated = Robolectric.buildActivity(
                BunkrGalleryActivity.class, activity.getIntent()).create(saved);
        assertFalse(recreated.get().isFinishing());
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER, recreated.get().getRequestedOrientation());
        recreated.get().onBackPressed();
        assertTrue(recreated.get().isFinishing());
        recreated.destroy();
        PhoneOrientationPolicy.onActivityDestroyed(recreated.get());
        Activity browser = Robolectric.buildActivity(Activity.class).setup().get();
        PhoneOrientationPolicy.applyBrowsingOrientation(browser);
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, browser.getRequestedOrientation());
        browser.finish();
        PhoneOrientationPolicy.onActivityDestroyed(browser);
    }

    @Test public void viewerOwnsTransparentContainersAndSeparateBlackBackdrop() {
        ActivityController<BunkrGalleryActivity> controller = viewer(NativeContentItem.KIND_IMAGE);
        BunkrGalleryActivity activity = controller.get();
        FrameLayout content = activity.findViewById(android.R.id.content);
        assertNull(content.getBackground());
        assertNull(content.getChildAt(0).getBackground());
        View backdrop = ReflectionHelpers.getField(activity, "viewerBackdrop");
        assertEquals(Color.BLACK, ((ColorDrawable) backdrop.getBackground()).getColor());
        OledThemeController.applySoon(activity);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(
                java.time.Duration.ofMillis(600));
        assertNull(content.getBackground());
        BunkrGalleryPagerAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
        BunkrGalleryPagerAdapter.Holder holder = adapter.onCreateViewHolder(content, 0);
        assertNull(holder.itemView.getBackground());
        assertNull(holder.image.getBackground());
        GalleryMediaTransition.configureReturnSurfaces(activity, backdrop);
        assertTrue(activity.getWindow().getReturnTransition() instanceof Fade);
        assertTrue(activity.getWindow().getReturnTransition().getTargets().contains(backdrop));
        assertFalse(activity.getWindow().getReturnTransition().getTargets().contains(content.getChildAt(0)));
        controller.destroy();
    }

    @Test public void creatorReentryKeepsExistingLayoutManagerAndHolders() {
        NativeFeedBrowserActivity activity = Robolectric.buildActivity(NativeFeedBrowserActivity.class).get();
        ReflectionHelpers.setField(activity, "creatorGalleryColumns", 3);
        RecyclerView grid = new RecyclerView(activity);
        StaggeredGridLayoutManager manager = new StaggeredGridLayoutManager(3,
                StaggeredGridLayoutManager.VERTICAL);
        grid.setLayoutManager(manager);
        ReflectionHelpers.callInstanceMethod(activity, "applyCreatorGalleryLayout",
                ReflectionHelpers.ClassParameter.from(RecyclerView.class, grid));
        assertSame(manager, grid.getLayoutManager());
    }

    @Test public void sourceSessionGrowthOnlyInsertsNewRowsWithoutRebindingExistingMedia() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        BunkrGalleryAdapter adapter = new BunkrGalleryAdapter(activity, new BunkrGalleryAdapter.Listener() {
            @Override public void onOpen(int p, NativeContentItem item, View anchor) { }
            @Override public void onLongPress(NativeContentItem item, View anchor) { }
        });
        NativeContentItem first = item(NativeContentItem.KIND_IMAGE, "first");
        adapter.replace(Collections.singletonList(first), false);
        final int[] changes = {0, 0};
        adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override public void onChanged() { changes[0]++; }
            @Override public void onItemRangeChanged(int start, int count) { changes[0]++; }
            @Override public void onItemRangeInserted(int start, int count) { changes[1] += count; }
        });
        adapter.append(java.util.Arrays.asList(first, item(NativeContentItem.KIND_IMAGE, "second")), false);
        assertEquals(0, changes[0]);
        assertEquals(1, changes[1]);
        assertSame(first, adapter.snapshot().get(0));
    }

    @Test public void videoReturnRestoresLoadedPosterWithoutAGlideRebind() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        NativeContentItem video = item(NativeContentItem.KIND_MEDIA, "poster-test");
        BunkrGalleryPagerAdapter adapter = new BunkrGalleryPagerAdapter(activity,
                new BunkrGalleryPagerAdapter.Listener() {
                    @Override public void onMediaTap(int p, NativeContentItem item) { }
                    @Override public void onMediaLongPress(int p, NativeContentItem item) { }
                    @Override public void onResolvedImageFailed(int p, NativeContentItem item) { }
                });
        adapter.setInitialSharedElement(video.url, GalleryMediaTransition.transitionName(video));
        adapter.replace(Collections.singletonList(video), Collections.emptyMap());
        ViewPager2 pager = new ViewPager2(activity);
        pager.setAdapter(adapter);
        activity.setContentView(pager);
        pager.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        pager.layout(0, 0, 400, 800);
        RecyclerView list = (RecyclerView) pager.getChildAt(0);
        BunkrGalleryPagerAdapter.Holder holder = (BunkrGalleryPagerAdapter.Holder)
                list.findViewHolderForAdapterPosition(0);
        assertNotNull(holder);
        android.graphics.drawable.BitmapDrawable poster = new android.graphics.drawable.BitmapDrawable(
                activity.getResources(), android.graphics.Bitmap.createBitmap(10, 10,
                android.graphics.Bitmap.Config.ARGB_8888));
        holder.image.setImageDrawable(poster);
        holder.image.setVisibility(View.GONE);
        holder.playerView.setVisibility(View.VISIBLE);
        ReflectionHelpers.setField(adapter, "activeVideoPosition", 0);
        final int[] rebinds = {0};
        adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override public void onItemRangeChanged(int start, int count) { rebinds[0]++; }
        });
        assertSame(holder.image, adapter.prepareSharedReturn(pager, 0));
        adapter.clearActiveVideo();
        assertEquals(0, rebinds[0]);
        assertSame(poster, holder.image.getDrawable());
        assertEquals(View.VISIBLE, holder.image.getVisibility());
        assertEquals(1f, holder.image.getAlpha(), 0f);
        assertEquals(View.GONE, holder.playerView.getVisibility());
        assertEquals(View.GONE, holder.play.getVisibility());
    }

    @Test @Config(sdk = {35, 36})
    public void savedMediaViewerOverflowComposesWithoutReturningToFavorites() {
        try (ActivityController<BunkrGalleryActivity> controller = viewer(NativeContentItem.KIND_IMAGE)) {
            controller.start().resume().visible();
            BunkrGalleryActivity activity = controller.get();
            View decor = activity.getWindow().getDecorView();
            decor.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, 1080, 1920);
            View more = description(decor, "More options");
            assertNotNull(more);
            assertTrue(more.performClick());
            android.app.Dialog sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertTrue(sheet instanceof ShitTokShareSheet);
            View sheetRoot = sheet.getWindow().getDecorView();
            assertNotNull(description(sheetRoot, "Open item page"));
            assertNull(description(sheetRoot, "Open album page"));
            sheet.dismiss();
            assertFalse(activity.isFinishing());
            assertNull(org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity());
            BunkrGalleryPagerAdapter adapter = ReflectionHelpers.getField(activity, "adapter");
            assertEquals(1, adapter.getItemCount());
        }
    }

    @Test public void dockRoundTripRestoresSwipedVideoAndQueueWithPausedPositionAndVolume() {
        NativeContentItem first = item(NativeContentItem.KIND_IMAGE, "https://fixture.invalid/poster.jpg");
        NativeContentItem second = item(NativeContentItem.KIND_MEDIA, "https://fixture.invalid/page");
        String stream = "https://fixture.invalid/media.mp4";
        String referer = "https://fixture.invalid/watch";
        String session = BunkrGallerySessionStore.create("Test gallery", "");
        BunkrGallerySessionStore.replace(session, java.util.Arrays.asList(first, second), 1, true);
        BunkrGallerySessionStore.setResolvedUrl(session, first.url, first.url);
        BunkrGallerySessionStore.setResolvedVideo(session, second.url, stream, referer);
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session)
                .putExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL, first.url);
        Intent payload;
        try (ActivityController<BunkrGalleryActivity> controller =
                     Robolectric.buildActivity(BunkrGalleryActivity.class, intent).create().start().resume()) {
            BunkrGalleryActivity activity = controller.get();
            ViewPager2 pager = ReflectionHelpers.getField(activity, "pager");
            pager.setCurrentItem(1, false);
            androidx.media3.exoplayer.ExoPlayer video = ReflectionHelpers.getField(activity, "player");
            assertNotNull(video);
            video.pause();
            video.setPlaybackSpeed(1.5f);
            video.setVolume(.4f);
            video.seekTo(12_345L);
            OnlyFapViewerChrome chrome = ReflectionHelpers.getField(activity, "viewerChrome");
            View minimize = description(chrome, "Minimize to Live Dock");
            assertEquals(View.VISIBLE, minimize.getVisibility());
            // Re-check eligibility at tap time, even if the old control was already visible.
            activity.getIntent().putExtra(BunkrGalleryActivity.EXTRA_SHARED_MESSAGE_VIDEO, true);
            minimize.performClick();
            assertFalse(activity.isFinishing());
            activity.getIntent().removeExtra(BunkrGalleryActivity.EXTRA_SHARED_MESSAGE_VIDEO);
            assertTrue(minimize.performClick());
            assertTrue(activity.isFinishing());
            assertNull(ReflectionHelpers.getField(activity, "player"));
            payload = DockPlayback.take(org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity());
            assertTrue(DockPlayback.isGallery(payload));
            assertEquals(session, DockPlayback.session(payload));
            assertEquals(second.url, payload.getStringExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL));
            assertEquals(1, payload.getIntExtra(BunkrGalleryActivity.EXTRA_INITIAL_POSITION, -1));
            assertEquals(stream, payload.getStringExtra(PlayerActivity.EXTRA_MEDIA_URL));
            assertEquals(referer, payload.getStringExtra(VideoDetailActivity.EXTRA_MEDIA_REFERER));
        }
        // The dock's stream can differ from a re-resolved session entry.
        BunkrGallerySessionStore.setResolvedVideo(session, second.url, "https://fixture.invalid/other.mp4", referer);
        payload.setClass(RuntimeEnvironment.getApplication(), BunkrGalleryActivity.class);
        try (ActivityController<BunkrGalleryActivity> restored =
                     Robolectric.buildActivity(BunkrGalleryActivity.class, payload).create().start().resume()) {
            BunkrGalleryActivity activity = restored.get();
            ViewPager2 pager = ReflectionHelpers.getField(activity, "pager");
            assertEquals(1, pager.getCurrentItem());
            assertEquals(2, pager.getAdapter().getItemCount());
            androidx.media3.exoplayer.ExoPlayer video = ReflectionHelpers.getField(activity, "player");
            assertFalse(video.getPlayWhenReady());
            assertEquals(stream, video.getCurrentMediaItem().localConfiguration.uri.toString());
            assertEquals(12_345L, video.getCurrentPosition());
            assertEquals(1.5f, video.getPlaybackParameters().speed, .01f);
            assertEquals(.4f, video.getVolume(), .01f);
            pager.setCurrentItem(0, false);
            assertNull(ReflectionHelpers.getField(activity, "player"));
        }
    }

    @Test public void savedGalleryVideoKeepsSeekAndPausedStateAcrossBackgroundAndRecreation() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        NativeContentItem media = new NativeContentItem(NativeContentItem.KIND_MEDIA, "Saved clip",
                "https://fixture.invalid/clip.mp4", "", "", "", "", "OnlyHaven fixture");
        SavedGalleryMedia.open(host, media, 31_000L);
        Intent intent = org.robolectric.Shadows.shadowOf(host).getNextStartedActivity();
        try (ActivityController<BunkrGalleryActivity> controller =
                     Robolectric.buildActivity(BunkrGalleryActivity.class, intent).create().start().resume()) {
            BunkrGalleryActivity activity = controller.get();
            startSavedVideo(activity, media);
            androidx.media3.exoplayer.ExoPlayer first = ReflectionHelpers.getField(activity, "player");
            assertEquals(31_000L, first.getCurrentPosition());
            first.pause();
            first.seekTo(44_000L);
            controller.pause().resume();
            androidx.media3.exoplayer.ExoPlayer restored = ReflectionHelpers.getField(activity, "player");
            assertNotSame(first, restored);
            assertFalse(restored.getPlayWhenReady());
            assertEquals(44_000L, restored.getCurrentPosition());

            Bundle save = new Bundle();
            controller.saveInstanceState(save);
            try (ActivityController<BunkrGalleryActivity> restoredController =
                         Robolectric.buildActivity(BunkrGalleryActivity.class, intent).create(save).start().resume()) {
                BunkrGalleryActivity recreated = restoredController.get();
                startSavedVideo(recreated, media);
                androidx.media3.exoplayer.ExoPlayer recreatedPlayer = ReflectionHelpers.getField(recreated, "player");
                assertFalse(recreatedPlayer.getPlayWhenReady());
                assertEquals(44_000L, recreatedPlayer.getCurrentPosition());
            }
        } finally { host.finish(); }
    }

    private void startSavedVideo(BunkrGalleryActivity activity, NativeContentItem item) {
        if (ReflectionHelpers.getField(activity, "player") != null) return;
        ReflectionHelpers.callInstanceMethod(activity, "playVideo",
                ReflectionHelpers.ClassParameter.from(int.class, 0),
                ReflectionHelpers.ClassParameter.from(NativeContentItem.class, item));
    }

    private View description(View view, String value) {
        if (view.getContentDescription() != null && value.contentEquals(view.getContentDescription())) return view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = description(group.getChildAt(i), value);
                if (found != null) return found;
            }
        }
        return null;
    }

    private ActivityController<BunkrGalleryActivity> viewer(String kind) {
        NativeContentItem media = item(kind, "test-media");
        String session = BunkrGallerySessionStore.create("Test", "");
        BunkrGallerySessionStore.replace(session, Collections.singletonList(media), 1, true);
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), BunkrGalleryActivity.class)
                .putExtra(BunkrGalleryActivity.EXTRA_SESSION_ID, session)
                .putExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL, media.url)
                .putExtra(BunkrGalleryActivity.EXTRA_SHARED_ELEMENT_NAME,
                        GalleryMediaTransition.transitionName(media));
        return Robolectric.buildActivity(BunkrGalleryActivity.class, intent).create();
    }

    private NativeContentItem item(String kind, String url) {
        return new NativeContentItem(kind, "Test media", url, "", "", "", "", "");
    }
}
