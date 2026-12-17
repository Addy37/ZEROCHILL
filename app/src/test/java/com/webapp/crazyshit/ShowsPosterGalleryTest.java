package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.*;
import android.view.View;
import android.widget.ImageView;
import androidx.recyclerview.widget.RecyclerView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Offline, deterministic, native graphics contact sheet. Exercise the production holders. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w400dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShowsPosterGalleryTest {
    static final String[] TITLES = {"Fight Night", "Classic Stories", "Digital Underground",
            "Prank Patrol", "Midnight", "The Most Unexpected Stories From All Over the Place"};
    static Bitmap artwork(int i, boolean portrait) {
        Bitmap bitmap = Bitmap.createBitmap(portrait ? 260 : 640, 360, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (portrait) canvas.translate(-190, 0);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        int[] colors = {0xffe3522f, 0xff508da9, 0xff27c1ac, 0xffdf48a0, 0xff7567cf, 0xffdaa55a};
        paint.setShader(new LinearGradient(0, 0, 0, 360, colors[i], 0xff17112b, Shader.TileMode.CLAMP));
        canvas.drawPaint(paint);
        paint.setShader(null);
        paint.setColor(0xffffe0ae);
        canvas.drawCircle(i % 2 == 0 ? 370 : 266, 106, 64, paint);
        Random random = new Random(100 + i);
        for (int layer = 0; layer < 3; layer++) {
            paint.setColor(0x55141324);
            Path ridge = new Path();
            ridge.moveTo(0,360);
            for (int x = 0; x <= 680; x += 40)
                ridge.lineTo(x, 85 + layer * 57 + random.nextInt(110));
            ridge.lineTo(680,360);
            canvas.drawPath(ridge, paint);
        }
        if (i == 0 || i == 2 || i == 5) {
            for (int j = 0; j < 550; j++) {
                paint.setColor((j & 1) == 0 ? 0x99ffddaf : colors[i]);
                canvas.drawCircle(random.nextInt(640), 210 + random.nextInt(150), 1 + j % 5, paint);
            }
        }
        return bitmap;
    }

    @Test public void gallery() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, item -> {}, item -> {}, item -> {});
        List<NativeContentItem> items = new ArrayList<>();
        Bitmap[] images = new Bitmap[TITLES.length];
        for (int i = 0; i < TITLES.length; i++) {
            items.add(new NativeContentItem(NativeContentItem.KIND_CATEGORY, TITLES[i],
                    "https://example.com/collection/" + i, "", "", "", ""));

        }
        hub.setBaddieHubCategories(items);
        hub.setCategories(items);
        for (String shelf : new String[]{"categoryShelf","baddieHubCategoryShelf"}) {
            for (int i = 0; i < images.length; i++) images[i] = artwork(i, shelf.startsWith("baddie"));
            RecyclerView rail = ReflectionHelpers.getField(ReflectionHelpers.getField(hub, shelf), "rail");
            RecyclerView.Adapter adapter = rail.getAdapter();
            RecyclerView.ViewHolder holder = adapter.createViewHolder(rail, 0);
            ImageView image = ReflectionHelpers.getField(holder, "image");
            View card = holder.itemView;
            int w = card.getLayoutParams().width, h = card.getLayoutParams().height;
            Bitmap result = Bitmap.createBitmap(3 * (w + 14) + 14, 2 * (h + 14) + 14, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            canvas.drawColor(Color.BLACK);
            long[] times = new long[120];
            for (int iteration = -12; iteration < times.length; iteration++) {
                int i = Math.floorMod(iteration, TITLES.length);
                long start = System.nanoTime();
                adapter.onBindViewHolder(holder, i);
                image.setImageBitmap(images[i]);
                card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                card.layout(0, 0, w, h);
                if (iteration >= 0) times[iteration] = System.nanoTime() - start;
                if (iteration < 0 || iteration >= TITLES.length) continue;
                assertEquals("Open " + TITLES[i], card.getContentDescription());
                canvas.save();
                canvas.translate(14 + i % 3 * (w + 14), 14 + i / 3 * (h + 14));
                card.draw(canvas);
                canvas.restore();
            }
            Arrays.sort(times);
            System.out.println("Warm bind + measure + layout (us) " + shelf + " median=" + times[60] / 1000
                    + " p95=" + times[113] / 1000);
            File folder = new File("build/reports/visual-tests");
            assertTrue(folder.exists() || folder.mkdirs());
            try (FileOutputStream out = new FileOutputStream(new File(folder, shelf + ".png"))) {
                assertTrue(result.compress(Bitmap.CompressFormat.PNG, 100, out));
            }
            adapter.onViewRecycled(holder);
        }
    }

    @Test public void previewFeaturedAndShelves() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, item -> {}, item -> {}, item -> {});
        List<NativeContentItem> items = new ArrayList<>();
        for (int i = 0; i < TITLES.length; i++) {
            items.add(new NativeContentItem(NativeContentItem.KIND_CATEGORY, TITLES[i],
                    "https://example.com/preview/" + i, "", "", "", ""));
        }
        hub.setCategories(items);
        hub.setBaddieHubCategories(items);
        ReflectionHelpers.setField(hub, "heroItems", items);
        ReflectionHelpers.callInstanceMethod(hub, "showHero", ReflectionHelpers.ClassParameter.from(int.class, 1),
                ReflectionHelpers.ClassParameter.from(boolean.class, false));
        ImageView hero = ReflectionHelpers.getField(hub, "heroImage");
        hero.setImageBitmap(artwork(1, false));
        layout(hub, 800, 1620);
        for (String name : new String[]{"categoryShelf", "baddieHubCategoryShelf"}) {
            RecyclerView rail = ReflectionHelpers.getField(ReflectionHelpers.getField(hub, name), "rail");
            for (int i = 0; i < rail.getChildCount(); i++) {
                RecyclerView.ViewHolder holder = rail.getChildViewHolder(rail.getChildAt(i));
                ImageView image = ReflectionHelpers.getField(holder, "image");
                int index = holder.getBindingAdapterPosition();
                image.setImageBitmap(artwork(index, name.startsWith("baddie")));
            }
        }
        layout(hub, 800, 1620);
        Bitmap result = Bitmap.createBitmap(800, 1620, Bitmap.Config.ARGB_8888);
        hub.draw(new Canvas(result));
        File folder = new File("build/reports/visual-tests");
        assertTrue(folder.exists() || folder.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(folder, "shows-hub.png"))) {
            assertTrue(result.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        assertEquals(items.get(1).url, hero.getTag(R.id.shows_watch_source_page));
    }

    @Test public void oneBoundedRasterPerDesignAcrossShelfSizes() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String url = "https://crazyshit.com/category/technology";
        int resource = ShowsArtCatalog.lookup(url, "Technology", false);
        Bitmap large = ShowsWordmark.decode(activity.getResources(), resource);
        assertNotNull(large);
        assertTrue(large.getAllocationByteCount() <= 452 * 314 * 4);
        assertSame(large, ShowsWordmark.decode(activity.getResources(),
                ShowsArtCatalog.lookup(url, "TECHNOLOGY", false)));
        assertEquals(0, ShowsArtCatalog.lookup(url, "Technology news", false));
        ShowsWordmark.trim();
        assertNotSame(large, ShowsWordmark.decode(activity.getResources(), resource));
        activity.finish();
    }

    @Test public void recurringCategoryWordmarksWithAndWithoutArt() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String[] names = {"Fights", "WTF", "Funny", "Technology", "Stories", "Accidents",
                "Gallery Dumps", "Bizarre", "Fail"};
        int w = 384, h = 216;
        ShowsPosterImage image = new ShowsPosterImage(activity);
        layout(image, w, h);
        for (boolean missing : new boolean[]{false, true}) {
            Bitmap sheet = Bitmap.createBitmap((w + 12) * 3 + 12, (h + 12) * 3 + 12, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(sheet);
            c.drawColor(Color.BLACK);
            for (int i = 0; i < names.length; i++) {
                String name = names[i];
                String url = "https://crazyshit.com/category/" + name.toLowerCase(Locale.US).replace(' ', '-');
                int id = ShowsArtCatalog.lookup(url, name, false);
                assertNotEquals(0, id);
                assertEquals(id, ShowsArtCatalog.lookup(url, name.toUpperCase(Locale.US), false));
                assertNotNull(ShowsWordmark.decode(activity.getResources(), id));
                image.bind(new NativeContentItem(NativeContentItem.KIND_CATEGORY, name,
                        url, "", "", "", ""), w, h);
                if (missing) image.setImageDrawable(new android.graphics.drawable.ColorDrawable(Color.BLACK));
                else image.setImageBitmap(artwork(i % 6, false));
                c.save();
                c.translate(12 + i % 3 * (w + 12), 12 + i / 3 * (h + 12));
                image.draw(c);
                c.restore();
                if (missing) assertNotEquals(Color.BLACK, sheet.getPixel(24 + i % 3 * (w + 12), 24 + i / 3 * (h + 12)));
                image.reset();
            }
            File output = new File("build/reports/visual-tests/shows-marks-" + (missing ? "missing" : "loaded") + ".png");
            output.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(output)) {
                assertTrue(sheet.compress(Bitmap.CompressFormat.PNG, 100, out));
            }
        }
        activity.finish();
    }

    private static void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }
}
