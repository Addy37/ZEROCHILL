package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PreparedGalleryIntegrityTest {
    private final Context context = RuntimeEnvironment.getApplication();

    private NativeContentItem item(String id) {
        return new NativeContentItem(NativeContentItem.KIND_IMAGE, id,
                "https://fixture.invalid/" + id, "https://fixture.invalid/poster.jpg",
                "", "", "", "", "", 0, 2f);
    }

    private static void jpeg(File target) throws Exception {
        assertTrue(target.getParentFile().isDirectory() || target.getParentFile().mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(384, 192, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.RED);
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(target)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, stream));
        } finally { bitmap.recycle(); }
    }

    @Test public void rejectsTruncatedAndOversizedPreviewsWithoutChangingNames() throws Exception {
        NativeContentItem item = item("integrity");
        File file = PreparedGalleryThumbnails.file(context, item);
        jpeg(file);
        assertEquals(file, PreparedGalleryThumbnails.verified(context, item));

        byte[] bytes = Files.readAllBytes(file.toPath());
        Files.write(file.toPath(), java.util.Arrays.copyOf(bytes, bytes.length - 2));
        assertNotNull(PreparedGalleryThumbnails.cached(context, item));
        assertNull(PreparedGalleryThumbnails.verified(context, item));
        assertFalse(file.exists());

        Files.write(file.toPath(), new byte[8 * 1024 * 1024 + 1]);
        assertNull(PreparedGalleryThumbnails.verified(context, item));
        assertFalse(file.exists());
    }

    @Test public void removalKeepsSharedFilesAndFailsClosedForUnreadableIndexes() throws Exception {
        NativeContentItem item = item("shared");
        File preview = PreparedGalleryThumbnails.file(context, item);
        File landscape = PreparedGalleryThumbnails.landscapeFile(preview);
        jpeg(preview);
        jpeg(landscape);
        File directory = new File(context.getNoBackupFilesDir(), "prepared_gallery_indexes");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        byte[] snapshot = new JSONObject().put("items", new JSONArray().put(ContentItemCodec.encode(item)))
                .toString().getBytes(StandardCharsets.UTF_8);
        File first = new File(directory, "integrity-first.json");
        File second = new File(directory, "integrity-second.json");
        try {
            Files.write(first.toPath(), snapshot);
            Files.write(second.toPath(), snapshot);
            assertTrue(SmartCacheStorage.removeGallery(context, "integrity-first"));
            assertTrue(preview.exists());
            assertTrue(landscape.exists());

            Files.write(first.toPath(), "broken".getBytes(StandardCharsets.UTF_8));
            assertFalse(SmartCacheStorage.removeGallery(context, "integrity-second"));
            assertTrue(second.exists());
            assertTrue(preview.exists());
            Files.delete(first.toPath());
            assertTrue(SmartCacheStorage.removeGallery(context, "integrity-second"));
            assertFalse(preview.exists());
            assertFalse(landscape.exists());
        } finally {
            first.delete();
            second.delete();
            preview.delete();
            landscape.delete();
        }
    }

    @Test public void backupIndexStillProtectsSharedPreview() throws Exception {
        NativeContentItem item = item("backup-shared");
        File preview = PreparedGalleryThumbnails.file(context, item);
        jpeg(preview);
        File directory = new File(context.getNoBackupFilesDir(), "prepared_gallery_indexes");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        byte[] snapshot = new JSONObject().put("items", new JSONArray().put(ContentItemCodec.encode(item)))
                .toString().getBytes(StandardCharsets.UTF_8);
        File target = new File(directory, "integrity-target.json");
        File otherBackup = new File(directory, "integrity-other.json.bak");
        try {
            Files.write(target.toPath(), snapshot);
            Files.write(otherBackup.toPath(), snapshot);
            assertTrue(SmartCacheStorage.removeGallery(context, "integrity-target"));
            assertTrue(preview.exists());
        } finally {
            target.delete();
            otherBackup.delete();
            new File(directory, "integrity-other.json").delete();
            preview.delete();
        }
    }

    @Test public void rateLimitSurvivesInMemoryCooldownReset() {
        String host = "integrity-rate-limit.invalid";
        PreparedGalleryThumbnails.deferHost(context, host);
        try {
            java.util.Map<?, ?> memory = org.robolectric.util.ReflectionHelpers.getStaticField(
                    PreparedGalleryThumbnails.class, "COOLDOWNS");
            synchronized (memory) { memory.clear(); }
            assertTrue(PreparedGalleryThumbnails.hostCoolingDown(context, host));
        } finally {
            context.getSharedPreferences("prepared_gallery_host_cooldowns", Context.MODE_PRIVATE)
                    .edit().remove(host).commit();
        }
    }
}
