package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.AssetManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Looper;
import android.widget.ImageView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class EmbeddedBrowseArtworkTest {
    @Test public void coldLoadRunsOffMainAndOnlyCompletesTheCurrentImageBinding() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Thread caller = Thread.currentThread();
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AssetManager assets = activity.getAssets();
        Context workerContext = new ContextWrapper(activity.getApplicationContext()) {
            @Override public AssetManager getAssets() {
                if (Thread.currentThread() == caller) throw new AssertionError("Main-thread artwork read");
                reading.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Artwork read never released");
                } catch (InterruptedException error) {
                    throw new AssertionError(error);
                }
                return assets;
            }
        };
        ImageView image = new ImageView(new ContextWrapper(activity) {
            @Override public Context getApplicationContext() { return workerContext; }
        });
        AtomicInteger binds = new AtomicInteger();
        try {
            assertTrue(EmbeddedBrowseArtwork.deferUntilLoaded(image, new ColorDrawable(Color.BLACK),
                    () -> binds.addAndGet(100)));
            assertTrue(reading.await(5, TimeUnit.SECONDS));
            assertTrue(EmbeddedBrowseArtwork.deferUntilLoaded(image, new ColorDrawable(Color.BLACK), () -> {
                assertSame(caller, Thread.currentThread());
                binds.incrementAndGet();
            }));
        } finally {
            release.countDown();
        }

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (binds.get() == 0 && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (binds.get() == 0) Thread.sleep(5L);
        }
        assertEquals(1, binds.get());
        assertNotNull(EmbeddedBrowseArtwork.get("https://crazyshit.com/category/crazyshit-productions/?ref=test"));
        assertSame(EmbeddedBrowseArtwork.get("https://crazyshit.com/category/crazyshit-productions"),
                EmbeddedBrowseArtwork.get("https://www.crazyshit.com/category/crazyshit-productions/?ref=test#top"));
        assertNull(EmbeddedBrowseArtwork.get("https://www.crazyshit.com.example.org/category/crazyshit-productions/"));
        assertNull(EmbeddedBrowseArtwork.get("https://example.invalid/unknown"));
        assertFalse(EmbeddedBrowseArtwork.deferUntilLoaded(image, new ColorDrawable(Color.BLACK), binds::incrementAndGet));
    }
}
