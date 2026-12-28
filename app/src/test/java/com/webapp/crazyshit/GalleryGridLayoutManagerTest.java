package com.webapp.crazyshit;

import android.app.Application;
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

import java.util.Arrays;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class GalleryGridLayoutManagerTest {
    private static final class Tiles extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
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
        list.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(408, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 400, 408);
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
}
