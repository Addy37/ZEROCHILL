package com.webapp.crazyshit;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Offline inputs to the real update controller and launcher handoff. Never fetch or stage an APK. */
@androidx.media3.common.util.UnstableApi
final class WelcomeJourney {
    private final Activity host;
    private final UpdateCardController card;
    private final TextView complete;
    private static final String SAMPLE = "8.4.1";

    WelcomeJourney(Activity host, LinearLayout triggers) {
        this.host = host;
        if (!host.getPackageName().endsWith(".dev.toolkit")
                || host.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED)
            throw new IllegalStateException("Requires the offline toolkit");
        card = new UpdateCardController(host);
        triggers.setOrientation(LinearLayout.VERTICAL);
        triggers.addView(BrowseUi.action(host, "Open updated app", "Open updated app", v -> open()));
        triggers.addView(BrowseUi.action(host, "Sample alert", "Sample alert", v ->
                LiveDock.update(host, SAMPLE, this::offer)));
        complete = BrowseUi.action(host, "Complete transfer", "Complete transfer", v -> {
            v.setVisibility(View.GONE);
            card.showReady(SAMPLE, () -> card.showPreviewReady(SAMPLE, card::dismiss), card::dismiss);
        });
        complete.setVisibility(View.GONE);
        triggers.addView(complete);
    }

    private void offer() {
        card.showAvailable(SAMPLE, "Practice gestures in the tour.\nFollow updates in the Live Dock.", () -> {
            complete.setVisibility(View.VISIBLE);
            card.showDownloading(SAMPLE, 44, 44L << 20, 100L << 20, () -> {
                complete.setVisibility(View.GONE);
                card.dismiss();
            });
        }, card::dismiss);
    }

    private void open() {
        // The disposable package was reinstalled. Use Android's actual install times and
        // simulate an existing profile that finished setup and read the previous notes.
        host.getSharedPreferences("app_prefs", Activity.MODE_PRIVATE).edit()
                .putBoolean("zerochill_7_account_migration_notice_seen", true)
                .putBoolean("zerochill_id_43_announcement_seen", true).apply();
        AccessNoticeDialog.markAccepted(host);
        XMegaDriveAgeSession.markSetupComplete(host);
        StartupWizardPolicy.markComplete(host);
        GestureGuideDialog.markSeen(host);
        NotificationCoordinator.markOnboardingHandled(host);
        WhatsNewPolicy.acknowledge(host, BuildConfig.VERSION_CODE - 1L);
        if (!WhatsNewPolicy.pending(host)) throw new IllegalStateException("Missing upgrade timestamp");
        Log.i("DockToolkit", "PASS offline upgrade eligible");
        host.startActivity(new Intent(host, NativeMainActivity.class)
                .putExtra(WhatsNewPolicy.EXTRA_LAUNCHER_ENTRY, true));
    }

    void close() { card.detachImmediately(); }
}
