package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import org.robolectric.shadows.ShadowLooper;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Real native views at one pixel per dp, using deterministic illustrations and fixture routes. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h800dp-mdpi")
public class ShowsSurfaceTest {
    private static NativeContentItem item(String title, String route) {
        return new NativeContentItem(route.contains("/series/") ? "series" : "category",
                title, "https://" + route, "", "", "", "");
    }

    private static final List<NativeContentItem> ITEMS = Arrays.asList(
            item("Fights", "crazyshit.com/category/fights"),
            item("WTF", "crazyshit.com/category/wtf"),
            item("Funny", "crazyshit.com/category/funny"),
            item("Gallery Dumps", "crazyshit.com/category/gallery-dumps"),
            item("Camtastrophes", "efukt.com/series/test-01/"),
            item("Unacceptable Devices", "efukt.com/series/test-02/"),
            item("Awkward Moments In Porn", "efukt.com/series/test-03/"),
            item("Incredible Acts, DEPRAVED HUMANS", "efukt.com/series/test-04/"),
            item("Porn Scenes Worthy of an Oscar", "efukt.com/series/test-05/"),
            item("Verified User Submissions", "crazyshit.com/category/verified-user-submissions"),
            item("Only Fans", "baddiehub.com/category/only-fans/"),
            item("Muscle", "baddiehub.com/category/muscle/"),
            item("Outdoor", "baddiehub.com/category/outdoor/"),
            item("Virtual Reality", "www.xmegadrive.com/categories/test-06/"));

