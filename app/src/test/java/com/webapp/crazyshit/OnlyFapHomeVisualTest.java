package com.webapp.crazyshit;

import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;
import static org.robolectric.util.ReflectionHelpers.getField;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPoolAdapter;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, qualifiers = "w320dp-h740dp-mdpi", sdk = 35)
public class OnlyFapHomeVisualTest {
    @Test public void tallPortraitKeepsUpperDetailWithoutStretchingOrUpscalingThumbnails() {
        Bitmap source = Bitmap.createBitmap(720, 1440, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.BLACK);
        Paint paint = new Paint();
        paint.setColor(Color.CYAN);
        new Canvas(source).drawCircle(360, 138, 28, paint);
        OnlyFapHeroCrop crop = new OnlyFapHeroCrop();
        BitmapPoolAdapter pool = new BitmapPoolAdapter();
        Bitmap framed = crop.transform(pool, source, 720, 1080);
        assertEquals(720, framed.getWidth());
        assertEquals(1080, framed.getHeight());
        assertEquals(Color.CYAN, framed.getPixel(360, 38));
        assertEquals(Color.BLACK, framed.getPixel(400, 38));
        assertEquals(Color.BLACK, framed.getPixel(360, 78));
        assertThrows(OnlyFapHeroCrop.RejectedDimensions.class, () -> crop.transform(pool,
                Bitmap.createBitmap(180, 360, Bitmap.Config.ARGB_8888), 720, 1080));
    }

    private static void bind(OnlyFapHubView hub, String description) {
        ReflectionHelpers.callInstanceMethod(hub, "bindHeroCopy", from(NativeContentItem.class,
                new NativeContentItem(NativeContentItem.KIND_CREATOR, "Alexandra Rivera Monroe",
                        "https://fapello.com/artist2/", "", "", "", "", description, "artist2")));
    }

    @Test public void compactSourceCopyAndNarrowHeroKeepThePreferenceControlAndFullIdentity() throws Exception {
        try (var host = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = host.get();
            activity.setTheme(R.style.Theme_CrazyShit);
            OnlyFapHubView hub = new OnlyFapHubView(activity, new OnlyFapHubView.Listener() {
                @Override public void onOpenCreator(NativeContentItem item) {}
                @Override public void onSearch() {}
                @Override public void onViewAllFavorites() {}
            });
            activity.setContentView(hub);
            try {
                ImageView image = getField(hub, "heroImage");
                image.setImageBitmap(ShowsPosterGalleryTest.artwork(2, true));
                ReflectionHelpers.callInstanceMethod(hub, "styleHeroArtwork");
                bind(hub, "Bunkr + Fapello + OnlyHaven + WikiFeet X");
                TextView hint = getField(hub, "heroHint");
                View card = getField(hub, "heroCard");
                View selector = getField(hub, "preferenceSelector");
                View action = getField(hub, "heroAction");
                action.setVisibility(View.VISIBLE);
                assertEquals("Searches 4 sources", hint.getText().toString());
                for (String text : new String[]{"Alexandra Rivera Monroe", "Bunkr", "Fapello", "OnlyHaven", "WikiFeet X"})
                    assertTrue(card.getContentDescription().toString().contains(text));
                ZeroChillPublicProfileUiTest.capture(hub, "onlyfap-home-narrow.png", 320, 740);
                assertEquals(1, hint.getLineCount());
                assertEquals(560, image.getHeight());
                assertTrue(action.getRight() < selector.getLeft());
                assertTrue(selector.getHeight() >= 48);
                assertTrue(selector.getContentDescription().toString().contains("Content preference"));
                bind(hub, "Art + design");
                assertEquals("Art + design", hint.getText().toString());
                assertFalse(card.getContentDescription().toString().contains("Bunkr"));
            } finally {
                hub.close();
            }
        }
    }
}
