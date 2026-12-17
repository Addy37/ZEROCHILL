package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.graphics.Color;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w800dp-h400dp-land",
        shadows = MemberProfilePanelTest.Profiles.class)
public final class MemberProfilePanelTest {
    private static final String TARGET = "00000000-0000-0000-0000-000000000003";
    private static final String FOLLOW_EVENT = "00000000-0000-0000-0000-000000000004";
    private static MemberProfileRepository.State state;
    private static String nextFollowState;
    private static String canceledEvent;
    private static String removedFollower;
    private static final List<String> relationshipCursors = new ArrayList<>();
    private Activity activity;
    private ScrollView scroll;
    private LinearLayout body;

    @Implements(value = MemberProfileRepository.class, isInAndroidSdk = false)
    public static final class Profiles {
        @Implementation protected static void loadState(Context context, String target,
                ZeroChillSocialRepository.Callback<MemberProfileRepository.State> callback) {
            callback.complete(state, null);
        }

        @Implementation protected static void changeFollow(Context context, String target, boolean enabled, String expectedEvent,
                ZeroChillSocialRepository.Callback<MemberProfileRepository.State> callback) throws Exception {
            if (!enabled) canceledEvent = expectedEvent;
            callback.complete(new MemberProfileRepository.State(new JSONObject()
                    .put("follow_state", enabled ? nextFollowState : "follow")
                    .put("relationship_event", enabled ? FOLLOW_EVENT : JSONObject.NULL)
                    .put("followers", enabled && !"requested".equals(nextFollowState) ? 5 : 4)
                    .put("following_count", 2).put("friends", 1)), null);
        }

        @Implementation protected static void removeFollower(Context context, String follower,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            removedFollower = follower;
            callback.complete(true, null);
        }

        @Implementation protected static void loadPage(Context context, String target, String section, String cursor,
                ZeroChillSocialRepository.Callback<MemberProfileRepository.Page> callback) throws Exception {
            if (!"followers".equals(section)) {
                callback.complete(new MemberProfileRepository.Page(new JSONObject().put("visible", false)), null);
                return;
            }
            relationshipCursors.add(cursor);
            JSONObject row = new JSONObject().put("user_id", cursor.isEmpty() ? "member-1" : "member-2")
                    .put("display_name", cursor.isEmpty() ? "First member" : "Next member");
            callback.complete(new MemberProfileRepository.Page(new JSONObject().put("visible", true)
                    .put("rows", new JSONArray().put(row)).put("next_cursor", cursor.isEmpty() ? "next" : "")), null);
        }
    }

