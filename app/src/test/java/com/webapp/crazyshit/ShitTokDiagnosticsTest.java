package com.webapp.crazyshit;

import android.app.Application;
import android.app.AlertDialog;
import android.content.ClipboardManager;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class ShitTokDiagnosticsTest {
    @Test public void preparedFramesDoNotBecomeZeroLatencyRendersOrDisappearOnSettle() {
        boolean wasEnabled = ShitTokPoolDiagnostics.isEnabled();
        ShitTokPoolDiagnostics.setEnabled(true);
        try {
            ShitTokSwipeDiagnostics sample = new ShitTokSwipeDiagnostics();
            sample.down(100);
            sample.select(130, true, true);
            sample.settle(300, true);
            sample.frame(310);
            sample.down(400);
            sample.select(440, true, false);
            sample.settle(520, false);
            sample.frame(539);
            sample.frame(550);
            sample.select(600, false, false);
            sample.settle(620, true);
            sample.select(700, false, false);
            sample.cancel();
            sample.frame(810);
            assertEquals("swipes=4 retained=1 rendered=1 interrupted=1 pending=0 available=1", sample.summary());
            String events = ShitTokPoolDiagnostics.report();
            assertTrue(events.contains("ready=true outcome=rendered downMs=139 selectionMs=99 afterSettleMs=19"));
            assertTrue(events.contains("ready=true outcome=retained"));
            assertTrue(events.contains("ready=false outcome=interrupted"));
        } finally {
            ShitTokPoolDiagnostics.setEnabled(wasEnabled);
        }
    }

    @Test public void settingsCopiesRetainedInventoryAndStartupEvidenceWithoutContentUrls() {
        try (org.robolectric.android.controller.ActivityController<SettingsActivity> host =
                Robolectric.buildActivity(SettingsActivity.class).setup()) {
            ShitTokPoolDiagnostics.snapshot("usable=2 desired=10 tailHits=3 selectedState=3 https://private.test/video?token=secret");
            ReflectionHelpers.callInstanceMethod(host.get(), "showPerformanceDetails");
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            assertEquals("Copy diagnostics", dialog.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            ClipboardManager clipboard = (ClipboardManager) host.get().getSystemService(Context.CLIPBOARD_SERVICE);
            String copied = clipboard.getPrimaryClip().getItemAt(0).getText().toString();
            assertTrue(copied.contains("tailHits=3"));
            assertTrue(copied.contains("This app session"));
            assertTrue(copied.contains("Source:"));
            assertFalse(copied.contains("private.test"));
            assertFalse(copied.contains("secret"));
        }
    }
    @Test public void admissionSummaryGroupsTerminalOutcomesBySourceWithoutUrls() {
        boolean wasEnabled = ShitTokPoolDiagnostics.isEnabled();
        ShitTokPoolDiagnostics.setEnabled(true);
        try {
            ShitTokPoolDiagnostics.resetAdmissionOutcomes();
            NativeContentItem efukt = new NativeContentItem(NativeContentItem.KIND_MEDIA, "clip",
                    "https://private.test/efukt/1", "", "", "eFukt", "");
            NativeContentItem baddie = new NativeContentItem(NativeContentItem.KIND_MEDIA, "clip",
                    "https://private.test/baddie/1", "", "", "BaddieHub", "");
            ShitTokPoolDiagnostics.admissionOutcome(efukt, "unplayable");
            ShitTokPoolDiagnostics.admissionOutcome(efukt, "accepted");
            ShitTokPoolDiagnostics.admissionOutcome(baddie, "orientation");
            String report = ShitTokPoolDiagnostics.userReport();
            assertTrue(report.contains("Admission outcomes by source:"));
            assertTrue(report.contains("efukt{unplayable=1}"));
            assertTrue(report.contains("baddiehub{orientation=1}"));
            assertFalse(report.contains("private.test"));
        } finally {
            ShitTokPoolDiagnostics.resetAdmissionOutcomes();
            ShitTokPoolDiagnostics.setEnabled(wasEnabled);
        }
    }
    @Test public void openingSettingsRetainsLastActiveFeedSnapshot() {
        boolean wasEnabled = ShitTokPoolDiagnostics.isEnabled();
        ShitTokPoolDiagnostics.setEnabled(true);
        try (ShitTokContinuityTest.Fixture f = new ShitTokContinuityTest.Fixture()) {
            // A recent regular sample must not suppress the final active state.
            ReflectionHelpers.setField(f.feed, "lastRunwayDiagnostic",
                    android.os.SystemClock.elapsedRealtime());
            ReflectionHelpers.setField(f.feed, "timedSelectionAt", 123L);
            ReflectionHelpers.setField(f.feed, "timedSelectionUrl", "https://fixture.invalid/current");
            f.feed.onHostPause();
            String snapshot = ShitTokPoolDiagnostics.userReport();
            assertEquals(0L, (long) ReflectionHelpers.<Long>getField(f.feed, "timedSelectionAt"));
            assertTrue(snapshot.contains("reason=hostPause"));
            assertTrue(snapshot.contains("selectedState=2"));
            assertTrue(snapshot.contains("recentFallback=0"));
        } finally {
            ShitTokPoolDiagnostics.setEnabled(wasEnabled);
        }
    }
}