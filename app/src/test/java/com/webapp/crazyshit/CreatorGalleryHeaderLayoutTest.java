package com.webapp.crazyshit;

import android.app.Application;
import android.content.Intent;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.widget.ImageView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {35, 36}, qualifiers = "w400dp-h800dp-mdpi")
public class CreatorGalleryHeaderLayoutTest {
    private static final class NoProviderWork extends java.util.concurrent.AbstractExecutorService {
        private boolean closed;
        int submitted;
        @Override public void execute(Runnable task) { submitted++; }
        @Override public void shutdown() { closed = true; }
        @Override public java.util.List<Runnable> shutdownNow() { closed = true; return java.util.Collections.emptyList(); }
        @Override public boolean isShutdown() { return closed; }
        @Override public boolean isTerminated() { return closed; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return closed; }
    }
    private void layout(View root) {
        root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 400, 800);
    }
    private View findDescription(View root, String description) {
        if (description.contentEquals(root.getContentDescription() == null ? "" : root.getContentDescription())) return root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            View found = findDescription(((ViewGroup) root).getChildAt(i), description);
            if (found != null) return found;
        }
        return null;
    }
    private boolean containsText(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return true;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            if (containsText(((ViewGroup) view).getChildAt(i), text)) return true;
        }
        return false;
    }

    @Test public void actualGalleryHeroStartsBelowSafeStatusBarAndKeepsOverlayBackAfterCollapse() {
        Intent intent = new Intent().putExtra(NativeFeedBrowserActivity.EXTRA_TITLE, "Geometry fixture")
                .putExtra(NativeFeedBrowserActivity.EXTRA_BUNKR_CREATOR_QUERY, "x")
                .putExtra(CreatorGalleryTransition.EXTRA_RIPPLE_REVEAL, true);
        // One-character fixture query prevents the existing optional header discovery.
        ActivityController<OnlyFapGalleryActivity> controller = Robolectric.buildActivity(OnlyFapGalleryActivity.class, intent);
        OnlyFapGalleryActivity browser = controller.get();
        ReflectionHelpers.setField(browser, "io", new NoProviderWork());
        controller.setup();
        View root = ((ViewGroup) browser.findViewById(android.R.id.content)).getChildAt(0);
        layout(root);
        assertTrue(browser.ownsCreatorGalleryChrome());
        OledImmersiveUiController.attachBrowser(browser);
        ResponsiveFitmentController.applySoon(browser);
        ShadowLooper.idleMainLooper(600, TimeUnit.MILLISECONDS);
        WindowInsets insets = new WindowInsets.Builder().setInsets(
                WindowInsets.Type.systemBars(), Insets.of(0, 48, 0, 24)).build();
        root.dispatchApplyWindowInsets(insets);
        layout(root);
        CreatorProfileHeader header = ReflectionHelpers.getField(browser, "creatorProfile");
        int[] rootLocation = new int[2], headerLocation = new int[2];
        root.getLocationOnScreen(rootLocation); header.getLocationOnScreen(headerLocation);
        assertEquals(48, root.getPaddingTop());
        assertEquals(48, headerLocation[1] - rootLocation[1]);
        assertEquals(336, header.getHeight());
        View back = findDescription(root, "Back");
        assertNotNull(back); assertEquals(48, back.getWidth()); assertEquals(48, back.getHeight());
        assertNull(findDescription(root, "Feed options"));
        assertFalse(containsText(root, "OnlyFap"));
        View hiddenOptions=root.findViewWithTag("creator_options_compact");
        assertNotNull(hiddenOptions);assertEquals(View.GONE,hiddenOptions.getVisibility());
        root.dispatchApplyWindowInsets(insets);
        layout(root);
        assertEquals(48, root.getPaddingTop()); // Repeated delayed fitment never adds twice.
        com.google.android.material.appbar.AppBarLayout appBar = ReflectionHelpers.getField(browser, "creatorAppBar");
        appBar.setExpanded(false, false);
        layout(root);
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        layout(root);
        View compact = root.findViewWithTag("creator_favorite_compact");
        assertEquals(View.VISIBLE, compact.getVisibility());
        assertTrue(containsText(root,"Geometry fixture"));
        View cache=root.findViewWithTag("creator_cache_compact");
        View galleryOptions=root.findViewWithTag("creator_options_compact");
        assertNotNull(cache);assertEquals(View.VISIBLE,cache.getVisibility());
        assertNotNull(galleryOptions);assertEquals(View.VISIBLE,galleryOptions.getVisibility());
        assertFalse(cache.isEnabled()); // No loaded session or existing preparation record in fixture.
        View avatar=root.findViewWithTag("creator_favorite_avatar");
        assertNotNull(avatar);
        assertTrue(compact.isClickable());
        assertNotSame(compact,avatar.getParent());
        assertEquals(48, back.getHeight());
        assertEquals(336, header.getHeight());
        controller.pause().stop().destroy();
        ResponsiveFitmentController.release(browser);
        OledImmersiveUiController.detach(browser);
    }

    @Test @Config(sdk = 35)
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void sharedProfileKeepsTheFullTitleRowAndStableCacheActionAtPhoneWidths() throws Exception {
        assertProfileAtPhoneWidths("Alexandra Rivera Monroe", "");
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f);
        try {
            assertProfileAtPhoneWidths("ALEX RIVERA MONROE", "-large");
        } finally {
            org.robolectric.RuntimeEnvironment.setFontScale(1f);
        }
    }

    private void assertProfileAtPhoneWidths(String title, String suffix) throws Exception {
        Intent intent = new Intent().putExtra(NativeFeedBrowserActivity.EXTRA_TITLE, title)
                .putExtra(NativeFeedBrowserActivity.EXTRA_BUNKR_CREATOR_QUERY, "x")
                .putExtra(NativeFeedBrowserActivity.EXTRA_FAPELLO_PROFILE_URL,
                        "https://fapello.com/fixture-1/");
        ActivityController<OnlyFapGalleryActivity> controller =
                Robolectric.buildActivity(OnlyFapGalleryActivity.class, intent);
        OnlyFapGalleryActivity browser = controller.get();
        ReflectionHelpers.setField(browser, "io", new NoProviderWork());
        controller.setup();
        try {
            View root = ((ViewGroup) browser.findViewById(android.R.id.content)).getChildAt(0);
            CreatorProfileHeader header = ReflectionHelpers.getField(browser, "creatorProfile");
            ImageView banner = ReflectionHelpers.getField(header, "banner");
            // Bright synthetic artwork exercises the real scrim without a provider request.
            banner.setImageDrawable(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[] {0xff402653, 0xffbd7a9c, 0xffffba77, 0xff3b2267}));
            TextView name = header.findViewWithTag("creator_profile_title");
            View favorite = header.findViewWithTag("creator_favorite");
            View avatar = header.findViewWithTag("creator_profile_avatar");
            View share = findDescription(header, "Share creator gallery");
            assertNotNull(share);
            for (int width : new int[]{320, 411}) {
                header.renderCacheChip("", false, false);
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(760, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, width, 760);
                int[] initial = new int[2];
                name.getLocationInWindow(initial);
                header.renderCacheChip("Prepare gallery", true, true);
                ZeroChillPublicProfileUiTest.capture(root, "onlyfap-profile-" + width + suffix + ".png", width, 760);
                int[] ready = new int[2];
                name.getLocationInWindow(ready);
                assertArrayEquals(initial, ready);
                assertEquals(title, name.getText().toString());
                assertTrue(name.getWidth() >= width - 32);
                assertEquals(0, name.getLayout().getEllipsisCount(name.getLineCount() - 1));
                assertTrue(avatar.getClipToOutline());
                assertTrue(favorite.getHeight() >= 48 && favorite.getWidth() >= 48);
                assertTrue(share.getHeight() >= 48 && share.getWidth() >= 48);
                assertTrue(share.getRight() < favorite.getLeft());
                assertTrue(favorite.getRight() <= ((View) favorite.getParent()).getWidth());
                TextView cache = (TextView) findDescription(header, "Prepare gallery in the background");
                assertEquals("Prepare gallery", cache.getText().toString());
                assertEquals(0, cache.getLayout().getEllipsisCount(0));
                assertTrue(cache.getHeight() >= 48);
                assertEquals(android.graphics.Color.WHITE, cache.getCurrentTextColor());
            }
        } finally {
            controller.pause().stop().destroy();
            ResponsiveFitmentController.release(browser);
            OledImmersiveUiController.detach(browser);
        }
    }

    @Test @Config(sdk = 35)
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void galleryControlsPreserveLoadedArtworkAndOfferBothWideAndMasonryLayouts() throws Exception {
        String profileUrl = "https://fapello.com/fixture-1/";
        Intent intent = new Intent().putExtra(NativeFeedBrowserActivity.EXTRA_TITLE, "Alex Rivera")
                .putExtra(NativeFeedBrowserActivity.EXTRA_BUNKR_CREATOR_QUERY, "x")
                .putExtra(NativeFeedBrowserActivity.EXTRA_FAPELLO_PROFILE_URL, profileUrl);
        ActivityController<OnlyFapGalleryActivity> controller =
                Robolectric.buildActivity(OnlyFapGalleryActivity.class, intent);
        OnlyFapGalleryActivity browser = controller.get();
        ReflectionHelpers.setField(browser, "io", new NoProviderWork());
        controller.setup();
        try {
            View root = ((ViewGroup) browser.findViewById(android.R.id.content)).getChildAt(0);
            CreatorProfileHeader profile = ReflectionHelpers.getField(browser, "creatorProfile");
            ImageView banner = ReflectionHelpers.getField(profile, "banner");
            banner.setImageBitmap(ShowsPosterGalleryTest.artwork(4, false));
            // Match the cover loader's circular transformation. Software captures ignore clipToOutline.
            ((ImageView) profile.findViewWithTag("creator_profile_avatar")).setImageBitmap(
                    com.bumptech.glide.load.resource.bitmap.TransformationUtils.circleCrop(
                            com.bumptech.glide.Glide.get(browser).getBitmapPool(),
                            ShowsPosterGalleryTest.artwork(3, true), 72, 72));
            profile.renderCacheChip("Prepare gallery", true, true);
            ((View) ReflectionHelpers.getField(browser, "progress")).setVisibility(View.GONE);
            ((View) ReflectionHelpers.getField(browser, "gallerySkeleton")).setVisibility(View.GONE);
            java.util.List<NativeContentItem> all = new java.util.ArrayList<>();
            java.util.Map<String, android.graphics.Bitmap> art = new java.util.HashMap<>();
            for (int i = 0; i < 9; ++i) {
                boolean wide = i % 3 == 2;
                String url = "https://fixture.invalid/art/" + i;
                art.put(url, ShowsPosterGalleryTest.artwork(i % 6, !wide));
                all.add(new NativeContentItem(i % 2 == 0 ? NativeContentItem.KIND_MEDIA :
                        NativeContentItem.KIND_IMAGE, "Item " + i, url, "", "", profileUrl, "",
                        i == 0 ? "01:24" : "", "", 0, wide ? 640f / 360 : 260f / 360));
            }
            BunkrGalleryAdapter[] adapters = ReflectionHelpers.getField(browser, "creatorTabAdapters");
            for (int i = 0; i < 3; i++) {
                adapters[i].setHandoffArtwork(art);
                adapters[i].setFavoriteUrls(java.util.Collections.singleton(all.get(0).url));
                adapters[i].replace(ReflectionHelpers.callInstanceMethod(browser, "filterCreatorItems",
                        ReflectionHelpers.ClassParameter.from(java.util.List.class, all),
                        ReflectionHelpers.ClassParameter.from(int.class, i)), false);
            }
            ReflectionHelpers.callInstanceMethod(browser, "updateCreatorTabLabels");
            layout(root);
            CreatorGalleryControls controls = ReflectionHelpers.getField(browser, "galleryControls");
            assertEquals("All, 9 loaded", controls.tabs.getTabAt(0).getContentDescription());
            assertEquals("Pictures, 4 loaded", controls.tabs.getTabAt(1).getContentDescription());
            assertEquals("Videos, 5 loaded", controls.tabs.getTabAt(2).getContentDescription());
            androidx.recyclerview.widget.RecyclerView[] grids = ReflectionHelpers.getField(browser, "creatorTabRecyclers");
            BunkrGalleryAdapter.Holder first = (BunkrGalleryAdapter.Holder) grids[0].findViewHolderForAdapterPosition(0);
            assertNotNull(first);
            assertEquals("1:24", first.playDuration.getText().toString());
            assertEquals(android.view.Gravity.TOP | android.view.Gravity.END,
                    ((android.widget.FrameLayout.LayoutParams) first.play.getLayoutParams()).gravity);
            assertTrue(first.play.getTop() < 12);
            assertTrue(first.play.getRight() >= first.itemView.getWidth() - 8);
            assertEquals(View.VISIBLE, first.source.getVisibility());
            assertEquals(View.VISIBLE, first.favorite.getVisibility());
            assertTrue(first.itemView.isClickable());
            assertTrue(first.itemView.isLongClickable());
            ZeroChillPublicProfileUiTest.capture(root, "onlyfap-gallery-immersive.png", 400, 800);
            assertTrue(grids[0].findViewHolderForAdapterPosition(2).itemView.getWidth() > 390);
            chooseLayout(browser, 2, true);
            layout(root);
            assertTrue(grids[0].findViewHolderForAdapterPosition(2).itemView.getWidth() < 200);
            assertTrue(browser.getSharedPreferences("app_prefs", 0).getBoolean("creator_gallery_masonry", false));
            chooseLayout(browser, 3, false);
            layout(root);
            ZeroChillPublicProfileUiTest.capture(root, "onlyfap-gallery-grid.png", 400, 800);
            assertTrue(grids[0].findViewHolderForAdapterPosition(0).itemView.getWidth() < 134);
            assertEquals(3, (int) ReflectionHelpers.callInstanceMethod(browser, "savedCreatorGalleryColumnCount"));
            chooseLayout(browser, 5, false);
            layout(root);
            BunkrGalleryAdapter.Holder dense = (BunkrGalleryAdapter.Holder) grids[0].findViewHolderForAdapterPosition(0);
            assertNotNull(dense);
            assertEquals(View.GONE, dense.playIcon.getVisibility());
            assertEquals(View.VISIBLE, dense.playDuration.getVisibility());
            assertEquals("1:24", dense.playDuration.getText().toString());
            assertTrue(dense.play.getScaleX() >= .8f);
            assertEquals(9, adapters[0].size());
            assertEquals(0, controls.tabs.getSelectedTabPosition());
        } finally {
            controller.pause().stop().destroy();
            ResponsiveFitmentController.release(browser);
            OledImmersiveUiController.detach(browser);
        }
    }

    private void chooseLayout(OnlyFapGalleryActivity browser, int columns, boolean masonry) {
        ReflectionHelpers.callInstanceMethod(browser, "chooseGalleryLayout",
                ReflectionHelpers.ClassParameter.from(int.class, columns),
                ReflectionHelpers.ClassParameter.from(boolean.class, masonry));
    }

    @Test @Config(sdk = 35)
    public void filteringSortsLoadedPostsAndTapStillUsesTheFullCreatorSession() {
        Intent intent = new Intent().putExtra(NativeFeedBrowserActivity.EXTRA_TITLE, "Fixture")
                .putExtra(NativeFeedBrowserActivity.EXTRA_BUNKR_CREATOR_QUERY, "x");
        ActivityController<OnlyFapGalleryActivity> controller = Robolectric.buildActivity(OnlyFapGalleryActivity.class, intent);
        OnlyFapGalleryActivity browser = controller.get();
        NoProviderWork worker = new NoProviderWork();
        ReflectionHelpers.setField(browser, "io", worker);
        controller.setup();
        try {
            View root = ((ViewGroup) browser.findViewById(android.R.id.content)).getChildAt(0);
            ((View) ReflectionHelpers.getField(browser, "progress")).setVisibility(View.GONE);
            ((View) ReflectionHelpers.getField(browser, "gallerySkeleton")).setVisibility(View.GONE);
            ReflectionHelpers.setField(browser, "loading", false);
            ReflectionHelpers.setField(browser, "currentPage", 3);
            ReflectionHelpers.setField(browser, "endReached", true);
            String id = BunkrGallerySessionStore.createCreator("Fixture", "https://fixture.invalid", "x");
            ReflectionHelpers.setField(browser, "bunkrGallerySessionId", id);
            java.util.List<NativeContentItem> all = new java.util.ArrayList<>();
            java.util.Map<String, android.graphics.Bitmap> artwork = new java.util.HashMap<>();
            for (int index = 0; index < 4; index++) {
                String url = "https://fixture.invalid/item/" + index;
                artwork.put(url, android.graphics.Bitmap.createBitmap(50, 50, android.graphics.Bitmap.Config.ARGB_8888));
                all.add(new NativeContentItem(index == 1 ? "image" : "media", "Private fixture " + index,
                        url, "", "", "", "").withGalleryPost(GalleryPost.of(index == 3 ? 500 : 0,
                        0, index >= 2 ? "privateblue" : "other")));
            }
            BunkrGallerySessionStore.replace(id, all, 3, true);
            BunkrGalleryAdapter[] tabs = ReflectionHelpers.getField(browser, "creatorTabAdapters");
            for (BunkrGalleryAdapter gallery : tabs) gallery.setHandoffArtwork(artwork);
            ReflectionHelpers.callInstanceMethod(browser, "replaceBunkrItems",
                    ReflectionHelpers.ClassParameter.from(java.util.List.class, all));
            layout(root);
            CreatorGalleryControls controls = ReflectionHelpers.getField(browser, "galleryControls");
            View filter = findDescription(controls, "Filter and sort posts");
            assertNotNull(filter);
            int submitted = worker.submitted;
            ZeroChillDiagnostics.initialize(browser);
            ZeroChillDiagnostics.clear();
            filter.performClick();
            android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            android.widget.EditText text = (android.widget.EditText) findDescription(
                    dialog.getWindow().getDecorView(), "Filter loaded posts");
            assertNotNull(text);
            text.setText("#privateblue");
            android.widget.RadioGroup sort = (android.widget.RadioGroup) ((ViewGroup) text.getParent()).getChildAt(1);
            sort.getChildAt(1).performClick();
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            layout(root);
            assertEquals(submitted, worker.submitted);
            assertTrue(filter.isSelected());
            assertEquals(4, tabs[0].fullSize());
            assertEquals(java.util.List.of(all.get(3), all.get(2)), tabs[0].snapshot());
            assertEquals(2, tabs[2].size());
            assertEquals(0, tabs[1].size());
            assertEquals("All, 2 loaded", controls.tabs.getTabAt(0).getContentDescription());
            String report = ZeroChillDiagnostics.report(ZeroChillDiagnostics.Area.ONLYFAP);
            assertTrue(report, report.contains("VISIBLE_RESULTS"));
            assertFalse(report.contains("privateblue"));
            assertFalse(report.contains("fixture.invalid"));
            assertFalse(report.contains("Private fixture"));
            androidx.recyclerview.widget.RecyclerView[] grids = ReflectionHelpers.getField(browser, "creatorTabRecyclers");
            BunkrGalleryAdapter.Holder first = (BunkrGalleryAdapter.Holder) grids[0].findViewHolderForAdapterPosition(0);
            assertNotNull(first);
            assertEquals(View.GONE, first.playDuration.getVisibility());
            int generation = first.bindGeneration;
            tabs[0].setPlaybackDurations(java.util.Map.of(all.get(3).url, 123_456L));
            layout(root);
            assertEquals("2:03", first.playDuration.getText().toString());
            assertTrue(first.itemView.getContentDescription().toString().contains("2:03"));
            assertEquals(generation, first.bindGeneration);
            assertTrue(first.itemView.performClick());
            Intent opened = org.robolectric.Shadows.shadowOf(browser).getNextStartedActivity();
            assertNotNull(opened);
            assertEquals(id, opened.getStringExtra(BunkrGalleryActivity.EXTRA_SESSION_ID));
            assertEquals(all.get(3).url, opened.getStringExtra(BunkrGalleryActivity.EXTRA_INITIAL_URL));
            assertEquals(3, opened.getIntExtra(BunkrGalleryActivity.EXTRA_INITIAL_POSITION, -1));
            assertEquals(all, BunkrGallerySessionStore.snapshot(id).items);
            filter.performClick();
            dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
            ShadowLooper.idleMainLooper();
            assertFalse(filter.isSelected());
            assertEquals(all, tabs[0].snapshot());
        } finally {
            controller.pause().stop().destroy();
            ResponsiveFitmentController.release(browser);
            OledImmersiveUiController.detach(browser);
        }
    }

    @Test public void restoredEmptyGalleryUsesExact404AndRetryLeavesOldSessionIntact() throws Exception {
        String profile = "https://fapello.com/fixture-1/";
        Intent intent = new Intent().putExtra(NativeFeedBrowserActivity.EXTRA_TITLE, "Fixture")
                .putExtra(NativeFeedBrowserActivity.EXTRA_BUNKR_CREATOR_QUERY, "x")
                .putExtra(NativeFeedBrowserActivity.EXTRA_FAPELLO_PROFILE_URL, profile);
        ActivityController<OnlyFapGalleryActivity> controller =
                Robolectric.buildActivity(OnlyFapGalleryActivity.class, intent);
        OnlyFapGalleryActivity browser = controller.get();
        NoProviderWork work = new NoProviderWork();
        ReflectionHelpers.setField(browser, "io", work);
        controller.setup();
        try {
            String old = ReflectionHelpers.getField(browser, "bunkrGallerySessionId");
            String key = ReflectionHelpers.getField(browser, "creatorGallerySessionKey");
            assertNotNull(old);
            BunkrGallerySessionStore.recordCreatorBatch(browser, old, java.util.Collections.emptyList(),
                    true, new org.json.JSONObject().put("query", "x"));
            ReflectionHelpers.setField(browser, "loading", false);
            ReflectionHelpers.setField(browser, "endReached", true);
            ReflectionHelpers.setField(browser, "currentPage", 1);
            // A different numbered profile must never supply the error.
            CreatorProfileAvailability.record(browser, "https://fapello.com/fixture-2/",
                    CreatorProfileAvailability.Status.MISSING);
            ReflectionHelpers.callInstanceMethod(browser, "updateCreatorEmptyState");
            TextView empty = ReflectionHelpers.getField(browser, "empty");
            assertFalse(empty.getText().toString().contains("HTTP 404"));
            CreatorProfileAvailability.record(browser, profile, CreatorProfileAvailability.Status.MISSING);
            ReflectionHelpers.callInstanceMethod(browser, "load",
                    ReflectionHelpers.ClassParameter.from(boolean.class, false));
            assertTrue(empty.getText().toString().contains("HTTP 404"));
            assertEquals(View.VISIBLE, empty.getVisibility());
            // Reproduce a queue owner holding a finished, empty session.
            org.json.JSONObject task = new org.json.JSONObject().put("session", old)
                    .put("status", "Fetching").put("key", key);
            GalleryIndexWorker.preferences(browser).edit().putString(key, task.toString()).commit();
            assertTrue(GalleryIndexWorker.owns(browser, key, old));
            int submitted = work.submitted;
            assertTrue(empty.performClick());
            String fresh = ReflectionHelpers.getField(browser, "bunkrGallerySessionId");
            assertNotEquals(old, fresh);
            assertEquals(0, (int) ReflectionHelpers.getField(browser, "currentPage"));
            assertFalse((boolean) ReflectionHelpers.getField(browser, "endReached"));
            assertTrue(work.submitted > submitted);
            assertTrue(GalleryIndexWorker.owns(browser, key, old));
            assertTrue(BunkrGallerySessionStore.committedSnapshot(old).endReached);
            assertTrue(BunkrGallerySessionStore.committedSnapshot(old).items.isEmpty());
        } finally {
            controller.pause().stop().destroy();
            ResponsiveFitmentController.release(browser);
            OledImmersiveUiController.detach(browser);
        }
    }

    @Test public void ordinaryBrowserRetainsItsExistingToolbarAndOptions() {
        ActivityController<NativeFeedBrowserActivity> controller = Robolectric.buildActivity(NativeFeedBrowserActivity.class,
                new Intent().putExtra(NativeFeedBrowserActivity.EXTRA_TITLE, "Browse fixture"));
        NativeFeedBrowserActivity browser = controller.get();
        ReflectionHelpers.setField(browser, "io", new NoProviderWork());
        controller.setup();
        View root = ((ViewGroup) browser.findViewById(android.R.id.content)).getChildAt(0);
        layout(root);
        assertFalse(browser.ownsCreatorGalleryChrome());
        assertTrue(containsText(root, "Browse fixture"));
        assertNotNull(findDescription(root, "Feed options"));
        assertNotNull(findDescription(root, "Back"));
        controller.pause().stop().destroy();
    }
}
