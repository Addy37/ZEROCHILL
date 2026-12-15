package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.request.target.DrawableImageViewTarget;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
