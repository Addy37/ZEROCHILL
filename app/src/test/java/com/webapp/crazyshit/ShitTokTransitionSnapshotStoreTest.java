package com.webapp.crazyshit;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;
import android.graphics.Canvas;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public final class ShitTokTransitionSnapshotStoreTest {
    @Test public void fittedCategoryPixelsRemainBoundedInBothOrientations() {
        for (int width : new int[]{1080, 2400}) {
            int height = 3480 - width;
            android.graphics.Bitmap pixels = android.graphics.Bitmap.createBitmap(
                    160, 90, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Rect bounds = new android.graphics.Rect(0, 0, width, height);
            android.graphics.Rect fitted = new android.graphics.Rect(0, height / 4, width, 3 * height / 4);
            android.graphics.Bitmap frame = ShitTokTransitionSnapshotStore.fitCategoryFrame(
                    pixels, width, height, fitted, bounds);
            assertNotNull(frame);
            org.junit.Assert.assertTrue(pixels.isRecycled());
            org.junit.Assert.assertEquals(384, Math.max(frame.getWidth(), frame.getHeight()));
            org.junit.Assert.assertEquals(173, Math.min(frame.getWidth(), frame.getHeight()));
            frame.recycle();
        }
    }

    @Test
    public void failedChildDraw_keepsReturnAndGalleryHandoffFrames() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        View source = new View(activity) {
            @Override protected void onDraw(Canvas canvas) {
                throw new IllegalStateException("unavailable child frame");
            }
        };
        source.layout(0, 0, 300, 600);

        String token = ShitTokTransitionSnapshotStore.beginCapture(activity, source, null);
        assertNotNull(ShitTokTransitionSnapshotStore.snapshot(token));

        View preview = new View(activity);
        preview.layout(0, 0, 300, 600);
        ShitTokTransitionSnapshotStore.captureGalleryPreview(token, preview);
        assertNotNull(ShitTokTransitionSnapshotStore.galleryPreview(token));

        ShitTokTransitionSnapshotStore.remove(token);
        assertNull(ShitTokTransitionSnapshotStore.snapshot(token));
        assertNull(ShitTokTransitionSnapshotStore.galleryPreview(token));
    }
}
