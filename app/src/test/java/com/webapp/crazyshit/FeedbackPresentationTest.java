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
