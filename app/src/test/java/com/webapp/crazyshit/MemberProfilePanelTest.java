package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w800dp-h400dp-land",
        shadows = MemberProfilePanelTest.Profiles.class)
public final class MemberProfilePanelTest {
    private static final String TARGET = "00000000-0000-0000-0000-000000000003";
    private static MemberProfileRepository.State state;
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

        @Implementation protected static void setFollowing(Context context, String target, boolean enabled,
                ZeroChillSocialRepository.Callback<MemberProfileRepository.State> callback) throws Exception {
            callback.complete(new MemberProfileRepository.State(new JSONObject().put("following", enabled)
                    .put("followers", enabled ? 5 : 4).put("following_count", 2).put("friends", 2)), null);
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
        state = new MemberProfileRepository.State(new JSONObject().put("followers", 4)
                .put("following_count", 2).put("friends", 1));
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.setTheme(R.style.Theme_CrazyShit);
        scroll = new ScrollView(activity);
        body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        activity.setContentView(scroll);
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
        assertEquals("Unfollow", follow.getText().toString());
        byDescription(body, "Followers · 5").performClick();

        AlertDialog shown = ShadowAlertDialog.getLatestAlertDialog();
        View dialog = shown.getWindow().getDecorView();
        assertNotNull(text(dialog, "First member"));
        text(dialog, "Load more").performClick();
        assertNotNull(text(dialog, "Next member"));
        assertEquals(Arrays.asList("", "next"), relationshipCursors);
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
        ProfileGrid grid = new ProfileGrid(activity, false, new ProfileGrid.RepairBudget(), true);
        grid.build(java.util.Collections.singletonList(tile), item -> {});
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
        ProfileGrid grid = new ProfileGrid(activity, false, new ProfileGrid.RepairBudget(), true);
        ProfileContent.Tile first = new ProfileContent.Tile("one", "First");
        grid.build(java.util.Collections.singletonList(first), tile -> {});
        LinearLayout row = (LinearLayout) grid.getChildAt(0);
        View original = row.getChildAt(0);
        grid.build(java.util.Collections.singletonList(new ProfileContent.Tile("two", "Second")), tile -> {});
        assertSame(row, grid.getChildAt(0));
        assertSame(original, row.getChildAt(0));
        assertTrue(row.getChildAt(1) instanceof LinearLayout);
        grid.close();
    }

    @Test public void collectionCardContainsFourPreviewSlotsAndCount() {
        ProfileGrid grid = new ProfileGrid(activity, true, new ProfileGrid.RepairBudget(), true);
        ProfileContent.Tile album = new ProfileContent.Tile("album", "Example collection");
        album.contents = new ArrayList<>();
        album.contents.add(new ProfileContent.Tile("one", "First"));
        grid.build(java.util.Collections.singletonList(album), tile -> {});
        LinearLayout card = (LinearLayout) ((LinearLayout) grid.getChildAt(0)).getChildAt(0);
        FrameLayout stack = (FrameLayout) card.getChildAt(0);
        LinearLayout mosaic = (LinearLayout) stack.getChildAt(2);
        assertEquals(2, mosaic.getChildCount());
        assertEquals(2, ((LinearLayout) mosaic.getChildAt(0)).getChildCount());
        assertEquals(2, ((LinearLayout) mosaic.getChildAt(1)).getChildCount());
        assertEquals("Example collection, 1 item", card.getContentDescription());
        grid.close();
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
