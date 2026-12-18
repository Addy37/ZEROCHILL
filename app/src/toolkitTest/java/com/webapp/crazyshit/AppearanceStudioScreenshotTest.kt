package com.webapp.crazyshit

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Captures the real Activity with offline preferences. No providers or playback are started. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppearanceStudioScreenshotTest {
    @Test fun builtInThemesInPortrait() {
        DockTheme.presets().forEach { (name, theme) ->
            capture("appearance-${name.lowercase(Locale.ROOT)}", theme, InterfaceStyle.ZEROCHILL, 393, 852)
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w852dp-h393dp-land-night-mdpi")
    fun customAccentAndMaterialInLandscape() {
        val theme = DockTheme.defaults().withGlass(AppearanceTheme.GlassPreset.CUSTOM).copy(
            accent = DockTheme.safeAccent(0xff392e60.toInt()), corner = 0f,
            style = DockStyle.SOLID, edge = 1f, motion = false,
        )
        capture("appearance-landscape", theme, InterfaceStyle.MATERIAL_3, 852, 393)
    }

    @Test fun materialWithZeroChillTitlesAndCustomAccent() {
        val theme = DockTheme.defaults().copy(accent = 0xfffc9c67.toInt())
        capture("appearance-material-titles", theme, InterfaceStyle.MATERIAL_3, 393, 852, true)
    }

    @Test fun independentFontsWithMaterialAndZeroChillTitles() {
        capture("appearance-road-rage-geist", DockTheme.presets().getValue("Midnight"),
            InterfaceStyle.MATERIAL_3, 393, 852, brandedTitles = true,
            heading = AppearanceFont.ROAD_RAGE, app = AppearanceFont.GEIST)
    }

    @Test fun fullEditorWithExpressiveFonts() {
        capture("appearance-expressive-editor", DockTheme.presets().getValue("Midnight"),
            InterfaceStyle.MATERIAL_3, 393, 1350, brandedTitles = true,
            heading = AppearanceFont.ROAD_RAGE, app = AppearanceFont.METAL_MANIA)
    }

    private fun capture(name: String, theme: DockTheme, style: InterfaceStyle, width: Int, height: Int,
                        brandedTitles: Boolean = false, heading: AppearanceFont = AppearanceFont.MATCH_LAYOUT,
                        app: AppearanceFont = AppearanceFont.MATCH_LAYOUT) {
        val context = RuntimeEnvironment.getApplication()
        theme.apply(context, style, brandedTitles, heading, app)
        Robolectric.buildActivity(AppearanceActivity::class.java).setup().use { controller ->
            val view = controller.get().findViewById<View>(android.R.id.content)
            repeat(3) {
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, width, height)
                shadowOf(Looper.getMainLooper()).idleFor(180, TimeUnit.MILLISECONDS)
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val visibleInk = (0 until height step 4).sumOf { y ->
                (0 until width step 4).count { x ->
                    val color = bitmap.getPixel(x, y)
                    (color and 0xff) > 120 || ((color shr 8) and 0xff) > 120
                }
            }
            assertTrue("Expected a rendered Appearance Activity for $name", visibleInk > 120)
            val directory = File(checkNotNull(System.getProperty("zerochill.visual.baselines")))
            bitmap.captureRoboImage(File(directory, "$name.png").absolutePath)
            bitmap.recycle()
        }
    }
}
