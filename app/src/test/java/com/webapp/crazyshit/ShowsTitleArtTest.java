package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w320dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShowsTitleArtTest {
    @Test public void semanticFamiliesAndFallbackAreStable() {
        assertNotEquals(ShowsTitleArt.style("Fight Night"), ShowsTitleArt.style("Prank Night"));
        assertNotEquals(ShowsTitleArt.style("Classic Stories"), ShowsTitleArt.style("Digital Technology"));
        assertEquals(ShowsTitleArt.style("Unknown Collection"), ShowsTitleArt.style("Unknown Collection"));
    }

    @Test public void officialPostersRetainTextUntilPortraitArtworkIsKnown() {
        NativeContentItem series = new NativeContentItem(NativeContentItem.KIND_SERIES, "Example",
                "https://crazyshit.com/series/example/", "https://example.com/poster.jpg", "", "", "");
        assertFalse(ShowsTitleArt.custom(series));
        assertTrue(ShowsTitleArt.hidePosterCaption(series, 300, 450));
        assertFalse(ShowsTitleArt.hidePosterCaption(series, 450, 300));
        assertFalse(ShowsTitleArt.hidePosterCaption(series, 0, 0));
        NativeContentItem missing = new NativeContentItem(series.kind, series.title, series.url, "", "", "", "");
        assertFalse(ShowsTitleArt.hidePosterCaption(missing, 300, 450));
        NativeContentItem category = new NativeContentItem(NativeContentItem.KIND_CATEGORY,
                "Classic Stories", "https://crazyshit.com/category/example/", "", "", "", "");
        assertTrue(ShowsTitleArt.custom(category));
        assertFalse(ShowsTitleArt.hidePosterCaption(category, 300, 450));
    }

    @Test public void longTitleFitsAndCanReturnToStandardHeader() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout parent = new LinearLayout(activity);
        TextView view = new TextView(activity);
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        String title = "The Most Unexpected Stories From All Over the Place";
        ShowsTitleArt.header(view, title, true, 24f);
        int width = 280;
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(view.getLayoutParams().height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, view.getMeasuredHeight());
        assertEquals(title, view.getText().toString());
        assertNotNull(view.getLayout());
        assertTrue(view.getLayout().getLineCount() <= 3);
        for (int i = 0; i < view.getLayout().getLineCount(); i++)
            assertEquals(0, view.getLayout().getEllipsisCount(i));
        assertEquals(title.length(), view.getLayout().getLineEnd(view.getLayout().getLineCount() - 1));
        ShowsTitleArt.header(view, "Official Title", false, 24f);
        assertEquals(2, view.getMaxLines());
        assertEquals(-2, view.getLayoutParams().height);
        assertEquals("Official Title", view.getText().toString());
    }
}
