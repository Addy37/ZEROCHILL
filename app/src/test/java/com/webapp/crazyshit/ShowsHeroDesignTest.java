package com.webapp.crazyshit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShowsHeroDesignTest {
    @Test
    public void embeddedHeaderRoutesExistingActionsAndKeepsFullTouchTargets() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, item -> { }, item -> { }, item -> { });
        activity.setContentView(hub);
        int[] calls = new int[2];
        hub.setHeaderActions(view -> calls[0]++, view -> calls[1]++);
        for (String name : new String[]{"heroSearch", "heroMore"}) {
            Field field = ShowsHubView.class.getDeclaredField(name);
            field.setAccessible(true);
            View action = (View) field.get(hub);
            assertEquals(dp(activity, 48), action.getLayoutParams().width);
            assertEquals(dp(activity, 48), action.getLayoutParams().height);
            assertEquals(dp(activity, 15), action.getPaddingLeft());
            assertEquals(dp(activity, 15), action.getPaddingTop());
            assertTrue(action.performClick());
        }
        assertEquals(1, calls[0]);
        assertEquals(1, calls[1]);
        ScrollView scroll = (ScrollView) hub.getChildAt(0);
        assertEquals(0, scroll.getPaddingTop());
        assertEquals(0, ((FrameLayout.LayoutParams) scroll.getLayoutParams()).topMargin);
        assertTrue(hasText(hub, "Pick up where you stopped"));
        assertTrue(hasText(hub, "Videos from the source homepages"));
    }

    @Test
    public void usesSwipeableProtectedArtworkHeroGeometry() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, item -> { }, item -> { }, item -> { });
        activity.setContentView(hub);

        ScrollView scroll = (ScrollView) hub.getChildAt(0);
        LinearLayout content = (LinearLayout) scroll.getChildAt(0);
        HorizontalSwipeFrameLayout swipe = (HorizontalSwipeFrameLayout) content.getChildAt(0);
        MaterialCardView hero = (MaterialCardView) swipe.getChildAt(0);

        assertEquals(
                Math.round(activity.getResources().getDisplayMetrics().widthPixels * 9f / 16f)
                        + dp(activity, 60),
                swipe.getLayoutParams().height);
        assertEquals(0f, hero.getRadius(), 0.01f);
        assertEquals(0, content.getPaddingLeft());
        assertEquals(0, content.getPaddingRight());
        assertTrue(hasText(hero, "Shows"));

        Field backdropField = ShowsHubView.class.getDeclaredField("heroBackdrop");
        backdropField.setAccessible(true);
        ImageView backdrop = (ImageView) backdropField.get(hub);
        FrameLayout.LayoutParams backdropParams =
                (FrameLayout.LayoutParams) backdrop.getLayoutParams();
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, backdropParams.width);
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, backdropParams.height);

        Field imageField = ShowsHubView.class.getDeclaredField("heroImage");
        imageField.setAccessible(true);
        ImageView artwork = (ImageView) imageField.get(hub);
        MaterialCardView artworkCard = (MaterialCardView) artwork.getParent();
        FrameLayout.LayoutParams artworkParams =
                (FrameLayout.LayoutParams) artworkCard.getLayoutParams();
        assertEquals(FrameLayout.LayoutParams.MATCH_PARENT, artworkParams.width);
        assertEquals(
                Math.round(activity.getResources().getDisplayMetrics().widthPixels * 9f / 16f),
                artworkParams.height
        );
        assertEquals(ImageView.ScaleType.CENTER_CROP, artwork.getScaleType());

        Field previousField = ShowsHubView.class.getDeclaredField("heroPrevious");
        previousField.setAccessible(true);
        ImageView previous = (ImageView) previousField.get(hub);
        assertEquals(artworkCard, previous.getParent());
        assertEquals(View.GONE, previous.getVisibility());

        Field rotation = ShowsHubView.class.getDeclaredField("HERO_ROTATION_MS");
        rotation.setAccessible(true);
        assertEquals(6_000L, rotation.getLong(null));

        Field maxItems = ShowsHubView.class.getDeclaredField("HERO_MAX_ITEMS");
        maxItems.setAccessible(true);
        assertEquals(8, maxItems.getInt(null));
    }

    @Test
    public void keepsContinueWatchingAndBaddiePortraitCardsWhileBrowseShelvesUseTwoRows()
            throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, item -> { }, item -> { }, item -> { });
        activity.setContentView(hub);

        String[] browseShelfFields = new String[] {
                "thisWeekShelf",
                "efuktShelf",
                "categoryShelf",
                "kaoticCategoryShelf"
        };
        for (String fieldName : browseShelfFields) {
            RecyclerView rail = shelfRail(hub, fieldName);
            RecyclerView.ViewHolder holder =
                    rail.getAdapter().createViewHolder(rail, rail.getAdapter().getItemViewType(0));
            assertEquals(dp(activity, fieldName.equals("thisWeekShelf") ? 160 : 192), holder.itemView.getLayoutParams().width);
            androidx.recyclerview.widget.GridLayoutManager manager =
                    (androidx.recyclerview.widget.GridLayoutManager) rail.getLayoutManager();
            assertEquals(2, manager.getSpanCount());
            assertEquals(RecyclerView.HORIZONTAL, manager.getOrientation());
            assertTrue(!manager.canScrollVertically());
        }

        RecyclerView series = shelfRail(hub, "crazyShelf");
        RecyclerView.ViewHolder seriesHolder = series.getAdapter().createViewHolder(series, 0);
        assertEquals(dp(activity, 148), seriesHolder.itemView.getLayoutParams().width);
        assertEquals(Math.round(dp(activity, 148) * 178f / 128f), seriesHolder.itemView.getLayoutParams().height);
        assertEquals(2, ((androidx.recyclerview.widget.GridLayoutManager) series.getLayoutManager()).getSpanCount());

        RecyclerView baddie = shelfRail(hub, "baddieHubCategoryShelf");
        RecyclerView.ViewHolder baddieHolder = baddie.getAdapter().createViewHolder(baddie, 0);
        assertEquals(dp(activity, 148), baddieHolder.itemView.getLayoutParams().width);
        assertEquals(Math.round(dp(activity, 148) * 178f / 128f), baddieHolder.itemView.getLayoutParams().height);
        assertEquals(2 * (Math.round(dp(activity, 148) * 178f / 128f) + dp(activity, 6)), baddie.getLayoutParams().height);
        androidx.recyclerview.widget.GridLayoutManager baddieManager =
                (androidx.recyclerview.widget.GridLayoutManager) baddie.getLayoutManager();
        assertEquals(2, baddieManager.getSpanCount());
        assertEquals(RecyclerView.HORIZONTAL, baddieManager.getOrientation());
        assertTrue(!baddieManager.canScrollVertically());

        RecyclerView xMega = shelfRail(hub, "xMegaDriveCategoryShelf");
        RecyclerView.ViewHolder xMegaHolder = xMega.getAdapter().createViewHolder(xMega, 0);
        assertEquals(baddieHolder.itemView.getLayoutParams().width,
                xMegaHolder.itemView.getLayoutParams().width);
        assertEquals(baddieHolder.itemView.getLayoutParams().height,
                xMegaHolder.itemView.getLayoutParams().height);
        assertEquals(baddie.getLayoutParams().height, xMega.getLayoutParams().height);
        assertEquals(
                ((com.google.android.material.card.MaterialCardView) baddieHolder.itemView).getRadius(),
                ((com.google.android.material.card.MaterialCardView) xMegaHolder.itemView).getRadius(),
                0.5f
        );
        androidx.recyclerview.widget.GridLayoutManager xMegaManager =
                (androidx.recyclerview.widget.GridLayoutManager) xMega.getLayoutManager();
        assertEquals(2, xMegaManager.getSpanCount());
        assertEquals(RecyclerView.HORIZONTAL, xMegaManager.getOrientation());
        assertTrue(!xMegaManager.canScrollVertically());

        RecyclerView continueRail = shelfRail(hub, "continueShelf");
        RecyclerView.ViewHolder continueHolder = continueRail.getAdapter().createViewHolder(
                continueRail,
                continueRail.getAdapter().getItemViewType(0)
        );
        assertEquals(dp(activity, 160), continueHolder.itemView.getLayoutParams().width);
        assertEquals(dp(activity, 129), continueHolder.itemView.getLayoutParams().height);
        assertTrue(continueHolder.itemView.getLayoutParams().width
                > continueHolder.itemView.getLayoutParams().height);
    }

    @Test
    public void heroDotSelectsArtworkAndTracksSourceIdentity() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, item -> { }, item -> { }, item -> { });
        activity.setContentView(hub);

        NativeContentItem first = new NativeContentItem(
                NativeContentItem.KIND_SERIES, "First", "first", "", "", "", "");
        NativeContentItem second = new NativeContentItem(
                NativeContentItem.KIND_SERIES, "Second", "second", "", "", "", "");
        Field itemsField = ShowsHubView.class.getDeclaredField("heroItems");
        itemsField.setAccessible(true);
        itemsField.set(hub, Arrays.asList(first, second));
        Method showHero = ShowsHubView.class.getDeclaredMethod("showHero", int.class, boolean.class);
        showHero.setAccessible(true);
        showHero.invoke(hub, 0, false);

        Field dotsField = ShowsHubView.class.getDeclaredField("heroDots");
        dotsField.setAccessible(true);
        LinearLayout dots = (LinearLayout) dotsField.get(hub);
        assertEquals(2, dots.getChildCount());
        View secondDot = dots.getChildAt(1);
        assertTrue(dots.getChildAt(0).isSelected());
        assertFalse(secondDot.isSelected());
        assertEquals("Show Second", secondDot.getContentDescription().toString());
        assertTrue(secondDot.performClick());
        assertSame(secondDot, dots.getChildAt(1));
        assertTrue(secondDot.isSelected());
        assertFalse(dots.getChildAt(0).isSelected());
        Field actionField = ShowsHubView.class.getDeclaredField("heroAction");
        actionField.setAccessible(true);
        assertEquals("Open Second", ((View) actionField.get(hub)).getContentDescription().toString());

        Field imageField = ShowsHubView.class.getDeclaredField("heroImage");
        imageField.setAccessible(true);
        ImageView artwork = (ImageView) imageField.get(hub);
        assertEquals("second", artwork.getTag(R.id.shows_watch_source_page));
        assertEquals(2, dots.getChildCount());
    }

    @Test
    public void playPillKeepsOpeningTheSelectedShow() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        NativeContentItem[] opened = new NativeContentItem[1];
        ShowsHubView hub = new ShowsHubView(activity, item -> opened[0] = item,
                item -> { }, item -> { });
        NativeContentItem selected = new NativeContentItem(
                NativeContentItem.KIND_SERIES, "Selected show", "selected", "", "", "", "");
        Field itemField = ShowsHubView.class.getDeclaredField("heroItem");
        itemField.setAccessible(true);
        itemField.set(hub, selected);
        Field actionField = ShowsHubView.class.getDeclaredField("heroAction");
        actionField.setAccessible(true);
        TextView action = (TextView) actionField.get(hub);
        assertEquals(dp(activity, 48), action.getLayoutParams().height);
        assertEquals(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, action.getLayoutParams().width);
        action.setVisibility(View.VISIBLE);
        // Measure the actual row: checking only the requested width missed the wrap.
        View controls = (View) action.getParent();
        for (float fontScale : new float[]{1f, 1.3f, 1.5f}) {
            action.setTextSize(12f * fontScale);
            controls.measure(View.MeasureSpec.makeMeasureSpec(dp(activity, 400), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(dp(activity, 60), View.MeasureSpec.EXACTLY));
            controls.layout(0, 0, controls.getMeasuredWidth(), controls.getMeasuredHeight());
            assertEquals(1, action.getLineCount());
            assertTrue(action.getLayout().getLineWidth(0) <= action.getWidth()
                    - action.getCompoundPaddingLeft() - action.getCompoundPaddingRight());
            assertEquals(0, action.getLayout().getEllipsisCount(0));
        }
        assertEquals(dp(activity, 19), action.getCompoundDrawablesRelative()[0].getBounds().width());
        assertEquals("VIEW SHOW", action.getText().toString());
        assertTrue(action.performClick());
        assertEquals(selected, opened[0]);
    }

    @Test
    public void landscapeCaptionsHaveNoCardSurfaceAndStayBelowTheImage() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ShowsHubView hub = new ShowsHubView(activity, item -> { }, item -> { }, item -> { });
        for (String fieldName : new String[]{"continueShelf", "thisWeekShelf"}) {
            RecyclerView rail = shelfRail(hub, fieldName);
            RecyclerView.ViewHolder holder = rail.getAdapter().createViewHolder(rail, 0);
            MaterialCardView card = (MaterialCardView) holder.itemView;
            assertEquals(android.graphics.Color.TRANSPARENT, card.getCardBackgroundColor().getDefaultColor());
            Field titleField = holder.getClass().getDeclaredField("title");
            titleField.setAccessible(true);
            TextView title = (TextView) titleField.get(holder);
            assertEquals(null, title.getBackground());
            assertEquals(dp(activity, 6), title.getPaddingTop());
            assertEquals(android.view.Gravity.TOP | android.view.Gravity.START, title.getGravity());
            assertEquals(android.view.Gravity.BOTTOM,
                    ((FrameLayout.LayoutParams) title.getLayoutParams()).gravity);
            assertEquals(dp(activity, 129), card.getLayoutParams().height);
        }
    }

    private static RecyclerView shelfRail(ShowsHubView hub, String fieldName) throws Exception {
        Field shelfField = ShowsHubView.class.getDeclaredField(fieldName);
        shelfField.setAccessible(true);
        Object shelf = shelfField.get(hub);

        Field railField = shelf.getClass().getDeclaredField("rail");
        railField.setAccessible(true);
        return (RecyclerView) railField.get(shelf);
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static boolean hasText(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView) view).getText())) {
            return true;
        }
        if (!(view instanceof android.view.ViewGroup)) return false;
        android.view.ViewGroup group = (android.view.ViewGroup) view;
        for (int index = 0; index < group.getChildCount(); index++) {
            if (hasText(group.getChildAt(index), value)) return true;
        }
        return false;
    }
}
