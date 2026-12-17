package com.webapp.crazyshit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import android.app.Activity;
import android.app.Application;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.widget.ImageView;
import com.bumptech.glide.request.target.DrawableImageViewTarget;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SharedArtworkRevealTest {
    @Test public void transitionKeepsRealDrawableAndExpiresWithoutDrawCallbacks() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ImageView view = new ImageView(activity);
        activity.setContentView(view);
        view.layout(0, 0, 200, 200);
        ColorDrawable photo = new ColorDrawable(Color.RED);
        assertTrue(SharedArtworkReveal.transition("test", "one", false)
                .transition(photo, new DrawableImageViewTarget(view)));
        assertSame(photo, view.getDrawable());
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertSame(photo, view.getDrawable());
        assertFalse(SharedArtworkReveal.pending(view));
    }

    @Test public void recyclingCannotRestorePreviousDrawableOrLeaveMask() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ImageView view = new ImageView(activity);
        activity.setContentView(view);
        view.layout(0, 0, 200, 200);
        ColorDrawable first = new ColorDrawable(Color.RED);
        ColorDrawable second = new ColorDrawable(Color.BLUE);
        view.setImageDrawable(first);
        SharedArtworkReveal.start(view, first, "first", false);
        ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS);
        view.setImageDrawable(second);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertSame(second, view.getDrawable());
        assertFalse(SharedArtworkReveal.pending(view));
    }

    @Test public void onlyFapHomeRevealsRemoteArtworkWhileItsRailSettlesAndSkipsCachedArtwork() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        androidx.recyclerview.widget.RecyclerView rail = new androidx.recyclerview.widget.RecyclerView(activity);
        rail.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(
                activity, androidx.recyclerview.widget.RecyclerView.HORIZONTAL, false));
        ImageView image = new ImageView(activity) {
            @Override public int getWindowVisibility() { return android.view.View.VISIBLE; }
        };
        image.setLayoutParams(new androidx.recyclerview.widget.RecyclerView.LayoutParams(160, 240));
        rail.setAdapter(new androidx.recyclerview.widget.RecyclerView.Adapter<androidx.recyclerview.widget.RecyclerView.ViewHolder>() {
            @Override public androidx.recyclerview.widget.RecyclerView.ViewHolder onCreateViewHolder(
                    android.view.ViewGroup parent, int type) {
                return new androidx.recyclerview.widget.RecyclerView.ViewHolder(image) { };
            }
            @Override public void onBindViewHolder(androidx.recyclerview.widget.RecyclerView.ViewHolder holder, int position) { }
            @Override public int getItemCount() { return 1; }
        });
        activity.setContentView(rail);
        android.view.View decor = activity.getWindow().getDecorView();
        decor.measure(android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 400, 600);
        assertTrue("The test portrait needs a visible window", image.getGlobalVisibleRect(new android.graphics.Rect()));
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(rail, "setScrollState",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class,
                        androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_SETTLING));
        ColorDrawable photo = new ColorDrawable(Color.RED);
        var target = new DrawableImageViewTarget(image);
        assertTrue(SharedArtworkReveal.homeTransition("home-test", "creator", false, () -> false,
                com.bumptech.glide.load.DataSource.REMOTE).transition(photo, target));
        ShadowLooper.idleMainLooper(32L, TimeUnit.MILLISECONDS);
        assertSame(photo, image.getDrawable());
        // The legacy effect may have installed its matte but would still be waiting to start.
        java.util.WeakHashMap<?, ?> active = org.robolectric.util.ReflectionHelpers.getStaticField(
                SharedArtworkReveal.class, "ACTIVE");
        Object reveal = active.get(image);
        assertNotNull(reveal);
        assertTrue(image.isAttachedToWindow());
        assertTrue(image.isShown());
        assertTrue(image.getGlobalVisibleRect(new android.graphics.Rect()));
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(reveal, "advance");
        assertTrue((long) org.robolectric.util.ReflectionHelpers.getField(reveal, "start") >= 0L);
        assertTrue(SharedArtworkReveal.homeTransition("home-test", "creator", false, () -> false,
                com.bumptech.glide.load.DataSource.RESOURCE_DISK_CACHE).transition(photo, target));
        assertFalse(SharedArtworkReveal.pending(image));
        assertSame(photo, image.getDrawable());
    }

    @Test public void completedIdentityDoesNotReplayAndScopesStaySeparate() {
        SharedArtworkReveal.Session session = new SharedArtworkReveal.Session();
        assertFalse(session.seen("shows:one"));
        session.mark("shows:one");
        assertTrue(session.seen("shows:one"));
        assertFalse(session.seen("library:one"));
    }

    @Test public void denseRevealsOverlapWithoutLongQueueDelay() {
        SharedArtworkReveal.Session session = new SharedArtworkReveal.Session();
        assertEquals(1000L, session.reserve(1000L, 5));
        assertEquals(1025L, session.reserve(1000L, 5));
        for (int i = 0; i < 100; i++) assertTrue(session.reserve(1000L, 5) <= 1150L);
    }
}
