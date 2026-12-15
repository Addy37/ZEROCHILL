package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class OnlyFapHomeArtworkQueueTest {
    @Test public void reversalReplacesQueuedWorkAndKeepsInFlightRequest() {
        var host = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = host.get();
        OnlyFapArtworkQueue queue = new OnlyFapArtworkQueue(Glide.with(activity));
        List<String> starts = new ArrayList<>();
        try {
            OnlyFapArtworkQueue.Artwork first = task(activity, starts, "first");
            queue.prioritize(List.of(first, task(activity, starts, "obsolete")), 1);
            assertEquals(List.of("first"), starts);
            queue.prioritize(List.of(first, task(activity, starts, "reverse")), 1);
            assertEquals(List.of("first"), starts);
            ShadowLooper.idleMainLooper(50L, TimeUnit.MILLISECONDS);
            assertEquals(List.of("first", "reverse"), starts);
        } finally {
            queue.clear();
            host.close();
        }
    }

    private OnlyFapArtworkQueue.Artwork task(Activity activity, List<String> starts, String key) {
        return new OnlyFapArtworkQueue.Artwork(key, () -> {
            starts.add(key);
            return Glide.with(activity).load((String) null);
        });
    }
}
