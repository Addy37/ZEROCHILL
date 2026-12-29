package com.webapp.crazyshit;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class WindowLayerRemovalTest {
    // Exercise the framework FrameLayout loop with the flag normally set by ViewRootImpl.
    private static final class Host extends FrameLayout {
        boolean layingOut;

        Host() { super(RuntimeEnvironment.getApplication()); }

        @Override public boolean isInLayout() { return layingOut; }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            layingOut = true;
            try {
                super.onLayout(changed, l, t, r, b);
            } finally {
                layingOut = false;
            }
        }

        void layoutWithSibling(View layer, Runnable retire) {
            View first = new View(getContext());
            addView(first);
            addView(layer);
            first.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> retire.run());
            int size = View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY);
            measure(size, size);
            layout(0, 0, 400, 400);
            assertSame(this, layer.getParent());
            assertEquals(View.GONE, layer.getVisibility());
        }
    }

    @Test public void retiringALaterLayerDuringLayoutKeepsTheChildListStable() {
        Host host = new Host();
        View layer = new View(host.getContext());
        host.layoutWithSibling(layer, () -> WindowLayerRemoval.remove(layer, false));
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(layer.getParent());
        assertEquals(1, host.getChildCount());
    }

    @Test public void startupWebViewIsDestroyedOnlyAfterItsRemoval() {
        Host host = new Host();
        ShitShowTapSource source = new ShitShowTapSource();
        WebView page = new WebView(host.getContext());
        ReflectionHelpers.setField(source, "webView", page);
        host.layoutWithSibling(page, () -> ReflectionHelpers.callInstanceMethod(source, "destroyWebView"));
        assertNull(ReflectionHelpers.getField(source, "webView"));
        assertFalse(shadowOf(page).wasDestroyCalled());
        shadowOf(Looper.getMainLooper()).idle();
        assertNull(page.getParent());
        assertTrue(shadowOf(page).wasDestroyCalled());
    }

    @Test public void detachCannotRemoveAReparentedLayerAndNormalRemovalIsImmediate() {
        Host original = new Host();
        Host replacement = new Host();
        View layer = new View(original.getContext());
        original.addView(layer);
        WindowLayerRemoval.remove(layer, true);
        assertSame(original, layer.getParent());
        original.removeView(layer);
        replacement.addView(layer);
        shadowOf(Looper.getMainLooper()).idle();
        assertSame(replacement, layer.getParent());
        WindowLayerRemoval.remove(layer, false);
        assertNull(layer.getParent());
    }
}
