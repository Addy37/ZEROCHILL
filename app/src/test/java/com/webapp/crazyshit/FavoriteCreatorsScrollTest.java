package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** Exercise the actual View All adapter, rather than CreatorListAdapter. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, shadows = {FavoriteCreatorsScrollTest.Preloads.class, FavoriteCreatorsScrollTest.NoCoverNetwork.class})
public class FavoriteCreatorsScrollTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @Implements(value = CreatorGalleryPreloader.class, isInAndroidSdk = false)
    public static class Preloads {
        static int warmCalls;
        @Implementation protected static void warm(Context context, CreatorGallerySpec spec, int priority) {
            warmCalls++;
        }
    }

    @Implements(value = CreatorAvatarFallback.class, isInAndroidSdk = false)
    public static class NoCoverNetwork {
        @Implementation protected static List<NativeContentItem> fetchFavoriteCoverPreview(Context context,
                CreatorCatalog.FavoriteGroup group, long deadline) {
            return Collections.emptyList();
        }
    }

    @Before public void reset() {
        for (String prefs : Arrays.asList("creator_favorites", CreatorCatalog.PREFS,
                "manual_creator_merges_v1", "creator_avatar_overrides_v1", "zerochill_update_inbox_v1",
                "onlyfap_hot_gallery_sessions"))
            context.getSharedPreferences(prefs, 0).edit().clear().commit();
        ManualCreatorMergeStore.clearCacheForTest();
        CreatorAvatarOverrideStore.clearCacheForTest();
        Map<?, ?> sessions = ReflectionHelpers.getStaticField(BunkrGallerySessionStore.class, "SESSIONS");
        sessions.clear();
        Preloads.warmCalls = 0;
    }

    private void seedFavorites(int size) {
        List<NativeContentItem> creators = new ArrayList<>();
        HashSet<String> keys = new HashSet<>();
        for (int i = 0; i < size; i++) {
            String name = String.format(java.util.Locale.US, "Testcreator%03d", i);
            creators.add(new NativeContentItem(NativeContentItem.KIND_CREATOR, name,
                    "https://fapello.com/" + name.toLowerCase(java.util.Locale.US) + "/",
                    "", "", "", "", "", name));
            keys.add(name.toLowerCase(java.util.Locale.US));
        }
        context.getSharedPreferences("creator_favorites", 0).edit().putStringSet("creators", keys).commit();
        CreatorCatalog.remember(context, creators);
    }

    private RecyclerView grid(CreatorsActivity activity) {
        return ReflectionHelpers.getField(activity, "recycler");
    }

    private void layout(RecyclerView grid) {
        grid.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, 1080, 800);
    }

    @Test public void bindingAndAttachingMergedCardsNeverWarmsGalleries() {
        seedFavorites(48);
        assertTrue(ManualCreatorMergeStore.merge(context,
                Collections.singleton("testcreator000"), Collections.singleton("testcreator001"),
                "testcreator000", "testcreator000"));
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            RecyclerView grid = grid(controller.get());
            layout(grid);
            RecyclerView.Adapter adapter = grid.getAdapter();
            assertEquals(47, adapter.getItemCount());
            for (int position = 0; position < adapter.getItemCount(); position++) {
                RecyclerView.ViewHolder holder = adapter.createViewHolder(grid, 0);
                adapter.bindViewHolder(holder, position);
                adapter.onViewAttachedToWindow(holder);
                adapter.onViewDetachedFromWindow(holder);
                adapter.onViewRecycled(holder);
            }
            assertEquals(0, Preloads.warmCalls);
        }
    }

    @Test public void updatesFilterUsesExistingUnreadCountsAndKeepsFavorites() throws Exception {
        seedFavorites(3);
        writeUnread("Testcreator001", 2);
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorsActivity activity = controller.get();
            TextView updates = ReflectionHelpers.getField(activity, "updatesFilter");
            assertTrue(updates.performClick());
            assertEquals(1, grid(activity).getAdapter().getItemCount());
            assertEquals(3, CreatorFavoriteStore.names(context).size());
            TextView all = ReflectionHelpers.getField(activity, "allFilter");
            assertTrue(all.performClick());
            assertEquals(3, grid(activity).getAdapter().getItemCount());
        }
    }

    @Test public void alphabetIndexSkipsUnavailableLettersAndClampsEdges() {
        boolean[] available = new boolean[27];
        assertEquals(-1, CreatorsActivity.nearestAvailableIndex(12, available));
        available[0] = true;
        available[12] = true;
        available[25] = true;
        assertEquals(0, CreatorsActivity.nearestAvailableIndex(-4, available));
        assertEquals(12, CreatorsActivity.nearestAvailableIndex(6, available));
        assertEquals(12, CreatorsActivity.nearestAvailableIndex(13, available));
        assertEquals(25, CreatorsActivity.nearestAvailableIndex(28, available));
    }

    @Test public void alphabetDragShowsIndicatorAndReleasesOnCancel() {
        List<NativeContentItem> creators = new ArrayList<>();
        HashSet<String> keys = new HashSet<>();
        for (String prefix : Arrays.asList("Alpha", "Middle", "Zulu")) {
            for (int i = 0; i < 16; i++) {
                String name = prefix + "Fixture" + i;
                String key = name.toLowerCase(java.util.Locale.US);
                creators.add(new NativeContentItem(NativeContentItem.KIND_CREATOR, name,
                        "https://fapello.com/" + key + "/", "", "", "", "", "", key));
                keys.add(key);
            }
        }
        context.getSharedPreferences("creator_favorites", 0).edit().putStringSet("creators", keys).commit();
        CreatorCatalog.remember(context, creators);
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorsActivity activity = controller.get();
            android.widget.LinearLayout index = ReflectionHelpers.getField(activity, "letterIndex");
            TextView bubble = ReflectionHelpers.getField(activity, "letterBubble");
            View stage = (View) index.getParent();
            stage.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY));
            stage.layout(0, 0, 1080, 900);
            assertEquals(27, index.getChildCount());
            assertTrue(index.getWidth() > BrowseUi.dp(activity, 22));
            long now = android.os.SystemClock.uptimeMillis();
            android.view.MotionEvent down = android.view.MotionEvent.obtain(now, now,
                    android.view.MotionEvent.ACTION_DOWN, 2f, 2f, 0);
            android.view.MotionEvent move = android.view.MotionEvent.obtain(now, now + 16,
                    android.view.MotionEvent.ACTION_MOVE, 2f, (index.getChildAt(12).getTop() + index.getChildAt(12).getBottom()) / 2f, 0);
            android.view.MotionEvent cancel = android.view.MotionEvent.obtain(now, now + 32,
                    android.view.MotionEvent.ACTION_CANCEL, 2f, 899f, 0);
            try {
                assertTrue(index.dispatchTouchEvent(down));
                assertEquals(View.VISIBLE, bubble.getVisibility());
                assertEquals("A", bubble.getText().toString());
                assertTrue(index.getChildAt(0).isSelected());
                assertTrue(index.dispatchTouchEvent(move));
                assertEquals("M", bubble.getText().toString());
                assertTrue(index.getChildAt(12).isSelected());
                assertFalse(index.getChildAt(0).isSelected());
                assertTrue(bubble.getTranslationY() >= 0);
                assertTrue(bubble.getTranslationY() <= stage.getHeight() - BrowseUi.dp(activity, 58));
                assertTrue(index.dispatchTouchEvent(cancel));
                assertEquals(View.GONE, bubble.getVisibility());
                assertFalse(index.getChildAt(12).isSelected());
                assertEquals(48, grid(activity).getAdapter().getItemCount());
            } finally { down.recycle(); move.recycle(); cancel.recycle(); }
        }
    }

    @Test public void prefetchIsTwoRowsAndFollowsReversalsAndListEdges() {
        assertArrayEquals(new int[]{12, 13, 14, 15, 16, 17},
                CreatorsActivity.avatarPrefetchPositions(3, 11, 48, 3, 1));
        assertArrayEquals(new int[]{8, 7, 6, 5, 4, 3},
                CreatorsActivity.avatarPrefetchPositions(9, 17, 48, 3, -1));
        assertArrayEquals(new int[]{46, 47},
                CreatorsActivity.avatarPrefetchPositions(36, 45, 48, 3, 1));
        assertArrayEquals(new int[0], CreatorsActivity.avatarPrefetchPositions(0, 8, 48, 3, -1));
        assertArrayEquals(new int[0], CreatorsActivity.avatarPrefetchPositions(-1, -1, 48, 3, 1));
    }

    @Test public void avatarDecodeRetainsAspectRatioAndDoesNotUpscaleSmallSources() {
        assertEquals(0.086f, CreatorsActivity.AVATAR_DOWNSAMPLE.getScaleFactor(2000, 1000, 86, 86), 0.001f);
        assertEquals(0.0258f, CreatorsActivity.AVATAR_DOWNSAMPLE.getScaleFactor(10000, 100, 86, 86), 0.001f);
        assertEquals(1f, CreatorsActivity.AVATAR_DOWNSAMPLE.getScaleFactor(40, 60, 86, 86), 0.001f);
    }

    @Test public void inboxChangesRefreshBadgesWithoutWaitingForAnotherVisit() throws Exception {
        seedFavorites(12);
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            RecyclerView grid = grid(controller.get());
            layout(grid);
            RecyclerView.Adapter adapter = grid.getAdapter();
            RecyclerView.ViewHolder holder = adapter.createViewHolder(grid, 0);
            adapter.bindViewHolder(holder, 0);
            TextView badge = ReflectionHelpers.getField(holder, "updateBadge");
            assertEquals(View.GONE, badge.getVisibility());
            writeUnread("Testcreator000", 7);
            shadowOf(Looper.getMainLooper()).idle();
            adapter.onBindViewHolder(holder, 0, Collections.singletonList("badges"));
            assertEquals("7", badge.getText().toString());
            assertTrue(holder.itemView.getContentDescription().toString().contains("7 new items"));
            UpdateInboxStore.markCreatorRead(context, Arrays.asList("Testcreator000"));
            shadowOf(Looper.getMainLooper()).idle();
            adapter.onBindViewHolder(holder, 0, Collections.singletonList("badges"));
            assertEquals(View.GONE, badge.getVisibility());
        }
    }

    @Test public void tapPassesPersistedSessionWithoutRestoringOnTheListThread() throws Exception {
        seedFavorites(1);
        String query = "Testcreator000";
        CreatorGallerySpec spec = CreatorGallerySpec.from(CreatorCatalog.favoriteGroups(context).get(0));
        String id = BunkrGallerySessionStore.createCreator(query, "", spec.sessionKey);
        String persistedKey = "creator:" + CreatorNameMatcher.normalized(spec.sessionKey);
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Cached photo",
                "https://fapello.com/testcreator000/1/", "", "", "", "", "");
        BunkrGallerySessionStore.recordCreatorBatch(context, id, Collections.singletonList(item), false,
                new JSONObject().put("query", query));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!id.equals(context.getSharedPreferences("onlyfap_hot_gallery_sessions", 0)
                .getString(persistedKey, "")) && System.nanoTime() < deadline) Thread.sleep(10);
        Map<?, ?> sessions = ReflectionHelpers.getStaticField(BunkrGallerySessionStore.class, "SESSIONS");
        sessions.clear();
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorsActivity activity = controller.get();
            RecyclerView grid = grid(activity);
            // Navigation must originate from a real attached card with a valid adapter position.
            // Manually binding a detached holder leaves NO_POSITION by design.
            grid.forceLayout();
            layout(grid);
            RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(0);
            assertNotNull("Favorite card must be attached", holder);
            assertEquals(0, holder.getBindingAdapterPosition());
            assertTrue(holder.itemView.performClick());
            Intent launched = shadowOf(activity).getNextStartedActivity();
            assertNotNull("Tapping a valid favorite opens its gallery", launched);
            assertTrue(CreatorGalleryTransition.isScoped(launched));
            assertEquals(OnlyFapGalleryActivity.class.getName(), launched.getComponent().getClassName());
            assertEquals(id, launched.getStringExtra(NativeFeedBrowserActivity.EXTRA_CREATOR_GALLERY_SESSION));
            // Artwork may already have restored this snapshot on its worker thread.
            assertEquals(0, Preloads.warmCalls);
            assertNotNull(BunkrGallerySessionStore.restore(context, id));
        }
    }

    @Test public void customAvatarUsesZoomSizedOriginalAndBorderlessContainer() throws Exception {
        seedFavorites(1);
        assertTrue(CreatorAvatarOverrideStore.save(context, Collections.singleton("testcreator000"),
                "https://cdn.example.com/custom.jpg", "https://fapello.com/testcreator000/", 0.27f, 0.72f, 2.4f));
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            RecyclerView grid = grid(controller.get());
            Object adapter = grid.getAdapter();
            List<?> cards = ReflectionHelpers.getField(adapter, "cards");
            Object card = cards.get(0);
            java.lang.reflect.Method requestMethod = adapter.getClass().getDeclaredMethod("avatarRequest", card.getClass());
            requestMethod.setAccessible(true);
            com.bumptech.glide.RequestBuilder<?> request = (com.bumptech.glide.RequestBuilder<?>) requestMethod.invoke(adapter, card);
            int expected = Math.round(BrowseUi.dp(controller.get(), 128) * 2.4f);
            assertEquals(expected, request.getOverrideWidth());
            assertEquals(expected, request.getOverrideHeight());
            assertFalse(request.isTransformationAllowed());
            CreatorAvatarOverrideStore.Override crop = ReflectionHelpers.getField(card, "avatarOverride");
            assertEquals(0.27f, crop.focusX, 0.001f);
            assertEquals(0.72f, crop.focusY, 0.001f);
            RecyclerView.ViewHolder holder = grid.getAdapter().createViewHolder(grid, 0);
            CreatorAvatarImageView avatar = ReflectionHelpers.getField(holder, "avatar");
            assertTrue(avatar.getClipToOutline());
            CreatorsActivity.CreatorArtworkFrame artwork = ReflectionHelpers.getField(holder, "artworkFrame");
            assertSame(artwork, avatar.getParent());
            assertNull(artwork.getForeground());
        }
    }

    @Test public void artworkFillsFixedPortraitFrameWithoutWaitingForImage() {
        CreatorsActivity.CreatorArtworkFrame frame = new CreatorsActivity.CreatorArtworkFrame(context);
        for (int width : new int[]{80, 120, 200}) {
            frame.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            assertEquals(width, frame.getMeasuredWidth());
            assertEquals(Math.round(width * 4f / 3f), frame.getMeasuredHeight());
        }
    }

    @Test public void unreadAliasesDoNotCountTheSameCreatorTwice() throws Exception {
        seedFavorites(1);
        writeUnread("Testcreator000", 3);
        Map<String, Integer> counts = UpdateInboxStore.unreadCreatorContentCounts(context);
        assertEquals(3, UpdateInboxStore.unreadCreatorContentCount(counts,
                Arrays.asList("Testcreator000", "testcreator000", "Testcreator000")));
        UpdateInboxStore.markCreatorRead(context, Collections.singletonList("Testcreator000"));
        assertEquals(3, UpdateInboxStore.unreadCreatorContentCount(counts,
                Collections.singletonList("Testcreator000")));
        assertEquals(0, UpdateInboxStore.unreadCreatorContentCount(
                UpdateInboxStore.unreadCreatorContentCounts(context), Collections.singletonList("Testcreator000")));
    }

    @Test @Config(sdk = {35, 36})
    public void creatorOptionsOpenAndLaunchAvatarPicker() {
        seedFavorites(1);
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorsActivity activity = controller.get();
            RecyclerView grid = grid(activity);
            layout(grid);
            View tile = grid.getChildAt(0);
            assertNotNull(tile);
            RecyclerView.ViewHolder holder = grid.getChildViewHolder(tile);
            TextView more = ReflectionHelpers.getField(holder, "more");
            assertTrue(more.isAttachedToWindow());
            java.util.Set<String> favorites = new HashSet<>(CreatorFavoriteStore.names(context));

            // Dispatch a real tap through the attached grid item, including delayed click handling.
            int[] tileAt = new int[2], buttonAt = new int[2];
            tile.getLocationInWindow(tileAt);
            more.getLocationInWindow(buttonAt);
            float x = buttonAt[0] - tileAt[0] + more.getWidth() / 2f;
            float y = buttonAt[1] - tileAt[1] + more.getHeight() / 2f;
            long at = android.os.SystemClock.uptimeMillis();
            android.view.MotionEvent down = android.view.MotionEvent.obtain(at, at,
                    android.view.MotionEvent.ACTION_DOWN, x, y, 0);
            android.view.MotionEvent up = android.view.MotionEvent.obtain(at, at + 40,
                    android.view.MotionEvent.ACTION_UP, x, y, 0);
            try {
                assertTrue(tile.dispatchTouchEvent(down));
                assertTrue(tile.dispatchTouchEvent(up));
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300));
            } finally { down.recycle(); up.recycle(); }

            android.widget.PopupWindow popup = shadowOf(RuntimeEnvironment.getApplication()).getLatestPopupWindow();
            assertNotNull("Creator options must open a popup", popup);
            assertTrue(popup.isShowing());
            assertFalse(activity.isFinishing());
            assertNull("Opening options must not navigate", shadowOf(activity).getNextStartedActivity());
            GlassMenuTestSupport.assertGlass(popup);
            assertTrue(GlassMenuTestSupport.hasAction(popup, "Remove from favorites"));
            assertTrue(GlassMenuTestSupport.click(popup, "Change avatar"));
            assertFalse(popup.isShowing());
            Intent picker = shadowOf(activity).getNextStartedActivity();
            assertNotNull("Existing avatar picker must launch", picker);
            assertEquals(NativeFeedBrowserActivity.class.getName(), picker.getComponent().getClassName());
            assertEquals(favorites, CreatorFavoriteStore.names(context));
            assertFalse(activity.isFinishing());
        }
    }

    @Test @Config(sdk = {35, 36})
    public void mergedCreatorOptionsCanDismissAndRestoreDefaultAvatarWithoutUnmerging() {
        seedFavorites(2);
        assertTrue(ManualCreatorMergeStore.merge(context,
                Collections.singleton("testcreator000"), Collections.singleton("testcreator001"),
                "testcreator000", "testcreator000"));
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorsActivity activity = controller.get();
            RecyclerView grid = grid(activity);
            layout(grid);
            RecyclerView.ViewHolder holder = grid.getChildViewHolder(grid.getChildAt(0));
            TextView more = ReflectionHelpers.getField(holder, "more");
            java.util.Set<String> keys = new HashSet<>(Arrays.asList("testcreator000", "testcreator001"));
            // Store the fixture after binding so the test needs no remote artwork request.
            assertTrue(CreatorAvatarOverrideStore.save(context, keys,
                    "https://fixture.invalid/avatar.jpg", "https://fixture.invalid/creator/"));
            java.util.Set<String> favorites = new HashSet<>(CreatorFavoriteStore.names(context));
            assertTrue(more.performClick());
            android.widget.PopupWindow popup = shadowOf(RuntimeEnvironment.getApplication()).getLatestPopupWindow();
            assertNotNull(popup);
            assertTrue(popup.isShowing());
            for (String option : Arrays.asList("Merged creators", "Change primary", "Unmerge",
                    "Change avatar", "Use default avatar", "Remove from favorites"))
                assertTrue(option, GlassMenuTestSupport.hasAction(popup, option));
            popup.dismiss();
            assertTrue(CreatorAvatarOverrideStore.has(context, keys));
            assertEquals(favorites, CreatorFavoriteStore.names(context));
            assertNull(shadowOf(activity).getNextStartedActivity());
            assertFalse(activity.isFinishing());

            assertTrue(more.performClick());
            popup = shadowOf(RuntimeEnvironment.getApplication()).getLatestPopupWindow();
            GlassMenuTestSupport.assertGlass(popup);
            assertTrue(GlassMenuTestSupport.click(popup, "Use default avatar"));
            assertFalse(popup.isShowing());
            assertFalse(CreatorAvatarOverrideStore.has(context, keys));
            assertEquals(favorites, CreatorFavoriteStore.names(context));
            assertEquals(1, ManualCreatorMergeStore.load(context).size());
            assertEquals(1, grid.getAdapter().getItemCount());
            assertFalse(activity.isFinishing());
        }
    }

    @Test @Config(sdk = {35, 36})
    public void creatorHeaderArtworkMenuUsesTheSameGlassHost() {
        seedFavorites(1);
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorsActivity activity = controller.get();
            View header = GlassMenuTestSupport.description(activity.getWindow().getDecorView(),
                    "Favorite creators menu");
            assertNotNull(header);
            assertTrue(header.performClick());
            android.widget.PopupWindow popup = shadowOf(RuntimeEnvironment.getApplication()).getLatestPopupWindow();
            GlassMenuTestSupport.assertGlass(popup);
            assertTrue(GlassMenuTestSupport.hasAction(popup, "Fetch missing artwork"));
            popup.dismiss();
            assertFalse(activity.isFinishing());
            assertNull(shadowOf(activity).getNextStartedActivity());
            assertEquals(1, CreatorFavoriteStore.names(context).size());
        }
    }

    @Test public void mergeSelectionSurvivesSearchAndDoesNotOpenGallery() {
        seedFavorites(3);
        try(ActivityController<CreatorsActivity> controller=Robolectric.buildActivity(CreatorsActivity.class).setup()){
            CreatorsActivity activity=controller.get();
            RecyclerView list=grid(activity);layout(list);
            ReflectionHelpers.callInstanceMethod(activity,"setMergeMode",
                    ReflectionHelpers.ClassParameter.from(boolean.class,true));
            list.forceLayout();layout(list);
            RecyclerView.ViewHolder first=list.findViewHolderForAdapterPosition(0);
            assertNotNull(first);
            TextView firstName=ReflectionHelpers.getField(first,"name");
            assertEquals("Testcreator000",firstName.getText().toString());
            assertTrue(first.itemView.performClick());
            java.util.Set<?> selected=ReflectionHelpers.getField(activity,"selectedGroups");
            assertEquals(1,selected.size());
            android.widget.EditText input=ReflectionHelpers.getField(activity,"input");
            input.setText("Testcreator002");
            // Before RecyclerView consumes the dataset change, the old holder cannot act.
            first.itemView.performClick();
            assertEquals(1,selected.size());
            assertEquals(1,list.getAdapter().getItemCount());
            list.forceLayout();layout(list);
            RecyclerView.ViewHolder filtered=list.findViewHolderForAdapterPosition(0);
            assertNotNull("Filtered card must be rebound",filtered);
            TextView filteredName=ReflectionHelpers.getField(filtered,"name");
            assertEquals("Testcreator002",filteredName.getText().toString());
            assertTrue(filtered.itemView.performClick());
            assertEquals(2,selected.size());
            TextView action=ReflectionHelpers.getField(activity,"mergeAction");
            assertTrue(action.isEnabled());
            assertNull(shadowOf(activity).getNextStartedActivity());
            assertEquals(3,CreatorFavoriteStore.names(context).size());
        }
    }

    private void writeUnread(String name, int count) throws Exception {
        UpdateInboxStore.Entry entry = new UpdateInboxStore.Entry();
        entry.id = "test-unread";
        entry.fingerprint = "test-unread";
        entry.category = UpdateInboxStore.CATEGORY_ONLYFAP;
        entry.creatorName = name;
        entry.count = count;
        context.getSharedPreferences("zerochill_update_inbox_v1", 0).edit()
                .putString("entries", new org.json.JSONArray().put(entry.encode()).toString()).commit();
    }
}
