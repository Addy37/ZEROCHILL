package com.webapp.crazyshit;

import android.os.Bundle;
import android.os.Parcelable;
import android.view.View;

import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

/**
 * Album search keeps its scroll state while the same grid displays filtered results.
 * AndroidX's saved state shares the grid's mutable span lookup. Pinching the filtered
 * results can then put a five-column index into an otherwise two-column snapshot.
 * Keep an independent visible item and pixel offset, and let each grid assign its own spans.
 */
final class GalleryGridLayoutManager extends StaggeredGridLayoutManager {
    private static final String POSITION = "gallery_position";
    private static final String OFFSET = "gallery_offset";
    private final RecyclerView list;
    private Bundle pendingAnchor;

    GalleryGridLayoutManager(int columns) {
        this(columns, null);
    }

    GalleryGridLayoutManager(int columns, RecyclerView list) {
        super(columns, VERTICAL);
        this.list = list;
    }

    @Override public Parcelable onSaveInstanceState() {
        if (pendingAnchor != null) return new Bundle(pendingAnchor);
        int first = RecyclerView.NO_POSITION;
        for (int position : findFirstVisibleItemPositions(null)) {
            if (position >= 0 && (first == RecyclerView.NO_POSITION || position < first)) {
                first = position;
            }
        }
        Bundle state = new Bundle();
        View anchor = first == RecyclerView.NO_POSITION ? null : findViewByPosition(first);
        if (anchor != null) {
            state.putInt(POSITION, first);
            state.putInt(OFFSET, getDecoratedTop(anchor) - getPaddingTop());
        }
        return state;
    }

    @Override public void onRestoreInstanceState(Parcelable state) {
        pendingAnchor = null;
        if (!(state instanceof Bundle saved)) {
            // Older installs used AndroidX's original parcel.
            super.onRestoreInstanceState(state);
            return;
        }
        if (saved.getInt(POSITION, RecyclerView.NO_POSITION) < 0) return;
        pendingAnchor = new Bundle(saved);
        invalidateSpanAssignments();
    }

    @Override public void onScrollStateChanged(int state) {
        if (state == RecyclerView.SCROLL_STATE_DRAGGING) pendingAnchor = null;
        super.onScrollStateChanged(state);
    }

    @Override public void scrollToPosition(int position) {
        pendingAnchor = null;
        super.scrollToPosition(position);
    }

    @Override public void onLayoutChildren(RecyclerView.Recycler recycler, RecyclerView.State state) {
        // The adapter includes up to two rows of placeholders while a creator's
        // thumbnails publish. They cannot satisfy a restored scroll position.
        if (pendingAnchor == null || state.isPreLayout() || state.getItemCount() == 0
                || (list != null && list.getAdapter() instanceof BunkrGalleryAdapter adapter
                    && adapter.awaitingTile(pendingAnchor.getInt(POSITION)))) {
            super.onLayoutChildren(recycler, state);
            return;
        }
        int position = Math.min(pendingAnchor.getInt(POSITION), state.getItemCount() - 1);
        int offset = pendingAnchor.getInt(OFFSET);
        super.scrollToPositionWithOffset(position, offset);
        super.onLayoutChildren(recycler, state);
        View anchor = findViewByPosition(position);
        // The same adapter position can still be attached to the old, denser
        // search results. AndroidX positions relative to that old tile and can
        // lay out a whole screen without the requested item. Retry once with
        // the new spans so the saved position itself becomes the anchor.
        if (anchor == null) {
            super.scrollToPositionWithOffset(position, offset);
            super.onLayoutChildren(recycler, state);
            anchor = findViewByPosition(position);
        }
        // On a newly created grid AndroidX has no previous span lines and can place
        // the correct item at the padding edge. Scroll the remaining partial row.
        if (anchor != null) {
            int remaining = getDecoratedTop(anchor) - getPaddingTop() - offset;
            if (remaining != 0) {
                int consumed = super.scrollVerticallyBy(remaining, recycler, state);
                // The first batch containing the anchor can leave too few rows below it.
                // Retry on later batches until the offset fits or the album runs out.
                if (remaining > 0 && consumed < remaining && list != null
                        && list.getAdapter() instanceof BunkrGalleryAdapter adapter
                        && adapter.hasPendingThumbnails()) return;
            }
            ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.ONLYFAP,
                    ZeroChillDiagnostics.Event.GALLERY_ANCHOR_RESTORED, getSpanCount());
        }
        pendingAnchor = null;
    }
}
