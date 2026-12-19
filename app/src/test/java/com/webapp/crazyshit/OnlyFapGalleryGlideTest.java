package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.*;
import com.bumptech.glide.signature.ObjectKey;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class OnlyFapGalleryGlideTest {
    private org.robolectric.android.controller.ActivityController<Activity> controller;
    private Activity activity;
    private RecyclerView list;
    private BunkrGalleryAdapter adapter;
    private final Map<String, DataFetcher.DataCallback<? super InputStream>> pending = new ConcurrentHashMap<>();
    private final Map<String, Integer> fetches = new ConcurrentHashMap<>();

    @Before public void setup() throws Exception {
        controller = Robolectric.buildActivity(Activity.class).setup(); activity = controller.get();
        Glide.init(activity, new com.bumptech.glide.GlideBuilder());
        CompletableFuture.runAsync(() -> Glide.get(activity).clearDiskCache()).get(10, TimeUnit.SECONDS);
        Glide.get(activity).getRegistry().replace(GlideUrl.class, InputStream.class,
                new ModelLoaderFactory<GlideUrl, InputStream>() {
                    public ModelLoader<GlideUrl, InputStream> build(MultiModelLoaderFactory factory) {
                        return new ModelLoader<GlideUrl, InputStream>() {
                            public boolean handles(GlideUrl url) { return true; }
                            public LoadData<InputStream> buildLoadData(GlideUrl url, int w, int h, com.bumptech.glide.load.Options options) {
                                return new LoadData<>(new ObjectKey(url.toStringUrl()), new DataFetcher<InputStream>() {
                                    public void loadData(Priority priority, DataCallback<? super InputStream> callback) {
                                        priorities.put(url.toStringUrl(), priority);
                                        fetches.merge(url.toStringUrl(), 1, Integer::sum);
                                        pending.put(url.toStringUrl(), callback);
                                    }
                                    public void cleanup() { }
                                    public void cancel() { cancelled.add(url.toStringUrl()); } // Still allow late results.
                                    public Class<InputStream> getDataClass() { return InputStream.class; }
                                    public DataSource getDataSource() { return DataSource.REMOTE; }
                                });
                            }
                        };
                    }
                    public void teardown() { }
                });
        list = new RecyclerView(activity); list.setItemAnimator(null);
        list.setLayoutManager(new StaggeredGridLayoutManager(2, RecyclerView.VERTICAL));
        adapter = new BunkrGalleryAdapter(activity, new BunkrGalleryAdapter.Listener() {
            public void onOpen(int position, NativeContentItem item, View anchor) { }
            public void onLongPress(NativeContentItem item, View anchor) { }
        }, true);
        list.setAdapter(adapter); activity.setContentView(list);
    }
    @After public void teardown() {
        list.setAdapter(null); controller.pause().stop().destroy();
        Shadows.shadowOf(Looper.getMainLooper()).idle(); Glide.tearDown();
    }
    private NativeContentItem item(String name) {
        return new NativeContentItem(NativeContentItem.KIND_IMAGE, name,
                "https://gallery.fixture/" + name, "https://gallery.fixture/" + name,
                "", "", "", "OnlyFap", "Fixture", 0, 0);
    }
    private void layout() {
        list.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(list instanceof OnlyFapFilmstrip ? 92 : 800, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 400, 800); list.getViewTreeObserver().dispatchOnPreDraw();
    }
    private void setScrollState(int state) {
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(list, "setScrollState",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class, state));
    }
    private BunkrGalleryAdapter.Holder first() {
        return (BunkrGalleryAdapter.Holder) list.findViewHolderForAdapterPosition(0);
    }
    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle(); layout();
            if (condition.getAsBoolean()) return;
            Thread.sleep(5);
        } while (System.nanoTime() < deadline);
        fail("Timed out waiting for actual Glide completion");
    }
    private byte[] png(int w, int h) {
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); bitmap.eraseColor(Color.CYAN);
        ByteArrayOutputStream out = new ByteArrayOutputStream(); bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        bitmap.recycle(); return out.toByteArray();
    }
    private void complete(NativeContentItem item, int w, int h) throws Exception {
        await(() -> pending.containsKey(item.imageUrl));
        pending.remove(item.imageUrl).onDataReady(new ByteArrayInputStream(png(w, h)));
    }
    private final Map<String, Priority> priorities = new ConcurrentHashMap<>();
    private final Set<String> cancelled = ConcurrentHashMap.newKeySet();

    private NativeContentItem video(int index) {
        String base = "https://gallery.fixture/" + index;
        String poster = switch (index) {
            case 1 -> base + ".mp4";
            case 2 -> base + ".webm?signature=expired";
            case 3 -> "";
            default -> base + ".jpg";
        };
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, "Clip", base + ".mp4", poster, "", "", "");
    }

    private OnlyFapFilmstrip strip(int count, java.util.concurrent.Executor worker) {
        list.setAdapter(null);
        android.widget.FrameLayout root = new android.widget.FrameLayout(activity);
        OnlyFapFilmstrip strip = new OnlyFapFilmstrip(activity, this::video, index -> {}, worker);
        root.addView(strip, new android.widget.FrameLayout.LayoutParams(400, 92));
        activity.setContentView(root);
        list = strip;
        strip.show(0, count);
        return strip;
    }

    private View cell(int position) {
        return list.findViewHolderForAdapterPosition(position).itemView;
    }

    private ImageView image(int position) {
        return (ImageView) ((android.view.ViewGroup) cell(position)).getChildAt(0);
    }

    @Test public void filmstripReusesGridThenLoadsOnlyVisibleStillsAndAcceptsPlaybackFrame() throws Exception {
        NativeContentItem warm = video(0);
        adapter.replace(Collections.singletonList(warm), false);
        complete(warm, 192, 96);
        await(() -> first() != null && first().artworkReady);
        OnlyFapFilmstrip strip = strip(10000, Runnable::run);
        await(() -> image(0).getDrawable() != null && pending.containsKey(video(4).imageUrl));
        assertEquals(1, (int) fetches.get(warm.imageUrl));
        assertEquals(Priority.LOW, priorities.get(video(4).imageUrl));
        assertEquals(62, image(0).getWidth());
        assertEquals(ImageView.ScaleType.FIT_CENTER, image(0).getScaleType());
        assertEquals(View.GONE, ((android.view.ViewGroup) cell(0)).getChildAt(2).getVisibility());
        assertTrue(cell(0).isSelected());
        for (String url : fetches.keySet()) {
            assertTrue(url, url.endsWith(".jpg"));
            assertTrue(url, java.util.stream.IntStream.range(0, strip.getChildCount())
                    .anyMatch(i -> url.equals(video(i).imageUrl)));
        }
        pending.remove(video(4).imageUrl).onLoadFailed(new com.bumptech.glide.load.HttpException(403));
        complete(video(5), 100, 140);
        await(() -> image(5).getDrawable() != null);
        assertNull(image(4).getDrawable());
        assertEquals(View.VISIBLE, ((android.view.ViewGroup) cell(4)).getChildAt(2).getVisibility());
        Bitmap frame = Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888);
        frame.eraseColor(Color.GREEN);
        BunkrMediaPreview.rememberPlaybackFrame(activity, video(4), frame);
        await(() -> image(4).getDrawable() != null);
        strip.show(4, 10000);
        await(() -> cell(4).isSelected());
        assertEquals(1, (int) fetches.get(video(4).imageUrl));
        strip.clear();
        strip.show(0, 10000);
        await(() -> image(4).getDrawable() != null && image(5).getDrawable() != null);
        assertEquals(1, (int) fetches.get(video(4).imageUrl));
        assertEquals(1, (int) fetches.get(video(5).imageUrl));
        strip.clear();
    }

    @Test public void filmstripCancelsFlingRequestsAndIgnoresLateResults() throws Exception {
        OnlyFapFilmstrip strip = strip(10000, Runnable::run);
        await(() -> pending.containsKey(video(0).imageUrl));
        strip.scrollBy(2000, 0);
        await(() -> cancelled.contains(video(0).imageUrl));
        pending.remove(video(0).imageUrl).onDataReady(new ByteArrayInputStream(png(96, 96)));
        for (int i = 0; i < 12; i++) strip.scrollBy(440, 0);
        strip.show(9999, 10000);
        await(() -> strip.findViewHolderForAdapterPosition(9999) != null
                && pending.containsKey(video(9999).imageUrl));
        assertTrue(cell(9999).isSelected());
        assertEquals("Video 10000 of 10000", cell(9999).getContentDescription());
        assertNull(image(9999).getDrawable());
        complete(video(9999), 80, 160);
        await(() -> image(9999).getDrawable() != null);
        assertEquals(2 * image(9999).getDrawable().getIntrinsicWidth(),
                image(9999).getDrawable().getIntrinsicHeight());
        assertTrue(strip.getChildCount() <= 7);
        strip.clear();
        assertNull(strip.getAdapter());
    }

    @Test public void closedFilmstripCancelsQueuedFileLookups() {
        List<Runnable> tasks = new ArrayList<>();
        OnlyFapFilmstrip strip = strip(10000, tasks::add);
        layout();
        assertTrue(tasks.size() > 0 && tasks.size() <= 7);
        strip.clear();
        tasks.forEach(Runnable::run);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(fetches.isEmpty());
    }

    @Test public void realGlideDimensionsReplaceSquareAndDoNotLeakAfterReplacement() throws Exception {
        NativeContentItem portrait = item("portrait"), wide = item("wide");
        adapter.replace(Collections.singletonList(portrait), false); layout();
        assertEquals(first().itemView.getWidth(), first().itemView.getHeight());
        complete(portrait, 96, 192);
        await(() -> first().image.getDrawable() != null && first().image.getDrawable().getIntrinsicWidth() > 0);
        assertEquals(first().itemView.getWidth() * 2, first().itemView.getHeight());
        adapter.replace(Collections.singletonList(wide), false); layout();
        assertEquals(first().itemView.getWidth(), first().itemView.getHeight());
        complete(wide, 192, 48);
        await(() -> first().image.getDrawable() != null && first().image.getDrawable().getIntrinsicWidth() > 0);
        assertEquals(Math.round(first().itemView.getWidth() / 4f), first().itemView.getHeight());
    }
    @Test public void readyThumbnailPresentsDuringContinuousFling() throws Exception {
        adapter.setViewportAcceleration(true);
        NativeContentItem tile = item("fling");
        adapter.replace(Collections.singletonList(tile), false);
        layout();
        // Manual VSync keeps the fixture's artificial settling state from recursively
        // scheduling same-time frame callbacks in Robolectric.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16));
        setScrollState(RecyclerView.SCROLL_STATE_SETTLING);
        try {
            complete(tile, 96, 96);
            await(() -> first().artworkReady);
            float progress = org.robolectric.util.ReflectionHelpers.getField(first().image, "progress");
            assertTrue("Decoded thumbnail must begin presenting while settling", progress > 0f);
            assertEquals(RecyclerView.SCROLL_STATE_SETTLING, list.getScrollState());
            assertNotNull(first().revealAnimator);
            assertEquals(400L, first().revealAnimator.getDuration());
        } finally {
            setScrollState(RecyclerView.SCROLL_STATE_IDLE);
        }
    }

    @Test public void readyThumbnailBypassesMatteUnderFramePressure() throws Exception {
        adapter.setViewportAcceleration(true);
        NativeContentItem tile = item("pressure");
        adapter.replace(Collections.singletonList(tile), false);
        layout();
        GalleryWorkload.FramePressure frame = org.robolectric.util.ReflectionHelpers.getField(adapter, "framePressure");
        long now = android.os.SystemClock.uptimeMillis();
        for (int i = 0; i < 4; ++i) frame.sample(1 + i * 40_000_000L, now);
        complete(tile, 96, 96);
        await(() -> first().artworkReady);
        assertEquals(1f, (float) org.robolectric.util.ReflectionHelpers.getField(first().image, "progress"), 0f);
        assertNull(first().revealAnimator);
        assertFalse(first().revealPending);
    }

    @Test public void viewportPreparationAndDisplayReuseTheSameGlideArtwork() throws Exception {
        adapter.setViewportAcceleration(true);
        NativeContentItem tile = item("warm");
        GalleryThumbnailPipeline pipeline = new GalleryThumbnailPipeline(activity);
        try {
            pipeline.setViewport(this, java.util.Map.of(tile.url, 101), null);
            pipeline.enqueueArtwork(tile, tile.imageUrl, () -> Glide.with(activity)
                    .load(new GlideUrl(tile.imageUrl)).override(384, 384).dontTransform()
                    .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL));
            pipeline.drain();
            complete(tile, 96, 96);
            await(() -> pipeline.outstanding() == 0);
            adapter.replace(Collections.singletonList(tile), false);
            await(() -> first() != null && first().artworkReady);
            assertEquals(1, (int) fetches.get(tile.imageUrl));
        } finally {
            pipeline.close();
        }
    }

    @Test public void canceledGlideResultCannotResizeReplacementItem() throws Exception {
        NativeContentItem old = item("old"), replacement = item("replacement");
        adapter.replace(Collections.singletonList(old), false); layout();
        await(() -> pending.containsKey(old.imageUrl));
        adapter.replace(Collections.singletonList(replacement), false); layout();
        complete(replacement, 192, 96);
        await(() -> first().image.getDrawable() != null && first().image.getDrawable().getIntrinsicWidth() > 0);
        complete(old, 48, 384);
        for (int i = 0; i < 30; i++) { Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5); }
        layout();
        assertEquals(replacement.url, first().boundItem.url);
        assertEquals(Math.round(first().itemView.getWidth() / 2f), first().itemView.getHeight());
    }

    @Test public void bunkrArtworkFillsTileAndUsesDecodedRatioOverMismatchedHint() throws Exception {
        NativeContentItem photo = bunkrPhoto();
        adapter.replace(Collections.singletonList(photo), false);
        layout();
        assertEquals(ImageView.ScaleType.CENTER_CROP, first().image.getScaleType());
        complete(photo, 192, 144);
        await(() -> first().image.getDrawable() != null
                && first().image.getDrawable().getIntrinsicWidth() > 0);
        assertEquals(Math.round(first().itemView.getWidth() * .75f), first().itemView.getHeight());
    }

    @Test public void bunkrThumbnailTrimsMatchingEmbeddedSidebarsBeforeSizingTile() throws Exception {
        NativeContentItem photo = bunkrPhoto();
        adapter.replace(Collections.singletonList(photo), false);
        layout();
        completeMattedPhoto(photo, 42, Color.rgb(20, 20, 23));

        assertVisibleThumbnailRatio(108f / 192f);
    }

    @Test public void bunkrThumbnailPreservesAnUnpairedDarkEdge() throws Exception {
        NativeContentItem photo = bunkrPhoto();
        adapter.replace(Collections.singletonList(photo), false);
        layout();
        completeMattedPhoto(photo, 0, Color.rgb(20, 20, 23));

        assertVisibleThumbnailRatio(1f);
    }

    @Test public void bunkrThumbnailTrimsMatchingTransparentSidebars() throws Exception {
        NativeContentItem photo = bunkrPhoto();
        adapter.replace(Collections.singletonList(photo), false);
        layout();
        completeMattedPhoto(photo, 42, Color.TRANSPARENT);

        assertVisibleThumbnailRatio(108f / 192f);
    }

    private void assertVisibleThumbnailRatio(float expected) throws Exception {
        await(() -> first().image.getDrawable() != null
                && first().image.getDrawable().getIntrinsicWidth() > 0);
        android.graphics.drawable.Drawable artwork = first().image.getDrawable();
        float ratio = (float) artwork.getIntrinsicWidth() / artwork.getIntrinsicHeight();
        assertEquals(expected, ratio, .015f);
        assertEquals(Math.round(first().itemView.getWidth() / ratio), first().itemView.getHeight());
    }

    private void completeMattedPhoto(NativeContentItem photo, int rightPad, int matte) throws Exception {
        Bitmap artwork = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
        artwork.eraseColor(matte);
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setColor(Color.CYAN);
        new android.graphics.Canvas(artwork).drawRect(42, 0, 192 - rightPad, 192, paint);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        artwork.compress(Bitmap.CompressFormat.PNG, 100, bytes);
        artwork.recycle();
        await(() -> pending.containsKey(photo.imageUrl));
        pending.remove(photo.imageUrl).onDataReady(new ByteArrayInputStream(bytes.toByteArray()));
    }

    @Test public void failedBunkrThumbnailDuringEntryDoesNotDiscardResolvedOriginal() throws Exception {
        NativeContentItem photo = bunkrPhoto();
        String original = "https://gallery.fixture/original.jpg";
        List<String> invalidated = new ArrayList<>();
        BunkrGalleryPagerAdapter viewer = new BunkrGalleryPagerAdapter(activity,
                new BunkrGalleryPagerAdapter.Listener() {
                    public void onMediaTap(int position, NativeContentItem item) { }
                    public void onMediaLongPress(int position, NativeContentItem item) { }
                    public void onResolvedImageFailed(int position, NativeContentItem item) {
                        invalidated.add(item.url);
                    }
                });
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setAdapter(viewer);
        viewer.setInitialSharedElement(photo.url, "entry");
        viewer.replace(Collections.singletonList(photo), Collections.singletonMap(photo.url, original));

        await(() -> pending.containsKey(photo.imageUrl));
        pending.remove(photo.imageUrl).onLoadFailed(new IOException("Thumbnail unavailable"));
        await(() -> {
            BunkrGalleryPagerAdapter.Holder holder =
                    (BunkrGalleryPagerAdapter.Holder) list.findViewHolderForAdapterPosition(0);
            return holder != null && !holder.imageLoading;
        });
        assertEquals(original, viewer.resolvedUrl(0));
        assertFalse(viewer.isFailed(0));
        assertTrue(invalidated.isEmpty());

        viewer.finishOpeningTransition();
        await(() -> pending.containsKey(original));
        pending.remove(original).onLoadFailed(new IOException("Original unavailable"));
        await(() -> invalidated.size() == 1);
        assertTrue(viewer.isFailed(0));
        assertEquals("", viewer.resolvedUrl(0));

        // A fresh resolution can return the same URL on a transient failure.
        viewer.setResolvedUrl(0, original);
        await(() -> pending.containsKey(original));
        pending.remove(original).onDataReady(new ByteArrayInputStream(png(192, 144)));
        await(() -> viewer.hasUsableArtwork(0));
        assertFalse(viewer.isFailed(0));
    }

    private NativeContentItem bunkrPhoto() {
        return new NativeContentItem(NativeContentItem.KIND_IMAGE, "Bunkr fixture",
                "https://bunkr.cr/f/fixture", "https://gallery.fixture/thumb.jpg",
                "", "Bunkr", "", "", "", 0L, 1f);
    }
}
