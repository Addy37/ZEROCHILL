package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Dialog;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/** One optional interruption per foreground visit across activities, including rotation. */
final class GuidedPopups {
    private static int startedActivities;
    private static boolean recreating;
    private static boolean offered;
    private static WeakReference<Dialog> activeDialog = new WeakReference<>(null);
    private static final WeakHashMap<Dialog, Boolean> deferred = new WeakHashMap<>();

    private GuidedPopups() {}

    static void activityStarted(Activity activity) {
        if (startedActivities++ == 0) {
            Dialog dialog = activeDialog.get();
            if (!recreating) offered = dialog != null && dialog.isShowing();
            recreating = false;
        }
        if (activity instanceof XMegaDriveAccessSetupActivity
                || (activity instanceof StartupWizardActivity && (activity.getIntent() == null
                || !activity.getIntent().getBooleanExtra(StartupWizardPolicy.EXTRA_PREVIEW, false)))) {
            offered = true;
        }
    }

    static void activityStopped(Activity activity) {
        if (startedActivities > 0 && --startedActivities == 0) {
            recreating = activity.isChangingConfigurations();
        }
    }

    static void recordInterruption() {
        offered = true;
    }

    static void track(Dialog dialog) {
        activeDialog = new WeakReference<>(dialog);
    }

    static void defer(Activity activity) {
        Dialog dialog = activeDialog.get();
        if (dialog == null || dialog.getOwnerActivity() != activity || !dialog.isShowing()) return;
        deferred.put(dialog, true);
        activeDialog.clear();
        dialog.dismiss();
    }

    static boolean wasDeferred(Dialog dialog) {
        return deferred.containsKey(dialog);
    }

    static boolean canOffer(Activity activity) {
        return !offered && !activity.isFinishing() && !activity.isDestroyed()
                && activity.hasWindowFocus();
    }

    static boolean offer(Activity activity, BooleanSupplier show) {
        if (!canOffer(activity)) return false;
        offered = true;
        if (show.getAsBoolean()) return true;
        offered = false;
        return false;
    }
}
