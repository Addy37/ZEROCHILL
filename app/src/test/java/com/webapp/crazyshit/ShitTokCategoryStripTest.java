package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShitTokCategoryStripTest {
    private Activity activity;

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        ContentPreference.prefs(activity).edit().clear().commit();
    }

    @Test public void showsThreePrimaryTabsInReverseOrderAndFixedSearchMoreActions() {
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        HorizontalScrollView scroll = (HorizontalScrollView) strip.getChildAt(0);
        LinearLayout row = (LinearLayout) scroll.getChildAt(0);
        assertEquals(3, row.getChildCount());
        assertEquals("shittok_category_cell_explore", row.getChildAt(0).getTag());
        assertEquals("shittok_category_cell_following", row.getChildAt(1).getTag());
        assertEquals("shittok_category_cell_chaos", row.getChildAt(2).getTag());
        assertTrue("Compact layouts should center tabs when they fit", scroll.isFillViewport());
        assertEquals(android.view.Gravity.CENTER, row.getGravity());
        assertTrue(strip.getPaddingLeft() >= dp(4));
        View chaosCell = strip.findViewWithTag("shittok_category_cell_chaos");
        assertTrue(chaosCell.getMinimumWidth() >= dp(48));
        assertEquals(17f, ((TextView) strip.findViewWithTag("shittok_category_chaos"))
                .getTextSize() / activity.getResources().getDisplayMetrics().scaledDensity, .1f);
        assertEquals("Chaos", ((TextView) strip.findViewWithTag("shittok_category_chaos"))
                .getText().toString());
        assertTrue(((TextView) strip.findViewWithTag("shittok_category_chaos")).isSelected());
        assertEquals("OnlyFap", ((TextView) strip.findViewWithTag("shittok_category_explore"))
                .getText().toString());
        assertEquals("Choose OnlyFap category", strip.findViewWithTag("shittok_explore_options")
                .getContentDescription());
        assertEquals(6, ShitTokCategoryStrip.Tab.values().length);
        assertNotNull(strip.findViewWithTag("shittok_explore_options"));
        assertNotNull(strip.findViewWithTag("shittok_overlay_search"));
        assertNotNull(strip.findViewWithTag("shittok_overlay_more"));
        assertEquals(3, strip.getChildCount());
    }

    @Test public void mixPersistsAndRejectsDisablingTheLastSource() {
        assertEquals(ChaosMix.DEFAULT, ChaosMix.get(activity));
        assertTrue(ChaosMix.set(activity, ChaosMix.SHIT_SHOW.bit));
        assertFalse(ChaosMix.set(activity, 0));
        Activity recreated = Robolectric.buildActivity(Activity.class).setup().get();
        assertTrue(ChaosMix.SHIT_SHOW.enabled(recreated));
        assertFalse(ChaosMix.CRAZYSHIT.enabled(recreated));
        assertTrue(ChaosMix.set(recreated, ChaosMix.DEFAULT));
        for (ChaosMix source : ChaosMix.values()) assertTrue(source.selected(ChaosMix.get(activity)));
        assertNotNull(new ShitTokCategoryStrip(activity).findViewWithTag("shittok_your_mix"));
    }

    @Test public void homeSourceModesCannotReplaceTheShitTokCategory() {
        ShitTokContentPreference.set(activity, ContentPreference.MEN);
        for (ContentPreference mode : new ContentPreference[]{ContentPreference.FAPELLO,
                ContentPreference.ONLYHAVEN, ContentPreference.FAPELLO_HAVEN}) {
            assertTrue(ContentPreference.setOnlyFap(activity, mode));
            assertFalse(ShitTokContentPreference.set(activity, mode));
            assertEquals(ContentPreference.MEN, ShitTokContentPreference.get(activity));
            assertEquals(ShitTokCategoryStrip.Tab.GUYS, ShitTokCategoryStrip.Tab.selected(activity));
        }
    }

    @Test public void creatorsOnlyIsStagedAndAppliesToExploreWithoutChangingChaosOrFollowing() {
        ShitTokCategoryStrip.Tab tab = ShitTokCategoryStrip.Tab.GUYS;
        LinearLayout content = ShitTokMixSheet.categoryContent(activity, activity,
                new ShitTokCategoryStrip.Tab[]{tab}, tab, selected -> {}, () -> {});
        androidx.appcompat.widget.SwitchCompat toggle = content.findViewWithTag("shittok_creators_only");
        assertFalse(toggle.isChecked());
        toggle.performClick();
        assertFalse(ShitTokContentPreference.creatorsOnly(activity, ContentPreference.MEN));
        content.findViewWithTag("shittok_onlyfap_done").performClick();
        NativeContentItem random = ShitTokInventoryAdmissionTest.item("show");
        NativeContentItem unclassified = new NativeContentItem("media", "Creator", "https://erome.com/a/abc",
                "", "", "Creator", "", "OnlyHaven", "Creator");
        for (ContentPreference mode : new ContentPreference[]{ContentPreference.WOMEN, ContentPreference.MEN,
                ContentPreference.TRANS_WOMEN, ContentPreference.GROUPS}) {
            assertTrue(ShitTokContentPreference.creatorsOnly(activity, mode));
            assertFalse(ShitTokContentPreference.allowsCreator(activity, mode, random));
            assertFalse(ShitTokContentPreference.allowsCreator(activity, mode, unclassified));
            for (int source : new int[]{5, 6, 9})
                assertTrue(ShitTokContentPreference.allowsCreator(activity, mode,
                        ShitTokFilteredInventoryTest.clip("Alice", source, 1)));
        }
        assertTrue(ShitTokContentPreference.allowsCreator(activity, ContentPreference.ALL, random));
        assertTrue(ShitTokContentPreference.allowsCreator(activity, ContentPreference.FOLLOWING, random));
        assertEquals(ChaosMix.DEFAULT, ChaosMix.get(activity));
        assertTrue(((androidx.appcompat.widget.SwitchCompat) ShitTokMixSheet.categoryContent(activity,
                activity, new ShitTokCategoryStrip.Tab[]{tab}, tab, selected -> {}, () -> {})
                .findViewWithTag("shittok_creators_only")).isChecked());
    }

    @Test @Config(qualifiers = "ar-rEG-ldrtl")
    public void radioButtonsKeepIndicatorsAtTheTrailingEdgeInRtl() {
        LinearLayout content = ShitTokMixSheet.mixContent(activity, activity, () -> {});
        android.widget.RadioButton row = content.findViewWithTag("shittok_order_LIKES");
        assertEquals(View.LAYOUT_DIRECTION_LTR, row.getLayoutDirection());
        int gravity = android.view.Gravity.getAbsoluteGravity(row.getGravity(), row.getLayoutDirection());
        assertEquals(android.view.Gravity.RIGHT, gravity & android.view.Gravity.HORIZONTAL_GRAVITY_MASK);
    }

    @Test public void interestsStayPrivateAndApplyAndResetPersistAlongsideSourceChoices() {
        activity.getSharedPreferences("shittok_discovery", 0).edit().clear().commit();
        java.util.concurrent.atomic.AtomicInteger closed = new java.util.concurrent.atomic.AtomicInteger();
        LinearLayout content = ShitTokMixSheet.mixContent(activity, activity, closed::incrementAndGet);
        android.widget.EditText input = content.findViewWithTag("shittok_interests");
        assertFalse(input.isSaveEnabled());
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, input.getImportantForAutofill());
        assertTrue((input.getImeOptions() & android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0);
        input.setText("Evening, Sunset, Evening");
        content.findViewWithTag("shittok_order_LIKES").performClick();
        assertEquals("", ShitTokMixPreferences.load(activity).interests);
        assertEquals(0, closed.get());
        content.findViewWithTag("shittok_mix_apply").performClick();
        assertEquals(1, closed.get());
        ShitTokMixPreferences saved = ShitTokMixPreferences.load(activity);
        assertEquals(ShitTokMixPreferences.Order.LIKES, saved.order);
        assertEquals("evening,sunset", saved.interests);
        assertFalse(ContentPreference.prefs(activity).contains("mix_interests"));
        ChaosMix.set(activity, ChaosMix.KAOTIC.bit);
        LinearLayout again = ShitTokMixSheet.mixContent(activity, activity, () -> {});
        assertTrue(((android.widget.RadioButton) again.findViewWithTag("shittok_order_LIKES")).isChecked());
        again.findViewWithTag("shittok_mix_reset").performClick();
        assertEquals(ShitTokMixPreferences.Order.RECOMMENDED, ShitTokMixPreferences.load(activity).order);
        assertEquals("", ShitTokMixPreferences.load(activity).interests);
        assertEquals(ChaosMix.DEFAULT, ChaosMix.get(activity));
    }

    @Test public void followingSelectionIsLocalToShitTok() {
        ContentPreference.set(activity, ContentPreference.WOMEN);
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        strip.findViewWithTag("shittok_category_cell_following").performClick();
        assertEquals(ShitTokCategoryStrip.Tab.FOLLOWING, ShitTokCategoryStrip.Tab.selected(activity));
        assertEquals(ContentPreference.WOMEN, ContentPreference.getOnlyFap(activity));
        strip.findViewWithTag("shittok_category_cell_chaos").performClick();
        assertEquals(ShitTokCategoryStrip.Tab.CHAOS, ShitTokCategoryStrip.Tab.selected(activity));
    }

    @Test public void refreshControlIsOnlyVisibleOnFollowingAndDoesNotChangeCategory() {
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        View refresh = strip.findViewWithTag("shittok_following_refresh");
        assertEquals(View.INVISIBLE, refresh.getVisibility());
        java.util.concurrent.atomic.AtomicInteger refreshes = new java.util.concurrent.atomic.AtomicInteger();
        strip.setOnFollowingRefreshClickListener(v -> refreshes.incrementAndGet());
        strip.findViewWithTag("shittok_category_cell_following").performClick();
        assertEquals(View.VISIBLE, refresh.getVisibility());
        assertTrue(refresh.performClick());
        assertEquals(1, refreshes.get());
        assertEquals(ShitTokCategoryStrip.Tab.FOLLOWING, ShitTokCategoryStrip.Tab.selected(activity));
        strip.selectExplore(ShitTokCategoryStrip.Tab.GUYS);
        assertEquals(View.INVISIBLE, refresh.getVisibility());
    }

    @Test public void mixChevronUsesTheAccentAndFitsTheCompactScrollableHeader() {
        AppearanceTheme.setAccent(activity, AppearanceTheme.Accent.PURPLE);
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        strip.measure(View.MeasureSpec.makeMeasureSpec(dp(320), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dp(48), View.MeasureSpec.EXACTLY));
        strip.layout(0, 0, dp(320), dp(48));
        android.widget.ImageView chevron = strip.findViewWithTag("shittok_your_mix");
        assertEquals(AppearanceTheme.Accent.PURPLE.color,
                chevron.getImageTintList().getDefaultColor());
        assertEquals(dp(28), chevron.getWidth());
        assertEquals(dp(48), chevron.getHeight());
        assertTrue(((HorizontalScrollView) strip.getChildAt(0)).getClipChildren());
        assertTrue(strip.getChildAt(0).getRight() <= strip.findViewWithTag("shittok_overlay_search").getLeft());
        assertTrue(strip.findViewWithTag("shittok_overlay_search").getRight()
                <= strip.findViewWithTag("shittok_overlay_more").getLeft());
    }

    @Test public void exploreRemembersLastCategoryAndKeepsPrimaryOrder() {
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        strip.selectExplore(ShitTokCategoryStrip.Tab.GROUPS);
        strip.findViewWithTag("shittok_category_cell_chaos").performClick();
        assertArrayEquals(new ShitTokCategoryStrip.Tab[]{
                ShitTokCategoryStrip.Tab.GROUPS, ShitTokCategoryStrip.Tab.FOLLOWING,
                ShitTokCategoryStrip.Tab.CHAOS}, ShitTokCategoryStrip.primaryOrder(activity));
        ShitTokCategoryStrip recreated = new ShitTokCategoryStrip(activity);
        recreated.findViewWithTag("shittok_category_cell_explore").performClick();
        assertEquals(ShitTokCategoryStrip.Tab.GROUPS, ShitTokCategoryStrip.Tab.selected(activity));
        assertTrue(recreated.findViewWithTag("shittok_category_explore").isSelected());
        assertEquals(ContentPreference.ALL, ContentPreference.getOnlyFap(activity));
    }

    @Test public void compactAndWideHeadersReserveSpaceForSearchAndMore() {
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        strip.findViewWithTag("shittok_category_cell_following").performClick();
        for (int width : new int[]{320, 360, 411, 600}) {
            strip.measure(View.MeasureSpec.makeMeasureSpec(dp(width), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dp(48), View.MeasureSpec.EXACTLY));
            strip.layout(0, 0, dp(width), dp(48));
            View search = strip.findViewWithTag("shittok_overlay_search");
            View more = strip.findViewWithTag("shittok_overlay_more");
            assertTrue(strip.getChildAt(0).getRight() <= search.getLeft());
            assertTrue(search.getRight() <= more.getLeft());
            assertTrue(more.getRight() <= strip.getWidth());
            assertEquals(dp(28), strip.findViewWithTag("shittok_following_refresh").getWidth());
            HorizontalScrollView scroll = (HorizontalScrollView) strip.getChildAt(0);
            for (String tag : new String[]{"category_explore", "category_following", "category_chaos",
                    "explore_options", "following_refresh", "your_mix"}) {
                View child = strip.findViewWithTag("shittok_" + tag);
                android.graphics.Rect bounds = new android.graphics.Rect(0, 0, child.getWidth(), child.getHeight());
                strip.offsetDescendantRectToMyCoords(child, bounds);
                // Beta 6 reserves every action slot, including invisible slots outside a narrow viewport.
                if (width >= 360 && child.getVisibility() == View.VISIBLE) {
                    assertTrue(tag + " starts before the viewport at " + width, bounds.left >= scroll.getLeft());
                    assertTrue(tag + " ends beyond the viewport at " + width, bounds.right <= scroll.getRight());
                }
                if (child instanceof TextView) {
                    TextView text = (TextView) child;
                    assertTrue(tag + " clips the label", text.getLayout().getLineWidth(0) <= text.getWidth());
                }
            }
            assertTrue(strip.findViewWithTag("shittok_your_mix").getMeasuredWidth() > 0);
            assertTrue(strip.findViewWithTag("shittok_explore_options").getMeasuredWidth() > 0);
        }
    }

    @Test public void narrowHeaderWithLargeTypeScrollsToKeepSelectedControlReachable() {
        android.content.res.Configuration config = new android.content.res.Configuration(
                activity.getResources().getConfiguration());
        config.fontScale = 1.8f;
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity.createConfigurationContext(config));
        HorizontalScrollView scroll = (HorizontalScrollView) strip.getChildAt(0);
        int width = dp(300);
        strip.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dp(48), View.MeasureSpec.EXACTLY));
        strip.layout(0, 0, width, dp(48));
        assertTrue(scroll.getChildAt(0).getWidth() > scroll.getWidth());
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(strip, "revealSelected",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(boolean.class, false));
        assertTrue(scroll.getScrollX() > 0);
        View mix = strip.findViewWithTag("shittok_your_mix");
        android.graphics.Rect bounds = new android.graphics.Rect(0, 0, mix.getWidth(), mix.getHeight());
        strip.offsetDescendantRectToMyCoords(mix, bounds);
        assertTrue(bounds.left >= scroll.getLeft());
        assertTrue(bounds.right <= scroll.getRight());
        assertEquals(width - strip.getPaddingRight(), strip.findViewWithTag("shittok_overlay_more").getRight());
    }

    @Test public void onlyFapSheetStagesOneCategoryAndCommitsOnDone() {
        ContentPreference.set(activity, ContentPreference.WOMEN);
        ShitTokContentPreference.set(activity, ContentPreference.ALL);
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        java.util.concurrent.atomic.AtomicInteger callbacks = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger closes = new java.util.concurrent.atomic.AtomicInteger();
        strip.setOnSelectionChanged(callbacks::incrementAndGet);
        LinearLayout content = ShitTokMixSheet.categoryContent(activity, activity,
                new ShitTokCategoryStrip.Tab[]{ShitTokCategoryStrip.Tab.LADIES,
                        ShitTokCategoryStrip.Tab.GUYS, ShitTokCategoryStrip.Tab.TRANS,
                        ShitTokCategoryStrip.Tab.GROUPS}, ShitTokCategoryStrip.lastExplore(activity),
                strip::selectExplore, closes::incrementAndGet);
        android.widget.RadioButton straight = content.findViewWithTag("shittok_onlyfap_option_ladies");
        android.widget.RadioButton groups = content.findViewWithTag("shittok_onlyfap_option_groups");
        assertTrue(straight.isChecked());
        groups.performClick();
        assertTrue(groups.isChecked());
        assertFalse(straight.isChecked());
        assertEquals(0, callbacks.get());
        assertEquals(ShitTokCategoryStrip.Tab.CHAOS, ShitTokCategoryStrip.Tab.selected(activity));
        content.findViewWithTag("shittok_onlyfap_done").performClick();
        assertEquals(1, callbacks.get());
        assertEquals(1, closes.get());
        assertEquals(ShitTokCategoryStrip.Tab.GROUPS, ShitTokCategoryStrip.Tab.selected(activity));
        assertEquals(ContentPreference.WOMEN, ContentPreference.getOnlyFap(activity));
        assertEquals(ChaosMix.DEFAULT, ChaosMix.get(activity));
    }

    @Test public void refinedHeaderEmphasizesSelectionAndTracksDragColor() {
        AppearanceTheme.setAccent(activity, AppearanceTheme.Accent.PURPLE);
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        TextView chaos = strip.findViewWithTag("shittok_category_chaos");
        TextView following = strip.findViewWithTag("shittok_category_following");
        android.widget.ImageView mix = strip.findViewWithTag("shittok_your_mix");
        android.widget.ImageView onlyFap = strip.findViewWithTag("shittok_explore_options");
        assertTrue(chaos.getPaint().isFakeBoldText());
        assertFalse(following.getPaint().isFakeBoldText());
        assertEquals(android.graphics.Color.WHITE, chaos.getCurrentTextColor());
        assertEquals(0xFFB0B3BA, following.getCurrentTextColor());
        assertEquals(AppearanceTheme.Accent.PURPLE.color, mix.getImageTintList().getDefaultColor());
        assertEquals(0xFFB0B3BA, onlyFap.getImageTintList().getDefaultColor());
        strip.setCategoryDrag(ShitTokCategoryStrip.Tab.CHAOS, ShitTokCategoryStrip.Tab.FOLLOWING, .5f);
        assertEquals(chaos.getCurrentTextColor(), following.getCurrentTextColor());
        strip.setCategoryDrag(null, null, 0f);
        assertEquals(android.graphics.Color.WHITE, chaos.getCurrentTextColor());
        strip.selectExplore(ShitTokCategoryStrip.Tab.GUYS);
        assertEquals(0xFFB0B3BA, mix.getImageTintList().getDefaultColor());
        assertEquals(AppearanceTheme.Accent.PURPLE.color, onlyFap.getImageTintList().getDefaultColor());
    }

    @Test public void onlySelectedTabControlIsVisibleAndLayoutStaysFixed() {
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        java.util.concurrent.atomic.AtomicInteger refreshes = new java.util.concurrent.atomic.AtomicInteger();
        strip.setOnFollowingRefreshClickListener(v -> refreshes.incrementAndGet());
        String[] labels = {"shittok_category_explore", "shittok_category_following", "shittok_category_chaos"};
        String[] controls = {"shittok_explore_options", "shittok_following_refresh", "shittok_your_mix"};
        ShitTokCategoryStrip.Tab[] order = {ShitTokCategoryStrip.Tab.LADIES,
                ShitTokCategoryStrip.Tab.FOLLOWING, ShitTokCategoryStrip.Tab.CHAOS};
        int[] left = new int[3];
        for (int pass = 0; pass < 4; pass++) {
            int selected = pass == 0 ? 2 : pass - 1;
            strip.selectTab(order[selected]);
            strip.measure(View.MeasureSpec.makeMeasureSpec(dp(411), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dp(48), View.MeasureSpec.EXACTLY));
            strip.layout(0, 0, dp(411), dp(48));
            for (int i = 0; i < 3; i++) {
                View label = strip.findViewWithTag(labels[i]);
                View control = strip.findViewWithTag(controls[i]);
                android.graphics.Rect bounds = new android.graphics.Rect(0, 0, label.getWidth(), label.getHeight());
                strip.offsetDescendantRectToMyCoords(label, bounds);
                if (pass == 0) left[i] = bounds.left;
                else assertEquals(left[i], bounds.left);
                assertEquals(i == selected ? View.VISIBLE : View.INVISIBLE, control.getVisibility());
                assertEquals(i == selected, control.isEnabled());
                assertEquals(i == selected, control.isClickable());
                assertEquals(i == selected, control.isFocusable());
                assertEquals(dp(28), control.getWidth());
                assertEquals(1f, control.getAlpha(), .001f);
                assertEquals(0f, control.getTranslationY(), .001f);
            }
            if (selected != 1) strip.findViewWithTag(controls[1]).performClick();
        }
        assertEquals(0, refreshes.get());
        strip.setCategoryDrag(ShitTokCategoryStrip.Tab.CHAOS, ShitTokCategoryStrip.Tab.FOLLOWING, .7f);
        assertEquals(View.VISIBLE, strip.findViewWithTag(controls[2]).getVisibility());
        assertEquals(View.INVISIBLE, strip.findViewWithTag(controls[1]).getVisibility());
        strip.setCategoryDrag(null, null, 0f);
        assertEquals(View.VISIBLE, strip.findViewWithTag(controls[2]).getVisibility());
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    @Test public void categorySwitchPreservesOnlyFapChoiceAndRetiresOldSelector() {
        ContentPreference.set(activity, ContentPreference.WOMEN);
        ShitTokContentPreference.set(activity, ContentPreference.ALL);
        ShitTokSourceMode.set(activity, ShitTokSourceMode.ONLY_FAP);
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        assertEquals(ShitTokSourceMode.ALL, ShitTokSourceMode.get(activity));

        int[] selections = {0};
        strip.setOnSelectionChanged(() -> selections[0]++);
        strip.selectExplore(ShitTokCategoryStrip.Tab.TRANS);
        assertEquals(ContentPreference.TRANS_WOMEN, ShitTokContentPreference.get(activity));
        assertEquals(ContentPreference.WOMEN, ContentPreference.get(activity));
        assertEquals(ShitTokSourceMode.ALL, ShitTokSourceMode.get(activity));
        assertEquals(1, selections[0]);
        assertTrue(((TextView) strip.findViewWithTag("shittok_category_explore")).isSelected());
        strip.selectExplore(ShitTokCategoryStrip.Tab.TRANS);
        assertEquals(1, selections[0]);
    }

    @Test public void oldTransMenSelectionMapsToCombinedTransWithoutTouchingOnlyFap() {
        ContentPreference.set(activity, ContentPreference.MEN);
        ShitTokContentPreference.set(activity, ContentPreference.TRANS_MEN);
        ShitTokCategoryStrip strip = new ShitTokCategoryStrip(activity);
        assertTrue(((TextView) strip.findViewWithTag("shittok_category_explore")).isSelected());
        assertEquals(ContentPreference.TRANS_WOMEN, ShitTokContentPreference.get(activity));
        assertEquals(ContentPreference.MEN, ContentPreference.get(activity));
    }
}
