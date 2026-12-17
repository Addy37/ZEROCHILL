package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import com.webapp.crazyshit.SearchPanel.Scope;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w320dp-h680dp-mdpi")
public class SpotlightHistoryTest implements SpotlightHistory.Listener {
    private Context context;
    private LinearLayout panel;
    private Scope selected;
    private NativeContentItem opened;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(RecentSearchStore.PREFS, 0).edit().clear().commit();
        discreet(false);
        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
    }

    @Test public void legacySearchReplaysInCurrentScopeAndPinRetainsItsOriginalDestination() {
        context.getSharedPreferences(RecentSearchStore.PREFS, 0).edit()
                .putString("queries", "[\" Legacy \",\"legacy\",null,7]").commit();
        SpotlightHistory.bind(panel, Scope.EROME, false, this);
        find("Search again for Legacy").performClick();
        assertEquals(Scope.EROME, selected);
        find("Pin search Legacy").performClick();
        assertEquals(List.of("Legacy"), RecentSearchStore.suggestions(context, Scope.EROME));
        assertTrue(RecentSearchStore.suggestions(context, Scope.SHOWS).isEmpty());
        for (int i = 0; i < 14; i++) SpotlightHistory.remember(context, Scope.SHOWS, "Query " + i);
        changed();
        assertEquals(11, RecentSearchStore.entries(context).size());
        find("Clear all recent searches").performClick();
        assertEquals(1, RecentSearchStore.entries(context).size());
        selected = null;
        find("Search again for Legacy").performClick();
        assertEquals(Scope.EROME, selected);
        find("Unpin search Legacy").performClick();
        find("Remove recent search Legacy").performClick();
        assertTrue(RecentSearchStore.load(context).isEmpty());
    }

    @Test public void sameTextInDifferentScopesHasIndependentActionsAndFitsNarrowGlass() {
        SpotlightHistory.remember(context, Scope.ONLYFAP, "Sample");
        SpotlightHistory.remember(context, Scope.SHOWS, "Sample");
        changed();
        panel.measure(View.MeasureSpec.makeMeasureSpec(292, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        panel.layout(0, 0, 292, panel.getMeasuredHeight());
        assertTrue(find("Search again for Sample").getWidth() >= 150);
        assertTrue(find("Pin search Sample").getWidth() >= 48);
        assertTrue(find("Remove recent search Sample").getHeight() >= 48);
        find("Remove recent search Sample").performClick();
        find("Search again for Sample").performClick();
        assertEquals(Scope.ONLYFAP, selected);
        assertTrue(RecentSearchStore.suggestions(context, Scope.SHOWS).isEmpty());
    }

    @Test public void pastedLinksNeverBecomeSearchHistoryOrReplayTargets() {
        String url = "https://example.com/shared?token=example";
        SpotlightHistory.remember(context, Scope.SHOWS, url);
        assertTrue(context.getSharedPreferences(RecentSearchStore.PREFS, 0).getAll().isEmpty());
        context.getSharedPreferences(RecentSearchStore.PREFS, 0).edit()
                .putString("queries", "[\"" + url + "\"]").commit();
        changed();
        assertNull(find("Search again for " + url));
        assertTrue(RecentSearchStore.load(context).isEmpty());
    }

    @Test public void privateModeConcealsAllSectionsAndLibraryPrivacyAlsoProtectsLegacyTerms() {
        RecentSearchStore.remember(context, "Legacy");
        SpotlightHistory.remember(context, Scope.LIBRARY, "Saved");
        SpotlightHistory.visited(context, creator("Taylor"));
        changed();
        find("Pin search Saved").performClick();
        SpotlightHistory.remember(context, Scope.SHOWS, "Public");
        SpotlightHistory.bind(panel, Scope.SHOWS, true, this);
        assertNull(find("Open creator Taylor"));
        assertNull(find("Search again for Public"));
        assertNull(find("Search again for Legacy"));
        assertNull(find("Search again for Saved"));
        discreet(true);
        SpotlightHistory.remember(context, Scope.LIBRARY, "Secret");
        SpotlightHistory.visited(context, creator("Private"));
        changed();
        assertEquals(List.of("Public"), RecentSearchStore.load(context));
        assertNull(find("Open creator Taylor"));
        assertNull(find("Search again for Saved"));
        find("Clear all recent searches").performClick();
        discreet(false);
        changed();
        assertEquals(List.of("Saved", "Legacy"), RecentSearchStore.load(context));
        assertNull(find("Open creator Private"));
        assertNotNull(find("Open creator Taylor"));
    }

    @Test public void recentCreatorsDeduplicateByProfileAndRetainGalleryIdentity() {
        NativeContentItem item = creator("Taylor").withCreatorIdentity(
                List.of("Alternate"), List.of("https://example.com/profile/alternate"));
        SpotlightHistory.visited(context, item);
        SpotlightHistory.visited(context, creator("Another"));
        SpotlightHistory.visited(context, item);
        changed();
        assertEquals(2, RecentSearchStore.visits(context).size());
        assertEquals(item.url, RecentSearchStore.visits(context).get(0).url);
        find("Open creator Taylor").performClick();
        assertEquals(item.creatorProfileUrls, opened.creatorProfileUrls);
        assertEquals(item.creatorAliases, opened.creatorAliases);
        find("Clear recent creators").performClick();
        assertNull(find("Open creator Taylor"));
        assertTrue(RecentSearchStore.visits(context).isEmpty());
    }

    private static NativeContentItem creator(String name) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, name,
                "https://example.com/profile/" + name, "", "", "", "");
    }

    private void discreet(boolean enabled) {
        context.getSharedPreferences("app_prefs", 0).edit().putBoolean(LibraryPrivacy.SETTING, enabled).commit();
    }

    private View find(String description) { return find(panel, description); }
    private static View find(View view, String description) {
        if (description.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View child = find(group.getChildAt(i), description);
            if (child != null) return child;
        }
        return null;
    }

    @Override public void search(Scope scope, String query) { selected = scope; }
    @Override public void creator(NativeContentItem item) { opened = item; }
    @Override public void changed() { SpotlightHistory.bind(panel, Scope.SHOWS, false, this); }
}
