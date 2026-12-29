package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35, qualifiers = "w320dp-h720dp-mdpi")
public class OnlyFapShelfHeadingTest {
    @Test public void switchingModesRebindsTheArtworkAndAccessibleTitleTogether() {
        Context context = RuntimeEnvironment.getApplication();
        TextView label = OnlyFapShelfHeading.create(context, "Discover");
        ShowsWordmark art = ReflectionHelpers.getField(label, "art");
        List<String> titles = new ArrayList<>(Arrays.asList("Favorite Creators", "Recently Viewed",
                "Discover", "New Creators", "Hot", "Popular", "Patreon", "Fanbox", "Explore"));
        for (ContentPreference mode : ContentPreference.onlyFapValues()) {
            if (mode == ContentPreference.ALL || mode == ContentPreference.PAWCHIVE
                    || mode.onlyFapSource()) continue; // Source filters use Discover, Popular and Explore above.
            for (String prefix : Arrays.asList("Featured ", "Explore ", "More ")) {
                titles.add(prefix + mode.label);
            }
        }
        for (String title : titles) {
            int id = OnlyFapShelfHeading.artwork(title);
            assertNotEquals(title, 0, id);
            assertEquals("onlyfap_shelf_" + title.toLowerCase(Locale.ROOT).replace(' ', '_'),
                    context.getResources().getResourceEntryName(id));
            Bitmap bitmap = ShowsWordmark.decode(context.getResources(), id);
            assertNotNull(title, bitmap);
            OnlyFapShelfHeading.bind(label, title);
            assertTrue(label.isAccessibilityHeading());
            assertEquals(title, label.getText().toString());
            assertSame(title, bitmap, ReflectionHelpers.getField(art, "bitmap"));
        }
        OnlyFapShelfHeading.bind(label, "A new shelf");
        assertFalse(art.ready());
        assertEquals("A new shelf", label.getText().toString());
    }

    @Test public void enlargedTextWrapsEvenWhenTheArtworkIsCached() {
        Context context = RuntimeEnvironment.getApplication();
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.fontScale = 1.8f;
        Context large = context.createConfigurationContext(configuration);
        String title = "Favorite Creators";
        assertNotNull(ShowsWordmark.decode(large.getResources(), OnlyFapShelfHeading.artwork(title)));
        TextView label = OnlyFapShelfHeading.create(large, title);
        ShowsWordmark art = ReflectionHelpers.getField(label, "art");
        assertFalse(art.ready());
        label.measure(View.MeasureSpec.makeMeasureSpec(204, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        label.layout(0, 0, label.getMeasuredWidth(), label.getMeasuredHeight());
        assertTrue(label.getLineCount() > 1);
        for (int line = 0; line < label.getLineCount(); line++) {
            assertEquals(0, label.getLayout().getEllipsisCount(line));
        }
    }
}
