package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.ImageView;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w400dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShowsHomeShelvesTest {
    private Activity activity;
    private ShowsHubView hub;
    private final List<NativeContentItem> feed = new ArrayList<>();
    private String opened;

    @Before public void setup() {
        if (org.robolectric.RuntimeEnvironment.getApplication().getResources().getConfiguration().screenWidthDp == 320)
            org.robolectric.RuntimeEnvironment.setFontScale(1.35f);
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        PlaybackHistoryStore.clear(activity);
        AppearanceTheme.setAccent(activity, AppearanceTheme.Accent.PURPLE);
        for (ShowsShelfHeading heading : new ShowsShelfHeading[]{ShowsShelfHeading.CONTINUE, ShowsShelfHeading.WEEK})
            ShowsWordmark.decode(activity.getResources(), heading.artwork);
        String[] providers = {"kaotic.com", "efukt.com", "crazyshit.com"};
        String[] titles = {"Last Train to the Coast", "From the Mountain Pass to the Open Ocean in One Day",
                "On the Ridge", "The Long Way Home", "Summit", "Wading Through the Fog"};
        for (int i = 0; i < titles.length; i++) {
            feed.add(new NativeContentItem(NativeContentItem.KIND_MEDIA, titles[i],
                    "https://" + providers[i % 3] + "/video/" + i, "", "", "", ""));
        }
        record(0, 96000, 148000, false);
        record(3, 74000, 74000, true);
        hub = new ShowsHubView(activity, item -> fail(), item -> opened = item.pageUrl,
                item -> {}, item -> opened = item.url);
        hub.setThisWeek(feed);
    }

    private void record(int index, long position, long duration, boolean ended) {
        NativeContentItem item = feed.get(index);
        PlaybackHistoryStore.record(activity, item.title, item.url, "", position, duration, ended, true);
    }

    private RecyclerView rail(String name) {
        return ReflectionHelpers.getField(ReflectionHelpers.getField(hub, name), "rail");
    }

    private void layout(int width) {
        hub.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.EXACTLY));
        hub.layout(0, 0, width, 1800);
    }

    private void capture(int width, String name) throws Exception {
        layout(width);
        for (String id : new String[]{"continueShelf", "thisWeekShelf"}) {
            RecyclerView rail = rail(id);
            for (int i = 0; i < rail.getChildCount(); i++) {
                RecyclerView.ViewHolder holder = rail.getChildViewHolder(rail.getChildAt(i));
                ImageView image = ReflectionHelpers.getField(holder, "image");
                int index = holder.getBindingAdapterPosition();
                image.setImageBitmap(ShowsPosterGalleryTest.artwork(id.equals("continueShelf") ? 4 + index : index, false));
            }
        }
        layout(width);
        View body = ReflectionHelpers.getField(hub, "body");
        Bitmap result = Bitmap.createBitmap(width, body.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.drawColor(0xff000000);
        body.draw(canvas);
        File path = new File("build/reports/visual-tests/shows-home-" + name + ".png");
        path.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(path)) {
            assertTrue(result.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
    }

    @Test public void singleAndMultipleResumeCardsKeepTheirClickTargets() throws Exception {
        capture(800, "single");
        RecyclerView resume = rail("continueShelf");
        assertEquals(resume.getWidth(), resume.getChildAt(0).getWidth());
        resume.getChildAt(0).performClick();
        assertEquals(feed.get(0).url, opened);
        record(1, 16000, 0, false);
        hub.refreshContinueWatching();
        capture(800, "multiple");
        assertEquals(2, resume.getAdapter().getItemCount());
        assertTrue(resume.getChildAt(1).getLeft() < resume.getWidth());
        assertTrue(resume.getChildAt(1).getRight() > resume.getWidth());
        resume.getChildAt(0).performClick();
        assertEquals(feed.get(1).url, opened);
        rail("thisWeekShelf").getChildAt(2).performClick();
        assertEquals(feed.get(2).url, opened);
    }

    @Test public void dismissalReflowsAndPreservesWeeklyProgress() {
        record(1, 30000, 120000, false);
        hub.refreshContinueWatching();
        layout(800);
        RecyclerView weekly = rail("thisWeekShelf"), resume = rail("continueShelf");
        View weekCard = weekly.getChildAt(1);
        assertTrue(weekCard.getContentDescription().toString().contains("25% played"));
        int twoHeight = resume.getHeight();
        PlaybackHistoryStore.dismissFromShowsShelf(activity, PlaybackHistoryStore.continueWatchingShows(activity).get(0));
        hub.refreshContinueWatching();
        layout(800);
        assertTrue(resume.getHeight() > twoHeight);
        assertEquals(resume.getWidth(), resume.getChildAt(0).getWidth());
        assertTrue(weekCard.getContentDescription().toString().contains("25% played"));
        record(1, 66000, 120000, false);
        hub.refreshContinueWatching();
        layout(800);
        assertTrue(weekly.getChildAt(1).getContentDescription().toString().contains("55% played"));
    }

    private static View find(View view, String label) {
        if (label == null ? view instanceof RecyclerView : label.contentEquals(
                String.valueOf(view.getContentDescription()))) return view;
        if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), label);
                if (result != null) return result;
            }
        }
        return null;
    }

    @Test public void longPressKeepsShareAndDismissesTheSelectedCard() {
        layout(800);
        assertTrue(rail("continueShelf").getChildAt(0).performLongClick());
        android.app.Dialog menu = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertTrue(menu instanceof ShitTokShareSheet);
        SharedContentReference reference = ReflectionHelpers.getField(menu, "reference");
        assertEquals(feed.get(0).url, reference.externalUrl());
        find(menu.getWindow().getDecorView(), "Remove from Continue Watching").performClick();
        assertEquals(0, rail("continueShelf").getAdapter().getItemCount());
        assertEquals(2, PlaybackHistoryStore.load(activity).size());
    }

    @Test public void weeklyGridOpensTheSameItemAndKeepsTheOriginalRail() {
        layout(800);
        RecyclerView weekly = rail("thisWeekShelf");
        weekly.scrollBy(240, 0);
        int start = weekly.getChildAt(0).getLeft();
        find(hub, "View all This Week videos").performClick();
        android.app.Dialog sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        View decor = sheet.getWindow().getDecorView();
        for (int pass = 0; pass < 2; pass++) {
            decor.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, 800, 1600);
        }
        RecyclerView grid = (RecyclerView) find(decor, null);
        assertEquals(feed.size(), grid.getAdapter().getItemCount());
        grid.findViewHolderForAdapterPosition(1).itemView.performClick();
        assertEquals(feed.get(1).url, opened);
        assertFalse(sheet.isShowing());
        assertEquals(start, weekly.getChildAt(0).getLeft());
    }

    @Test @Config(qualifiers = "w320dp-h700dp-xhdpi")
    public void narrow() throws Exception {
        assertEquals(1.35f, activity.getResources().getConfiguration().fontScale, .01f);
        record(1, 16000, 56000, false);
        hub.refreshContinueWatching();
        capture(640, "narrow");
    }
}
