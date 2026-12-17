package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.signature.ObjectKey;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 28)
public class OnlyFapHeroStartupTest {
    private Activity activity;
    private OnlyFapHubView hub;
    private final AtomicInteger fetches = new AtomicInteger();
    private NativeContentItem opened;
    private volatile boolean delayFresh;
    private volatile DataFetcher.DataCallback<? super InputStream> freshCallback;
    private byte[] imageBytes;
    private static final String IMAGE = "https://cdn.example.com/remembered.jpg";
    private static final String FRESH = "https://cdn.example.com/fresh.jpg";

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        Bitmap bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLUE);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes);
        bitmap.recycle();
        byte[] png = bytes.toByteArray();
        imageBytes = png;
        Glide.get(activity).getRegistry().prepend(GlideUrl.class, InputStream.class,
                new ModelLoaderFactory<GlideUrl, InputStream>() {
                    @Override public ModelLoader<GlideUrl, InputStream> build(MultiModelLoaderFactory factory) {
                        return new ModelLoader<GlideUrl, InputStream>() {
                            @Override public boolean handles(GlideUrl model) { return true; }
                            @Override public LoadData<InputStream> buildLoadData(GlideUrl model,
                                    int width, int height, com.bumptech.glide.load.Options options) {
                                return new LoadData<>(new ObjectKey(model.toStringUrl()), new DataFetcher<InputStream>() {
                                    @Override public void loadData(Priority priority, DataCallback<? super InputStream> callback) {
                                        fetches.incrementAndGet();
                                        if (delayFresh && model.toStringUrl().equals(FRESH)) {
                                            freshCallback = callback;
                                            return;
                                        }
                                        callback.onDataReady(new ByteArrayInputStream(png));
                                    }
                                    @Override public void cleanup() { }
                                    @Override public void cancel() { }
                                    @Override public Class<InputStream> getDataClass() { return InputStream.class; }
                                    @Override public DataSource getDataSource() { return DataSource.REMOTE; }
                                });
                            }
                        };
                    }
                    @Override public void teardown() { }
                });
        hub = new OnlyFapHubView(activity, new OnlyFapHubView.Listener() {
            @Override public void onOpenCreator(NativeContentItem creator) { opened = creator; }
            @Override public void onSearch() { }
            @Override public void onMore() { }
            @Override public void onViewAllFavorites() { }
        });
        activity.setContentView(hub);
        hub.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        hub.layout(0, 0, 400, 800);
        ReflectionHelpers.setField(hub, "active", true);
        // Isolate startup from source discovery; existing discovery tests cover that system.
        ReflectionHelpers.setField(hub, "heroSelectionLoading", true);
    }

    @After public void close() {
        if (hub != null) hub.close();
        Glide.tearDown(); // Do not leak the fake image loader into other tests.
    }

    @Test public void rememberedHeroDisplaysFromGlideCacheBeforeDiscoveryAndFreshReplacesIt() throws Exception {
        NativeContentItem previous = creator("Previous", "previous", IMAGE);
        OnlyFapHeroMemory.remember(activity, previous, IMAGE, previous.url);
        warm(IMAGE, previous.url);
        int before = fetches.get();
        ReflectionHelpers.callInstanceMethod(hub, "requestStartupHero");
        await(() -> title().equals("Previous"));
        assertEquals(before, fetches.get());
        assertNull(ReflectionHelpers.getField(hub, "heroItem"));
        assertTrue(((List<?>) ReflectionHelpers.getField(hub, "heroItems")).isEmpty());
        ReflectionHelpers.callInstanceMethod(hub, "openHero");
        assertEquals(previous.url, opened.url);

        NativeContentItem fresh = creator("Fresh", "fresh", FRESH);
        List<OnlyFapHeroPolicy.Artwork> validated = Collections.singletonList(
                new OnlyFapHeroPolicy.Artwork(FRESH, fresh.url, false));
        ReflectionHelpers.callInstanceMethod(hub, "finishHeroResolution",
                ReflectionHelpers.ClassParameter.from(int.class, 0),
                ReflectionHelpers.ClassParameter.from(NativeContentItem.class, fresh),
                ReflectionHelpers.ClassParameter.from(List.class, validated));
        await(() -> ReflectionHelpers.getField(hub, "startupHero") == null
                && title().equals("Fresh") && OnlyFapHeroMemory.read(activity).imageUrl.equals(FRESH));
        assertTrue(((ImageView) ReflectionHelpers.getField(hub, "heroImage")).getDrawable()
                instanceof android.graphics.drawable.TransitionDrawable);
        assertNotNull(((ImageView) ReflectionHelpers.getField(hub, "preferenceImage")).getDrawable());
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
        assertNull(ReflectionHelpers.getField(hub, "heroCrossfade"));
        assertNull(((ImageView) ReflectionHelpers.getField(hub, "preferenceImage")).getDrawable());
        ReflectionHelpers.callInstanceMethod(hub, "openHero");
        assertEquals(fresh.url, opened.url);
        assertEquals(1, ((List<?>) ReflectionHelpers.getField(hub, "heroItems")).size());
    }

    @Test public void uncachedRememberedHeroFetchesKnownArtworkWithoutGalleryRediscovery() throws Exception {
        NativeContentItem previous = creator("Fallback", "fallback", "https://cdn.example.com/avatar.jpg");
        OnlyFapHeroMemory.remember(activity, previous, "https://cdn.example.com/not-cached.jpg", previous.url);
        ReflectionHelpers.callInstanceMethod(hub, "requestStartupHero");
        await(() -> title().equals("Fallback"));
        assertEquals("https://cdn.example.com/not-cached.jpg", OnlyFapHeroMemory.read(activity).imageUrl);
        assertEquals(1, fetches.get());
        assertNull(ReflectionHelpers.getField(hub, "heroItem"));
    }

    @Test public void newlyKnownThumbnailCanShowBeforeFirstValidatedHeroExists() throws Exception {
        NativeContentItem known = creator("Known", "known", "https://cdn.example.com/known-thumb.jpg");
        hub.setNewCreators(Collections.singletonList(known));
        await(() -> title().equals("Known"));
        assertNull(ReflectionHelpers.getField(hub, "heroItem"));
        assertTrue(((List<?>) ReflectionHelpers.getField(hub, "heroItems")).isEmpty());
        assertNull(OnlyFapHeroMemory.read(activity));
    }

    @Test public void cachedHeroDoesNotWaitForBlockedFavoritesMetadataQueue() throws Exception {
        NativeContentItem previous = creator("Previous", "previous", IMAGE);
        OnlyFapHeroMemory.remember(activity, previous, IMAGE, previous.url);
        warm(IMAGE, previous.url);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService metadata = ReflectionHelpers.getField(hub, "metadataIo");
        metadata.execute(() -> {
            started.countDown();
            try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        int before = fetches.get();
        long start = System.nanoTime();
        try {
            ReflectionHelpers.callInstanceMethod(hub, "requestStartupHero");
            await(() -> title().equals("Previous") && ((ImageView) ReflectionHelpers.getField(hub, "heroImage"))
                    .getDrawable() instanceof android.graphics.drawable.BitmapDrawable);
            System.out.println("Cached hero visible with blocked metadata queue in "
                    + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) + "ms (test runtime)");
            assertEquals(before, fetches.get());
            assertEquals(1L, release.getCount());
        } finally { release.countDown(); }
    }

    @Test public void firstQualifiedRemoteHeroReplacesCacheWhileAlternateWorkIsStillPending() throws Exception {
        NativeContentItem previous = creator("Previous", "previous", IMAGE);
        OnlyFapHeroMemory.remember(activity, previous, IMAGE, previous.url);
        warm(IMAGE, previous.url);
        ReflectionHelpers.callInstanceMethod(hub, "requestStartupHero");
        await(() -> title().equals("Previous"));
        ImageView outgoing = ReflectionHelpers.getField(hub, "heroImage");
        android.graphics.drawable.Drawable previousDrawable = outgoing.getDrawable();
        delayFresh = true;
        NativeContentItem fresh = creator("Fresh", "fresh", FRESH);
        List<OnlyFapHeroPolicy.Artwork> workerChoices = new java.util.ArrayList<>();
        OnlyFapHeroPolicy.Artwork first = new OnlyFapHeroPolicy.Artwork(FRESH, fresh.url, false);
        ReflectionHelpers.callInstanceMethod(hub, "captureHeroDecodeSize");
        CompletableFuture<Boolean> qualification = CompletableFuture.supplyAsync(() ->
                ReflectionHelpers.callInstanceMethod(hub, "qualifyPortraitArtwork",
                        ReflectionHelpers.ClassParameter.from(int.class, 0),
                        ReflectionHelpers.ClassParameter.from(NativeContentItem.class, fresh),
                        ReflectionHelpers.ClassParameter.from(List.class, workerChoices),
                        ReflectionHelpers.ClassParameter.from(OnlyFapHeroPolicy.Artwork.class, first),
                        ReflectionHelpers.ClassParameter.from(OnlyFapHeroTrace.class, new OnlyFapHeroTrace())));
        await(() -> freshCallback != null);
        assertSame(outgoing, ReflectionHelpers.getField(hub, "heroImage"));
        assertSame(previousDrawable, outgoing.getDrawable());
        assertTrue(new com.bumptech.glide.request.target.DrawableImageViewTarget(outgoing).getRequest().isComplete());
        freshCallback.onDataReady(new ByteArrayInputStream(imageBytes));
        await(() -> title().equals("Fresh") && ReflectionHelpers.getField(hub, "heroImage") != outgoing);
        assertNotNull(ReflectionHelpers.getField(hub, "heroCrossfade"));
        Object selected = ReflectionHelpers.getField(hub, "heroItem");
        workerChoices.add(new OnlyFapHeroPolicy.Artwork("https://cdn.example.com/alternate.jpg", fresh.url, false));
        // The first published candidate owns a snapshot, not the worker's mutable list.
        assertEquals(1, ((List<?>) ReflectionHelpers.getField(selected, "artwork")).size());
        ReflectionHelpers.callInstanceMethod(hub, "finishHeroResolution",
                ReflectionHelpers.ClassParameter.from(int.class, 0),
                ReflectionHelpers.ClassParameter.from(NativeContentItem.class, fresh),
                ReflectionHelpers.ClassParameter.from(List.class, workerChoices));
        assertSame(selected, ReflectionHelpers.getField(hub, "heroItem"));
        assertEquals(2, ((List<?>) ReflectionHelpers.getField(selected, "artwork")).size());
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);
        assertNull(outgoing.getDrawable());
    }

    private void publishQualified(NativeContentItem creator) {
        ReflectionHelpers.callInstanceMethod(hub, "finishHeroResolution",
                ReflectionHelpers.ClassParameter.from(int.class, 0),
                ReflectionHelpers.ClassParameter.from(NativeContentItem.class, creator),
                ReflectionHelpers.ClassParameter.from(List.class, Collections.singletonList(
                        new OnlyFapHeroPolicy.Artwork(creator.imageUrl, creator.url, false))));
    }

    @Test public void allContentKeepsDeadlineAndRecoversWhenTheNextCreatorBecomesPopular() throws Exception {
        NativeContentItem first = creator("First", "first", IMAGE);
        NativeContentItem second = creator("Second", "second", FRESH);
        NativeContentItem third = creator("Third", "third", "https://cdn.example.com/third.jpg");
        publishQualified(first);
        await(() -> title().equals("First"));
        delayFresh = true;
        publishQualified(second);
        ShadowLooper.idleMainLooper(10, TimeUnit.SECONDS);
        publishQualified(third);
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        await(() -> freshCallback != null);
        assertEquals("First", title());
        hub.applyDiscovery(new OnlyFapDiscovery.Rows(List.of(), List.of(), List.of(second), List.of()));
        assertNull(ReflectionHelpers.getField(hub, "pendingHero"));
        freshCallback.onDataReady(new ByteArrayInputStream(imageBytes));
        ShadowLooper.idleMainLooper(12, TimeUnit.SECONDS);
        assertEquals("First", title());
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        await(() -> title().equals("Third"));
        ReflectionHelpers.callInstanceMethod(hub, "openHero");
        assertEquals(third.url, opened.url);
    }

    @Test public void lateAllContentShelfKeepsDisplayedArtworkAndActionUntilReplacementCommits() throws Exception {
        NativeContentItem first = creator("First", "first", IMAGE);
        publishQualified(first);
        await(() -> title().equals("First"));
        ImageView displayed = ReflectionHelpers.getField(hub, "heroImage");
        android.graphics.drawable.Drawable original = displayed.getDrawable();
        assertNotNull(original);
        hub.applyDiscovery(new OnlyFapDiscovery.Rows(List.of(), List.of(), List.of(first), List.of()));
        assertTrue(((List<?>) ReflectionHelpers.getField(hub, "heroItems")).isEmpty());
        assertSame(original, displayed.getDrawable());
        assertEquals("First", title());
        ReflectionHelpers.callInstanceMethod(hub, "openHero");
        assertEquals(first.url, opened.url);
        publishQualified(creator("Second", "second", FRESH));
        await(() -> title().equals("Second"));
        assertNull(ReflectionHelpers.getField(hub, "startupHero"));
    }

    @Test public void staleOrCorruptMetadataIsIgnoredAndForgetDoesNotEraseNewerHero() {
        NativeContentItem creator = creator("Saved", "saved", IMAGE);
        OnlyFapHeroMemory.remember(activity, creator, IMAGE, creator.url);
        assertNotNull(OnlyFapHeroMemory.read(activity));
        OnlyFapHeroMemory.remember(activity, creator, FRESH, creator.url);
        OnlyFapHeroMemory.forget(activity, IMAGE);
        assertEquals(FRESH, OnlyFapHeroMemory.read(activity).imageUrl);
        android.content.SharedPreferences prefs = activity.getSharedPreferences("onlyfap_hero_startup", 0);
        String raw = prefs.getString("hero", "");
        try {
            org.json.JSONObject stale = new org.json.JSONObject(raw).put("saved", 1L);
            prefs.edit().putString("hero", stale.toString()).commit();
        } catch (Exception failure) { throw new AssertionError(failure); }
        assertNull(OnlyFapHeroMemory.read(activity));
        prefs.edit().putString("hero", "broken").commit();
        assertNull(OnlyFapHeroMemory.read(activity));
    }

    @Test public void excludedRememberedCreatorDoesNotEnterStartupOrRotationPool() throws Exception {
        NativeContentItem previous = creator("Excluded", "excluded", IMAGE);
        OnlyFapHeroMemory.remember(activity, previous, IMAGE, previous.url);
        warm(IMAGE, previous.url);
        ReflectionHelpers.setField(hub, "hotItems", Collections.singletonList(previous));
        ReflectionHelpers.callInstanceMethod(hub, "requestStartupHero");
        java.util.concurrent.ExecutorService io = ReflectionHelpers.getField(hub, "startupIo");
        io.submit(() -> { }).get(5, TimeUnit.SECONDS);
        ShadowLooper.idleMainLooper();
        assertNull(ReflectionHelpers.getField(hub, "startupHero"));
        assertNull(ReflectionHelpers.getField(hub, "heroItem"));
    }

    @Test public void cachedHeroAndFirstShelfAreUsableWithoutWaitingForDiscover() throws Exception {
        NativeContentItem previous = creator("Previous", "previous", IMAGE);
        OnlyFapHeroMemory.remember(activity, previous, IMAGE, previous.url);
        warm(IMAGE, previous.url);
        ReflectionHelpers.callInstanceMethod(hub, "requestStartupHero");
        await(() -> title().equals("Previous"));
        assertFalse(ReflectionHelpers.callInstanceMethod(hub, "isUsableContentReady"));
        hub.setNewCreators(Collections.singletonList(creator("New", "new", FRESH)));
        assertTrue(ReflectionHelpers.callInstanceMethod(hub, "isUsableContentReady"));
        assertFalse(ReflectionHelpers.getField(hub, "shelvesFinished"));
        ReflectionHelpers.callInstanceMethod(hub, "openHero");
        assertEquals(previous.url, opened.url);
    }

    @Test public void firstAndReturnOpenTimingsDistinguishUsableContentFromFinishedShelves() throws Exception {
        NativeContentItem previous = creator("Previous", "previous", IMAGE);
        OnlyFapHeroMemory.remember(activity, previous, IMAGE, previous.url);
        warm(IMAGE, previous.url);
        ReflectionHelpers.callInstanceMethod(hub, "requestStartupHero");
        await(() -> title().equals("Previous"));
        hub.setNewCreators(Collections.singletonList(creator("New", "new", FRESH)));
        hub.onOpenRequested();
        ReflectionHelpers.callInstanceMethod(hub, "recordOpenProgress");
        assertTrue(AppPerformance.summary().contains("OnlyFap first open -> screen drawn"));
        assertTrue(AppPerformance.summary().contains("OnlyFap first open -> usable content"));
        assertFalse(AppPerformance.summary().contains("OnlyFap first open -> all shelves finished"));
        hub.onOpenCancelled();
        assertEquals(-1L, (long) ReflectionHelpers.getField(hub, "openStartedAt"));
        hub.onOpenRequested();
        ReflectionHelpers.setField(hub, "shelvesFinished", true);
        ReflectionHelpers.callInstanceMethod(hub, "recordOpenProgress");
        assertTrue(AppPerformance.summary().contains("OnlyFap return -> usable content"));
        assertTrue(AppPerformance.summary().contains("OnlyFap return -> all shelves finished"));
        assertEquals(-1L, (long) ReflectionHelpers.getField(hub, "openStartedAt"));
    }

    private void warm(String image, String referer) throws Exception {
        GlideUrl model = ReflectionHelpers.callInstanceMethod(hub, "remoteImage",
                ReflectionHelpers.ClassParameter.from(String.class, image),
                ReflectionHelpers.ClassParameter.from(String.class, referer));
        CompletableFuture.runAsync(() -> {
            com.bumptech.glide.request.FutureTarget<Bitmap> target = Glide.with(activity.getApplicationContext())
                    .asBitmap().load(model).diskCacheStrategy(DiskCacheStrategy.ALL).submit(360, 540);
            try { target.get(5, TimeUnit.SECONDS); }
            catch (Exception failure) { throw new RuntimeException(failure); }
            finally { target.cancel(true); }
        }).get(10, TimeUnit.SECONDS);
    }

    private String title() {
        return ((TextView) ReflectionHelpers.getField(hub, "heroTitle")).getText().toString();
    }
    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Startup condition did not complete");
    }
    private static NativeContentItem creator(String name, String slug, String image) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, name,
                "https://example.com/" + slug, image, "", "", "");
    }
}
