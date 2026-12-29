package com.webapp.crazyshit;

import android.app.Application;
import android.graphics.Bitmap;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;

import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class GalleryGridLayoutManagerTest {
    private static final int WIDTH = 400;

    private static class Tiles extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        int count;
        Tiles(int count) { this.count = count; }
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            View tile = new View(parent.getContext());
            tile.setLayoutParams(new StaggeredGridLayoutManager.LayoutParams(-1, 100));
            return new RecyclerView.ViewHolder(tile) {};
        }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {}
        @Override public int getItemCount() { return count; }
    }

    private RecyclerView list(GalleryGridLayoutManager grid, Tiles tiles) {
        RecyclerView list = new RecyclerView(RuntimeEnvironment.getApplication());
        list.setItemAnimator(null);
        list.setPadding(0, 8, 0, 0);
        list.setLayoutManager(grid);
        list.setAdapter(tiles);
        return list;
    }

    private void layout(RecyclerView list) {
        layout(list, 408);
    }

    private void layout(RecyclerView list, int height) {
        list.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, WIDTH, height);
        int spanCount = ((StaggeredGridLayoutManager) list.getLayoutManager()).getSpanCount();
        for (int i = 0; i < list.getChildCount(); ++i) {
            int span = ((StaggeredGridLayoutManager.LayoutParams)
                    list.getChildAt(i).getLayoutParams()).getSpanIndex();
            assertTrue(span >= 0 && span < spanCount);
        }
    }

    @Test public void searchAndRepeatedPinchesDoNotRestoreStaleColumnAssignments() {
        GalleryGridLayoutManager grid = new GalleryGridLayoutManager(2);
        Tiles tiles = new Tiles(250);
        RecyclerView list = list(grid, tiles);
        layout(list);
        list.scrollBy(0, 1_023);
        int first = Arrays.stream(grid.findFirstVisibleItemPositions(null)).min().getAsInt();
        int top = grid.findViewByPosition(first).getTop();
        assertTrue(first > 0);
        Parcelable saved = grid.onSaveInstanceState();
        tiles.count = 45;
        tiles.notifyDataSetChanged();
        grid.scrollToPositionWithOffset(0, 0);
        for (int columns : new int[]{5, 3, 7, 2}) {
            grid.setSpanCount(columns);
            layout(list);
        }
        tiles.count = 250;
        tiles.notifyDataSetChanged();
        grid.onRestoreInstanceState(saved);
        layout(list);
        assertNotNull(grid.findViewByPosition(first));
        assertEquals(top, grid.findViewByPosition(first).getTop());
    }

    @Test public void restoreAfterSearchDoesNotReuseAnAttachedTileFromTheDenserGrid() {
        GalleryGridLayoutManager grid = new GalleryGridLayoutManager(2);
        Tiles tiles = new Tiles(100) {
            @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                int width = WIDTH / grid.getSpanCount();
                holder.itemView.getLayoutParams().height = width * (1 + position % 3) / 2;
            }
        };
        RecyclerView list = list(grid, tiles);
        layout(list, 808);
        grid.scrollToPositionWithOffset(18, -39);
        layout(list, 808);
        int first = Arrays.stream(grid.findFirstVisibleItemPositions(null)).min().getAsInt();
        int top = grid.getDecoratedTop(grid.findViewByPosition(first));
        assertEquals(18, first);
        assertEquals(-39, top - list.getPaddingTop());
        Parcelable saved = grid.onSaveInstanceState();

        tiles.count = 45;
        tiles.notifyDataSetChanged();
        list.scrollToPosition(0);
        grid.setSpanCount(5);
        layout(list, 808);
        assertNotNull(grid.findViewByPosition(first));
        assertNotEquals(top, grid.getDecoratedTop(grid.findViewByPosition(first)));

        // Restore before another layout can detach the search result at the saved position.
        grid.setSpanCount(2);
        tiles.count = 100;
        tiles.notifyDataSetChanged();
        grid.onRestoreInstanceState(saved);
        layout(list, 808);
        assertNotNull(grid.findViewByPosition(first));
        assertEquals(top, grid.getDecoratedTop(grid.findViewByPosition(first)));
    }

    @Test public void restoreIntoNarrowerGridWaitsForItemsAcrossRecreation() {
        GalleryGridLayoutManager wide = new GalleryGridLayoutManager(7);
        RecyclerView original = list(wide, new Tiles(300));
        layout(original);
        original.scrollBy(0, 819);
        int first = Arrays.stream(wide.findFirstVisibleItemPositions(null)).min().getAsInt();
        int top = wide.findViewByPosition(first).getTop();
        GalleryGridLayoutManager empty = new GalleryGridLayoutManager(3);
        RecyclerView loading = list(empty, new Tiles(0));
        empty.onRestoreInstanceState(wide.onSaveInstanceState());
        layout(loading);
        GalleryGridLayoutManager narrow = new GalleryGridLayoutManager(5);
        RecyclerView restored = list(narrow, new Tiles(300));
        narrow.onRestoreInstanceState(empty.onSaveInstanceState());
        narrow.setSpanCount(2);
        layout(restored);
        assertNotNull(narrow.findViewByPosition(first));
        assertEquals(top, narrow.findViewByPosition(first).getTop());
    }

    @Test public void creatorRestoreWaitsForMediaAndYieldsToANewScroll() {
        Application context = RuntimeEnvironment.getApplication();
        RecyclerView list = new RecyclerView(context);
        list.setItemAnimator(null);
        list.setPadding(0, 8, 0, 0);
        BunkrGalleryAdapter adapter = new BunkrGalleryAdapter(context, new BunkrGalleryAdapter.Listener() {
            @Override public void onOpen(int position, NativeContentItem item, View anchor) {}
            @Override public void onLongPress(NativeContentItem item, View anchor) {}
        });
        GalleryThumbnailPipeline pipeline = new GalleryThumbnailPipeline(context);
        adapter.setThumbnailPipeline(pipeline);
        adapter.setBatchActive(false);
        adapter.setPreviewsActive(false);
        ArrayList<NativeContentItem> photos = new ArrayList<>();
        HashMap<String, Bitmap> artwork = new HashMap<>();
        Bitmap image = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        for (int i = 0; i < 80; i++) {
            String url = "https://media.cum.st/restore-tile-" + i + ".jpg";
            photos.add(new NativeContentItem(NativeContentItem.KIND_IMAGE, "photo", url,
                    "", "", "https://cum.st/creators/test/example", ""));
            artwork.put(url, image);
        }
        adapter.setHandoffArtwork(artwork);
        list.setAdapter(adapter);
        GalleryGridLayoutManager grid = new GalleryGridLayoutManager(2, list);
        list.setLayoutManager(grid);
        try {
            adapter.replace(photos, false);
            layout(list);
            list.scrollBy(0, 3_247);
            int position = Arrays.stream(grid.findFirstVisibleItemPositions(null)).min().getAsInt();
            assertTrue(position > 4);
            int top = grid.findViewByPosition(position).getTop();
            Parcelable saved = grid.onSaveInstanceState();

            adapter.setBatchEnabled(true);
            adapter.replace(photos, false);
            assertEquals(4, adapter.getItemCount());
            GalleryGridLayoutManager recreated = new GalleryGridLayoutManager(2, list);
            list.setLayoutManager(recreated);
            recreated.onRestoreInstanceState(saved);
            layout(list);
            // Favorite ordering can adjust the provisional rows during restoration.
            recreated.scrollToPositionWithOffset(0, 0);
            layout(list, 808);
            // The anchor is now ready, but two rows of placeholders cannot fill the taller screen.
            publish(adapter, photos, 0, position + 1);
            layout(list, 808);
            assertTrue(recreated.findViewByPosition(position).getTop() > top);
            publish(adapter, photos, position + 1, photos.size());
            layout(list, 808);
            assertNotNull(recreated.findViewByPosition(position));
            assertEquals(top, recreated.findViewByPosition(position).getTop());

            // If the album really ends there, finish at the last row and forget the saved offset.
            adapter.replace(photos.subList(0, position + 1), false);
            recreated.onRestoreInstanceState(saved);
            publish(adapter, photos, 0, position + 1);
            layout(list, 808);
            assertFalse(adapter.hasPendingThumbnails());
            assertFalse(list.canScrollVertically(1));
            int endTop = recreated.findViewByPosition(position).getTop();
            assertTrue(endTop > top);
            adapter.append(photos.subList(position + 1, photos.size()), false);
            publish(adapter, photos, position + 1, photos.size());
            layout(list, 808);
            assertEquals(endTop, recreated.findViewByPosition(position).getTop());

            adapter.replace(photos, false);
            recreated.onRestoreInstanceState(saved);
            layout(list);
            list.scrollToPosition(0);
            adapter.setBatchEnabled(false);
            adapter.replace(photos, false);
            layout(list);
            assertNotNull(recreated.findViewByPosition(0));
        } finally {
            list.setAdapter(null);
            pipeline.close();
        }
    }

    private static void publish(BunkrGalleryAdapter adapter, ArrayList<NativeContentItem> photos,
            int from, int end) {
        Map<String, GalleryThumbnailPipeline.Result> results =
                ReflectionHelpers.getField(adapter, "batchResults");
        for (int i = from; i < end; i++) {
            results.put(photos.get(i).url,
                    new GalleryThumbnailPipeline.Result(GalleryThumbnailPipeline.State.READY, null, ""));
        }
        ReflectionHelpers.callInstanceMethod(adapter, "publishPreparedBatch");
    }
}
