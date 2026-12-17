package com.webapp.crazyshit;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.animation.LinearInterpolator;

/** One short in-app reveal following the black Android 12+ launch window. */
public final class SplashActivity extends Activity {
    private static final long REVEAL_MS = 750L;
    private ValueAnimator reveal;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable readinessRunnable = this::checkReadyToLaunch;

    private long splashStartedAt;
    private boolean leaving;
    private boolean handingOff;
    private boolean chaosHandoff;
    private boolean startupWizard;
    private boolean xmegaAccessRepair;
    private String launchAction;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        splashStartedAt = SystemClock.uptimeMillis();
        AppPerformance.startup("splash");
        launchAction = getIntent() == null ? null : getIntent().getAction();
        startupWizard = StartupWizardPolicy.shouldShow(this);
        xmegaAccessRepair = !startupWizard && XMegaDriveAgeSession.shouldShowRepair(this);
        chaosHandoff = shouldPreload(startupWizard || xmegaAccessRepair, launchAction);
        if (chaosHandoff) ChaosStartupPreloader.start(getApplicationContext());
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        setContentView(R.layout.activity_splash);
        animateSplash(findViewById(R.id.splashArt));
        handler.postDelayed(readinessRunnable, REVEAL_MS);
        if (!startupWizard && !xmegaAccessRepair) EmbeddedBrowseArtwork.prewarm(this);
    }

    static boolean shouldPreload(boolean wizard, String action) {
        return !wizard && (!AppShortcuts.isShortcutAction(action) || AppShortcuts.isChaosAction(action));
    }

    private void animateSplash(OverdriveSplash art) {
        if (!ZeroChillMotion.animationsEnabled(this)) {
            art.setElapsedMs(REVEAL_MS);
            return;
        }
        // One clock for all layers. Preloading never holds the splash open.
        long start = SystemClock.uptimeMillis();
        reveal = ValueAnimator.ofFloat(0f, REVEAL_MS);
        reveal.setInterpolator(new LinearInterpolator());
        reveal.setDuration(REVEAL_MS);
        reveal.addUpdateListener(a -> {
            // Honor faster animation scales while ensuring slow scales reach the logo by handoff.
            float elapsed = Math.max(a.getAnimatedFraction() * REVEAL_MS, SystemClock.uptimeMillis() - start);
            art.setElapsedMs(Math.min(REVEAL_MS, elapsed));
        });
        reveal.start();
    }

    private void checkReadyToLaunch() {
        if (leaving) return;
        launchApp();
    }

    private void launchApp() {
        if (leaving) return;
        leaving = true;
        handingOff = true;
        handler.removeCallbacks(readinessRunnable);
        if (reveal != null) reveal.cancel();

        Class<?> destination = startupWizard
                ? StartupWizardActivity.class
                : (xmegaAccessRepair ? XMegaDriveAccessSetupActivity.class : NativeMainActivity.class);
        Intent intent = new Intent(this, destination);
        intent.putExtra(WhatsNewPolicy.EXTRA_LAUNCHER_ENTRY,
                WhatsNewPolicy.isLauncherEntry(getIntent()));
        if (AppShortcuts.isShortcutAction(launchAction)) {
            intent.setAction(launchAction);
            if (!startupWizard && !xmegaAccessRepair) {
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            }
        }
        AppPerformance.record("Splash visible", SystemClock.uptimeMillis() - splashStartedAt);
        startActivity(intent);
        overridePendingTransition(0, 0);
        finish();
    }

    @Override
    protected void onDestroy() {
        leaving = true;
        handler.removeCallbacksAndMessages(null);
        if (reveal != null) reveal.cancel();
        if (chaosHandoff && !handingOff) ChaosStartupHandoff.finish();
        super.onDestroy();
    }
}
