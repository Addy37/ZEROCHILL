package com.webapp.crazyshit;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

/** Keeps the window's child list stable when a layout callback retires another layer. */
final class WindowLayerRemoval {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private WindowLayerRemoval() {}

    static void remove(View layer, boolean detaching) {
        runWhenSafe(layer, detaching, () -> {
            if (layer.getParent() instanceof ViewGroup parent) parent.removeView(layer);
        });
    }

    static void runWhenSafe(View layer, boolean detaching, Runnable release) {
        if (!(layer.getParent() instanceof ViewGroup parent) || (!detaching && !parent.isInLayout())) {
            release.run();
            return;
        }
        // FrameLayout caches childCount before laying out the first child. Removing a
        // sibling synchronously can leave getChildAt(last) null during this same pass.
        layer.setVisibility(View.GONE);
        ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.NAVIGATION,
                ZeroChillDiagnostics.Event.WINDOW_LAYER_DEFERRED);
        MAIN.post(() -> {
            if (layer.getParent() == null || layer.getParent() == parent) release.run();
        });
    }
}
