package com.webapp.crazyshit;

import android.app.Application;
import org.junit.Test;
import org.junit.Before;
import org.junit.After;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class DiscoveryMetadataRecoveryTest {
    private NativeContentItem fixture(String name, String profile) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, name, profile,
                "", "", profile, "", "", name);
    }

    private java.lang.reflect.Field activeField;
    private Object previousActive;

    @Before public void isolateProcessState() throws Exception {
        activeField = DiscoveryMetadataRecovery.class.getDeclaredField("active");
        activeField.setAccessible(true);
        previousActive = activeField.get(null);
        activeField.set(null, null);
    }

    @After public void restoreProcessState() throws Exception {
        if (activeField != null) activeField.set(null, previousActive);
    }

    @Test public void freshDiscoveryIsolatedFromLegacyRecordsAndOriginalStoresRemain() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        NativeContentItem old = fixture("Archive Fixture", "https://fapello.com/archive-fixture/");
        NativeContentItem fresh = fixture("Fresh Fixture", "https://fapello.com/fresh-fixture/");
        String archive = ContentItemCodec.encodeList(List.of(old), 10).toString();
        app.getSharedPreferences("fapzone_creator_feed_v1_3", 0).edit().putString("items", archive).commit();
        app.getSharedPreferences(CreatorCatalog.PREFS, 0).edit().putString("items", archive).commit();
        app.getSharedPreferences("creator_favorites", 0).edit()
                .putStringSet("creators", Collections.singleton("archive fixture")).commit();
        // Simulate an opt-in followed by a new app process before the first catalog access.
        app.getSharedPreferences("discovery_metadata_recovery_v1", 0).edit().putBoolean("enabled", true).commit();
        assertTrue(DiscoveryMetadataRecovery.active(app));
        assertNotEquals(CreatorCatalog.PREFS, CreatorCatalog.activePrefs(app));
        assertTrue(CreatorCatalog.discovery(app).stream().noneMatch(item -> old.url.equals(item.url)));
        assertTrue(CreatorCatalog.all(app).stream().anyMatch(item -> old.url.equals(item.url)));
        CreatorCatalog.remember(app, List.of(fresh));
        assertTrue(CreatorCatalog.discovery(app).stream().anyMatch(item -> fresh.url.equals(item.url)));
        assertTrue(CreatorCatalog.matching(app, "Archive Fixture", false, 20).stream()
                .noneMatch(item -> old.url.equals(item.url)));
        assertEquals(archive, app.getSharedPreferences(CreatorCatalog.PREFS, 0).getString("items", ""));
        assertEquals(archive, app.getSharedPreferences("fapzone_creator_feed_v1_3", 0).getString("items", ""));
        assertEquals(Collections.singleton("archive fixture"), CreatorFavoriteStore.names(app));
        assertTrue(DiscoveryMetadataRecovery.request(app, false));
        assertFalse(DiscoveryMetadataRecovery.requested(app));
        assertTrue(DiscoveryMetadataRecovery.active(app)); // Switch only after restart.
        activeField.set(null, null); // Simulate restart after disabling recovery.
        assertFalse(DiscoveryMetadataRecovery.active(app));
        assertEquals(CreatorCatalog.PREFS, CreatorCatalog.activePrefs(app));
        assertTrue(CreatorCatalog.discovery(app).stream().anyMatch(item -> old.url.equals(item.url)));
        assertTrue(CreatorCatalog.discovery(app).stream().noneMatch(item -> fresh.url.equals(item.url)));
        assertTrue(CreatorCatalog.all(app).stream().anyMatch(item -> fresh.url.equals(item.url)));
    }
}
