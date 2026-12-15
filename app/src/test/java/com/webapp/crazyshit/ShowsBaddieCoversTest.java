package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.request.target.DrawableImageViewTarget;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, shadows = ShowsBaddieCoversTest.Pages.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShowsBaddieCoversTest {
    @Implements(value = ShowsCollectionWarmCache.class, isInAndroidSdk = false)
    public static class Pages {
        static int requests;

        @Implementation protected static void request(Context context, NativeContentItem item,
                                                        ShowsCollectionWarmCache.Listener listener) {
            requests++;
            if (listener != null) listener.onLoaded(item.url, Collections.emptyList());
        }
    }

    @After public void clear() {
        Glide.tearDown();
    }

    @Test public void coldDirectoryBindAndWarmRebindFillTheSameCardWithoutPageOrProbe() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        List<GlideUrl> requests = new CopyOnWriteArrayList<>();
        Glide.get(activity).getRegistry().replace(GlideUrl.class, InputStream.class, new Cover(requests));
        Pages.requests = 0;
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_CATEGORY, "Outdoor",
                "https://baddiehub.com/category/outdoor/", "https://art.invalid/wide.png?token=abc", "", "", "");
        NativeContentItem missing = new NativeContentItem(NativeContentItem.KIND_CATEGORY, "Solo",
                "https://baddiehub.com/category/solo/", "", "", "", "");
        ShowsHubView hub = new ShowsHubView(activity, entry -> {}, entry -> {}, entry -> {});
        // Isolate shelf traffic from the separately sized Featured Shows request.
        Set<String> excluded = ReflectionHelpers.getField(hub, "rejectedHeroImages");
        excluded.add(ShowsHeroPicks.imageKey(item));
        RecyclerView rail = ReflectionHelpers.getField(ReflectionHelpers.getField(hub, "baddieHubCategoryShelf"), "rail");
        ((ViewGroup) rail.getParent()).removeView(rail);
        activity.setContentView(rail);
        hub.setActive(true);
        hub.setBaddieHubCategories(Arrays.asList(item, missing));
        layout(rail);
        RecyclerView.ViewHolder holder = rail.findViewHolderForAdapterPosition(0);
        assertNotNull(holder);
        ImageView image = ReflectionHelpers.getField(holder, "image");
        assertSame(item, ReflectionHelpers.getField(holder, "bound"));
        int width = holder.itemView.getWidth(), height = holder.itemView.getHeight();
        assertTrue(height > width && width > 0);
        assertEquals(width, image.getWidth());
        assertEquals(height, image.getHeight());
        DrawableImageViewTarget target = new DrawableImageViewTarget(image);
        // The request must exist on the initial bind, before even one animation frame.
        assertNotNull(target.getRequest());
        for (int i = 0; i < 500 && !target.getRequest().isComplete(); i++) {
            Thread.sleep(5);
            ShadowLooper.idleMainLooper(1, TimeUnit.MILLISECONDS);
        }
        assertTrue(target.getRequest().isComplete());
        ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS);
        assertEquals(1, requests.size());
        assertEquals(item.imageUrl, requests.get(0).toStringUrl());
        assertEquals(item.url, requests.get(0).getHeaders().get("Referer"));
        assertEquals(ImageView.ScaleType.CENTER_CROP, image.getScaleType());
        Bitmap result = ((BitmapDrawable) image.getDrawable()).getBitmap();
        assertEquals(width, result.getWidth());
        assertEquals(height, result.getHeight());
        assertEquals(width, image.getWidth());
        assertEquals(height, image.getHeight());

        // Reuse the same holder for a missing cover, then bind the original from memory.
        @SuppressWarnings("unchecked")
        RecyclerView.Adapter<RecyclerView.ViewHolder> adapter =
                (RecyclerView.Adapter<RecyclerView.ViewHolder>) rail.getAdapter();
        adapter.onViewRecycled(holder);
        adapter.bindViewHolder(holder, 1);
        assertFalse(image.getDrawable() instanceof BitmapDrawable);
        assertEquals("Open Solo", holder.itemView.getContentDescription());
        adapter.onViewRecycled(holder);
        adapter.bindViewHolder(holder, 0);
        assertTrue(target.getRequest().isComplete());
        assertSame(result, ((BitmapDrawable) image.getDrawable()).getBitmap());
        assertEquals(1, requests.size());
        assertEquals(0, Pages.requests);
        hub.setActive(false);
    }

    private static void layout(View view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 480, 720);
    }

    private static final class Cover implements ModelLoaderFactory<GlideUrl, InputStream> {
        private final List<GlideUrl> requests;
        private final byte[] body;

        Cover(List<GlideUrl> requests) {
            this.requests = requests;
            Bitmap wide = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888);
            wide.eraseColor(0xff3399cc);
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            wide.compress(Bitmap.CompressFormat.PNG, 100, data);
            body = data.toByteArray();
            wide.recycle();
        }

        @Override public ModelLoader<GlideUrl, InputStream> build(MultiModelLoaderFactory factory) {
            return new ModelLoader<GlideUrl, InputStream>() {
                @Override public boolean handles(GlideUrl url) { return true; }
                @Override public LoadData<InputStream> buildLoadData(GlideUrl url, int w, int h, Options options) {
                    return new LoadData<>(url, new DataFetcher<InputStream>() {
                        @Override public void loadData(Priority priority, DataCallback<? super InputStream> callback) {
                            requests.add(url);
                            callback.onDataReady(new ByteArrayInputStream(body));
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
    }
}
