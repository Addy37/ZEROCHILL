package com.webapp.crazyshit

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollectionOriginScreenshotTest {
    @Test fun providerBadgesAtWideAndDenseCollectionWidths() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            val providers = listOf(CollectionOrigin.Provider.BUNKR, CollectionOrigin.Provider.EROME,
                CollectionOrigin.Provider.PAWCHIVE, CollectionOrigin.Provider.FAPELLO,
                CollectionOrigin.Provider.WIKIFEET_X)
            val colors = listOf(0xff50778e, 0xff866274, 0xff826640, 0xff517959, 0xff725a90)
            for (style in InterfaceStyle.values()) {
                AppearanceTheme.setInterfaceStyle(host, style)
                AppearanceTheme.setAccent(host, AppearanceTheme.Accent.PURPLE)
                val root = LinearLayout(host).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(10, 10, 10, 10)
                    setBackgroundColor(AppearanceTheme.surface(host))
                }
                for (columns in listOf(2, 5)) {
                    val row = LinearLayout(host)
                    root.addView(row, LinearLayout.LayoutParams(-1, -2))
                    for (index in 0 until columns) {
                        val thumb = FrameLayout(host)
                        thumb.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                            intArrayOf(colors[index].toInt(), Color.rgb(22, 19, 24)))
                        thumb.clipToOutline = true
                        val badge = CollectionOriginActions.addBadge(thumb, providers[index], columns)
                        CollectionOriginActions.updateBadge(badge, index % 2 == 0)
                        row.addView(thumb, LinearLayout.LayoutParams(0, if (columns == 2) 154 else 84, 1f)
                            .apply { setMargins(2, 2, 2, 2) })
                    }
                }
                host.setContentView(root)
                root.measure(View.MeasureSpec.makeMeasureSpec(393, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                val target = File(System.getProperty("zerochill.visual.baselines"),
                    "collection-origin-${style.name.lowercase().replace('_', '-')}.png")
                root.captureRoboImage(target.absolutePath)
            }
        }
    }
}