    @Before public void setUp() throws Exception {
        relationshipCursors.clear();
        nextFollowState = "following";
        canceledEvent = null;
        removedFollower = null;
        state = new MemberProfileRepository.State(new JSONObject().put("follow_state", "follow").put("followers", 4)
                .put("following_count", 2).put("friends", 1));
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        scroll = new ScrollView(activity);
        body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        activity.setContentView(scroll);
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h780dp-mdpi")
    public void memberPanelKeepsHiddenRelationshipsPrivateAcrossThemeChanges() throws Exception {
        state = new MemberProfileRepository.State(new JSONObject().put("follow_state", "follow")
                .put("following_count", 7).put("followers", 14));
        MemberProfilePanel panel = panel(null);
        try {
            body.setBackgroundColor(Color.BLACK);
            Object[] pages = ReflectionHelpers.getField(panel, "pages");
            ReflectionHelpers.setField(pages[0], "fetched", 1);
            ReflectionHelpers.setField(pages[0], "visible", false);
            panel.load();
            panel.setAccent(AppearanceTheme.Accent.PURPLE.color);
            assertFalse(byDescription(body, "Friends · Private").isClickable());
            assertTrue(byDescription(body, "Followers · 14").isClickable());
            assertTrue(text(body, "Creators").isSelected());
            ZeroChillPublicProfileUiTest.capture(scroll, "library-profile25-relationships.png", 360, 350);
        } finally {
            panel.close();
        }
    }

    @Test public void exhaustingLikedRepairsStillAllowsSavedToRecoverAPreview() {
        MemberProfilePanel panel = panel(null);
        try {
            Object[] pages = ReflectionHelpers.getField(panel, "pages");
            for (MemberProfilePanel.Tab tab : new MemberProfilePanel.Tab[]{
                    MemberProfilePanel.Tab.LIKED, MemberProfilePanel.Tab.SAVED}) {
                Object page = pages[tab.ordinal()];
                List<ProfileContent.Tile> rows = ReflectionHelpers.getField(page, "tiles");
                rows.add(new ProfileContent.Tile("fixture", "Video"));
                ReflectionHelpers.callInstanceMethod(panel, "renderPage",
                        ReflectionHelpers.ClassParameter.from(MemberProfilePanel.Tab.class, tab),
                        ReflectionHelpers.ClassParameter.from(boolean.class, false));
                ProfileGrid grid = ReflectionHelpers.getField(page, "grid");
                ProfileGrid.RepairBudget budget = ReflectionHelpers.getField(grid, "budget");
                assertTrue(budget.take("first"));
                assertFalse(budget.take("first"));
                for (int i = 1; i < 12; i++) assertTrue(budget.take("video-" + i));
                assertFalse(budget.take("over-limit"));
            }
        } finally { panel.close(); }
    }

    @Test public void followingAndRelationshipPagesUpdateFromServer() {
        MemberProfilePanel panel = panel(null);
        TextView follow = new TextView(activity);
        panel.attachFollow(follow);
        body.addView(follow);
        panel.load();
        assertEquals("Follow", follow.getText().toString());
        assertNotNull(byDescription(body, "Friends · 1"));
        follow.performClick();
        assertEquals("Following", follow.getText().toString());
        byDescription(body, "Followers · 5").performClick();

        AlertDialog shown = ShadowAlertDialog.getLatestAlertDialog();
        View dialog = shown.getWindow().getDecorView();
        assertNotNull(text(dialog, "First member"));
        text(dialog, "Load more").performClick();
        assertNotNull(text(dialog, "Next member"));
        assertEquals(Arrays.asList("", "next"), relationshipCursors);
        panel.close();
    }

    @Test public void pendingFollowCanBeCanceledWithoutBeingCountedAsAFriend() {
        nextFollowState = "requested";
        MemberProfilePanel panel = panel(null);
        TextView follow = new TextView(activity);
        panel.attachFollow(follow);
        body.addView(follow);
        panel.load();
        follow.performClick();
        assertEquals("Requested", follow.getText().toString());
        assertNotNull(byDescription(body, "Friends · 1"));
        assertNotNull(byDescription(body, "Followers · 4"));
        follow.performClick();
        assertNull(canceledEvent);
        ShadowAlertDialog.getLatestAlertDialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Follow", follow.getText().toString());
        assertEquals(FOLLOW_EVENT, canceledEvent);
        panel.close();
    }

    @Test public void relationshipAccessLossEvictsOnlyRevokedContentAndDropsOldResult() throws Exception {
        state = new MemberProfileRepository.State(new JSONObject().put("follow_state", "friends")
                .put("section_access", new JSONObject().put("creators", true).put("liked", true)));
        MemberProfilePanel panel = panel(null);
        Object[] pages = ReflectionHelpers.getField(panel, "pages");
        for (Object page : pages) ReflectionHelpers.setField(page, "fetched", 1);
        Object creators = pages[MemberProfilePanel.Tab.CREATORS.ordinal()];
        List<ProfileContent.Tile> creatorsTiles = ReflectionHelpers.getField(creators, "tiles");
        creatorsTiles.add(new ProfileContent.Tile("creator", "Public creator"));
        Object liked = pages[MemberProfilePanel.Tab.LIKED.ordinal()];
        List<ProfileContent.Tile> likedTiles = ReflectionHelpers.getField(liked, "tiles");
        likedTiles.add(new ProfileContent.Tile("liked", "Friends-only item"));
        int staleRequest = ReflectionHelpers.getField(liked, "request");
        panel.load();
        ProfileGrid unaffectedGrid = ReflectionHelpers.getField(creators, "grid");
        assertNotNull(unaffectedGrid);

        state = new MemberProfileRepository.State(new JSONObject().put("follow_state", "following")
                .put("section_access", new JSONObject().put("creators", true).put("liked", false)));
        ReflectionHelpers.callInstanceMethod(panel, "reconcileRelationships");
        ReflectionHelpers.callInstanceMethod(panel, "finishPage",
                ReflectionHelpers.ClassParameter.from(MemberProfilePanel.Tab.class, MemberProfilePanel.Tab.LIKED),
                ReflectionHelpers.ClassParameter.from(int.class, staleRequest),
                ReflectionHelpers.ClassParameter.from(boolean.class, true),
                ReflectionHelpers.ClassParameter.from(String.class, ""),
                ReflectionHelpers.ClassParameter.from(List.class,
                        java.util.Collections.singletonList(new ProfileContent.Tile("stale", "Stale item"))),
                ReflectionHelpers.ClassParameter.from(Exception.class, null));
        assertSame(unaffectedGrid, ReflectionHelpers.getField(creators, "grid"));
        assertTrue(likedTiles.isEmpty());
        text(body, "Liked").performClick();
        assertNotNull(text(body, "This tab is private."));
        panel.close();
    }

    @Test public void ownerCanRemoveAFollowerFromItsList() throws Exception {
        state = new MemberProfileRepository.State(new JSONObject().put("follow_state", "follow")
                .put("require_follow_approval", true).put("followers", 4));
        MemberProfilePanel panel = new MemberProfilePanel(activity, scroll, TARGET, true,
                AppearanceTheme.accent(activity), null, () -> true, value -> {});
        body.addView(panel.counts());
        body.addView(panel);
        panel.load();
        byDescription(body, "Followers · 4").performClick();
        AlertDialog followers = ShadowAlertDialog.getLatestAlertDialog();
        View rows = followers.getWindow().getDecorView();
        byDescription(rows, "Remove First member as a follower").performClick();
        assertNull(removedFollower);
        ShadowAlertDialog.getLatestAlertDialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("member-1", removedFollower);
        assertTrue(followers.isShowing());
        assertNull(text(rows, "First member"));
        panel.close();
    }

    @Test public void selectedTabRestoresWithAnIconAndLabel() {
        Bundle saved = new Bundle();
        saved.putString("target", TARGET);
        saved.putString("viewer", "");
        saved.putInt("tab", MemberProfilePanel.Tab.COLLECTIONS.ordinal());
        MemberProfilePanel panel = panel(saved);
        panel.load();
        TextView collections = text(body, "Collections");
        assertTrue(collections.isSelected());
        assertNotNull(collections.getCompoundDrawables()[1]);
        text(body, "Liked").performClick();
        assertEquals(MemberProfilePanel.Tab.LIKED.ordinal(), panel.saveState().getInt("tab"));
        panel.close();
    }

    @Test public void missingSchemaHidesOnlyNewControls() {
        state = null;
        MemberProfilePanel panel = panel(null);
        panel.load();
        assertEquals(View.GONE, panel.getVisibility());
        assertEquals(View.GONE, panel.counts().getVisibility());
        panel.close();
    }

    @Test public void horizontalDragTracksFingerAndCancelKeepsTab() {
        MemberProfilePanel panel = panel(null);
        activity.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit()
                .putBoolean("immersive_motion_enabled", false).commit();
        panel.load();
        panel.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        panel.layout(0, 0, 600, panel.getMeasuredHeight());
        gesture(panel, MotionEvent.ACTION_DOWN, 500, 60, 0, true);
        assertTrue(gesture(panel, MotionEvent.ACTION_MOVE, 300, 62, 100, true));
        assertEquals(-200f, (Float) org.robolectric.util.ReflectionHelpers.getField(panel, "dragOffset"), .5f);
        gesture(panel, MotionEvent.ACTION_CANCEL, 300, 62, 110, false);
        assertEquals(MemberProfilePanel.Tab.CREATORS.ordinal(), panel.saveState().getInt("tab"));
        assertEquals(0f, (Float) org.robolectric.util.ReflectionHelpers.getField(panel, "dragOffset"), .5f);
        gesture(panel, MotionEvent.ACTION_DOWN, 500, 60, 0, true);
        assertTrue(gesture(panel, MotionEvent.ACTION_MOVE, 250, 61, 100, true));
        gesture(panel, MotionEvent.ACTION_UP, 250, 61, 120, false);
        assertEquals(MemberProfilePanel.Tab.LIKED.ordinal(), panel.saveState().getInt("tab"));
        panel.close();
    }

    @Test public void verticalGestureDoesNotSwitchTabs() {
        MemberProfilePanel panel = panel(null);
        panel.load();
        gesture(panel, MotionEvent.ACTION_DOWN, 500, 60, 0, true);
        assertFalse(gesture(panel, MotionEvent.ACTION_MOVE, 493, 160, 100, true));
        assertFalse(gesture(panel, MotionEvent.ACTION_MOVE, 250, 161, 200, true));
        gesture(panel, MotionEvent.ACTION_CANCEL, 250, 161, 220, true);
        assertEquals(MemberProfilePanel.Tab.CREATORS.ordinal(), panel.saveState().getInt("tab"));
        panel.close();
    }

    @Test public void tabSwitchPreservesHeaderAndClampsShortPages() {
        assertEquals(120, MemberProfilePanel.alignedScroll(120, 300, true, 1200, 2000));
        assertEquals(300, MemberProfilePanel.alignedScroll(900, 300, false, 0, 2000));
        assertEquals(300, MemberProfilePanel.alignedScroll(900, 300, true, 0, 2000));
        assertEquals(650, MemberProfilePanel.alignedScroll(900, 300, true, 650, 2000));
        assertEquals(350, MemberProfilePanel.alignedScroll(900, 300, true, 650, 50));
        assertEquals(300, MemberProfilePanel.alignedScroll(900, 300, true, 650, 0));
    }

    @Test public void creatorTileUsesPortraitArtworkAndOverlaidName() throws Exception {
        ProfileContent.Tile tile = new ProfileContent.Tile("creator-key", "Example creator");
        tile.creator = new ZeroChillSocialRepository.SharedCreator(
                new JSONObject().put("creator_key", tile.key).put("creator_name", tile.title));
        ProfileGrid grid = new ProfileGrid(activity, false, new ProfileGrid.RepairBudget());
        grid.build(java.util.Collections.singletonList(tile), item -> {});
        layout(grid, 800, 0);
        LinearLayout row = (LinearLayout) grid.getChildAt(0);
        LinearLayout card = (LinearLayout) row.getChildAt(0);
        assertEquals(1, card.getChildCount());
        FrameLayout artwork = (FrameLayout) card.getChildAt(0);
        TextView name = (TextView) artwork.getChildAt(1);
        assertEquals(tile.title, name.getText().toString());
        assertEquals(Color.WHITE, name.getCurrentTextColor());
        assertEquals(android.view.Gravity.BOTTOM, ((FrameLayout.LayoutParams) name.getLayoutParams()).gravity);
        artwork.measure(View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        assertEquals(160, artwork.getMeasuredHeight());
        assertEquals(tile.title, card.getContentDescription());
        grid.close();
    }

    @Test public void automaticPaginationThresholdIsTwoRows() {
        assertTrue(MemberProfilePanel.nearEnd(320, 160));
        assertTrue(MemberProfilePanel.nearEnd(-20, 160));
        assertFalse(MemberProfilePanel.nearEnd(321, 160));
    }

    @Test public void appendingTilesRetainsExistingRowsAndFillsPartialRow() {
        ProfileGrid grid = new ProfileGrid(activity, false, new ProfileGrid.RepairBudget());
        ProfileContent.Tile first = new ProfileContent.Tile("one", "First");
        grid.build(java.util.Collections.singletonList(first), tile -> {});
        layout(grid, 800, 0);
        LinearLayout row = (LinearLayout) grid.getChildAt(0);
        View original = row.getChildAt(0);
        grid.build(java.util.Collections.singletonList(new ProfileContent.Tile("two", "Second")), tile -> {});
        layout(grid, 800, 0);
        assertSame(row, grid.getChildAt(0));
        assertSame(original, row.getChildAt(0));
        assertTrue(row.getChildAt(1) instanceof LinearLayout);
        grid.close();
    }

    @Test public void collectionCardContainsFourPreviewSlotsAndCount() {
        ProfileGrid grid = new ProfileGrid(activity, true, new ProfileGrid.RepairBudget());
        ProfileContent.Tile album = new ProfileContent.Tile("album", "Example collection");
        album.contents = new ArrayList<>();
        album.contents.add(new ProfileContent.Tile("one", "First"));
        grid.build(java.util.Collections.singletonList(album), tile -> {});
        layout(grid, 800, 0);
        LinearLayout card = (LinearLayout) ((LinearLayout) grid.getChildAt(0)).getChildAt(0);
        FrameLayout stack = (FrameLayout) card.getChildAt(0);
        LinearLayout mosaic = (LinearLayout) stack.getChildAt(2);
        assertEquals(2, mosaic.getChildCount());
        assertEquals(2, ((LinearLayout) mosaic.getChildAt(0)).getChildCount());
        assertEquals(2, ((LinearLayout) mosaic.getChildAt(1)).getChildCount());
        assertEquals("Example collection, 1 item", card.getContentDescription());
        grid.close();
    }

    @Test public void largeProfileContinuesAppendingWithinABoundedWindow() {
        java.util.concurrent.atomic.AtomicInteger validations = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean current = new java.util.concurrent.atomic.AtomicBoolean(true);
        MemberProfilePanel panel = new MemberProfilePanel(activity, scroll, TARGET, false,
                AppearanceTheme.accent(activity), null, () -> {
                    validations.incrementAndGet();
                    return current.get();
                }, value -> {});
        body.addView(panel.counts());
        body.addView(panel);
        body.addView(new View(activity), 0, new LinearLayout.LayoutParams(-1, 180));
        View followingContent = new View(activity);
        body.addView(followingContent, new LinearLayout.LayoutParams(-1, 350));
        org.robolectric.util.ReflectionHelpers.setField(panel, "state", state);
        panel.setVisibility(View.VISIBLE);
        panel.setActive(true);
        Object[] pages = org.robolectric.util.ReflectionHelpers.getField(panel, "pages");
        Object creators = pages[MemberProfilePanel.Tab.CREATORS.ordinal()];
        List<ProfileContent.Tile> tiles = org.robolectric.util.ReflectionHelpers.getField(creators, "tiles");
        for (int i = 0; i < 500; i++) tiles.add(new ProfileContent.Tile("key-" + i, "Item " + i));
        org.robolectric.util.ReflectionHelpers.setField(creators, "fetched", 1);
        org.robolectric.util.ReflectionHelpers.setField(creators, "visited", true);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel, "renderPage",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(MemberProfilePanel.Tab.class, MemberProfilePanel.Tab.CREATORS),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(boolean.class, false));
        ProfileGrid grid = org.robolectric.util.ReflectionHelpers.getField(creators, "grid");

        layout(scroll, 800, 400);
        scroll.scrollTo(0, 0);
        validations.set(0);
        for (int i = 0; i < 30; i++) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel, "maybeLoadMore");
        }
        assertEquals("Far from the end: no session validation", 0, validations.get());
        scroll.scrollTo(0, followingContent.getTop() - scroll.getHeight());
        current.set(false);
        validations.set(0);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel, "maybeLoadMore");
        assertTrue("An actual append must validate the account", validations.get() > 0);
        assertEquals(24, (int) org.robolectric.util.ReflectionHelpers.getField(creators, "rendered"));
        current.set(true);

        int peakAttached = 0;
        for (int loaded = 24; loaded <= 504; loaded += 24) {
            layout(scroll, 800, 400);
            scroll.scrollTo(0, followingContent.getTop() - scroll.getHeight());
            panel.onProfileScroll();
            assertTrue(grid.attachedTileCount() > 0);
            peakAttached = Math.max(peakAttached, grid.attachedTileCount());
            assertTrue("Loaded " + loaded + ", attached " + grid.attachedTileCount(), grid.attachedTileCount() <= 40);
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel, "maybeLoadMore");
        }
        assertEquals(500, (int) org.robolectric.util.ReflectionHelpers.getField(creators, "rendered"));
        validations.set(0);
        for (int i = 0; i < 30; i++) {
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel, "maybeLoadMore");
        }
        assertEquals("Exhausted list: no session validation", 0, validations.get());
        System.out.println("Profile viewport (800 x 400 px): " + peakAttached + " peak attached / 500 loaded");
        int remembered = scroll.getScrollY();
        assertTrue(remembered > 400);
        text(body, "Liked").performClick();
        layout(scroll, 800, 400);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel, "applyPendingScroll");
        assertEquals(0, grid.attachedTileCount());
        assertTrue(scroll.getScrollY() < remembered);
        text(body, "Creators").performClick();
        layout(scroll, 800, 400);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(panel, "applyPendingScroll");
        assertEquals(remembered, scroll.getScrollY());
        assertEquals(remembered, panel.saveState().getInt("creators_scroll"));
        panel.close();
        assertEquals(0, grid.attachedTileCount());
    }

    @Test public void jumpingAcrossLargeCollectionRebindsTileNavigationAndPreview() {
        ProfileGrid grid = new ProfileGrid(activity, true, new ProfileGrid.RepairBudget());
        grid.setViewport(scroll);
        body.addView(grid);
        List<ProfileContent.Tile> albums = new ArrayList<>();
        List<ProfileContent.Tile> opened = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            ProfileContent.Tile album = new ProfileContent.Tile("album-" + i, "Collection " + i);
            album.contents = new ArrayList<>();
            if (i % 2 != 0) album.contents.add(new ProfileContent.Tile("item-" + i, "First"));
            albums.add(album);
        }
        grid.build(albums, opened::add);
        layout(scroll, 800, 400);
        View initial = byDescription(grid, "Collection 0, 0 items");
        assertNotNull(initial);
        initial.performClick();
        FrameLayout firstStack = (FrameLayout) ((LinearLayout) initial).getChildAt(0);
        LinearLayout firstMosaic = (LinearLayout) firstStack.getChildAt(2);
        android.widget.ImageView thumbnail = (android.widget.ImageView) ((LinearLayout) firstMosaic.getChildAt(0)).getChildAt(0);
        android.graphics.drawable.Drawable oldArtwork = new android.graphics.drawable.ColorDrawable(Color.RED);
        thumbnail.setImageDrawable(oldArtwork);
        List<View> initialRows = new ArrayList<>();
        for (int i = 0; i < grid.getChildCount(); i++) initialRows.add(grid.getChildAt(i));
        scroll.scrollTo(0, grid.getHeight() - scroll.getHeight());
        grid.onViewportChanged();
        assertNull(byDescription(grid, "Collection 0, 0 items"));
        assertNotSame(oldArtwork, thumbnail.getDrawable());
        View last = byDescription(grid, "Collection 199, 1 item");
        assertNotNull(last);
        last.performClick();
        assertEquals(Arrays.asList(albums.get(0), albums.get(199)), opened);
        assertTrue(grid.attachedTileCount() <= 32);
        boolean reused = false;
        for (int i = 0; i < grid.getChildCount(); i++) reused |= initialRows.contains(grid.getChildAt(i));
        assertTrue("At least one row should be reused after jumping to the end", reused);
        scroll.scrollTo(0, 0);
        grid.onViewportChanged();
        assertNotNull(byDescription(grid, "Collection 0, 0 items"));
        grid.close();
        assertEquals(0, grid.getChildCount());
    }

    @Test public void profileFrameReportUsesEachSamplesDeadlineAndBoundedHistory() {
        AppPerformance.ProfileFrames frames = new AppPerformance.ProfileFrames();
        frames.add(50_000_000, 8_333_333, 120, 120, 2);
        for (int i = 0; i < 1024; i++) {
            frames.add(7_000_000, 8_333_333, 120, 120, 0);
            frames.add(10_000_000, 8_333_333, 120, 120, 0);
        }
        frames.add(10_000_000, 16_666_666, 60, 120, 0);
        String report = frames.summary();
        assertTrue(report.contains("60.0 Hz (sampled 60.0–120.0 Hz), display mode 120.0 Hz"));
        assertTrue(report.contains("p50 10.00 ms, p95 10.00 ms, p99 10.00 ms, worst 10.00 ms"));
        assertTrue(report.contains("1024 / 2048"));
    }

    private static void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, height == 0 ? View.MeasureSpec.UNSPECIFIED : View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, view.getMeasuredHeight());
    }

    @Test public void profileGestureAxisDoesNotTreatDiagonalScrollingAsPaging() {
        assertEquals(ProfileScrollView.Axis.HORIZONTAL, ProfileScrollView.classify(100, 15, 8));
        assertEquals(ProfileScrollView.Axis.VERTICAL, ProfileScrollView.classify(15, 100, 8));
        assertEquals(ProfileScrollView.Axis.VERTICAL, ProfileScrollView.classify(25, 24, 8));
        assertEquals(ProfileScrollView.Axis.UNDECIDED, ProfileScrollView.classify(4, 3, 8));
        assertEquals(ProfileScrollView.Axis.HORIZONTAL, ProfileScrollView.classify(-100, -15, 8));
    }

    @Test public void stickyTabsPinToViewportAndLeaveWithEndOfPanel() {
        assertEquals(0, MemberProfilePanel.pinnedOffset(400, 100, 1000, 50));
        assertEquals(50, MemberProfilePanel.pinnedOffset(50, 100, 1000, 50));
        assertEquals(950, MemberProfilePanel.pinnedOffset(-1000, 100, 1000, 50));
        assertEquals(0, MemberProfilePanel.pinnedOffset(-1000, 100, 20, 50));
    }

    @Test public void collectionSystemBarPaddingIsNotAccumulated() {
        View view = new View(activity);
        androidx.core.view.WindowInsetsCompat insets = new androidx.core.view.WindowInsetsCompat.Builder()
                .setInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars(),
                        androidx.core.graphics.Insets.of(5, 32, 7, 24)).build();
        MemberProfilePanel.applyCollectionInsets(view, insets);
        MemberProfilePanel.applyCollectionInsets(view, insets);
        assertEquals(32, view.getPaddingTop());
        assertEquals(24, view.getPaddingBottom());
        assertEquals(5, view.getPaddingLeft());
        assertEquals(7, view.getPaddingRight());
    }

    private static boolean gesture(MemberProfilePanel panel, int action, float x, float y, long time, boolean intercept) {
        MotionEvent event = MotionEvent.obtain(0, time, action, x, y, 0);
        try { return intercept ? panel.onInterceptTouchEvent(event) : panel.onTouchEvent(event); }
        finally { event.recycle(); }
    }

    private MemberProfilePanel panel(Bundle saved) {
        MemberProfilePanel panel = new MemberProfilePanel(activity, scroll, TARGET, false,
                AppearanceTheme.accent(activity), saved, () -> true, value -> {});
        body.addView(panel.counts());
        body.addView(panel);
        return panel;
    }

    private static TextView text(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView) view).getText())) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = text(group.getChildAt(i), value);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static View byDescription(View view, String value) {
        if (value.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = byDescription(group.getChildAt(i), value);
                if (found != null) return found;
            }
        }
        return null;
    }
}
