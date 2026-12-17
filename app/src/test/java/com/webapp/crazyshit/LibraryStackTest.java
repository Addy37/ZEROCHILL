package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h780dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LibraryStackTest {
    @Test public void coverAndPinRefreshWithoutChangingMembership() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        String first = MediaCollectionStore.create(host, "First");
        String id = MediaCollectionStore.create(host, "Second");
        for (int i = 0; i < 4; i++) {
            NativeContentItem item = OnlyFapVideoMetadata.basic("Test " + i, "https://fixture.invalid/v/" + i,
                    "https://fixture.invalid/" + i + ".jpg");
            MediaCollectionStore.assign(host, item, "", Collections.singleton(id));
        }
        SharedPreferences prefs = host.getSharedPreferences("watch_later", 0);
        String before = prefs.getString(MediaCollectionStore.KEY, "");
        FavoriteStore.Item pick = MediaCollectionStore.items(host, id).get(3);
        CustomCollectionsView view = new CustomCollectionsView(host);
        view.bind(MediaCollectionStore.previews(host));
        // Neither preview images nor order change when the already-first stack is pinned.
        MediaCollectionStore.setPinned(host, first, true);
        view.bind(MediaCollectionStore.previews(host));
        assertTrue(view.findViewWithTag("library-custom-collection-" + first)
                .getContentDescription().toString().startsWith("Pinned"));
        MediaCollectionStore.setPinned(host, first, false);
        assertTrue(MediaCollectionStore.setCover(host, id, pick));
        assertFalse(MediaCollectionStore.setCover(host, first, pick));
        MediaCollectionStore.setPinned(host, id, true);
        List<MediaCollectionStore.Preview> previews = MediaCollectionStore.previews(host);
        MediaCollectionStore.Preview front = previews.get(0);
        assertEquals(id, front.group.id);
        assertTrue(front.customCover);
        assertEquals(pick.content.imageUrl, front.images.get(0));
        assertEquals(3, front.images.size());
        assertEquals(before, prefs.getString(MediaCollectionStore.KEY, ""));
        view.bind(previews);
        View tile = view.findViewWithTag("library-custom-collection-" + id);
        assertTrue(tile.isLongClickable());
        assertTrue(tile.getContentDescription().toString().startsWith("Pinned"));
        tile.performClick();
        assertEquals(id, shadowOf(host).getNextStartedActivity().getStringExtra(FavoritesActivity.EXTRA_COLLECTION_ID));
        MediaCollectionStore.remove(host, id, pick.url);
        front = MediaCollectionStore.previews(host).get(0);
        assertFalse(front.customCover);
        assertFalse(front.images.contains(pick.content.imageUrl));
        assertEquals(3, front.images.size());
        MediaCollectionStore.delete(host, id);
        assertFalse(MediaCollectionStore.hasCover(host, id));
        assertFalse(MediaCollectionStore.pinned(host, id));
        assertEquals(4, FavoriteStore.mediaFavorites(host).size());
    }

    @Test public void pickingCoverDoesNotStartPlayback() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        String id = MediaCollectionStore.create(host, "Test");
        NativeContentItem item = OnlyFapVideoMetadata.basic("Sample", "https://fixture.invalid/video",
                "file:///fixture/cover.jpg");
        MediaCollectionStore.assign(host, item, "", Collections.singleton(id));
        Intent intent = new Intent(host, FavoritesActivity.class)
                .putExtra(FavoritesActivity.EXTRA_COLLECTION_ID, id)
                .putExtra(FavoritesActivity.EXTRA_PICK_COVER, true);
        try (var controller = Robolectric.buildActivity(FavoritesActivity.class, intent).setup()) {
            FavoritesActivity picker = controller.get();
            LinearLayout[] pages = ReflectionHelpers.getField(picker, "listContainers");
            View card = LibraryProfileTest.description(pages[FavoritesActivity.START_WATCH_LATER], "Use cover ");
            assertNotNull(card);
            card.performClick();
            assertTrue(picker.isFinishing());
            assertNull(shadowOf(picker).getNextStartedActivity());
            assertTrue(MediaCollectionStore.previews(host).get(0).customCover);
        }
    }

    private static java.util.Map<String, ?> collectionTiles(FavoritesActivity detail) {
        // Each filter rebuilds the collection's viewport loader and its own bindings.
        CollectionArtwork artwork = ReflectionHelpers.getField(detail, "collectionArtwork");
        return ReflectionHelpers.getField(artwork, "tiles");
    }

    @Test public void mixedDetailFiltersPhotosAndVideosWithoutChangingFavorites() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        AppearanceTheme.setAccent(host, AppearanceTheme.Accent.PURPLE);
        String id = MediaCollectionStore.create(host, "After Hours");
        String[] titles = {"Moonrise", "Night drive", "Sunset over the ridge", "City lights", "The coast"};
        for (int i = 0; i < titles.length; i++) {
            NativeContentItem item = new NativeContentItem(i % 2 == 1 ? NativeContentItem.KIND_IMAGE
                    : NativeContentItem.KIND_MEDIA, titles[i], "https://fixture.invalid/v/" + i,
                    "file:///fixture/cover" + i + ".jpg", "", "", "", "OnlyFap", "", 0L, i == 2 ? 1.78f : .7f);
            MediaCollectionStore.assign(host, item, "", Collections.singleton(id));
        }
        try (var controller = Robolectric.buildActivity(FavoritesActivity.class,
                FavoritesActivity.collection(host, id)).setup()) {
            FavoritesActivity detail = controller.get();
            View root = ((ViewGroup) detail.findViewById(android.R.id.content)).getChildAt(0);
            java.util.Map<String, ?> images = collectionTiles(detail);
            assertEquals(5, images.size());
            for (int i = 0; i < titles.length; i++) {
                ImageView image = ReflectionHelpers.getField(images.get("https://fixture.invalid/v/" + i), "image");
                com.bumptech.glide.Glide.with(image).clear(image);
                image.setImageBitmap(ShowsPosterGalleryTest.artwork(i, i != 2));
            }
            LinearLayout[] pages = ReflectionHelpers.getField(detail, "listContainers");
            View items = pages[FavoritesActivity.START_WATCH_LATER];
            items.animate().cancel();
            items.setTranslationY(0);
            ZeroChillPublicProfileUiTest.capture(root, "library-collection-detail.png", 360, 820);
            LibraryProfileTest.description(root, "Photos media").performClick();
            images = collectionTiles(detail);
            assertEquals(2, images.size());
            assertTrue(images.containsKey("https://fixture.invalid/v/1"));
            LibraryProfileTest.description(root, "Videos media").performClick();
            images = collectionTiles(detail);
            assertEquals(3, images.size());
            assertFalse(images.containsKey("https://fixture.invalid/v/1"));
            assertEquals(5, MediaCollectionStore.items(host, id).size());
        }
    }

    @Test public void singleAndMultipleStacksUseFullWidthAndReadableCaptions() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        AppearanceTheme.setAccent(host, AppearanceTheme.Accent.PURPLE);
        CustomCollectionsView view = new CustomCollectionsView(host);
        view.setBackgroundColor(Color.BLACK);
        view.setPadding(16, 8, 16, 0);
        List<MediaCollectionStore.Preview> previews = new ArrayList<>();
        for (String name : Arrays.asList("After Hours", "Weekend Picks", "Last summer in the city", "Road Trips")) {
            int i = previews.size();
            previews.add(new MediaCollectionStore.Preview(new MediaCollectionStore.Group("g" + i, name,
                    Collections.emptyList()), 12 - 3 * i, Arrays.asList("a", "b", "c"), i == 0, i == 0));
            if (i != 0 && i != 3) continue;
            view.bind(previews);
            for (int j = 0; j <= i; j++) {
                View tile = view.findViewWithTag("library-custom-collection-g" + j);
                ViewGroup art = tile.findViewWithTag("collection-artwork");
                assertEquals(3, art.getChildCount());
                for (int k = 0; k < art.getChildCount(); k++)
                    ((ImageView) art.getChildAt(k)).setImageBitmap(ShowsPosterGalleryTest.artwork((j + k) % 6, true));
            }
            ZeroChillPublicProfileUiTest.capture(view, i == 0 ? "library-collection-single.png"
                    : "library-collections.png", i == 0 ? 320 : 360, i == 0 ? 230 : 565);
            ViewGroup tile = view.findViewWithTag("library-custom-collection-g0");
            assertTrue(tile.getWidth() >= (i == 0 ? 288 : 150));
            assertTrue(tile.getChildAt(2).getBottom() <= tile.getHeight());
        }
    }
}
