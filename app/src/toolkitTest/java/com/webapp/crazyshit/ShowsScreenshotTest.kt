package com.webapp.crazyshit

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShowsScreenshotTest {
    @Test
    fun initialRange() = capturePicker("shows-episode-picker")

    @Test
    fun nextRangeSelected() = capturePicker("shows-episode-picker-next-range", "Episodes 11–20")

    private fun capturePicker(name: String, selectRange: String? = null) {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.openPicker()
            var dialog = ShadowDialog.getLatestDialog()
            if (selectRange != null) {
                val row = checkNotNull(findText(dialog.window!!.decorView, selectRange))
                row.performClick()
                shadowOf(Looper.getMainLooper()).idle()
                if (dialog.isShowing) dialog.dismiss()
                activity.openPicker()
                dialog = ShadowDialog.getLatestDialog()
            }
            try {
                val title = checkNotNull(findText(dialog.window!!.decorView, "Jump to episodes"))
                val sheet = title.parent as View
                val width = View.MeasureSpec.makeMeasureSpec(393, View.MeasureSpec.EXACTLY)
                val height = View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.AT_MOST)
                sheet.measure(width, height)
                sheet.layout(0, 0, sheet.measuredWidth, sheet.measuredHeight)

                val golden = File(System.getProperty("zerochill.visual.baselines"), "$name.png")
                if (System.getProperty("roborazzi.test.record") != "true") {
                    check(golden.isFile) { "Missing reference image: $golden" }
                }
                sheet.captureRoboImage(golden)
            } finally {
                dialog.dismiss()
            }
        }
    }

    private fun findText(view: View, label: String): TextView? {
        if (view is TextView && view.text.toString() == label) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findText(view.getChildAt(index), label)?.let { return it }
            }
        }
        return null
    }
}
