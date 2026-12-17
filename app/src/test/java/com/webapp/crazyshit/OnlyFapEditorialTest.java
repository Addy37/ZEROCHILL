package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;
import static org.robolectric.util.ReflectionHelpers.getField;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, qualifiers = "w411dp-h800dp-mdpi", sdk = 35)
public class OnlyFapEditorialTest {
    private static List<NativeContentItem> creators(int seed) {
        String[] names = {"Alexandra Rivera Monroe", "Luna", "June Summers", "Rosie", "Camille", "Nico"};
        List<NativeContentItem> items = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String handle = "artist" + (seed + i);
            items.add(new NativeContentItem(NativeContentItem.KIND_CREATOR, names[(i + seed) % names.length],
                    "https://fapello.com/" + handle + "/", "", "", "", "", "", handle));
        }
        return items;
    }

    private RecyclerView rail(OnlyFapHubView hub, String shelf) {
        return getField(getField(hub, shelf), "rail");
    }

    private void layout(View root, int width) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, 800);
    }

    @Test public void realHomeRailsPreviewAndSessionHistory() throws Exception {
        try (var host = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = host.get();
            activity.setTheme(R.style.Theme_CrazyShit);
            for (String label : List.of("Favorite Creators", "Discover", "New Creators", "Hot",
                    "Popular", "Recently Viewed"))
                ShowsWordmark.decode(activity.getResources(), OnlyFapShelfHeading.artwork(label));
            List<NativeContentItem> opened = new ArrayList<>();
            OnlyFapHubView hub = new OnlyFapHubView(activity, new OnlyFapHubView.Listener() {
                @Override public void onOpenCreator(NativeContentItem item) { opened.add(item); }
                @Override public void onSearch() {}
                @Override public void onViewAllFavorites() {}
            });
            activity.setContentView(hub);
            try {
                hub.clear();
                LinearLayout content = getField(hub, "content");
                ZeroChillPublicProfileUiTest.capture(hub, "onlyfap-waiting.png", 320, 820);
                hub.finishLoading();
                View retry = getField(hub, "loadingLabel");
                assertTrue(retry.isClickable());
                assertEquals(View.VISIBLE, retry.getVisibility());
                hub.clear();
                List<NativeContentItem> discover = creators(0);
                CreatorFavoriteStore.toggle(activity, discover.get(1));
                hub.applyDiscovery(new OnlyFapDiscovery.Rows(creators(20), creators(40), creators(60), discover));
                hub.finishLoading();
                assertEquals(View.GONE, retry.getVisibility());
                List<CreatorCatalog.FavoriteGroup> groups = new ArrayList<>();
                for (NativeContentItem item : discover.subList(1, 6)) {
                    LinkedHashMap<String, NativeContentItem> members = new LinkedHashMap<>();
                    members.put(item.url, item);
                    groups.add(new CreatorCatalog.FavoriteGroup(item, members, Set.of(CreatorFavoriteStore.key(item)), false));
                }
                ReflectionHelpers.callInstanceMethod(hub, "updateFavoriteCards", from(List.class, groups),
                        from(List.class, List.of()));
                ((View) getField(hub, "favoritesSection")).setVisibility(View.VISIBLE);
                ImageView hero = getField(hub, "heroImage");
                hero.setImageBitmap(ShowsPosterGalleryTest.artwork(3, true));
                ReflectionHelpers.callInstanceMethod(hub, "styleHeroArtwork");
                ReflectionHelpers.callInstanceMethod(hub, "bindHeroCopy", from(NativeContentItem.class,
                        new NativeContentItem(NativeContentItem.KIND_CREATOR, "Luna Rivera",
                                "https://fapello.com/artist1/", "", "", "", "",
                                "Bunkr + Fapello + OnlyHaven + WikiFeet X", "luna")));
                ((View) getField(hub, "heroAction")).setVisibility(View.VISIBLE);
                ((OnlyFapHeroIndicators) getField(hub, "heroDots")).show(1, 6, AppearanceTheme.accent(activity), false);
                layout(hub, 320);
                RecyclerView lead = rail(hub, "trendingShelf");
                RecyclerView recent = rail(hub, "recentShelf");
                assertEquals(0, recent.getAdapter().getItemCount());
                RecyclerView.ViewHolder first = lead.findViewHolderForAdapterPosition(0);
                ImageView preview = getField(first, "image");
                preview.setImageBitmap(ShowsPosterGalleryTest.artwork(2, true));
                assertTrue(first.itemView.performLongClick());
                Dialog dialog = ShadowDialog.getLatestDialog();
                assertTrue(dialog instanceof ShitTokShareSheet);
                assertTrue(opened.isEmpty());
                assertEquals(0, recent.getAdapter().getItemCount());
                LinearLayout actions = getField(dialog, "shareContent");
                LinearLayout card = (LinearLayout) actions.getChildAt(0);
                assertEquals(discover.get(0).title, ((TextView) card.getChildAt(1)).getText().toString());
                assertNotSame(preview.getDrawable(), ((ImageView) card.getChildAt(0)).getDrawable());
                ZeroChillPublicProfileUiTest.capture(actions, "onlyfap-actions.png", 296, 420);
                dialog.dismiss();
                first.itemView.performClick();
                first.itemView.performClick();
                assertSame(discover.get(0), opened.get(0));
                assertEquals(0, recent.getAdapter().getItemCount());
                hub.onOpenRequested();
                assertEquals(1, recent.getAdapter().getItemCount());
                assertSame(discover, hub.currentDiscovery().discover);
                LinearLayout favorites = getField(hub, "favoritesRail");
                String[] shelves = {"trendingShelf", "newShelf", "hotShelf", "popularShelf", "recentShelf"};
                for (int width : new int[]{320, 411}) {
                    layout(hub, width);
                    for (int i = 0; i < favorites.getChildCount(); i++) {
                        ImageView image = getField(favorites.getChildAt(i).getTag(), "image");
                        image.setImageBitmap(com.bumptech.glide.load.resource.bitmap.TransformationUtils.circleCrop(
                                com.bumptech.glide.Glide.get(activity).getBitmapPool(),
                                ShowsPosterGalleryTest.artwork(i, true), 80, 80));
                    }
                    int seed = 0;
                    for (String name : shelves) {
                        RecyclerView rail = rail(hub, name);
                        assertEquals(name.equals("newShelf") ? 2 : 1,
                                ((GridLayoutManager) rail.getLayoutManager()).getSpanCount());
                        assertTrue(rail.getChildCount() > 0);
                        for (int i = 0; i < rail.getChildCount(); i++) {
                            View item = rail.getChildAt(i);
                            assertEquals(216f / 148f, item.getHeight() / (float) item.getWidth(), .01f);
                            ImageView image = getField(rail.getChildViewHolder(item), "image");
                            image.setImageBitmap(ShowsPosterGalleryTest.artwork(seed++ % 6, true));
                        }
                    }
                    assertTrue(rail(hub, "hotShelf").getChildAt(0).getWidth() > lead.getChildAt(0).getWidth());
                    assertTrue(lead.getChildAt(0).getWidth() > rail(hub, "newShelf").getChildAt(0).getWidth());
                    ZeroChillPublicProfileUiTest.capture(content, "onlyfap-home-" + width + ".png", width, content.getHeight());
                }
                hub.onOpenCancelled();
                for (NativeContentItem creator : discover) {
                    ReflectionHelpers.callInstanceMethod(hub, "rememberVisit", from(NativeContentItem.class, creator));
                }
                hub.onOpenRequested();
                assertEquals(8, recent.getAdapter().getItemCount());
                List<NativeContentItem> items = getField(recent.getAdapter(), "items");
                assertSame(discover.get(11), items.get(0));
                hub.preparePreference(ContentPreference.MEN);
                assertEquals(0, recent.getAdapter().getItemCount());
            } finally {
                hub.close();
            }
        }
    }
}
