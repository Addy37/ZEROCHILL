package com.webapp.crazyshit;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.ScrollView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class, sdk = 35)
public class OnlyFapHomeShelfTest {
    private static final class Fixture implements AutoCloseable {
        final ActivityController<Activity> host = Robolectric.buildActivity(Activity.class).setup();
        final OnlyFapHubView hub = new OnlyFapHubView(host.get(), new OnlyFapHubView.Listener() {
            @Override public void onOpenCreator(NativeContentItem creator) { }
            @Override public void onSearch() { }
            @Override public void onViewAllFavorites() { }
        });
        final ScrollView scroll = ReflectionHelpers.getField(hub, "scroll");

        Fixture() { this(true); }

        Fixture(boolean closeEarly) {
            host.get().setContentView(hub);
            if (closeEarly) hub.close();
            hub.clear();
        }

        RecyclerView rail(String shelf) {
            Object section = ReflectionHelpers.getField(hub, shelf);
            return ReflectionHelpers.getField(section, "rail");
        }
        void layout() {
            hub.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY));
            hub.layout(0, 0, 500, 640);
        }
        @Override public void close() { hub.close(); host.close(); }
    }

    private static List<NativeContentItem> creators(int first, int count) {
        List<NativeContentItem> result = new ArrayList<>();
        for (int i = first; i < first + count; i++) result.add(new NativeContentItem(
                NativeContentItem.KIND_CREATOR, "fixture" + i, "https://fapello.com/fixture" + i + "/",
                "", "", "", "", "", "fixture" + i));
        return result;
    }

    @Test public void cachedAndPartialRowsFilterOnlyConfirmedProfilesAndKeepSavedData() throws Exception {
        try (Fixture f = new Fixture(false)) {
            Activity app = f.host.get();
            List<NativeContentItem> rows = creators(10, 2);
            NativeContentItem missing = rows.get(0);
            CreatorCatalog.remember(app, rows);
            assertTrue(CreatorFavoriteStore.toggle(app, missing));
            String key = CreatorGallerySpec.from(missing).sessionKey;
            String task = new org.json.JSONObject().put("key", key).put("profile", missing.url)
                    .put("items", 12).toString();
            GalleryIndexWorker.preferences(app).edit().putString(key, task).apply();
            CreatorProfileAvailability.record(app, missing.url, CreatorProfileAvailability.Status.MISSING);
            f.hub.applyDiscovery(new OnlyFapDiscovery.Rows(rows, rows, rows, rows));
            f.hub.setPopular(new ArrayList<>(rows));
            for (String shelf : List.of("newShelf", "hotShelf", "popularShelf", "trendingShelf"))
                assertEquals(1, f.rail(shelf).getAdapter().getItemCount());
            assertTrue(CreatorFavoriteStore.contains(app, missing));
            assertEquals(task, GalleryIndexWorker.preferences(app).getString(key, ""));
            assertTrue(CreatorCatalog.all(app).stream().anyMatch(item -> item.url.equals(missing.url)));
            CreatorProfileAvailability.record(app, missing.url, CreatorProfileAvailability.Status.LOADED);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(2, f.rail("popularShelf").getAdapter().getItemCount());
        }
    }

    @Test public void metadataAppendAndFavoritePayloadKeepBoundArtworkAndHorizontalAnchor() {
        try (Fixture f = new Fixture()) {
            List<NativeContentItem> base = creators(0, 30);
            f.hub.setNewCreators(base);
            f.layout();
            RecyclerView rail = f.rail("newShelf");
            LinearLayoutManager lm = (LinearLayoutManager) rail.getLayoutManager();
            lm.scrollToPositionWithOffset(12, -12);
            f.layout();
            int first = lm.findFirstVisibleItemPosition();
            View tile = lm.findViewByPosition(first);
            assertNotNull(tile);
            int left = tile.getLeft();
            long identity = rail.getAdapter().getItemId(first);
            RecyclerView.ViewHolder holder = rail.getChildViewHolder(tile);
            android.widget.ImageView image = ReflectionHelpers.getField(holder, "image");
            ColorDrawable existing = new ColorDrawable(Color.CYAN);
            image.setImageDrawable(existing);

            int[] full = {0}, inserted = {0}, payload = {0};
            rail.getAdapter().registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
                @Override public void onChanged() { full[0]++; }
                @Override public void onItemRangeInserted(int start, int count) { inserted[0] += count; }
                @Override public void onItemRangeChanged(int start, int count, Object data) {
                    if (data != null) payload[0] += count;
                }
            });
            List<NativeContentItem> refreshed = creators(50, 4);
            refreshed.addAll(creators(0, 30)); // Metadata republishes all old creators as new objects.
            f.hub.setNewCreators(refreshed);
            f.layout();
            assertEquals(0, full[0]);
            assertEquals(4, inserted[0]);
            assertSame(tile, lm.findViewByPosition(lm.findFirstVisibleItemPosition()));
            assertEquals(identity, rail.getAdapter().getItemId(lm.findFirstVisibleItemPosition()));
            assertEquals(left, tile.getLeft());
            assertSame(existing, image.getDrawable());

            CreatorFavoriteStore.toggle(f.host.get(), base.get(first));
            ReflectionHelpers.callInstanceMethod(rail.getAdapter(), "refreshFavorites");
            f.layout();
            assertEquals(1, payload[0]);
            assertSame(existing, image.getDrawable());
        }
    }

    @Test public void asynchronousReplacementKeepsTheLatestShelfAndBoundArtwork() throws Exception {
        try (Fixture f = new Fixture(false)) {
            f.hub.setHot(creators(0, 24));
            f.layout();
            RecyclerView rail = f.rail("hotShelf");
            LinearLayoutManager layout = (LinearLayoutManager) rail.getLayoutManager();
            layout.scrollToPositionWithOffset(8, -11);
            f.layout();
            View anchored = layout.findViewByPosition(8);
            assertNotNull(anchored);
            int offset = anchored.getLeft();
            android.widget.ImageView image = ReflectionHelpers.getField(rail.getChildViewHolder(anchored), "image");
            ColorDrawable photo = new ColorDrawable(Color.BLUE);
            image.setImageDrawable(photo);
            ReflectionHelpers.setField(f.hub, "active", true);
            ReflectionHelpers.setField(f.hub, "favoritesLoading", true);
            f.hub.setHot(creators(0, 25));
            f.hub.setHot(creators(0, 28));
            assertEquals(24, rail.getAdapter().getItemCount());
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
            while (rail.getAdapter().getItemCount() != 28 && System.nanoTime() < deadline) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper();
                Thread.sleep(5);
            }
            f.layout();
            assertEquals(28, rail.getAdapter().getItemCount());
            assertSame(anchored, layout.findViewByPosition(8));
            assertEquals(offset, anchored.getLeft());
            assertSame(photo, image.getDrawable());
        }
    }

    @Test public void favoriteMetadataRefreshReusesCreatorCardAndDrawable() {
        try (Fixture f = new Fixture()) {
            List<NativeContentItem> base = creators(0, 3);
            List<CreatorCatalog.FavoriteGroup> groups = favoriteGroups(base);
            replaceFavorites(f.hub, groups);
            android.widget.LinearLayout rail = ReflectionHelpers.getField(f.hub, "favoritesRail");
            View card = rail.getChildAt(1);
            android.widget.ImageView image = ReflectionHelpers.getField(card.getTag(), "image");
            ColorDrawable existing = new ColorDrawable(Color.CYAN);
            image.setImageDrawable(existing);
            List<CreatorCatalog.FavoriteGroup> next = favoriteGroups(creators(0, 4));
            replaceFavorites(f.hub, next);
            assertSame(card, rail.getChildAt(1));
            assertSame(existing, image.getDrawable());
            assertSame(next.get(1), ReflectionHelpers.getField(card.getTag(), "group"));
        }
    }

    private static List<CreatorCatalog.FavoriteGroup> favoriteGroups(List<NativeContentItem> creators) {
        List<CreatorCatalog.FavoriteGroup> groups = new ArrayList<>();
        for (NativeContentItem creator : creators) {
            java.util.LinkedHashMap<String, NativeContentItem> members = new java.util.LinkedHashMap<>();
            members.put(creator.url, creator);
            groups.add(new CreatorCatalog.FavoriteGroup(creator, members,
                    java.util.Set.of(CreatorFavoriteStore.key(creator)), false));
        }
        return groups;
    }

    private static void replaceFavorites(OnlyFapHubView hub, List<CreatorCatalog.FavoriteGroup> groups) {
        ReflectionHelpers.callInstanceMethod(hub, "updateFavoriteCards",
                ReflectionHelpers.ClassParameter.from(List.class, groups),
                ReflectionHelpers.ClassParameter.from(List.class, java.util.Collections.emptyList()));
    }

    @Test public void allocatedDiscoveryPreservesTheVisibleHotShelfAndItsArtwork() {
        try (Fixture f = new Fixture()) {
            List<NativeContentItem> hot = creators(30, 30);
            f.hub.applyDiscovery(new OnlyFapDiscovery.Rows(List.of(), hot, creators(60, 18), List.of()));
            f.layout();
            RecyclerView rail = f.rail("hotShelf");
            View section = (View) rail.getParent();
            View body = (View) section.getParent();
            f.scroll.scrollTo(0, body.getTop() + section.getTop() + 12);
            int offset = section.getTop() - f.scroll.getScrollY();
            RecyclerView.ViewHolder holder = rail.findViewHolderForAdapterPosition(0);
            assertNotNull(holder);
            android.widget.ImageView image = ReflectionHelpers.getField(holder, "image");
            ColorDrawable photo = new ColorDrawable(Color.GREEN);
            image.setImageDrawable(photo);
            f.hub.applyDiscovery(new OnlyFapDiscovery.Rows(List.of(), hot, creators(60, 30), creators(100, 16)));
            f.hub.finishLoading();
            f.layout();
            assertEquals(16, f.rail("trendingShelf").getAdapter().getItemCount());
            assertEquals(offset, section.getTop() - f.scroll.getScrollY());
            assertSame(photo, image.getDrawable());
        }
    }

    @Test public void discoverArrivingAboveVisibleShelfPreservesPixelOffset() {
        try (Fixture f = new Fixture()) {
            f.hub.setNewCreators(creators(0, 18));
            f.hub.setHot(creators(40, 18));
            f.hub.setPopular(creators(60, 18));
            f.layout();
            View hot = (View) f.rail("hotShelf").getParent();
            View body = (View) hot.getParent();
            f.scroll.scrollTo(0, body.getTop() + hot.getTop() + 17);
            int before = body.getTop() + hot.getTop() - f.scroll.getScrollY();
            assertEquals(-17, before);
            f.hub.setTrending(creators(100, 24));
            f.hub.finishLoading();
            f.layout();
            assertEquals(View.VISIBLE, ((View) f.rail("trendingShelf").getParent()).getVisibility());
            assertEquals(before, body.getTop() + hot.getTop() - f.scroll.getScrollY());
        }
    }
}
