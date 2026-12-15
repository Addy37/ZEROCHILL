package com.webapp.crazyshit;

import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class FeedbackPresentationTest {
    @Test public void vectorStarsSelectAndClearWithoutTextClipping() {
        var controller = Robolectric.buildActivity(FeedbackActivity.class).setup();
        FeedbackActivity activity = controller.get();
        View root = activity.getWindow().getDecorView();
        ImageView star = (ImageView) find(root, "3 stars");
        assertNotNull(star);
        assertNotNull(star.getDrawable());
        assertTrue(star.getLayoutParams().height >= BrowseUi.dp(activity, 48));
        star.performClick();
        assertTrue(star.isSelected());
        assertEquals("3 stars, current rating", star.getContentDescription());
        star.performClick();
        assertFalse(star.isSelected());
        assertEquals("3 stars", star.getContentDescription());
        controller.pause().stop().destroy();
    }

    @Test public void bugDiagnosticsDefaultOnAndOptOutSurvivesRecreation() {
        try (var controller = Robolectric.buildActivity(FeedbackActivity.class).setup()) {
            FeedbackActivity activity = controller.get();
            View root = activity.getWindow().getDecorView();
            View options = org.robolectric.util.ReflectionHelpers.getField(activity, "diagnosticsOptions");
            assertEquals(View.GONE, options.getVisibility());
            root.findViewWithTag("bug_report").performClick();
            assertEquals(View.VISIBLE, options.getVisibility());
            ZeroChillCheckBox box = org.robolectric.util.ReflectionHelpers.getField(activity, "includeDiagnostics");
            assertTrue(box.isChecked());
            String snapshot = org.robolectric.util.ReflectionHelpers.callInstanceMethod(activity, "snapshotFor",
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(String.class, "My private message"));
            assertTrue(snapshot.startsWith("\n\n[ZEROCHILL Diagnostics v1]"));
            assertFalse(snapshot.contains("My private message"));
            box.setChecked(false);
            assertEquals("", org.robolectric.util.ReflectionHelpers.getField(activity, "diagnosticsSnapshot"));
            FeedbackActivity restored = controller.recreate().get();
            ZeroChillCheckBox after = org.robolectric.util.ReflectionHelpers.getField(restored, "includeDiagnostics");
            assertFalse(after.isChecked());
            restored.getWindow().getDecorView().findViewWithTag("general_feedback").performClick();
            View hidden = org.robolectric.util.ReflectionHelpers.getField(restored, "diagnosticsOptions");
            assertEquals(View.GONE, hidden.getVisibility());
        }
    }

    private static View find(View root, String description) {
        if (description.contentEquals(root.getContentDescription() == null ? "" : root.getContentDescription())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = find(group.getChildAt(i), description);
                if (match != null) return match;
            }
        }
        return null;
    }
}
