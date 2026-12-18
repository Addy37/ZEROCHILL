package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.widget.ImageView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.request.target.DrawableImageViewTarget;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowWebView;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class ShowsShelfArtworkTest {
    private Activity activity;
    private ShowsHubView hub;
    private Map<String, byte[]> index;

    @Before public void prepare() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        index = ReflectionHelpers.callStaticMethod(EmbeddedBrowseArtwork.class, "readArtwork",
                ReflectionHelpers.ClassParameter.from(Context.class, activity));
        ReflectionHelpers.setStaticField(EmbeddedBrowseArtwork.class, "artwork", index);
        hub = new ShowsHubView(activity, item -> {}, item -> {}, item -> {});
    }

    @After public void tearDown() {
        hub.setActive(false);
        ReflectionHelpers.setStaticField(EmbeddedBrowseArtwork.class, "artwork", null);
        Glide.tearDown();
    }

    @Test public void bundledProductionCoverRevealsDuringFlingAndCacheHitsNeverMask() throws Exception {
        RecyclerView rail = new RecyclerView(activity);
        rail.setLayoutManager(new GridLayoutManager(activity, 2, RecyclerView.HORIZONTAL, false));
        ImageView image = new ImageView(activity) {
            @Override public int getWindowVisibility() { return View.VISIBLE; }
        };
        image.setLayoutParams(new RecyclerView.LayoutParams(160, 90));
        rail.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                return new RecyclerView.ViewHolder(image) {};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {}
            @Override public int getItemCount() { return 1; }
        });
        activity.setContentView(rail);
        layout(activity.getWindow().getDecorView());
        assertTrue(image.getGlobalVisibleRect(new Rect()));
        // Drive the animation clock at 120 Hz. The default shadow drains every posted frame at once.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofNanos(8_333_333));
        ReflectionHelpers.callInstanceMethod(rail, "setScrollState",
                ReflectionHelpers.ClassParameter.from(int.class, RecyclerView.SCROLL_STATE_SETTLING));
        hub.setActive(true);
        String url = "https://crazyshit.com/category/crazyshit-productions/";
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_CATEGORY,
                "CS PRODUCTIONS", url, "", "", "", "");
        ReflectionHelpers.callInstanceMethod(hub, "loadArtwork",
                ReflectionHelpers.ClassParameter.from(ImageView.class, image),
                ReflectionHelpers.ClassParameter.from(NativeContentItem.class, item),
                ReflectionHelpers.ClassParameter.from(boolean.class, false));
        DrawableImageViewTarget target = new DrawableImageViewTarget(image);
        for (int i = 0; i < 500 && !target.getRequest().isComplete(); i++) {
            Thread.sleep(5);
            ShadowLooper.idleMainLooper(1, TimeUnit.MILLISECONDS);
        }
        assertTrue(target.getRequest().isComplete());
        assertTrue(image.getDrawable() instanceof BitmapDrawable);
        for (int frame = 0; frame < 36; frame++) ShadowLooper.idleMainLooper(8_333_333L, TimeUnit.NANOSECONDS);
        assertTrue(SharedArtworkReveal.pending(image));
        Map<?, ?> active = ReflectionHelpers.getStaticField(SharedArtworkReveal.class, "ACTIVE");
        assertTrue((float) ReflectionHelpers.getField(active.get(image), "progress") > 0f);
        for (int frame = 0; frame < 18; frame++) ShadowLooper.idleMainLooper(8_333_333L, TimeUnit.NANOSECONDS);
        assertFalse(SharedArtworkReveal.pending(image));
        assertEquals(RecyclerView.SCROLL_STATE_SETTLING, rail.getScrollState());
        for (DataSource source : new DataSource[]{DataSource.MEMORY_CACHE, DataSource.DATA_DISK_CACHE,
                DataSource.RESOURCE_DISK_CACHE}) {
            SharedArtworkReveal.showsShelfTransition("fresh-key-" + source, () -> false, source)
                    .transition(image.getDrawable(), target);
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS);
            assertFalse(SharedArtworkReveal.pending(image));
        }
    }

    @Test public void preparationTracksTheVisibleRailReversesAndStopsWithTheTab() {
        List<NativeContentItem> cards = new ArrayList<>();
        for (String url : index.keySet()) {
            cards.add(new NativeContentItem(NativeContentItem.KIND_CATEGORY, "Card", url, "", "", "", ""));
        }
        activity.setContentView(hub);
        hub.setCategories(cards);
        hub.setActive(true);
        layout(hub);
        Object category = ReflectionHelpers.getField(hub, "categoryShelf");
        RecyclerView rail = ReflectionHelpers.getField(category, "rail");
        GridLayoutManager layout = (GridLayoutManager) rail.getLayoutManager();
        android.widget.ScrollView scroll = ReflectionHelpers.getField(hub, "scroll");
        scroll.scrollTo(0, hub.getHeight() * 3);
        ReflectionHelpers.callInstanceMethod(hub, "planCategoryArtwork");
        OnlyFapArtworkQueue queue = ReflectionHelpers.getField(hub, "shelfQueue");
        assertNotNull(queue);
        assertPlan(queue, cards.get(layout.findLastVisibleItemPosition() + 1));
        rail.scrollBy(rail.getWidth() * 3, 0);
        rail.scrollBy(-rail.getWidth(), 0);
        ReflectionHelpers.callInstanceMethod(hub, "planCategoryArtwork");
        assertPlan(queue, cards.get(layout.findFirstVisibleItemPosition() - 1));
        hub.setActive(false);
        assertTrue(((Map<?, ?>) ReflectionHelpers.getField(queue, "running")).isEmpty());
        assertTrue(((List<?>) ReflectionHelpers.getField(queue, "runway")).isEmpty());
    }

    @Test
    @Config(shadows = CategoryWebView.class)
    public void xMegaDriveUsesCategoryPreviewsAfterMissingOrFailedCovers() throws Exception {
        CategoryWebView.requested.clear();
        List<String> thumbnails = new CopyOnWriteArrayList<>();
        installThumbnailFixture(thumbnails);
        activity.setContentView(hub);
        hub.setBaddieHubCategories(List.of(new NativeContentItem(NativeContentItem.KIND_CATEGORY,
                "Earlier shelf", "https://example.invalid/category/earlier/", "", "", "", "")));
        hub.setXMegaDriveCategories(List.of(
                category("Missing", ""), category("Broken", image("broken-cover.jpg")),
                category("Working", image("working-cover.jpg"))));
        hub.setActive(true);
        layout(activity.getWindow().getDecorView());
        Object shelf = ReflectionHelpers.getField(hub, "xMegaDriveCategoryShelf");
        RecyclerView rail = ReflectionHelpers.getField(shelf, "rail");
        android.widget.ScrollView scroll = ReflectionHelpers.getField(hub, "scroll");
        waitFor("Directory cover attempted", () -> thumbnails.contains(image("broken-cover.jpg")));
        assertTrue(CategoryWebView.requested.isEmpty());

        scroll.scrollTo(0, hub.getHeight() * 4);
        ReflectionHelpers.callInstanceMethod(hub, "planCategoryArtwork");
        waitFor("The screen's WebView opened both category pages", () -> CategoryWebView.requested.size() >= 2);
        waitFor("Category previews rendered", () -> poster(rail, 0).getDrawable() instanceof BitmapDrawable
                && poster(rail, 1).getDrawable() instanceof BitmapDrawable
                && poster(rail, 2).getDrawable() instanceof BitmapDrawable);

        assertEquals(List.of(category("Missing", "").url, category("Broken", "").url), CategoryWebView.requested);
        assertTrue(thumbnails.contains(image("missing.jpg")));
        assertTrue(thumbnails.contains(image("failed-preview.jpg")));
        assertTrue(thumbnails.contains(image("broken.jpg")));
        assertFalse(thumbnails.contains(image("clip.mp4")));
        assertEquals("Open Missing", rail.findViewHolderForAdapterPosition(0).itemView.getContentDescription());
    }

    private static ImageView poster(RecyclerView rail, int position) {
        return (ImageView) ((ViewGroup) rail.findViewHolderForAdapterPosition(position).itemView).getChildAt(0);
    }

    private static void waitFor(String message, java.util.function.BooleanSupplier ready) throws InterruptedException {
        for (int i = 0; i < 500 && !ready.getAsBoolean(); i++) {
            Thread.sleep(5);
            ShadowLooper.idleMainLooper(10, TimeUnit.MILLISECONDS);
        }
        assertTrue(message, ready.getAsBoolean());
    }

    private static NativeContentItem category(String name, String cover) {
        return new NativeContentItem(NativeContentItem.KIND_CATEGORY, name,
                "https://www.xmegadrive.com/categories/" + name.toLowerCase(java.util.Locale.US) + "/",
                cover, "", "", "");
    }

    private static String image(String name) {
        return "https://www.xmegadrive.com/contents/" + name;
    }

    @Implements(WebView.class)
    public static class CategoryWebView extends ShadowWebView {
        static final List<String> requested = new CopyOnWriteArrayList<>();
        @RealObject private WebView view;

        @Override @Implementation protected void loadUrl(String url, Map<String, String> headers) {
            super.loadUrl(url, headers);
            requested.add(url);
            view.post(() -> getWebViewClient().onPageFinished(view, url));
        }

        @Override @Implementation protected void evaluateJavascript(String script, ValueCallback<String> callback) {
            if (callback == null) return;
            if (!script.contains("nodes:nodes")) {
                callback.onReceiveValue(JSONObject.quote("{}"));
                return;
            }
            String url = getLastLoadedUrl();
            JSONArray nodes = new JSONArray();
            nodes.put(video("not-an-image", "clip.mp4"));
            if (url.endsWith("/broken/")) nodes.put(video("stale", "failed-preview.jpg"));
            nodes.put(video("preview", url.endsWith("/missing/") ? "missing.jpg" : "broken.jpg"));
            JSONObject page = new JSONObject(Map.of("url", url, "title", "Category fixture", "nodes", nodes));
            callback.onReceiveValue(JSONObject.quote(page.toString()));
        }

        private static JSONObject video(String slug, String thumbnail) {
            return new JSONObject(Map.of("tag", "a", "href", "/videos/" + slug + "/",
                    "img", new JSONObject(Map.of("data-src", image(thumbnail)))));
        }
    }

    private void installThumbnailFixture(List<String> thumbnails) {
        byte[] png = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAABgAAAAgCAIAAACHPC9vAAAAJ0lEQVR4nGPUC81koAZgooopowaNGjRq0KhBowaNGjRq0KhBA24QAJUUASzB+WXUAAAAAElFTkSuQmCC");
        Glide.get(activity).getRegistry().replace(GlideUrl.class, InputStream.class,
                new ModelLoaderFactory<GlideUrl, InputStream>() {
                    @Override public ModelLoader<GlideUrl, InputStream> build(MultiModelLoaderFactory factory) {
                        return new ModelLoader<GlideUrl, InputStream>() {
                            @Override public boolean handles(GlideUrl model) { return true; }
                            @Override public LoadData<InputStream> buildLoadData(GlideUrl model, int w, int h,
                                    com.bumptech.glide.load.Options options) {
                                return new LoadData<>(model, new DataFetcher<InputStream>() {
                                    @Override public void loadData(Priority priority, DataCallback<? super InputStream> callback) {
                                        String url = model.toStringUrl();
                                        thumbnails.add(url);
                                        if (url.endsWith("broken-cover.jpg") || url.endsWith("failed-preview.jpg")) {
                                            callback.onLoadFailed(new IOException("Missing thumbnail"));
                                        } else {
                                            callback.onDataReady(new ByteArrayInputStream(png));
                                        }
                                    }
                                    @Override public void cleanup() {}
                                    @Override public void cancel() {}
                                    @Override public Class<InputStream> getDataClass() { return InputStream.class; }
                                    @Override public DataSource getDataSource() { return DataSource.REMOTE; }
                                });
                            }
                        };
                    }
                    @Override public void teardown() {}
                });
    }

    private static void assertPlan(OnlyFapArtworkQueue queue, NativeContentItem next) {
        List<OnlyFapArtworkQueue.Artwork> plan = ReflectionHelpers.getField(queue, "runway");
        assertTrue(plan.size() > 0 && plan.size() <= 10);
        assertTrue(plan.get(0).key.startsWith(next.url + "\n"));
        assertTrue(((Map<?, ?>) ReflectionHelpers.getField(queue, "running")).size() <= 1);
    }

    private static void layout(View view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 480, 640);
    }
}
