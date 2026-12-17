package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import java.io.File;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class GallerySnapshotTest {
    @Test public void earlyMediaOpensInViewerAndRepeatVisitReusesCursor() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String id = BunkrGallerySessionStore.createCreator("GalleryPreview123", "", "GalleryPreview123");
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Photo",
                "https://fapello.com/anna/2/", "", "", "", "", "");
        BunkrGallerySessionStore.appendPreview(id, Collections.singletonList(item));
        assertEquals(item.url, BunkrGallerySessionStore.snapshot(id).items.get(0).url);
        assertNull(BunkrGallerySessionStore.recentCreator("GalleryPreview123"));

        BunkrGallerySessionStore.recordCreatorBatch(context, id,
                Collections.singletonList(item), false,
                new JSONObject().put("query", "GalleryPreview123"));
        assertEquals(1, BunkrGallerySessionStore.snapshot(id).items.size());
        assertEquals(id, BunkrGallerySessionStore.recentCreator("gallerypreview123"));
    }

    @Test public void workerCheckpointKeepsProgressiveMediaWithItsCommittedCursor() throws Exception {
        Context context = new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public Context getApplicationContext() { return this; }

            @Override public File getNoBackupFilesDir() {
                return new File(super.getNoBackupFilesDir().getPath()) {
                    @Override public long getUsableSpace() { return 2 * SmartCacheStorage.RESERVE; }
                };
            }
        };
        String id = BunkrGallerySessionStore.createCreator("Anna", "", "Anna");
        NativeContentItem first = new NativeContentItem(NativeContentItem.KIND_IMAGE, "First",
                "https://fapello.com/anna/1/", "", "", "", "", "");
        NativeContentItem second = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Second",
                "https://fapello.com/anna/2/", "", "", "", "", "");
        JSONObject cursor = new JSONObject().put("query", "Anna").put("next", 2);
        BunkrGallerySessionStore.recordCreatorBatch(context, id, Collections.singletonList(first), false, cursor);
        BunkrGallerySessionStore.appendPreview(id, Collections.singletonList(second));

        assertEquals(2, BunkrGallerySessionStore.snapshot(id).items.size());
        assertTrue(BunkrGallerySessionStore.persistForIndex(context, id));
        JSONObject disk = ScreenSnapshotStore.read(context, id);
        assertEquals(1, disk.getJSONArray("items").length());
        assertEquals(2, disk.getJSONObject("cursor").getInt("next"));

        cursor.put("next", 3);
        BunkrGallerySessionStore.recordCreatorBatch(context, id, Collections.singletonList(second), true, cursor);
        assertTrue(BunkrGallerySessionStore.persistForIndex(context, id));
        disk = ScreenSnapshotStore.read(context, id);
        assertEquals(2, disk.getJSONArray("items").length());
        assertEquals(3, disk.getJSONObject("cursor").getInt("next"));
        assertTrue(disk.getBoolean("end"));
    }

    @Test public void foregroundUsesPageAlreadyAdvancedByPreparation() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String id = BunkrGallerySessionStore.createCreator("Anna", "", "Anna");
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Photo",
                "https://fapello.com/anna/1/", "", "", "", "", "");
        BunkrGallerySessionStore.recordCreatorBatch(context, id, Collections.singletonList(item), false,
                new JSONObject().put("query", "Anna").put("next", 2));

        BunkrCreatorGalleryRepository.Batch batch = new BunkrCreatorGalleryRepository().fetchNext(
                context, id, "", "", "Anna", null, null, null, null, 0, null);
        assertFalse(batch.endReached);
        assertEquals(1, BunkrGallerySessionStore.committedSnapshot(id).currentPage);
        assertEquals(item.url, BunkrGallerySessionStore.committedSnapshot(id).items.get(0).url);
    }

    @Test public void persistedCreatorSessionCanBeRecoveredByQuery() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String query = "HotCacheCreator987";
        String id = BunkrGallerySessionStore.createCreator(query, "", query);
        NativeContentItem item = new NativeContentItem(
                NativeContentItem.KIND_IMAGE,
                "Photo",
                "https://fapello.com/hot-cache-creator/1/",
                "",
                "",
                "",
                "",
                ""
        );
        JSONObject cursor = new JSONObject().put("query", query).put("next", 2);
        BunkrGallerySessionStore.recordCreatorBatch(
                context, id, Collections.singletonList(item), false, cursor);

        // Wait for the persistence transaction, not the warm in-memory session.
        awaitGalleryPersistence();
        JSONObject persisted = ScreenSnapshotStore.read(context, id);
        assertNotNull(persisted);
        assertTrue(persisted.has("cursor"));

        Map<?, ?> sessions =
                ReflectionHelpers.getStaticField(BunkrGallerySessionStore.class, "SESSIONS");
        sessions.clear();

        assertEquals(id, BunkrGallerySessionStore.recentCreatorId(context, query));
        BunkrGallerySessionStore.Snapshot restored =
                BunkrGallerySessionStore.restoreRecentCreator(context, query);
        assertNotNull(restored);
        assertEquals(1, restored.items.size());
        assertEquals(item.url, restored.items.get(0).url);
    }

    private static void awaitGalleryPersistence() throws Exception {
        java.util.concurrent.ExecutorService io = ReflectionHelpers.getStaticField(
                BunkrGallerySessionStore.class, "SNAPSHOT_IO");
        io.submit(() -> { }).get(15, TimeUnit.SECONDS);
    }

    @Test public void failedRecentWriteDoesNotPublishAnUnrestorableSession() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        File notDirectory = File.createTempFile("gallery-blocked", ".tmp", app.getCacheDir());
        Context context = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getCacheDir() { return notDirectory; }
        };
        String query = "UnwritableGalleryFixture";
        String id = BunkrGallerySessionStore.createCreator(query, "", query);
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Photo",
                "https://example.com/fixture.jpg", "", "", "", "");
        BunkrGallerySessionStore.recordCreatorBatch(context, id, Collections.singletonList(item),
                false, new JSONObject().put("query", query).put("next", 2));
        awaitGalleryPersistence();
        Map<?, ?> sessions = ReflectionHelpers.getStaticField(BunkrGallerySessionStore.class, "SESSIONS");
        sessions.clear();
        assertNull(BunkrGallerySessionStore.recentCreatorId(context, query));
        assertNull(ScreenSnapshotStore.read(context, id));
        notDirectory.delete();
    }

    @Test public void mediaAndCursorRecoverTogetherWithoutAnActivityCallback() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String id = BunkrGallerySessionStore.createCreator("Anna", "https://fapello.com/anna/", "Anna");
        BunkrGallerySessionStore.persist(context, id);
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Photo",
                "https://fapello.com/anna/1/", "", "", "", "", "");
        JSONObject cursor = new JSONObject().put("query", "Anna").put("next", 2);
        BunkrGallerySessionStore.recordCreatorBatch(context, id, Collections.singletonList(item), false, cursor);
        // A lifecycle save after the worker result must preserve the same paired state.
        BunkrGallerySessionStore.persist(context, id);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        JSONObject disk;
        do {
            disk = ScreenSnapshotStore.read(context, id);
            if (disk != null && disk.has("cursor")) break;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        assertNotNull(disk);
        assertEquals(2, disk.getJSONObject("cursor").getInt("next"));
        assertEquals(1, disk.getJSONArray("items").length());
        Map<?, ?> sessions = ReflectionHelpers.getStaticField(BunkrGallerySessionStore.class, "SESSIONS");
        sessions.clear();
        BunkrGallerySessionStore.Snapshot restored = BunkrGallerySessionStore.restore(context, id);
        assertNotNull(restored);
        assertEquals(item.url, restored.items.get(0).url);
        assertEquals(2, new JSONObject(restored.cursor).getInt("next"));
        assertEquals(1, restored.currentPage);
    }
}
