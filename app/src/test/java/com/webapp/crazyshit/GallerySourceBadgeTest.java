package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GallerySourceBadgeTest {
    private static final String[] SOURCES = {"Fapello", "WikiFeet X", "Bunkr", "Pawchive", "OnlyHaven"};
    private static final String[] URLS = {"https://fapello.com/fixture/1",
            "https://wikifeetx.com/Fixture", "https://bunkr.fi/f/fixture",
            "https://file.pawchive.pw/data/ab/cd/photo.jpg", "https://cum.st/fixture.jpg",
            "https://fixture.invalid/other"};

    @Test public void galleryMarksOnLightDarkAndDetailedTiles() throws Exception {
        try (var host = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = host.get();
            BunkrGalleryAdapter adapter = new BunkrGalleryAdapter(activity, new BunkrGalleryAdapter.Listener() {
                public void onOpen(int position, NativeContentItem item, View anchor) { }
                public void onLongPress(NativeContentItem item, View anchor) { }
            }, false);
            adapter.setCreatorBadges(true);
            List<NativeContentItem> items = new ArrayList<>();
            Map<String, Bitmap> artwork = new HashMap<>();
            for (String url : URLS) {
                items.add(new NativeContentItem(NativeContentItem.KIND_IMAGE, "Sample", url, "", "", "", ""));
            }
            adapter.replace(items, false);
            adapter.setHandoffArtwork(artwork);
            RecyclerView parent = new RecyclerView(activity);
            LinearLayout samples = new LinearLayout(activity);
            samples.setOrientation(LinearLayout.VERTICAL);
            for (int row = 0; row < 3; row++) {
                LinearLayout strip = new LinearLayout(activity);
                adapter.setGridColumns(row == 2 ? 5 : 2);
                for (int i = 0; i < SOURCES.length; i++) {
                    Bitmap photo = ShowsPosterGalleryTest.artwork(i, true);
                    if (row != 0) photo.eraseColor(row == 1 ? 0xfff3f1ed : 0xff151820);
                    artwork.put(URLS[i], photo);
                    BunkrGalleryAdapter.Holder holder = adapter.onCreateViewHolder(parent, 0);
                    adapter.onBindViewHolder(holder, i);
                    assertEquals(View.VISIBLE, holder.source.getVisibility());
                    assertTrue(holder.itemView.getContentDescription().toString().endsWith("source " + SOURCES[i]));
                    strip.addView(holder.itemView, new LinearLayout.LayoutParams(0, -1, 1));
                }
                samples.addView(strip, new LinearLayout.LayoutParams(-1, 0, 1));
            }
            ZeroChillPublicProfileUiTest.capture(samples, "gallery-source-badges.png", 360, 216);
            BunkrGalleryAdapter.Holder reused = adapter.onCreateViewHolder(parent, 0);
            for (int i = 0; i < SOURCES.length; i++) {
                adapter.onBindViewHolder(reused, i);
                assertEquals(View.GONE, reused.sourceVariant.getVisibility());
                assertNull(reused.source.getBackground());
                assertTransparentCorners(reused.sourceIcon);
            }
            artwork.put(URLS[SOURCES.length], artwork.get(URLS[0]));
            adapter.onBindViewHolder(reused, SOURCES.length);
            assertNull(reused.sourceIcon.getDrawable());
            assertEquals(View.GONE, reused.source.getVisibility());
            assertFalse(reused.itemView.getContentDescription().toString().contains("source "));
            adapter.onViewRecycled(reused);

            // The swipe preview shares this adapter. Keep its existing WikiFeet X label.
            adapter.setCreatorBadges(false);
            BunkrGalleryAdapter.Holder preview = adapter.onCreateViewHolder(parent, 0);
            adapter.onBindViewHolder(preview, 1);
            assertEquals(View.VISIBLE, preview.sourceVariant.getVisibility());
            adapter.onBindViewHolder(preview, 0);
            assertEquals(View.GONE, preview.sourceVariant.getVisibility());
            adapter.onViewRecycled(preview);
        }
    }

    private static void assertTransparentCorners(android.widget.ImageView icon) {
        // Draw the mark itself so the ImageView padding cannot mask a square favicon.
        Bitmap mark = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888);
        icon.getDrawable().setBounds(0, 0, 60, 60);
        icon.getDrawable().draw(new Canvas(mark));
        int visible = 0;
        for (int y = 0; y < 60; y++) {
            for (int x = 0; x < 60; x++) {
                int alpha = Color.alpha(mark.getPixel(x, y));
                if ((x < 3 || x >= 57) && (y < 3 || y >= 57)) assertEquals(0, alpha);
                assertTrue("Watermark must be translucent", alpha < 255);
                if (alpha > 128) visible++;
            }
        }
        assertTrue("Source mark is missing or too small", visible > 300);
        mark.recycle();
    }
}
