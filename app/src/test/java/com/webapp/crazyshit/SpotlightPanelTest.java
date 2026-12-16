package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w400dp-h840dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SpotlightPanelTest {
    private ActivityController<Activity> host;
    private SearchGlassOwner owner;
    private SearchPanel panel;
    private final Map<String, Integer> calls = new ConcurrentHashMap<>();

    @Before public void setup() {
        host = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = host.get();
        activity.setTheme(R.style.Theme_CrazyShit);
        activity.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        activity.getSharedPreferences(RecentSearchStore.PREFS, 0).edit().clear().commit();
        owner = new SearchGlassOwner(activity);
        panel = new SearchPanel(activity, new Intent().putExtra("scope", "all"), false, () -> {});
        panel.setProviderForTests(this::search);
        panel.create(null);
        activity.setContentView(panel.view);
    }

    @After public void close() {
        panel.close();
        owner.close();
        host.pause().stop().destroy();
    }

    private List<NativeContentItem> search(String name, String query) throws IOException {
        int count = calls.merge(name, 1, Integer::sum);
        List<NativeContentItem> results = new ArrayList<>();
        if (name.equals("Creators") && count == 1) throw new IOException();
        boolean creator = name.equals("Creators");
        int size = creator ? 3 : name.equals("CrazyShit") ? 16 : 0;
        for (int n = 0; n < size; n++) {
            String title = creator ? "Blue " + query + " " + n : query + " crossing " + n;
            results.add(new NativeContentItem(creator ? NativeContentItem.KIND_CREATOR : NativeContentItem.KIND_MEDIA,
                    title, "https://example.invalid/" + name + "/" + query + "/" + n, "", "", name, ""));
        }
        return results;
    }

    @Test public void submitRetryReuseAndRestore() throws Exception {
        panel.field().setText("Ridge");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertTrue(calls.isEmpty());
        panel.field().onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        await(() -> calls.size() == 9 && find("Retry Creators") != null && find("Ridge crossing 0") != null);
        capture("retry");
        find("Retry Creators").performClick();
        await(() -> find("View all Creators") != null && find("View all Shows") != null);
        assertEquals(Integer.valueOf(2), calls.get("Creators"));
        assertNotNull(find("Ridge crossing 0"));
        capture("all");
        find("View all Shows").performClick();
        RecyclerView list = ReflectionHelpers.getField(panel, "recycler");
        LinearLayoutManager layout = (LinearLayoutManager) list.getLayoutManager();
        measure();
        capture("shows");
        layout.scrollToPositionWithOffset(8, -10);
        measure();
        int first = layout.findFirstVisibleItemPosition();
        assertTrue(first > 0);
        find("All search").performClick();
        measure();
        find("Shows search").performClick();
        measure();
        assertEquals(first, layout.findFirstVisibleItemPosition());
        assertEquals(10, calls.values().stream().mapToInt(i -> i).sum());
        find("Clear search").performClick();
        measure();
        assertNotNull(find("Pin search Ridge"));
        find("Pin search Ridge").performClick();
        measure();
        capture("history");
    }

    @Test public void privateSearchNeverRestoresQueryAndLinksStayLocal() throws Exception {
        host.get().getSharedPreferences("app_prefs", 0).edit().putBoolean(LibraryPrivacy.SETTING, true).commit();
        find("Private search").performClick();
        panel.field().setText("https://example.invalid/private?token=x");
        panel.field().onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        find("Shows search").performClick();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertTrue(calls.isEmpty());
        find("All search").performClick();
        panel.field().setText("Ridge");
        panel.field().onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        await(() -> find("Ridge crossing 0") != null && calls.size() == 8);
        assertFalse(calls.containsKey("Library"));
        Bundle saved = new Bundle();
        panel.save(saved);
        assertTrue(saved.getBoolean("private"));
        assertFalse(saved.containsKey("typed"));
        assertFalse(saved.containsKey("active"));
        assertTrue(RecentSearchStore.load(host.get()).isEmpty());
        find("Private search").performClick();
        assertEquals(0, panel.field().length());
        assertTrue(RecentSearchStore.load(host.get()).isEmpty());
    }

    @Test public void lateResultCannotReplaceNewSearchOrRecordTyping() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        panel.setProviderForTests((name, query) -> {
            if (query.equals("First") && name.equals("CrazyShit")) {
                entered.countDown();
                try { release.await(3, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
                finished.countDown();
            }
            return search(name, query);
        });
        panel.field().setText("First");
        panel.field().onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        assertTrue(entered.await(3, TimeUnit.SECONDS));
        panel.field().setText("Second");
        assertTrue(finished.await(3, TimeUnit.SECONDS));
        release.countDown();
        assertFalse(RecentSearchStore.load(host.get()).contains("Second"));
        panel.field().onEditorAction(EditorInfo.IME_ACTION_SEARCH);
        await(() -> find("Second crossing 0") != null);
        assertNull(find("First crossing 0"));
    }

    private View find(String description) { return find(panel.view, description); }

    private View find(View view, String description) {
        if (description.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View target = find(group.getChildAt(i), description);
            if (target != null) return target;
        }
        return null;
    }

    private void await(BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 100; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25));
            measure();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Missing expected Spotlight state, provider calls " + calls);
    }

    private void measure() {
        panel.view.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(840, View.MeasureSpec.EXACTLY));
        panel.view.layout(0, 0, 400, 840);
    }

    private void capture(String name) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(400, 840, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(android.graphics.Color.BLACK);
        panel.view.draw(new Canvas(bitmap));
        File folder = new File("build/reports/visual-tests");
        assertTrue(folder.isDirectory() || folder.mkdirs());
        try (FileOutputStream stream = new FileOutputStream(new File(folder, "spotlight-" + name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } finally {
            bitmap.recycle();
        }
    }
}
