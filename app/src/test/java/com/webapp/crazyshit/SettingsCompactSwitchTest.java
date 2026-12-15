package com.webapp.crazyshit;

import static org.junit.Assert.*;
import android.app.Application;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SettingsCompactSwitchTest {
    @Test public void settingsSearchKeepsQueryAndTargetAcrossRecreation() {
        try (var controller = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            SettingsComposeScreen.Navigation navigation = ReflectionHelpers.getField(controller.get(), "navigation");
            navigation.setQuery("creator updates");

            SettingsActivity recreated = controller.recreate().get();
            navigation = ReflectionHelpers.getField(recreated, "navigation");
            assertEquals("creator updates", navigation.getQuery());
            navigation.open("Notifications", "Check creator updates");

            recreated = controller.recreate().get();
            navigation = ReflectionHelpers.getField(recreated, "navigation");
            assertEquals("Notifications", navigation.getPage());
            assertEquals("Check creator updates", navigation.getTarget());
        }
    }

    @Test public void settingsChoicesAreBottomAnchoredAndKeepTheirCallbacks() {
        android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).setup().get();
        java.util.concurrent.atomic.AtomicInteger choice = new java.util.concurrent.atomic.AtomicInteger(-1);
        android.app.AlertDialog dialog = new ZeroChillDialog.Builder(activity).bottom()
                .setTitle("Choose").setSingleChoiceItems(new String[]{"One", "Two"}, 0,
                        (d, which) -> { choice.set(which); d.dismiss(); })
                .setNegativeButton("Cancel", null).show();
        assertEquals(android.view.Gravity.BOTTOM,
                dialog.getWindow().getAttributes().gravity & android.view.Gravity.VERTICAL_GRAVITY_MASK);
        assertEquals(ZeroChillDialog.bottomWidth(activity), dialog.getWindow().getAttributes().width);
        android.widget.ListView list = dialog.getListView();
        list.performItemClick(list.getChildAt(1), 1, list.getAdapter().getItemId(1));
        assertEquals(1, choice.get());
        assertFalse(dialog.isShowing());
    }

    @Test public void composeSettingsSwitchesKeepValuesAndCallbacks() {
        android.content.Context app = org.robolectric.RuntimeEnvironment.getApplication();
        ContentPreference.prefs(app).edit().clear().putBoolean("haptics_enabled", false).commit();
        org.robolectric.android.controller.ActivityController<SettingsActivity> controller =
                Robolectric.buildActivity(SettingsActivity.class).create();
        SettingsActivity activity = controller.get();
        // Settings uses the approved Compose presentation. Exercise the actual mounted
        // Activity models and preference callbacks used by both row and switch clicks.
        List<SettingsComposeScreen.Section> sections = ReflectionHelpers.getField(activity, "settingsSections");
        java.util.Set<String> categories = new java.util.HashSet<>();
        java.util.Set<String> titles = new java.util.HashSet<>();
        for (SettingsComposeScreen.Section section : sections) {
            assertTrue("Duplicate category: " + section.getTitle(), categories.add(section.getTitle()));
            for (SettingsComposeScreen.Item item : section.getItems())
                assertTrue("Duplicate setting: " + item.getTitle(), titles.add(item.getTitle()));
        }
        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("Appearance", "Notifications",
                "Content & playback", "Account & privacy", "Library & storage", "App & system",
                "Smart Cache", "Help & support", "About")), categories);
        assertEquals(sections, SettingsComposeScreen.visibleSections(sections));
        for (SettingsComposeScreen.Section section : sections) {
            java.util.List<SettingsComposeScreen.Item> grouped = new java.util.ArrayList<>();
            SettingsComposeScreen.groupedItems(section, "").values().forEach(grouped::addAll);
            assertEquals("Grouping lost a setting in " + section.getTitle(),
                    new java.util.HashSet<>(section.getItems()), new java.util.HashSet<>(grouped));
            assertEquals(section.getItems().size(), grouped.size());
        }
        java.util.Map<String, String> homes = new java.util.HashMap<>();
        for (SettingsComposeScreen.Section section : sections)
            for (SettingsComposeScreen.Item item : section.getItems())
                homes.put(item.getTitle(), section.getTitle());
        assertEquals("Help & support", homes.get("Startup tour"));
        assertEquals("Help & support", homes.get("Gestures & playback"));
        assertEquals("Help & support", homes.get("Feedback & support"));
        assertEquals("Smart Cache", homes.get("Smart Cache help"));
        assertEquals("Smart Cache", homes.get("Smart Cache dashboard"));
        assertEquals("About", homes.get("What’s New"));
        assertEquals("About", homes.get("Support development"));
        assertEquals("App & system", homes.get("Check for app update"));
        assertEquals("App & system", homes.get("Performance details"));
        assertEquals("Library & storage", homes.get("Downloads"));
        assertEquals("Appearance", homes.get("Haptic feedback"));
        assertEquals(1, sections.stream().filter(SettingsComposeScreen.Section::getFeatured).count());
        for (SettingsComposeScreen.Section section : sections)
            assertTrue("Singleton section: " + section.getTitle(), section.getItems().size() >= 2);
        assertTrue(titles.contains("Account notification preferences"));
        assertFalse(titles.contains("Favorite creators"));
        assertFalse(titles.contains("Library"));
        List<SettingsComposeScreen.Item> switches = new ArrayList<>();
        for (SettingsComposeScreen.Section section : sections)
            for (SettingsComposeScreen.Item item : section.getItems())
                if (item.getChecked() != null) switches.add(item);
        assertEquals(3, switches.size());
        SettingsComposeScreen.Item detailed = switches.stream()
                .filter(item -> item.getTitle().equals("Detailed troubleshooting")).findFirst().get();
        boolean previousDetailed = ZeroChillDiagnostics.detailed();
        try {
            detailed.toggle(true);
            assertTrue(ZeroChillDiagnostics.detailed());
            assertTrue(app.getSharedPreferences("zerochill_diagnostics_settings", 0)
                    .getBoolean("detailed", false));
            detailed.toggle(false);
            assertFalse(ZeroChillDiagnostics.detailed());
            assertFalse(app.getSharedPreferences("zerochill_diagnostics_settings", 0)
                    .getBoolean("detailed", true));
        } finally {
            ZeroChillDiagnostics.setDetailed(app, previousDetailed);
        }
        SettingsComposeScreen.Section appearance = sections.stream()
                .filter(section -> section.getTitle().equals("Appearance")).findFirst().get();
        assertNotNull(appearance.getDirectAction());
        SettingsComposeScreen.Item haptics = appearance.getItems().stream()
                .filter(item -> item.getTitle().equals("Haptic feedback")).findFirst().get();
        assertTrue(SettingsComposeScreen.matchesSetting("Appearance", haptics, "haptic"));
        haptics.getAction().run();
        android.content.Intent intent = org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(AppearanceActivity.class.getName(), intent.getComponent().getClassName());
        assertTrue(intent.getBooleanExtra(AppearanceActivity.EXTRA_FOCUS_HAPTICS, false));
        assertFalse(AppearanceComposeScreen.hapticsEnabled(activity));
        AppearanceComposeScreen.setHapticsEnabled(activity, true);
        assertTrue(ContentPreference.prefs(activity).getBoolean("haptics_enabled", false));
        AppearanceComposeScreen.setHapticsEnabled(activity, false);
        assertFalse(ContentPreference.prefs(activity).getBoolean("haptics_enabled", true));
        controller.destroy();
    }
}
