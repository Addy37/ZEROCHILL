package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.webapp.crazyshit.SearchPanel.Scope;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Production Spotlight with offline results. Deliberately exercise the missing-art fallback. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w400dp-h840dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SpotlightTabsTest {
    private static final List<String> PROVIDERS = List.of("CrazyShit", "EFukt", "Kaotic", "Creators",
            "Bunkr", "Erome", "XMegaDrive", "BaddieHub", "Library");
    private ActivityController<Activity> host;
    private SearchGlassOwner owner;
    private SearchPanel panel;
    private RecyclerView list;
    private int width;

    private void open(int width, String scope, SearchPanel.Provider provider) {
        this.width = width;
        host = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = host.get();
        activity.setTheme(R.style.Theme_CrazyShit);
        activity.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        owner = new SearchGlassOwner(activity);
        panel = new SearchPanel(activity, new Intent().putExtra("scope", scope), false, () -> {});
        panel.setProviderForTests(provider);
        panel.create(null);
        activity.setContentView(panel.view);
        list = ReflectionHelpers.getField(panel, "recycler");
        submit("Ridge");
    }

    @After public void close() {
        if (panel != null) panel.close();
        if (owner != null) owner.close();
        if (host != null) host.pause().stop().destroy();
        RuntimeEnvironment.setFontScale(1f);
    }

    private void submit(String query) {
        panel.field().setText(query);
        panel.field().onEditorAction(EditorInfo.IME_ACTION_SEARCH);
    }

    private static List<NativeContentItem> results(String source, String query) {
        boolean creators = source.equals("Creators");
        boolean albums = source.equals("Bunkr") || source.equals("Erome");
        String kind = creators ? NativeContentItem.KIND_CREATOR : albums ? NativeContentItem.KIND_SERIES
                : NativeContentItem.KIND_MEDIA;
        String base = "https://example.invalid/" + source + "/";
        String title = query + " " + switch (source) {
            case "Creators" -> "Studio";
            case "Bunkr" -> "archives";
            case "Erome" -> "journal";
            case "XMegaDrive" -> "lookout";
            case "BaddieHub" -> "descent";
            case "Library" -> "highlights";
            default -> "summit";
        };
        String description = albums ? "34 pictures · 2 videos" : "";
        List<NativeContentItem> items = new ArrayList<>();
        items.add(new NativeContentItem(kind, title, base + "first", "", "", source, "", description));
        items.add(new NativeContentItem(kind, "Ridge expedition across the northern plateau at sunset",
                base + "long", "", "", "Northern lights collective", "", description));
        if (source.equals("XMegaDrive") || source.equals("BaddieHub"))
            items.add(new NativeContentItem(NativeContentItem.KIND_CATEGORY, "Ridge trails",
                    base + "trails", "", "", source, ""));
        return items;
    }

    @Test public void allSevenSourceTabsKeepOneLeadingMatchAndUsableRows() throws Exception {
        open(400, "all", SpotlightTabsTest::results);
        waitForPages();
        for (Scope scope : Scope.values()) if (scope != Scope.ALL) {
            select(scope);
            checkResults(scope);
            capture(SearchPanel.scopeLabel(scope));
        }
    }

    @Test @Config(qualifiers = "w320dp-h840dp-mdpi")
    public void narrowScreenWithLargeTextKeepsMatchTitleAndCreatorActionsReachable() throws Exception {
        RuntimeEnvironment.setFontScale(1.3f);
        open(320, "all", SpotlightTabsTest::results);
        waitForPages();
        for (Scope scope : List.of(Scope.ONLYFAP, Scope.EROME, Scope.SHOWS)) {
            select(scope);
            checkResults(scope);
            capture(SearchPanel.scopeLabel(scope) + "-large-text");
        }
    }

    private void waitForPages() throws Exception {
        SpotlightSearch all = ReflectionHelpers.getField(panel, "universal");
        await(() -> PROVIDERS.stream().allMatch(source -> all.completed(source) != null));
    }

    private void select(Scope scope) throws Exception {
        for (TextView chip : ReflectionHelpers.<List<TextView>>getField(panel, "scopeViews")) {
            if (chip.getTag() != scope) continue;
            assertTrue(chip.performClick());
            await(() -> list.isShown() && list.getChildCount() > 0 && !pending());
            assertEquals(scope, ReflectionHelpers.getField(panel, "scope"));
            View strip = ReflectionHelpers.getField(panel, "scopeScroll");
            assertTrue(scope.name(), bounds(strip).contains(bounds(chip)));
            assertEquals("Ridge", panel.field().getText().toString());
            return;
        }
        fail("Missing tab " + scope);
    }

    private void checkResults(Scope scope) {
        View controls = ReflectionHelpers.getField(panel, "controlsRow");
        assertEquals(scope == Scope.ONLYFAP || scope == Scope.EROME, controls.isShown());
        ArrayList<View> labels = new ArrayList<>();
        list.findViewsWithText(labels, "BEST MATCH", View.FIND_VIEWS_WITH_TEXT);
        labels.removeIf(view -> !view.isShown());
        assertEquals(scope.name(), 1, labels.size());
        View heading = labels.get(0);
        View card = list.findContainingItemView(heading);
        assertNotNull(card);
        assertTrue(card.hasOnClickListeners());
        assertTrue(card.isLongClickable());
        TextView title = matchTitle(card);
        assertNotNull(scope.name(), title);
        assertTrue(card.getContentDescription().toString().contains(title.getText().toString()));
        if (scope == Scope.BUNKR_ALBUMS || scope == Scope.EROME)
            assertEquals(scope == Scope.BUNKR_ALBUMS ? "Ridge archives" : "Ridge journal", title.getText().toString());
        Rect labelBounds = bounds(heading), titleBounds = bounds(title);
        assertTrue(scope.name(), labelBounds.bottom <= titleBounds.top);
        assertTrue(scope.name(), titleBounds.width() > 0 && titleBounds.height() > 0);
        assertTrue(scope.name(), new Rect(0, 0, width, 840).contains(titleBounds));
        if (scope == Scope.ONLYFAP) {
            TextView star = ((OnlyFapCreatorSearchAdapter.Holder) list.getChildViewHolder(card)).favorite;
            assertTrue(star.isShown());
            assertTrue(star.isClickable());
            assertTrue(String.valueOf(star.getContentDescription()).contains(title.getText()));
            assertTrue(bounds(star).toString(), new Rect(0, 0, width, 840).contains(bounds(star)));
        }
    }

    private TextView matchTitle(View view) {
        if (!view.isShown()) return null;
        if (view instanceof TextView text && text.getText().toString().startsWith("Ridge ")) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView title = matchTitle(group.getChildAt(i));
            if (title != null) return title;
        }
        return null;
    }

    private Rect bounds(View view) {
        int[] at = new int[2], origin = new int[2];
        view.getLocationInWindow(at);
        panel.view.getLocationInWindow(origin);
        int x = at[0] - origin[0], y = at[1] - origin[1];
        return new Rect(x, y, x + view.getWidth(), y + view.getHeight());
    }

    @Test public void recycledCardsLoseRuntimeAndNeverFeatureAnUnrelatedOrRandomResult() {
        host = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = host.get();
        activity.setTheme(R.style.Theme_CrazyShit);
        List<NativeContentItem> opened = new ArrayList<>();
        GlobalSearchAdapter adapter = new GlobalSearchAdapter(opened::add);
        try {
            NativeContentItem video = new NativeContentItem(NativeContentItem.KIND_MEDIA,
                    "Ridge pass", "https://example.invalid/pass", "", "", "", "", "2:45");
            NativeContentItem other = results("BaddieHub", "Valley").get(0);
            var first = GlobalSearchAdapter.Entry.item(video, GlobalSearchAdapter.SOURCE_REMOTE);
            var second = GlobalSearchAdapter.Entry.item(other, GlobalSearchAdapter.SOURCE_REMOTE);
            adapter.setScope(Scope.BADDIEHUB);
            adapter.setQuery("Ridge");
            adapter.replace(List.of(first, second));
            var holder = (GlobalSearchAdapter.ResultHolder) adapter.onCreateViewHolder(
                    new RecyclerView(activity), adapter.getItemViewType(0));
            adapter.onBindViewHolder(holder, 0);
            assertEquals(View.VISIBLE, holder.match.getVisibility());
            assertEquals("2:45", holder.duration.getText().toString());
            adapter.onBindViewHolder(holder, 1);
            assertEquals(View.GONE, holder.match.getVisibility());
            assertEquals(View.GONE, holder.duration.getVisibility());
            assertTrue(holder.card.performClick());
            assertEquals(List.of(other), opened);
            adapter.replace(List.of(second));
            adapter.onBindViewHolder(holder, 0);
            assertEquals(View.GONE, holder.match.getVisibility());
            adapter.resetOrder();
            adapter.replace(List.of(GlobalSearchAdapter.Entry.NO_MATCH,
                    GlobalSearchAdapter.Entry.section("Random videos"), first));
            adapter.onBindViewHolder(holder, 2);
            assertEquals(View.GONE, holder.match.getVisibility());
        } finally {
            adapter.close();
        }
    }

    @Test public void retryReplacesFailureAndNewEmptyQueryClearsOldMatch() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        CountDownLatch release = new CountDownLatch(1);
        try {
            open(400, "xmegadrive", (source, query) -> {
                if (attempts.incrementAndGet() == 1) {
                    release.await();
                    throw new IOException("Simulated source failure");
                }
                return query.equals("Ridge") ? results(source, query) : List.of();
            });
            await(() -> pending() && attempts.get() == 1);
            capture("loading");
        } finally {
            release.countDown();
        }
        await(() -> !pending());
        TextView retry = ReflectionHelpers.getField(panel, "searchState");
        assertTrue(retry.isShown());
        assertTrue(retry.getText().toString().toLowerCase(java.util.Locale.ROOT).contains("retry"));
        capture("retry");
        assertTrue(retry.performClick());
        await(() -> !pending() && list.getChildCount() > 0);
        assertEquals(2, attempts.get());
        checkResults(Scope.XMEGADRIVE);
        submit("Valley");
        await(() -> !pending() && attempts.get() == 3);
        assertEquals(0, list.getAdapter().getItemCount());
        TextView message = ReflectionHelpers.getField(panel, "status");
        assertTrue(message.isShown());
        assertTrue(message.getText().toString().contains("Valley"));
        capture("empty");
    }

    private boolean pending() {
        return ReflectionHelpers.<Integer>getField(panel, "pendingSources") > 0;
    }

    private void await(BooleanSupplier ready) throws Exception {
        for (int i = 0; i < 120; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25));
            panel.view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(840, View.MeasureSpec.EXACTLY));
            panel.view.layout(0, 0, width, 840);
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Spotlight did not reach the expected state for " + panel.field().getContentDescription());
    }

    private void capture(String label) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(width, 840, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLACK);
        panel.view.draw(new Canvas(bitmap));
        File folder = new File("build/reports/visual-tests");
        assertTrue(folder.isDirectory() || folder.mkdirs());
        try (FileOutputStream output = new FileOutputStream(new File(folder, "spotlight-tabs-" + label + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            bitmap.recycle();
        }
    }
}
