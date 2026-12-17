package com.webapp.crazyshit

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DockThemeTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val prefs = AppearanceTheme.prefs(app)

    @Before fun reset() { prefs.edit().clear().commit() }

    @Test fun draftAndNamedSaveLeaveLegacyOpticsAndMotionUntouchedUntilApply() {
        assertEquals(DockTheme.defaults(), DockTheme.read(app))
        prefs.edit().putBoolean("immersive_motion_enabled", false).putFloat(AppearanceTheme.KEY_GLASS, .8f)
            .putString(AppearanceTheme.KEY_ACCENT, "PURPLE").commit()
        val legacy = DockTheme.read(app)
        val draft = legacy.copy(accent = 0xFF24D2B6.toInt(), corner = .38f, style = DockStyle.NEON)
        assertTrue(DockTheme.save(app, "  Aurora ", draft))
        assertEquals(legacy, DockTheme.read(app))
        assertFalse(AppearanceTheme.hasAdvancedGlass(app))
        assertEquals(draft, DockTheme.saved(app)["Aurora"])
        val changes = mutableListOf<DockTheme>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            changes.add(DockTheme.read(app))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        try { draft.apply(app) } finally { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        assertEquals(setOf(draft), changes.toSet())
        assertEquals(draft, DockTheme.read(app))
        assertEquals(draft.accent, ZeroChillUi.color(app, R.color.zc_cyan))
        AppearanceTheme.reset(app)
        assertEquals(DockTheme.defaults().copy(motion = false), DockTheme.read(app))
        assertEquals(draft, DockTheme.saved(app)["Aurora"])
        DockTheme.delete(app, "Aurora")
        assertTrue(DockTheme.saved(app).isEmpty())
    }

    @Test fun builtInRolesStayReadableAndWhiteKeepsADistinctReaction() {
        for ((name, theme) in DockTheme.presets()) {
            val roles = AppearanceTheme.roles(theme.accent)
            for (surface in listOf(roles.surface(), roles.raised(), roles.floating())) {
                assertTrue(name, ColorUtils.calculateContrast(roles.primary(), surface) >= 4.5)
                assertTrue(name, ColorUtils.calculateContrast(roles.secondary(), surface) >= 4.5)
                assertTrue(name, ColorUtils.calculateContrast(roles.muted(), surface) >= 4.5)
            }
            assertTrue(name, ColorUtils.calculateContrast(AppearanceTheme.onAccent(theme.accent), theme.accent) >= 4.5)
        }
        DockTheme.presets().getValue("Midnight").apply(app)
        assertNotEquals(AppearanceTheme.reaction(app, false), AppearanceTheme.reaction(app, true))
        assertNotEquals(Color.WHITE, AppearanceTheme.reaction(0xfffdf8f5.toInt()))
    }

    @Test fun darkColorsBecomeLegibleWithoutChangingExistingAccents() {
        for (choice in AppearanceTheme.Accent.values()) assertEquals(choice.color, DockTheme.safeAccent(choice.color))
        for (color in listOf(0, Color.BLACK, Color.BLUE, 0xFF004000.toInt(), 0x220F001D)) {
            val safe = DockTheme.safeAccent(color)
            assertEquals(255, Color.alpha(safe))
            assertEquals(safe, DockTheme.safeAccent(safe))
            assertTrue(ColorUtils.calculateContrast(safe, AppearanceTheme.raised(app)) >= 4.5)
            assertTrue(ColorUtils.calculateContrast(AppearanceTheme.onAccent(app), safe) >= 4.5)
        }
        val theme = DockTheme.defaults().copy(accent = 0xFF23CBE3.toInt())
        theme.apply(app)
        val signature = AppearanceTheme.colorSignature(app)
        theme.copy(accent = 0xFF22CBE3.toInt()).apply(app)
        assertNotEquals(signature, AppearanceTheme.colorSignature(app))
        AppearanceTheme.setAccent(app, AppearanceTheme.Accent.GREEN)
        assertEquals(AppearanceTheme.Accent.GREEN.color, AppearanceTheme.accent(app))
    }

    @Test fun boundedSavedPresetsSupportReplacementAndValidateNames() {
        val presets = DockTheme.presets()
        assertEquals(DockStyle.values().toSet(), presets.values.map { it.style }.toSet())
        for (theme in presets.values) {
            theme.apply(app)
            assertEquals(theme, DockTheme.read(app))
        }
        val theme = DockTheme.defaults()
        for (name in listOf("", "    ", "x\u0000y", "X".repeat(DockTheme.MAX_NAME + 1))) {
            assertFalse(DockTheme.save(app, name, theme))
        }
        repeat(DockTheme.MAX_SAVED) { assertTrue(DockTheme.save(app, "Theme $it", theme)) }
        assertFalse(DockTheme.save(app, "Full", theme))
        assertTrue(DockTheme.save(app, "Theme 1", theme.copy(corner = .33f)))
        assertEquals(.33f, DockTheme.saved(app).getValue("Theme 1").corner)
    }

    @Test fun roundTripMergesSavedThemesAndKeepsLegacySettingsReadable() {
        val theme = DockTheme.defaults().withGlass(AppearanceTheme.GlassPreset.CUSTOM).copy(
            accent = 0xFF25CBD0.toInt(), animation = .17f, haptics = false, blur = 3.5f, splitting = true)
        theme.apply(app)
        DockTheme.save(app, "One", theme)
        val backup = JSONObject(AppBackupStore.export(app).toString())
        val fallback = AppearanceTheme.Accent.valueOf(backup.getJSONObject("settings").getString(AppearanceTheme.KEY_ACCENT))
        prefs.edit().clear().commit()
        DockTheme.save(app, "Two", DockTheme.defaults())
        AppBackupStore.restore(app, backup)
        assertEquals(theme, DockTheme.read(app))
        assertEquals(setOf("One", "Two"), DockTheme.saved(app).keys)
        backup.remove("savedThemes")
        backup.remove("dock")
        AppBackupStore.restore(app, backup)
        assertEquals(fallback.color, AppearanceTheme.accent(app))
        assertEquals(setOf("One", "Two"), DockTheme.saved(app).keys)
    }

    @Test fun restoringANameCollisionTwiceKeepsBothPresets() {
        DockTheme.save(app, "Home", DockTheme.defaults())
        val backup = AppBackupStore.export(app)
        val local = DockTheme.defaults().copy(style = DockStyle.SOLID)
        DockTheme.save(app, "Home", local)
        repeat(2) { AppBackupStore.restore(app, backup) }
        assertEquals(mapOf("Home" to local, "Home (2)" to DockTheme.defaults()), DockTheme.saved(app))
    }

    @Test fun aFullLocalLibraryCanImportWithoutLosingAnEmojiOrOverwrite() {
        val name = "a".repeat(27) + "🌌"
        DockTheme.save(app, name, DockTheme.defaults())
        val backup = AppBackupStore.export(app)
        val local = DockTheme.defaults().copy(style = DockStyle.SOLID)
        assertTrue(DockTheme.save(app, name, local))
        repeat(DockTheme.MAX_SAVED - 1) { assertTrue(DockTheme.save(app, "Local $it", local)) }
        AppBackupStore.restore(app, backup)
        val restored = DockTheme.saved(app)
        assertEquals(DockTheme.MAX_SAVED + 1, restored.size)
        assertEquals(local, restored[name])
        assertEquals(DockTheme.defaults(), restored["a".repeat(27) + " (2)"])
    }

    @Test fun invalidThemeBackupCannotPartiallyRestoreOtherSettings() {
        DockTheme.defaults().apply(app)
        DockTheme.save(app, "Safe", DockTheme.defaults())
        val backup = AppBackupStore.export(app)
        backup.getJSONObject("settings").put("haptics_enabled", false)
        val before = prefs.all
        for ((key, value) in mapOf("style" to "UNKNOWN", "glow" to -1, "blur" to 12.1, "motion" to "false")) {
            val copy = JSONObject(backup.toString())
            copy.getJSONObject("savedThemes").getJSONObject("Safe").put(key, value)
            try {
                AppBackupStore.restore(app, copy)
                fail("Accepted invalid theme field $key")
            } catch (_: IOException) {
                assertEquals(before, prefs.all)
            }
        }
    }
}
