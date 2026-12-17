package com.webapp.crazyshit

import android.app.Activity
import android.app.Application
import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class HeaderGlassMaterialTest {
    @Test fun searchStatesShareClearNavbarOpticsWithRestrainedLocalFilm() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val nav = navigationGlassConfig(activity)
        val results = searchResultsGlassConfig(activity)
        val recent = recentSearchGlassConfig(activity)
        assertEquals(results, recent)
        assertEquals((nav.blurRadius * 1.6f).coerceAtMost(2f), results.blurRadius)
        assertEquals((nav.surfaceOpacity + .10f).coerceAtMost(.36f), results.surfaceOpacity)
        assertTrue(results.surfaceOpacity > 0f && results.surfaceOpacity < .40f)
        assertTrue(results.blurRadius < 3f)
        assertEquals(Color.Black, results.surfaceTintColor)
        // The complete optics recipe, fallback and rim come from the navbar.
        assertEquals(nav, results.copy(blurRadius = nav.blurRadius,
            surfaceOpacity = nav.surfaceOpacity, surfaceTintColor = nav.surfaceTintColor))
        assertTrue(results.lensSideEdges)
        controller.pause().stop().destroy()
    }

    @Test fun searchControlsKeepHeaderOpticsAndDoNotDimOtherHeaders() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val header = headerGlassConfig(activity)
        val controls = searchControlsGlassConfig(activity)
        assertEquals(header.surfaceOpacity + .04f, controls.surfaceOpacity)
        assertEquals(.16f, header.surfaceOpacity)
        assertEquals(.16f, navigationGlassConfig(activity).surfaceOpacity)
        assertEquals(header, controls.copy(surfaceOpacity = header.surfaceOpacity))
        val panel = SearchPanel(activity, android.content.Intent(), true) {}
        panel.create(null)
        for (field in listOf("header", "scopeSurface", "favoriteSurface")) {
            val surface: GlassHeaderView = org.robolectric.util.ReflectionHelpers.getField(panel, field)
            assertTrue(org.robolectric.util.ReflectionHelpers.getField<Boolean>(surface, "searchControlSurface"))
        }
        panel.close()
        controller.pause().stop().destroy()
    }

    @Test fun searchLensControlUsesTheSameRendererSwitchAsNavbar() {
        val intent = android.content.Intent().putExtra("probe_no_lens", true)
        val controller = Robolectric.buildActivity(Activity::class.java, intent).setup()
        val activity = controller.get()
        val results = searchResultsGlassConfig(activity)
        assertEquals(navigationGlassConfig(activity).lensHeight, results.lensHeight)
        assertEquals(navigationGlassConfig(activity).lensAmount, results.lensAmount)
        assertEquals(navigationGlassConfig(activity).centerMagnification, results.centerMagnification)
        assertEquals(results, recentSearchGlassConfig(activity))
        controller.pause().stop().destroy()
    }

    @Test fun qualityPresetUsesTheExistingOpticsAndColorSplitting() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        AppearanceTheme.prefs(activity).edit().clear().commit()
        val original = navigationGlassConfig(activity)
        AppearanceTheme.setGlassPreset(activity, AppearanceTheme.GlassPreset.QUALITY)
        val quality = navigationGlassConfig(activity)
        assertTrue(quality.chromaticAberration)
        assertTrue(quality.lensHeight >= original.lensHeight)
        assertTrue(quality.lensAmount >= original.lensAmount)
        assertTrue(quality.surfaceOpacity < original.surfaceOpacity)
        AppearanceTheme.setGlassPreset(activity, AppearanceTheme.GlassPreset.OFF)
        assertEquals(com.webapp.crazyshit.glass.GlassStyle.TRANSPARENT, navigationGlassConfig(activity).style)
        AppearanceTheme.prefs(activity).edit().clear().commit()
    }

    @Test fun headerUsesBlackFilmWithoutChangingNavbarOptics() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val nav = navigationGlassConfig(activity)
        val header = headerGlassConfig(activity)
        val library = libraryHeaderGlassConfig(activity)
        assertTrue(library.surfaceOpacity > header.surfaceOpacity)
        assertEquals(header, library.copy(surfaceOpacity = header.surfaceOpacity))
        assertEquals(Color.Black, header.surfaceTintColor)
        assertFalse(header.lensSideEdges)
        assertTrue(nav.lensSideEdges)
        assertEquals(Color.Unspecified, nav.surfaceTintColor)
        // All other material values, including the platform fallback, stay shared.
        assertEquals(nav, header.copy(surfaceTintColor = nav.surfaceTintColor, lensSideEdges = true))
        controller.pause().stop().destroy()
    }
}
