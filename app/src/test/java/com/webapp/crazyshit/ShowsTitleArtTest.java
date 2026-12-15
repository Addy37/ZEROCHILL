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

    @Test public void suppliedPosterFailureAndRecyclingNeverLeakTitlesOrEdgePixels() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsPosterImage image = new ShowsPosterImage(activity);
        NativeContentItem official = new NativeContentItem(NativeContentItem.KIND_SERIES, "Title",
                "https://crazyshit.com/series/title_8/", "", "", "", "")
                .withSeriesArtwork(new SeriesArtwork("", "", "", "", "https://example.com/poster"));
        image.bind(official, 148, 206);
        image.layout(0, 0, 148, 206);
        android.graphics.Bitmap art = ShowsPosterGalleryTest.artwork(0, true);
        image.setImageBitmap(art);
        assertTrue(ShowsBaddieCovers.portrait(image.getDrawable()));
        assertNull(org.robolectric.util.ReflectionHelpers.getField(image, "lettering"));
        assertNotNull(org.robolectric.util.ReflectionHelpers.getField(image, "edges"));
        image.setImageDrawable(new android.graphics.drawable.ColorDrawable(0xff000000));
        assertNotNull(org.robolectric.util.ReflectionHelpers.getField(image, "lettering"));
        assertNull(org.robolectric.util.ReflectionHelpers.getField(image, "edges"));
        assertFalse(ShowsBaddieCovers.portrait(image.getDrawable()));
        image.reset();
        NativeContentItem category = new NativeContentItem(NativeContentItem.KIND_CATEGORY, "Fight Night",
                "https://example.com/category", "", "", "", "");
        image.bind(category, 192, 108);
        image.layout(0, 0, 192, 108);
        image.setImageBitmap(ShowsPosterGalleryTest.artwork(1, false));
        assertFalse(ShowsBaddieCovers.portrait(image.getDrawable()));
        assertNotNull(org.robolectric.util.ReflectionHelpers.getField(image, "lettering"));
        assertEquals(android.widget.ImageView.ScaleType.CENTER_CROP, image.getScaleType());
    }

    @Test public void cacheAndArtworkSamplingSurviveAccentChangesButRespectNewPixels() {
        android.graphics.Bitmap art = ShowsPosterGalleryTest.artwork(1, false);
        ShowsTitleArt.Sample first = ShowsTitleArt.sample(art);
        assertSame(first, ShowsTitleArt.sample(art));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String title = ShowsPosterGalleryTest.TITLES[5];
        ShowsTitleArt.Lettering design = ShowsTitleArt.lettering(title, 192, 108, 1f);
        assertEquals(title, design.paragraph.getText().toString());
        assertTrue(design.blockHeight < 108);
        assertTrue(design.paint.getTextSize() >= 11f);
        assertEquals(title.length(), design.paragraph.getLineEnd(design.paragraph.getLineCount() - 1));
        try {
            AppearanceTheme.setAccent(activity, AppearanceTheme.Accent.PURPLE);
            assertSame(design, ShowsTitleArt.lettering(title, 192, 108, 1f));
            assertSame(first, ShowsTitleArt.sample(art));
            assertNotSame(design, ShowsTitleArt.lettering(title, 192, 108, 1.5f));
        } finally {
            AppearanceTheme.prefs(activity).edit().remove(AppearanceTheme.KEY_ACCENT).commit();
        }
        art.eraseColor(0xffffaa11);
        assertNotEquals(first.ink, ShowsTitleArt.sample(art).ink);
    }

    @Test public void seriesHeaderRejectsEpisodeAndUsesUpdatedPosterAlongsideIdentity() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowDetailsHeader header = new ShowDetailsHeader(activity, "Series", "CRAZYSHIT SERIES",
                "Description", "https://crazyshit.com/series/official_1/",
                "https://media.crazyshit.com/thumbs/2026/01/episode.jpg", () -> {});
        assertEquals("", org.robolectric.util.ReflectionHelpers.getField(header, "fallbackImageUrl"));
        String poster = "https://example.com/official.jpg";
        header.setSeriesMetadata(new SeriesArtwork("https://example.com/logo.png", "24", "", "", poster));
        header.setSeriesMetadata(new SeriesArtwork("", "25", "", ""));
        assertEquals(poster, org.robolectric.util.ReflectionHelpers.getField(header, "fallbackImageUrl"));
        android.widget.ImageView art = org.robolectric.util.ReflectionHelpers.getField(header, "artwork");
        assertEquals(android.widget.ImageView.ScaleType.FIT_CENTER, art.getScaleType());
        assertEquals("https://example.com/logo.png", org.robolectric.util.ReflectionHelpers.getField(header, "officialLogo"));
        assertFalse((boolean) org.robolectric.util.ReflectionHelpers.getField(header, "category"));
    }
}
