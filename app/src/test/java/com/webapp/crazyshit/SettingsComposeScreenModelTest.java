package com.webapp.crazyshit;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class SettingsComposeScreenModelTest {
    @Test public void settingsEntriesRetainActionsAndOrder() {
        SettingsComposeScreen.Section section = new SettingsComposeScreen.Section("Notifications & updates");
        AtomicInteger calls = new AtomicInteger();
        SettingsComposeScreen.Item action = section.addAction(
                "Check frequency", "Every hour", "", calls::incrementAndGet);
        section.addAction("Check creator updates", "Idle", "", () -> {});
        assertEquals(2, section.getItems().size());
        assertEquals("Check frequency", section.getItems().get(0).getTitle());
        action.getAction().run();
        assertEquals(1, calls.get());
        action.setSubtitle("Every 3 hours");
        assertEquals("Every 3 hours", action.getSubtitle());
    }

    @Test public void settingsSearchFindsIndividualRowsAndBackReturnsToHub() {
        SettingsComposeScreen.Section section = new SettingsComposeScreen.Section("Notifications");
        SettingsComposeScreen.Item row = section.addAction("Account notification preferences",
                "Direct messages and comment replies", "", () -> {});
        assertTrue(SettingsComposeScreen.matchesSetting(section.getTitle(), row, "direct messages"));
        assertFalse(SettingsComposeScreen.matchesSetting(section.getTitle(), row, "backup"));
        SettingsComposeScreen.Item notes = section.addAction("What’s New", "", "", () -> {});
        assertTrue(SettingsComposeScreen.matchesSetting("About", notes, "What's New"));
        assertTrue(SettingsComposeScreen.matchesSetting("About", notes, "whats new"));
        SettingsComposeScreen.Navigation nav = new SettingsComposeScreen.Navigation("");
        nav.open("Notifications", row.getTitle());
        assertEquals("Notifications", nav.getPage());
        assertEquals(row.getTitle(), nav.getTarget());
        assertTrue(nav.back());
        assertEquals("", nav.getPage());
        assertFalse(nav.back());
    }

    @Test public void registryKeepsNewCategoriesDiscoverableAndLegacyLinksWorking() {
        SettingsComposeScreen.Section added = new SettingsComposeScreen.Section("New category");
        added.addAction("New setting", "", "", () -> {});
        SettingsComposeScreen.Section empty = new SettingsComposeScreen.Section("Empty");
        assertEquals(java.util.Arrays.asList(added),
                SettingsComposeScreen.visibleSections(java.util.Arrays.asList(added, empty)));
        assertEquals("App & system", new SettingsComposeScreen.Navigation("App updates").getPage());
        assertEquals("App & system", new SettingsComposeScreen.Navigation("Advanced").getPage());
        assertEquals("Help & support", new SettingsComposeScreen.Navigation("Help & guides").getPage());
        assertEquals("About", new SettingsComposeScreen.Navigation("About ZEROCHILL").getPage());
        assertEquals(1, SettingsComposeScreen.columnsFor(320, 1f));
        assertEquals(1, SettingsComposeScreen.columnsFor(412, 1.5f));
        assertEquals(2, SettingsComposeScreen.columnsFor(412, 1f));
    }

    @Test public void groupedSettingsRetainEveryActionAndPromoteSearchTarget() {
        SettingsComposeScreen.Section section = new SettingsComposeScreen.Section("Content");
        section.group("Content");
        SettingsComposeScreen.Item first = section.addAction("Preference", "", "", () -> {});
        section.group("ShitTok");
        SettingsComposeScreen.Item second = section.addAction("Preloading", "", "", () -> {});
        SettingsComposeScreen.Item third = section.addAction("Blocked creators", "", "", () -> {});
        java.util.Map<String, java.util.List<SettingsComposeScreen.Item>> groups =
                SettingsComposeScreen.groupedItems(section, "Blocked creators");
        assertEquals(java.util.Arrays.asList("ShitTok", "Content"), new java.util.ArrayList<>(groups.keySet()));
        assertEquals(java.util.Arrays.asList(third, second), groups.get("ShitTok"));
        assertEquals(java.util.Arrays.asList(first), groups.get("Content"));
        assertEquals(80, SettingsComposeScreen.headerHeightDp(350));
        assertEquals(210, SettingsComposeScreen.headerHeightDp(700));
        assertEquals(260, SettingsComposeScreen.headerHeightDp(1000));
    }

    @Test public void switchInvokesCallbackOncePerActualChange() {
        SettingsComposeScreen.Section section = new SettingsComposeScreen.Section("Appearance");
        AtomicBoolean saved = new AtomicBoolean(true);
        AtomicInteger changes = new AtomicInteger();
        SettingsComposeScreen.Item toggle = section.addSwitch(
                "Haptic feedback", "", true, checked -> {
                    saved.set(checked);
                    changes.incrementAndGet();
                });
        toggle.toggle(false);
        toggle.toggle(false);
        assertFalse(saved.get());
        assertEquals(Boolean.FALSE, toggle.getChecked());
        assertEquals(1, changes.get());
    }
}
