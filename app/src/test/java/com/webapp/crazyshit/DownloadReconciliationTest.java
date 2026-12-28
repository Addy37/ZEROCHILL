package com.webapp.crazyshit;

import android.app.Application;
import android.app.DownloadManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.util.ReflectionHelpers;

import static android.provider.DocumentsContract.Document.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class DownloadReconciliationTest {
    private static final Uri TREE = Uri.parse("content://fixture.documents/tree/library");
    private static final Uri FILE = DocumentsContract.buildDocumentUriUsingTree(TREE, "clip");
    private Context app;
    private Folder folder;
    private VideoDownloadStore.Entry row;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        folder = new Folder();
        ShadowContentResolver.registerProviderInternal(TREE.getAuthority(), folder);
        app.getContentResolver().takePersistableUriPermission(TREE, DownloadDestination.ACCESS);
        row = new VideoDownloadStore.Entry(-12L, "Clip", "https://fixture.invalid/page",
                "", "https://fixture.invalid/video.mp4", "video/mp4", 10L,
                DownloadManager.STATUS_SUCCESSFUL, 300L, 300L, FILE.toString(), 0, null, TREE.toString());
        save(row);
    }

    private void save(VideoDownloadStore.Entry value) {
        ReflectionHelpers.callStaticMethod(VideoDownloadStore.class, "saveMetadata",
                from(Context.class, app), from(VideoDownloadStore.Entry.class, value));
    }

    @Test public void externalDeletionReleasesDuplicateWithoutDeletingAnything() {
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        assertEquals(0, folder.listings);
        folder.present = false;
        assertTrue(VideoDownloadStore.reconcileCompleted(app, row));
        assertNull(VideoDownloadStore.entry(app, row.id));
        assertNull(ReflectionHelpers.callStaticMethod(VideoDownloadStore.class, "findExisting",
                from(Context.class, app), from(String.class, row.pageUrl), from(String.class, row.mediaUrl)));
        assertEquals(0, folder.deletions);
    }

    @Test public void nullDocumentCursorNeedsACompleteParentListing() {
        folder.nullFileCursor = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        folder.present = false;
        folder.loading = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        folder.loading = false;
        folder.unavailable = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        assertNotNull(VideoDownloadStore.entry(app, row.id));
        folder.unavailable = false;
        assertTrue(VideoDownloadStore.reconcileCompleted(app, row));
    }

    @Test public void missingGrantPreservesRowButExplicitForgetNeedsNoStorageAccess() {
        folder.present = false;
        app.getContentResolver().releasePersistableUriPermission(TREE, DownloadDestination.ACCESS);
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        assertNotNull(VideoDownloadStore.entry(app, row.id));
        assertTrue(VideoDownloadStore.forgetCompleted(app, row));
        assertNull(VideoDownloadStore.entry(app, row.id));
        assertEquals(0, folder.deletions);
    }

    @Test public void partialAndReplacedTransfersCannotBeDiscardedByStaleResults() {
        folder.present = false;
        for (int status : new int[]{DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING,
                DownloadManager.STATUS_PAUSED, DownloadManager.STATUS_FAILED}) {
            VideoDownloadStore.Entry active = row.withState(status, 100L, 300L, row.localUri, 0);
            save(active);
            assertFalse(VideoDownloadStore.reconcileCompleted(app, active));
            assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
            assertEquals(status, VideoDownloadStore.entry(app, row.id).status);
        }
        save(row.withState(DownloadManager.STATUS_SUCCESSFUL, 300L, 300L,
                DocumentsContract.buildDocumentUriUsingTree(TREE, "replacement").toString(), 0));
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        assertNotNull(VideoDownloadStore.entry(app, row.id));
    }

    @Test public void unrelatedTreeAndPartialCursorAreNotEvidenceOfRemoval() {
        folder.present = false;
        Uri different = DocumentsContract.buildDocumentUriUsingTree(
                Uri.parse("content://fixture.documents/tree/elsewhere"), "clip");
        assertFalse(DownloadDestination.definitelyMissing(app, TREE.toString(), different));
        folder.partial = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        folder.partial = false;
        assertTrue(DownloadDestination.deleteIfPresent(app, TREE.toString(), FILE));
    }

    private static final class Folder extends ContentProvider {
        boolean present = true, nullFileCursor, loading, unavailable, partial;
        int listings, deletions;
        @Override public boolean onCreate() { return true; }
        @Override public Cursor query(Uri uri, String[] columns, String selection, String[] args, String order) {
            if (unavailable) return null;
            MatrixCursor cursor = new MatrixCursor(columns);
            if (FILE.equals(uri)) {
                if (nullFileCursor) return null;
                if (present) cursor.addRow(new Object[]{"clip"});
            } else if ("children".equals(uri.getLastPathSegment())) {
                listings++;
                if (present) cursor.addRow(new Object[]{"clip"});
                Bundle extras = new Bundle();
                extras.putBoolean(DocumentsContract.EXTRA_LOADING, loading);
                if (partial) extras.putInt(android.content.ContentResolver.EXTRA_TOTAL_COUNT, 20);
                cursor.setExtras(extras);
            } else {
                cursor.addRow(new Object[]{MIME_TYPE_DIR, FLAG_DIR_SUPPORTS_CREATE});
            }
            return cursor;
        }
        @Override public int delete(Uri uri, String where, String[] args) { deletions++; return 0; }
        @Override public int update(Uri uri, ContentValues values, String where, String[] args) { return 0; }
        @Override public Uri insert(Uri uri, ContentValues values) { return null; }
        @Override public String getType(Uri uri) { return null; }
    }
}
