package com.webapp.crazyshit

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-rUS-w393dp-h852dp-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilmstripScreenshotTest {
    private fun item(i: Int) = NativeContentItem(
        if (i % 3 == 2) NativeContentItem.KIND_MEDIA else NativeContentItem.KIND_IMAGE,
        "Trail", "https://gallery.invalid/trail/$i", "", "", "", "")

    @Test fun portrait() = mixedFrames(false)

    @Test
    @Config(qualifiers = "en-rUS-w760dp-h360dp-land-night-mdpi")
    fun landscape() = mixedFrames(true)

    private fun mixedFrames(wide: Boolean) {
        try {
            Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
                val host = controller.get()
                for (i in 0..14) {
                    if (i == 4) continue // Missing artwork still has a tappable destination.
                    val target = PreparedGalleryThumbnails.file(host, item(i))
                    target.parentFile!!.mkdirs()
                    target.outputStream().use {
                        check(ShowsPosterGalleryTest.artwork(i % 6, i % 3 != 1)
                            .compress(Bitmap.CompressFormat.JPEG, 90, it))
                    }
                }
                for (style in InterfaceStyle.values()) {
                    AppearanceTheme.setInterfaceStyle(host, style)
                    AppearanceTheme.setAccent(host, when (style) {
                        InterfaceStyle.CLASSIC -> AppearanceTheme.Accent.CYAN
                        InterfaceStyle.MATERIAL_3 -> AppearanceTheme.Accent.GREEN
                        else -> AppearanceTheme.Accent.PURPLE
                    })
                    render(host, style, wide)
                }
            }
        } finally { Glide.tearDown() }
    }

    private fun render(host: Activity, style: InterfaceStyle, wide: Boolean) {
        val root = FrameLayout(host)
        root.addView(ImageView(host).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(ShowsPosterGalleryTest.artwork(2, !wide))
        }, FrameLayout.LayoutParams(-1, -1))
        val chrome = OnlyFapViewerChrome(host, object : OnlyFapViewerChrome.Actions {
            override fun close() {}
            override fun favorite() {}
            override fun playback() {}
            override fun fullscreen() {}
            override fun more(anchor: View) {}
            override fun hide() {}
        })
        root.addView(chrome, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        val w = if (wide) 760 else 393
        val h = if (wide) 360 else 852
        val container = FrameLayout(host)
        container.addView(root, FrameLayout.LayoutParams(w, h))
        host.setContentView(container)
        chrome.setFilmstrip(::item, {}, Runnable::run)
        chrome.updateMedia(item(2).url, "Mountain trail", 3, 10000, true)
        chrome.updateOrientation(true, wide)
        fun layout() {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
        }
        layout()
        val views = arrayListOf<View>()
        chrome.findViewsWithText(views, "Show filmstrip", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        check(views.single().performClick())
        layout()
        views.clear()
        chrome.findViewsWithText(views, "Gallery filmstrip", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        val strip = views.single() as OnlyFapFilmstrip
        val deadline = System.nanoTime() + 10_000_000_000L
        while (true) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            layout()
            if (strip.childCount > 0 && (0 until strip.childCount).all {
                    val cell = strip.getChildAt(it) as ViewGroup
                    strip.getChildAdapterPosition(cell) == 4 || (cell.getChildAt(0) as ImageView).drawable != null
                }) break
            check(System.nanoTime() < deadline) {
                "Unresolved frames in $style wide=$wide, width=${strip.width}, positions=" +
                    (0 until strip.childCount).map {
                        val cell = strip.getChildAt(it) as ViewGroup
                        strip.getChildAdapterPosition(cell) to ((cell.getChildAt(0) as ImageView).drawable != null)
                    }
            }
            Thread.sleep(5)
        }
        check(strip.findViewHolderForAdapterPosition(2)!!.itemView.isSelected)
        views.clear()
        chrome.findViewsWithText(views, "Hide filmstrip", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        val counter = views.single() as android.widget.TextView
        val available = counter.width - counter.compoundPaddingLeft - counter.compoundPaddingRight
        check(counter.text.toString() == "3 of 10000")
        val left = counter.layout.getLineLeft(0) - counter.scrollX
        val right = counter.layout.getLineRight(0) - counter.scrollX
        check(left >= -0.5f && right <= available + 0.5f && counter.layout.getEllipsisCount(0) == 0) {
            "Filmstrip counter clipped in $style wide=$wide, available=$available, bounds=$left..$right"
        }
        val name = "filmstrip-${style.name.lowercase()}-${if (wide) "landscape" else "portrait"}.png"
        root.captureRoboImage(File(System.getProperty("zerochill.visual.baselines"), name).absolutePath)
        chrome.dispose()
    }
}