    private static void layout(View v, int w, int h) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
    }

    private static void save(Bitmap sheet, String name) throws Exception {
        File file = new File("build/reports/visual-tests", name + ".png");
        file.getParentFile().mkdirs();
        try (FileOutputStream stream = new FileOutputStream(file)) {
            assertTrue(sheet.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
    }

    @Test public void shelfNamesRemainReadableAtLargeSystemTextSizes() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        android.content.res.Configuration config =
                new android.content.res.Configuration(activity.getResources().getConfiguration());
        config.fontScale = 1.8f;
        android.content.Context large = activity.createConfigurationContext(config);
        int width = 256;
        android.widget.LinearLayout column = new android.widget.LinearLayout(large);
        column.setOrientation(android.widget.LinearLayout.VERTICAL);
        for (ShowsShelfHeading name : ShowsShelfHeading.values()) {
            // A warm artwork cache must not take precedence over enlarged native labels.
            assertNotNull(ShowsWordmark.decode(large.getResources(), name.artwork));
            ShowsWordmark.Label label = name.create(large);
            assertTrue(label.isAccessibilityHeading());
            assertEquals(name.title, label.getText().toString());
            ShowsWordmark art = ReflectionHelpers.getField(label, "art");
            assertFalse(art.ready());
            column.addView(label, new android.widget.LinearLayout.LayoutParams(-1, -2));
        }
        column.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        column.layout(0, 0, width, column.getMeasuredHeight());
        for (int i = 0; i < column.getChildCount(); i++) {
            TextView label = (TextView) column.getChildAt(i);
            for (int line = 0; line < label.getLineCount(); line++) {
                assertEquals(0, label.getLayout().getEllipsisCount(line));
                assertTrue(label.getLayout().getLineWidth(line) <= width + 1);
            }
        }
        Bitmap sheet = Bitmap.createBitmap(width, column.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        canvas.drawColor(Color.BLACK);
        column.draw(canvas);
        save(sheet, "shows-headings-large-text");
        activity.finish();
    }

    @Test public void allPackagedLetteringDecodesWithTransparentMargins() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsWordmark.trim();
        long[] times = new long[244];
        int count = 0;
        for (java.lang.reflect.Field field : R.drawable.class.getFields()) {
            if (!field.getName().matches("show_(cs|efukt|kaotic|baddiehub|xmega|weekly|prepared)_.*")) continue;
            int id = field.getInt(null);
            long start = System.nanoTime();
            Bitmap art = ShowsWordmark.decode(activity.getResources(), id);
            times[count++] = System.nanoTime() - start;
            assertNotNull(field.getName(), art);
            assertSame(art, ShowsWordmark.decode(activity.getResources(), id));
            assertTrue(art.hasAlpha());
            int w = art.getWidth(), h = art.getHeight();
            assertTrue(w > h && w <= 772 && h <= 354);
            assertEquals(0, Color.alpha(art.getPixel(0, 0)));
            assertEquals(0, Color.alpha(art.getPixel(w - 1, h - 1)));
        }
        assertEquals(times.length, count);
        Arrays.sort(times);
        System.out.println("Bundled WebP cold decode (us), SDK 35 native graphics, count=" + count
                + " median=" + times[count / 2] / 1000 + " p95=" + times[count * 95 / 100] / 1000);
        activity.finish();
    }

    @Test public void phoneCardsAndMissingArt() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsPosterImage poster = new ShowsPosterImage(activity);
        Bitmap sheet = Bitmap.createBitmap(626, 682, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        canvas.drawColor(0xff090a0e);
        for (int i = 0; i < ITEMS.size() + 2; i++) {
            int index = i < ITEMS.size() ? i : i - 6;
            NativeContentItem item = ITEMS.get(index);
            boolean portrait = index >= 10;
            int w = portrait ? 148 : 192, h = portrait ? 206 : 108;
            int x = portrait ? 8 + (index - 10) * 154 : 19 + i % 3 * 198;
            int y = portrait ? 465 : 8 + i / 3 * 114;
            if (i >= ITEMS.size()) { x = 217 + (i - ITEMS.size()) * 198; y = 350; }
            for (boolean wide : new boolean[]{false,true}) {
                int id = ShowsArtCatalog.lookup(item.url, item.title, wide);
                assertNotEquals(0, id);
                assertNotNull(ShowsWordmark.decode(activity.getResources(), id));
            }
            layout(poster, w, h);
            poster.bind(item, w, h);
            ShowsWordmark handle = ReflectionHelpers.getField(poster, "art");
            assertTrue(handle.ready());
            Bitmap cover = ShowsPosterGalleryTest.artwork(index % 6, portrait);
            if (i == 1) cover.eraseColor(0xfffdfaf5);
            if (i == 7) cover.eraseColor(0xff110a1d);
            if (i >= ITEMS.size()) poster.setImageDrawable(null);
            else poster.setImageBitmap(cover);
            assertEquals(w, poster.getWidth());
            assertEquals(h, poster.getHeight());
            canvas.save();
            canvas.translate(x, y);
            android.graphics.Path outline = new android.graphics.Path();
            outline.addRoundRect(0, 0, w, h, 6, 6, android.graphics.Path.Direction.CW);
            canvas.clipPath(outline);
            poster.draw(canvas);
            canvas.restore();
            poster.reset();
            assertFalse(handle.ready());
        }
        save(sheet, "phone-cards");
        activity.finish();
    }

    @Test public void heroAndDetails() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, item -> {}, item -> {}, item -> {});
        ReflectionHelpers.setField(hub, "heroItems", ITEMS);
        for (int index : new int[]{10, 5, 8}) {
            NativeContentItem item = ITEMS.get(index);
            for (boolean wide : new boolean[]{false,true}) {
                int id = ShowsArtCatalog.lookup(item.url, item.title, wide);
                assertNotEquals(0, id);
                assertNotNull(ShowsWordmark.decode(activity.getResources(), id));
            }
            ReflectionHelpers.callInstanceMethod(hub, "showHero",
                    ReflectionHelpers.ClassParameter.from(int.class, index),
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
            ImageView image = ReflectionHelpers.getField(hub, "heroImage");
            Bitmap cover = ShowsPosterGalleryTest.artwork(index % 6, index == 10);
            image.setImageBitmap(cover);
            layout(hub, 360, 800);
            Bitmap result = Bitmap.createBitmap(360, 561, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            canvas.drawColor(Color.BLACK);
            hub.draw(canvas);
            ShowDetailsHeader header = new ShowDetailsHeader(activity, item.title,
                    index == 10 ? "BADDIEHUB CATEGORY" : "EFUKT SERIES", "", item.url, "", () -> {});
            header.setItemCount(38);
            header.setPlaybackAction(false, true);
            ImageView artwork = ReflectionHelpers.getField(header, "artwork");
            artwork.setImageBitmap(cover);
            layout(header, 360, 286);
            canvas.translate(0, 275);
            header.draw(canvas);
            save(result, "hero-details-" + index);
            TextView heading = ReflectionHelpers.getField(header, "heading");
            assertEquals(item.title, heading.getText().toString());
            assertFalse(heading.isClickable());
            ShowsWordmark detail = ReflectionHelpers.getField(heading, "art");
            ShowsWordmark featured = ReflectionHelpers.getField(ReflectionHelpers.getField(hub, "heroTitle"), "art");
            assertTrue(detail.ready());
            assertTrue(featured.ready());
            assertSame(ReflectionHelpers.getField(detail, "bitmap"), ReflectionHelpers.getField(featured, "bitmap"));
            assertEquals(item.title, ((TextView) ReflectionHelpers.getField(hub, "heroTitle")).getText().toString());
            assertEquals(item.url, image.getTag(R.id.shows_watch_source_page));
            for (int w : new int[]{320, 360, 720}) {
                layout(hub, w, w == 720 ? 320 : 800);
                assertEquals(0, image.getPaddingStart());
                assertEquals(0, image.getPaddingEnd());
                assertEquals(w, image.getWidth());
                assertEquals(ImageView.ScaleType.CENTER_CROP, image.getScaleType());
            }
        }
        activity.finish();
    }

    @Test public void detachedOrReboundHolderCannotReceiveAnOldDecode() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsWordmark.trim();
        ShowsPosterImage image = new ShowsPosterImage(activity);
        activity.setContentView(image);
        ShowsWordmark handle = ReflectionHelpers.getField(image, "art");
        for (NativeContentItem entry : ITEMS) image.bind(entry, 192, 108);
        image.bind(ITEMS.get(1), 192, 108);
        for (int i = 0; i < 400 && !handle.ready(); i++) {
            Thread.sleep(5);
            ShadowLooper.idleMainLooper();
        }
        assertTrue(handle.ready());
        assertSame(ShowsWordmark.decode(activity.getResources(), R.drawable.show_cs_wtf),
                ReflectionHelpers.getField(handle, "bitmap"));
        image.bind(ITEMS.get(2), 192, 108);
        activity.setContentView(new View(activity));
        ShadowLooper.idleMainLooper();
        assertFalse(handle.ready());
        image.bind(item("Funny", "crazyshit.com/category/unknown"), 192, 108);
        activity.setContentView(image);
        ShadowLooper.idleMainLooper();
        assertFalse(handle.ready());
        activity.finish();
    }

    @Test public void weeklyHeadlinesStayDynamicAndOfficialHeroesDoNotRepeatPosterText() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, entry -> {}, entry -> {}, entry -> {});
        RecyclerView rail = ReflectionHelpers.getField(ReflectionHelpers.getField(hub, "thisWeekShelf"), "rail");
        RecyclerView.Adapter adapter = rail.getAdapter();
        RecyclerView.ViewHolder holder = adapter.createViewHolder(rail, 0);
        for (String text : new String[]{"Fights", "New headline for the next week"}) {
            hub.setThisWeek(Collections.singletonList(new NativeContentItem("media", text,
                    "https://crazyshit.com/video/example", "", "", "", "")));
            adapter.onBindViewHolder(holder, 0);
            TextView copy = ReflectionHelpers.getField(holder, "title");
            assertEquals(text, copy.getText().toString());
            assertFalse(ReflectionHelpers.getField(holder, "image") instanceof ShowsPosterImage);
        }
        NativeContentItem official = item("Always Be Prepared", "crazyshit.com/series/always-be-prepared_30");
        ShowsWordmark.decode(activity.getResources(), R.drawable.show_prepared_wide);
        ReflectionHelpers.setField(hub, "heroItems", Arrays.asList(ITEMS.get(1), official));
        for (int index = 0; index < 2; index++) {
            ReflectionHelpers.callInstanceMethod(hub, "showHero", ReflectionHelpers.ClassParameter.from(int.class, index),
                    ReflectionHelpers.ClassParameter.from(boolean.class, index != 0));
            ImageView hero = ReflectionHelpers.getField(hub, "heroImage");
            hero.setImageBitmap(ShowsPosterGalleryTest.artwork(2, true));
            layout(hub, 360, 800);
            assertEquals(index == 1, (boolean) ReflectionHelpers.getField(hero, "titleLed"));
            assertEquals(0, hero.getPaddingLeft());
        }
        ImageView outgoing = ReflectionHelpers.getField(hub, "heroPrevious");
        assertEquals(View.GONE, outgoing.getVisibility());
        assertNull(outgoing.getDrawable());
        Bitmap screen = Bitmap.createBitmap(360, 263, Bitmap.Config.ARGB_8888);
        hub.draw(new Canvas(screen));
        save(screen, "official-hero-fallback");
        activity.finish();
    }
}
