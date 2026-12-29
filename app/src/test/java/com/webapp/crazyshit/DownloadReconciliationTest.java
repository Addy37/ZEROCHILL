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
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowEnvironment;
import org.robolectric.util.ReflectionHelpers;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static android.provider.DocumentsContract.Document.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, shadows = DownloadReconciliationTest.Manager.class)
public class DownloadReconciliationTest {
    private static final Uri TREE = Uri.parse("content://fixture.documents/tree/library");
    private static final Uri FILE = DocumentsContract.buildDocumentUriUsingTree(TREE, "clip");
    private Context app;
    private Folder folder;
    private VideoDownloadStore.Entry row;

    @Implements(DownloadManager.class)
    public static class Manager {
        static Cursor history;
        static int removals;
        static boolean denyRemoval;
        @Implementation protected Cursor query(DownloadManager.Query query) { return history; }
        @Implementation protected int remove(long... ids) {
            removals++;
            if (denyRemoval) throw new SecurityException("Download access revoked");
            return ids.length;
        }
    }

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        Manager.history = null;
        Manager.removals = 0;
        Manager.denyRemoval = false;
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

    @Test public void mediaStoreNeedsAMountedVolumeAndACompleteDownloadItemQuery() {
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, folder);
        Uri file = Uri.parse("content://media/external_primary/downloads/8");
        VideoDownloadStore.Entry media = new VideoDownloadStore.Entry(-19L, "Clip", row.pageUrl,
                "", row.mediaUrl, "video/mp4", 22L, DownloadManager.STATUS_SUCCESSFUL,
                300L, 300L, file.toString(), 0);
        save(media);
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED);
        assertFalse(VideoDownloadStore.reconcileCompleted(app, media));
        folder.present = false;
        folder.loading = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, media));
        folder.loading = false;
        folder.unavailable = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, media));
        folder.unavailable = false;
        assertFalse(DownloadDestination.definitelyMissing(app, "", Uri.parse("content://media/external/video/8")));
        assertFalse(DownloadDestination.definitelyMissing(app, "", Uri.parse("content://media/external/downloads")));
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_UNMOUNTED);
        assertFalse(VideoDownloadStore.reconcileCompleted(app, media));
        assertNotNull(VideoDownloadStore.entry(app, media.id));
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED);
        assertTrue(VideoDownloadStore.reconcileCompleted(app, media));
        assertNull(VideoDownloadStore.entry(app, media.id));
        assertNotNull(VideoDownloadStore.entry(app, row.id));
        assertEquals(0, folder.deletions);
    }

    @Test public void legacyDownloadFileNeedsReadableParentAndMountedStorage() throws Exception {
        java.io.File file = java.io.File.createTempFile("clip", ".mp4", app.getCacheDir());
        Uri uri = Uri.fromFile(file);
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED);
        assertFalse(DownloadDestination.definitelyMissing(app, "", uri));
        assertTrue(file.delete());
        assertTrue(DownloadDestination.definitelyMissing(app, "", uri));
        assertFalse(DownloadDestination.definitelyMissing(app, "", Uri.fromFile(new java.io.File(file, "gone"))));
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_UNMOUNTED);
        assertFalse(DownloadDestination.definitelyMissing(app, "", uri));
    }

    @Test public void providerErrorsAndUnknownFolderSizePreserveHistory() {
        folder.present = false;
        folder.denied = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        folder.denied = false;
        folder.unknown = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        folder.unknown = false;
        folder.error = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        assertNotNull(VideoDownloadStore.entry(app, row.id));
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
        // Unlike a query, DocumentsContract.deleteDocument uses the provider's
        // transport, which validates its declared authority before dispatching.
        android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
        info.authority = TREE.getAuthority();
        folder.attachInfo(app, info);
        folder.present = false;
        Uri different = DocumentsContract.buildDocumentUriUsingTree(
                Uri.parse("content://fixture.documents/tree/elsewhere"), "clip");
        assertFalse(DownloadDestination.definitelyMissing(app, TREE.toString(), different));
        assertFalse(DownloadDestination.deleteIfPresent(app, TREE.toString(), different));
        assertEquals(0, folder.deletions);
        folder.partial = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        assertFalse(DownloadDestination.deleteIfPresent(app, TREE.toString(), FILE));
        folder.partial = false;
        folder.denyDelete = true;
        assertFalse(DownloadDestination.deleteIfPresent(app, TREE.toString(), FILE));
        folder.denyDelete = false;
        assertTrue(DownloadDestination.deleteIfPresent(app, TREE.toString(), FILE));
        assertEquals(3, folder.deletions);
    }

    @Test public void missingExternalChildRequiresCompleteGrantedParentEvenWhenTreeValidationThrows() {
        Uri tree = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMovies");
        Uri file = DocumentsContract.buildDocumentUriUsingTree(tree, "primary:Movies/clip.mp4");
        ShadowContentResolver.registerProviderInternal(tree.getAuthority(), folder);
        app.getContentResolver().takePersistableUriPermission(tree, DownloadDestination.ACCESS);
        folder.file = file;
        folder.unresolved = true;
        assertFalse(DownloadDestination.definitelyMissing(app, tree.toString(), file));
        folder.present = false;
        folder.parentDenied = true;
        assertFalse(DownloadDestination.definitelyMissing(app, tree.toString(), file));
        folder.parentDenied = false;
        folder.parentLoading = true;
        assertFalse(DownloadDestination.definitelyMissing(app, tree.toString(), file));
        folder.parentLoading = false;
        folder.loading = true;
        assertFalse(DownloadDestination.definitelyMissing(app, tree.toString(), file));
        folder.loading = false;
        assertTrue(DownloadDestination.definitelyMissing(app, tree.toString(), file));
        folder.fileDenied = true;
        assertFalse(DownloadDestination.definitelyMissing(app, tree.toString(), file));
        folder.fileDenied = false;
        folder.file = DocumentsContract.buildDocumentUriUsingTree(tree, "primary:Elsewhere/clip.mp4");
        assertFalse(DownloadDestination.definitelyMissing(app, tree.toString(), folder.file));
        folder.file = FILE;
        assertFalse(DownloadDestination.definitelyMissing(app, TREE.toString(), FILE));
    }

    @Test public void childCursorThatStopsBeforeItsReportedCountIsNotAnEmptyDirectory() {
        folder.nullFileCursor = true;
        folder.skipChildren = true;
        assertFalse(VideoDownloadStore.reconcileCompleted(app, row));
        assertNotNull(VideoDownloadStore.entry(app, row.id));
    }

    private VideoDownloadStore.Entry systemRow(long id) {
        VideoDownloadStore.Entry pending = new VideoDownloadStore.Entry(id, "System", "page-" + id,
                "", "media-" + id, "video/mp4", 100L + id, DownloadManager.STATUS_PENDING,
                0L, -1L, "", 0);
        save(pending);
        return pending;
    }

    private static final String[] COLUMNS = {DownloadManager.COLUMN_ID, DownloadManager.COLUMN_STATUS,
            DownloadManager.COLUMN_LOCAL_URI};

    private MatrixCursor history(long id, int status, String local) {
        MatrixCursor cursor = new MatrixCursor(COLUMNS);
        cursor.addRow(new Object[]{id, status, local});
        Manager.history = cursor;
        return cursor;
    }

    @Test public void positiveIdMustStillPointToSameCompletedFileAfterLookup() throws Exception {
        java.io.File file = java.io.File.createTempFile("stale", ".mp4", app.getCacheDir());
        String local = Uri.fromFile(file).toString();
        assertTrue(file.delete());
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED);
        VideoDownloadStore.Entry observed = systemRow(19L).withState(DownloadManager.STATUS_SUCCESSFUL,
                300L, 300L, local, 0);
        assertFalse(VideoDownloadStore.reconcileCompleted(app, observed));
        history(19L, DownloadManager.STATUS_SUCCESSFUL, local + ".renamed");
        assertFalse(VideoDownloadStore.reconcileCompleted(app, observed));
        history(19L, DownloadManager.STATUS_RUNNING, local);
        assertFalse(VideoDownloadStore.reconcileCompleted(app, observed));
        history(20L, DownloadManager.STATUS_SUCCESSFUL, local);
        assertFalse(VideoDownloadStore.reconcileCompleted(app, observed));
        Bundle extras = new Bundle();
        extras.putBoolean(DocumentsContract.EXTRA_LOADING, true);
        history(19L, DownloadManager.STATUS_SUCCESSFUL, local).setExtras(extras);
        assertFalse(VideoDownloadStore.reconcileCompleted(app, observed));
        assertNotNull(VideoDownloadStore.entry(app, observed.id));
        history(19L, DownloadManager.STATUS_SUCCESSFUL, local);
        assertTrue(VideoDownloadStore.reconcileCompleted(app, observed));
        assertNull(VideoDownloadStore.entry(app, observed.id));
    }

    @Test public void interruptedSystemQueryPreservesEveryUnreadTransferExactlyOnce() {
        systemRow(19L);
        systemRow(20L);
        MatrixCursor cursor = new MatrixCursor(COLUMNS) {
            @Override public int getInt(int column) {
                if (getPosition() == 1) throw new IllegalStateException("cursor lost after id");
                return super.getInt(column);
            }
        };
        cursor.addRow(new Object[]{19L, DownloadManager.STATUS_RUNNING, ""});
        cursor.addRow(new Object[]{20L, DownloadManager.STATUS_RUNNING, ""});
        Manager.history = cursor;
        java.util.List<VideoDownloadStore.Entry> entries = VideoDownloadStore.entries(app);
        assertEquals(3, entries.size());
        assertEquals(20L, entries.get(0).id);
        assertEquals(DownloadManager.STATUS_PENDING, entries.get(0).status);
        assertEquals(19L, entries.get(1).id);
        assertEquals(DownloadManager.STATUS_RUNNING, entries.get(1).status);
        assertEquals(row.id, entries.get(2).id);
    }

    @Test public void cancellationCannotDeleteACompletedOrRenamedFileAndDenialKeepsTheRecord() {
        VideoDownloadStore.Entry waiting = systemRow(19L);
        String local = "file:///storage/emulated/0/Download/clip.mp4";
        VideoDownloadStore.Entry complete = waiting.withState(DownloadManager.STATUS_SUCCESSFUL, 30L, 30L, local, 0);
        history(19L, DownloadManager.STATUS_SUCCESSFUL, local);
        VideoDownloadStore.removeConfirmed(app, waiting);
        history(19L, DownloadManager.STATUS_SUCCESSFUL, local + ".renamed");
        VideoDownloadStore.removeConfirmed(app, complete);
        assertEquals(0, Manager.removals);
        Manager.denyRemoval = true;
        history(19L, DownloadManager.STATUS_SUCCESSFUL, local);
        VideoDownloadStore.removeConfirmed(app, complete);
        assertEquals(1, Manager.removals);
        assertNotNull(VideoDownloadStore.entry(app, 19L));
        Manager.denyRemoval = false;
        history(19L, DownloadManager.STATUS_SUCCESSFUL, local);
        VideoDownloadStore.removeConfirmed(app, complete);
        assertEquals(2, Manager.removals);
        assertNull(VideoDownloadStore.entry(app, 19L));
        VideoDownloadStore.removeConfirmed(app, row.withState(DownloadManager.STATUS_RUNNING, 100L, 300L, "", 0));
        assertNotNull(VideoDownloadStore.entry(app, row.id));
        assertEquals(0, folder.deletions);
    }

    @Test public void dockPollRetiringTheTokenCannotStrandACancelledFolderDownload() throws Exception {
        assertNull(cancelWhileDockPolls(DownloadManager.STATUS_PAUSED, false));
        assertNull(VideoDownloadStore.entry(app, row.id));
        assertEquals(0, folder.deletions);
    }

    @Test public void deniedRemovalBeforeTheWriterStartsLeavesTheRetainedDocumentResumable() {
        VideoDownloadStore.Entry pending = row.withState(DownloadManager.STATUS_PENDING, 72L, 300L, row.localUri, 0);
        save(pending);
        folder.denyDelete = true;
        VideoDownloadStore.removeConfirmed(app, pending);
        VideoDownloadStore.Entry saved = VideoDownloadStore.entry(app, row.id);
        assertEquals(DownloadManager.STATUS_PAUSED, saved.status);
        assertEquals(72L, saved.downloadedBytes);
        assertEquals(row.localUri, saved.localUri);
        assertEquals(row.destinationTree, saved.destinationTree);
    }

    @Test public void publicationWinningDockCancellationKeepsTheFileAndRecord() throws Exception {
        VideoDownloadStore.Entry saved = cancelWhileDockPolls(DownloadManager.STATUS_SUCCESSFUL, false);
        assertNotNull(saved);
        assertEquals(DownloadManager.STATUS_SUCCESSFUL, saved.status);
        assertEquals(row.localUri, saved.localUri);
        assertEquals(0, folder.deletions);
    }

    @Test public void revokedFolderDuringCancellationKeepsThePausedTransferAndItsDestination() throws Exception {
        VideoDownloadStore.Entry saved = cancelWhileDockPolls(DownloadManager.STATUS_PAUSED, true);
        assertNotNull(saved);
        assertEquals(DownloadManager.STATUS_PAUSED, saved.status);
        assertEquals(100L, saved.downloadedBytes);
        assertEquals(row.destinationTree, saved.destinationTree);
        assertEquals(row.localUri, saved.localUri);
        assertEquals(0, folder.deletions);
    }

    private VideoDownloadStore.Entry cancelWhileDockPolls(int terminalStatus, boolean revoke) throws Exception {
        save(row.withState(DownloadManager.STATUS_RUNNING, 100L, 300L, "", 0));
        DownloadIndicatorState.accepted(row.id);
        long token = DownloadIndicatorState.snapshot().get(row.id);
        Map<Long, AtomicBoolean> jobs = ReflectionHelpers.getStaticField(
                AcceleratedDownloadService.class, "CANCELLATIONS");
        Map<Long, Set<HttpURLConnection>> sockets = ReflectionHelpers.getStaticField(
                AcceleratedDownloadService.class, "CONNECTIONS");
        Set<Long> pauses = ReflectionHelpers.getStaticField(AcceleratedDownloadService.class, "PAUSES");
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicBoolean interruptedForPause = new AtomicBoolean();
        AtomicBoolean retired = new AtomicBoolean();
        HttpURLConnection socket = new HttpURLConnection(new URL("https://fixture.invalid")) {
            @Override public void connect() { fail("Fixture must stay offline"); }
            @Override public boolean usingProxy() { return false; }
            @Override public void disconnect() {
                // The writer reports its last state and the progress strip consumes
                // it before the cancellation worker gets to its final check.
                if (revoke) app.getContentResolver().releasePersistableUriPermission(TREE, DownloadDestination.ACCESS);
                boolean published = terminalStatus == DownloadManager.STATUS_SUCCESSFUL;
                VideoDownloadStore.updateCustom(app, row.id, terminalStatus,
                        published ? 300L : 100L, 300L, published || revoke ? row.localUri : "", published ? 0 : 2);
                if (!DownloadIndicatorState.active(row.id, terminalStatus))
                    retired.set(DownloadIndicatorState.finish(row.id, token));
                interruptedForPause.set(pauses.remove(row.id));
                jobs.remove(row.id);
            }
        };
        jobs.put(row.id, cancelled);
        sockets.put(row.id, Collections.singleton(socket));
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<VideoDownloadStore.Entry> atCompletion = new AtomicReference<>();
        try {
            VideoDownloadStore.cancelFromIndicatorAsync(app, row.id, token, () -> {
                atCompletion.set(VideoDownloadStore.entry(app, row.id));
                completed.countDown();
            });
            assertTrue(completed.await(3, TimeUnit.SECONDS));
            assertTrue(cancelled.get());
            assertTrue(retired.get());
            if (revoke) assertTrue("Keep staged parts until deletion is confirmed", interruptedForPause.get());
            return atCompletion.get();
        } finally {
            jobs.remove(row.id);
            sockets.remove(row.id);
            pauses.remove(row.id);
            DownloadIndicatorState.finish(row.id, token);
        }
    }

    @Test public void explicitMediaStoreRemovalChecksItemUriAndKeepsDenialDistinctFromAbsence() {
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, folder);
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED);
        Uri file = Uri.parse("content://media/external_primary/downloads/8");
        assertFalse(DownloadDestination.deleteIfPresent(app, "", Uri.parse("content://media/external/downloads")));
        assertFalse(DownloadDestination.deleteIfPresent(app, "", FILE));
        assertEquals(0, folder.deletions);
        folder.present = false;
        folder.denyDelete = true;
        assertFalse(DownloadDestination.deleteIfPresent(app, "", file));
        folder.denyDelete = false;
        assertTrue(DownloadDestination.deleteIfPresent(app, "", file));
        assertEquals(2, folder.deletions);
    }

    @Test public void missingMediaStoreRowCannotBePublishedAndDeniedCleanupRetainsItsUri() {
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, folder);
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED);
        Uri file = Uri.parse("content://media/external_primary/downloads/8");
        AcceleratedDownloadService service = org.robolectric.Robolectric.setupService(AcceleratedDownloadService.class);
        assertThrows(IllegalStateException.class, () ->
                ReflectionHelpers.callInstanceMethod(service, "publish", from(Uri.class, file)));
        folder.denyDelete = true;
        String retained = ReflectionHelpers.callInstanceMethod(service, "cleanupDestination",
                from(Uri.class, file), from(String.class, ""), from(String.class, ""));
        assertEquals(file.toString(), retained);
        assertEquals(1, folder.deletions);
    }

    @Test public void systemRowsArePrunedOnlyAfterAnAuthoritativeEmptyQuery() {
        systemRow(19L);
        assertEquals(2, VideoDownloadStore.entries(app).size());
        MatrixCursor cursor = new MatrixCursor(COLUMNS);
        Bundle extras = new Bundle();
        extras.putInt(android.content.ContentResolver.EXTRA_TOTAL_COUNT, 1);
        cursor.setExtras(extras);
        Manager.history = cursor;
        assertEquals(2, VideoDownloadStore.entries(app).size());
        assertNotNull(VideoDownloadStore.entry(app, 19L));
        Manager.history = new MatrixCursor(COLUMNS);
        assertEquals(1, VideoDownloadStore.entries(app).size());
        assertNull(VideoDownloadStore.entry(app, 19L));
    }

    @Test public void resolvedRetryCannotRestartAReplacedOrCompletedTransfer() {
        VideoDownloadStore.Entry paused = row.withState(DownloadManager.STATUS_PAUSED, 100L, 300L, row.localUri, 0);
        assertTrue(canRestart(paused, paused));
        assertFalse(canRestart(null, paused));
        assertFalse(canRestart(row, paused));
        assertFalse(canRestart(paused.withState(DownloadManager.STATUS_PAUSED, 0L, 300L,
                "content://fixture.documents/tree/library/document/replacement", 0), paused));
        VideoDownloadStore.Entry failed = systemRow(19L).withState(DownloadManager.STATUS_FAILED, 0L, 300L, "", 0);
        assertTrue(canRestart(failed, failed));
        assertFalse(canRestart(failed.withState(DownloadManager.STATUS_SUCCESSFUL, 300L, 300L, "", 0), failed));
    }

    private boolean canRestart(VideoDownloadStore.Entry current, VideoDownloadStore.Entry observed) {
        return ReflectionHelpers.callStaticMethod(VideoDownloadStore.class, "canRestart",
                from(VideoDownloadStore.Entry.class, current), from(VideoDownloadStore.Entry.class, observed));
    }

    private static final class Folder extends ContentProvider {
        Uri file = FILE;
        boolean present = true, nullFileCursor, loading, unavailable, partial, denied, error, unknown;
        boolean unresolved, fileDenied, parentDenied, parentLoading, skipChildren, denyDelete;
        int listings, deletions;
        @Override public boolean onCreate() { return true; }
        @Override public Bundle call(String method, String arg, Bundle extras) {
            if (!"android:deleteDocument".equals(method)) return super.call(method, arg, extras);
            deletions++;
            if (denyDelete) throw new SecurityException("Delete denied");
            if (!present) throw new IllegalArgumentException("Missing document");
            present = false;
            return Bundle.EMPTY;
        }
        @Override public Cursor query(Uri uri, String[] columns, String selection, String[] args, String order) {
            if (denied) throw new SecurityException("Access unavailable");
            if (unavailable) return null;
            MatrixCursor cursor;
            if (MediaStore.AUTHORITY.equals(uri.getAuthority())) {
                cursor = new MatrixCursor(columns);
                if (present) cursor.addRow(new Object[]{8});
                Bundle extras = new Bundle();
                extras.putBoolean(DocumentsContract.EXTRA_LOADING, loading);
                cursor.setExtras(extras);
            } else if (file.equals(uri)) {
                if (fileDenied) throw new SecurityException("Child denied");
                if (unresolved) throw new IllegalArgumentException("Could not resolve child");
                if (nullFileCursor) return null;
                cursor = new MatrixCursor(columns);
                if (present) cursor.addRow(new Object[]{DocumentsContract.getDocumentId(file)});
            } else if ("children".equals(uri.getLastPathSegment())) {
                listings++;
                cursor = skipChildren ? new MatrixCursor(columns) {
                    @Override public boolean onMove(int oldPosition, int newPosition) { return false; }
                } : new MatrixCursor(columns);
                if (present) cursor.addRow(new Object[]{DocumentsContract.getDocumentId(file)});
                Bundle extras = new Bundle();
                extras.putBoolean(DocumentsContract.EXTRA_LOADING, loading);
                if (partial) extras.putInt(android.content.ContentResolver.EXTRA_TOTAL_COUNT, 20);
                if (unknown) extras.putInt(android.content.ContentResolver.EXTRA_TOTAL_COUNT, -1);
                if (error) extras.putString(DocumentsContract.EXTRA_ERROR, "offline");
                cursor.setExtras(extras);
            } else {
                if (parentDenied) throw new SecurityException("Folder denied");
                cursor = new MatrixCursor(columns);
                cursor.addRow(new Object[]{MIME_TYPE_DIR, FLAG_DIR_SUPPORTS_CREATE});
                Bundle extras = new Bundle();
                extras.putBoolean(DocumentsContract.EXTRA_LOADING, parentLoading);
                cursor.setExtras(extras);
            }
            return cursor;
        }
        @Override public int delete(Uri uri, String where, String[] args) {
            deletions++;
            if (denyDelete) throw new SecurityException("Delete denied");
            return 0;
        }
        @Override public int update(Uri uri, ContentValues values, String where, String[] args) { return 0; }
        @Override public Uri insert(Uri uri, ContentValues values) { return null; }
        @Override public String getType(Uri uri) { return null; }
    }
}
