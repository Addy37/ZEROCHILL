package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class FavoriteCreatorNotificationConsistencyTest {
    private Application app;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        for (String prefs : Arrays.asList("zerochill_update_inbox_v1", "creator_favorites",
                "creator_catalog_v1", "manual_creator_merges_v1", "notification_state"))
            app.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit();
        ManualCreatorMergeStore.clearCacheForTest();
    }

    private NativeContentItem favorite(String name, String searchKey) {
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_CREATOR,
                name, "https://fapello.com/" + name.toLowerCase().replace(' ', '-') + "/",
                "", "", "", "", "Fapello", searchKey);
        CreatorFavoriteStore.toggle(app, item);
        return item;
    }

    private NativeContentItem post(int id) {
        return new NativeContentItem(NativeContentItem.KIND_MEDIA, "Post " + id,
                "https://fapello.com/video/new/" + id + "/", "", "", "", "", "Fapello");
    }

    private NotificationCoordinator.SourceAlert alert(String creator, NativeContentItem... items) {
        return new NotificationCoordinator.SourceAlert("fapello", "Fapello", Arrays.asList(items), creator);
    }

    @Test public void searchKeyAndReviewedAliasUseTheSameFavoriteRuleForInsertAndPrune() {
        favorite("Creator One", "creator search key");
        favorite("Belle Delphine", "Belle Delphine");
        assertTrue(UpdateInboxStore.isFavoriteCreator(app, "creator search key"));
        assertTrue(UpdateInboxStore.isFavoriteCreator(app, "Belle Del"));
        assertFalse(UpdateInboxStore.isFavoriteCreator(app, "Unrelated Creator"));

        List<NotificationCoordinator.SourceAlert> accepted = UpdateInboxStore.record(app, Arrays.asList(
                alert("creator search key", post(101)), alert("Belle Del", post(102)),
                alert("Unrelated Creator", post(103))));
        assertEquals(2, accepted.size());
        assertEquals(2, UpdateInboxStore.all(app).size());
        assertEquals(Arrays.asList("Belle Delphine · 1 new item", "Creator One · 1 new item"),
                CreatorSystemNotificationPresenter.notificationLines(app, accepted));
        assertEquals(2, UpdateInboxStore.all(app).size()); // pruning uses the same aliases
    }

    @Test public void nameOnlyFavoriteUsesTheStoredIdentityWithoutCatalogMetadata() {
        CreatorFavoriteStore.mergeNames(app, Collections.singleton("Legacy Favorite"));
        List<NotificationCoordinator.SourceAlert> accepted = UpdateInboxStore.record(app,
                Collections.singletonList(alert("legacy favorite", post(150))));
        assertEquals(1, accepted.size());
        assertEquals("Legacy Favorite", UpdateInboxStore.all(app).get(0).creatorName);
        assertEquals(Collections.singletonList("Legacy Favorite · 1 new item"),
                CreatorSystemNotificationPresenter.notificationLines(app, accepted));

        app.getSharedPreferences("creator_favorites", Context.MODE_PRIVATE).edit().clear().commit();
        assertTrue(UpdateInboxStore.all(app).isEmpty());
    }

    @Test public void manualMergeKeepsMemberIdentityAndSinglePresenterGroup() {
        favorite("Belle Delphine", "Belle Delphine");
        favorite("Creator Two", "Creator Two");
        assertTrue(ManualCreatorMergeStore.merge(app,
                new LinkedHashSet<>(Collections.singletonList("belle delphine")),
                new LinkedHashSet<>(Collections.singletonList("creator two")),
                "creator two", "belle delphine"));
        List<NotificationCoordinator.SourceAlert> accepted = UpdateInboxStore.record(app, Arrays.asList(
                alert("Belle Del", post(201)), alert("Creator Two", post(202))));
        assertEquals(Collections.singletonList("Creator Two · 2 new items"),
                CreatorSystemNotificationPresenter.notificationLines(app, accepted));
        assertEquals(1, UpdateInboxStore.all(app).size());
        assertEquals(2, UpdateInboxStore.all(app).get(0).children.size());
    }

    @Test public void discoveryStaysRetryableUntilPersistedAndDeletedPostsStaySilent() {
        favorite("Creator One", "Creator One");
        SharedPreferences seen = app.getSharedPreferences("notification_state", Context.MODE_PRIVATE);
        FavoriteCreatorUpdateScanner.Profile profile = FavoriteCreatorUpdateScanner.plan(app, seen).get(0);
        assertNull(FavoriteCreatorUpdateScanner.detect(seen, profile, Collections.singletonList(post(301))));
        NotificationCoordinator.SourceAlert discovered = FavoriteCreatorUpdateScanner.detect(
                seen, profile, Arrays.asList(post(301), post(302)));
        assertEquals(1, discovered.items.size());
        assertNotNull(FavoriteCreatorUpdateScanner.detect(seen, profile, Arrays.asList(post(301), post(302))));

        List<NotificationCoordinator.SourceAlert> accepted = UpdateInboxStore.record(
                app, Collections.singletonList(discovered));
        assertEquals(1, accepted.size());
        FavoriteCreatorUpdateScanner.markSeen(seen, profile, Arrays.asList(post(301), post(302)));
        assertNull(FavoriteCreatorUpdateScanner.detect(seen, profile, Arrays.asList(post(301), post(302))));
        assertTrue(UpdateInboxStore.record(app, Collections.singletonList(discovered)).isEmpty());

        assertTrue(UpdateInboxStore.delete(app, UpdateInboxStore.all(app).get(0).id, ""));
        assertTrue(UpdateInboxStore.record(app, Collections.singletonList(discovered)).isEmpty());
        assertTrue(UpdateInboxStore.all(app).isEmpty());
    }

    @Test public void samePhysicalRouteAcrossSourcesIsRecordedAndAnnouncedOnce() {
        favorite("Creator One", "Creator One");
        NativeContentItem media = new NativeContentItem(NativeContentItem.KIND_MEDIA, "Post",
                "https://media.example/post/401.mp4", "", "", "", "", "Fapello");
        List<NotificationCoordinator.SourceAlert> accepted = UpdateInboxStore.record(app, Arrays.asList(
                new NotificationCoordinator.SourceAlert("fapello", "Fapello",
                        Collections.singletonList(media), "Creator One"),
                new NotificationCoordinator.SourceAlert("onlyhaven", "OnlyHaven",
                        Collections.singletonList(media), "Creator One")));
        assertEquals(1, accepted.size());
        assertEquals(Collections.singletonList("Creator One · 1 new item"),
                CreatorSystemNotificationPresenter.notificationLines(app, accepted));
        assertEquals(1, UpdateInboxStore.all(app).get(0).children.size());
        assertTrue(UpdateInboxStore.delete(app, UpdateInboxStore.all(app).get(0).id, ""));
        assertTrue(UpdateInboxStore.record(app, Collections.singletonList(
                new NotificationCoordinator.SourceAlert("onlyhaven", "OnlyHaven",
                        Collections.singletonList(media), "Creator One"))).isEmpty());
        assertTrue(UpdateInboxStore.all(app).isEmpty());
    }
}
