package com.webapp.crazyshit

import android.os.Looper
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import org.robolectric.util.ReflectionHelpers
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

    private fun capture(view: View, name: String, w: Int, h: Int, exact: Boolean = true) {
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, if (exact) View.MeasureSpec.EXACTLY else View.MeasureSpec.AT_MOST))
        view.layout(0, 0, w, view.measuredHeight)
        val golden = File(System.getProperty("zerochill.visual.baselines"), "$name.png")
        if (System.getProperty("roborazzi.test.verify") == "true") check(golden.isFile) { "Missing $name" }
        val bitmap = android.graphics.Bitmap.createBitmap(w, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        bitmap.captureRoboImage(golden)
    }

    @Test fun searchResults() {
        Robolectric.buildActivity(SearchActivity::class.java).setup().use { controller ->
            val panel = controller.get().panel
            val input = ReflectionHelpers.getField<android.widget.EditText>(panel, "input")
            input.setText("Archive")
            ReflectionHelpers.callInstanceMethod<Unit>(panel, "cancelSearchWork")
            input.isCursorVisible = false
            ReflectionHelpers.setField(panel, "activeQuery", "Archive")
            val rows = listOf("Archive", "The lost archive of a long winter in the mountains",
                "Archive stories from the coast").mapIndexed { index, name ->
                NativeContentItem("media", name, "https://crazyshit.com/cnt/medias/$index/archive",
                    "", "", "", "")
            }
            ReflectionHelpers.setField(panel, "crazyVideos", rows)
            ReflectionHelpers.getField<MutableMap<Int, String>>(panel, "errors")[1] = "EFukt"
            ReflectionHelpers.callInstanceMethod<Unit>(panel, "renderResults")
            val recycler = ReflectionHelpers.getField<RecyclerView>(panel, "recycler")
            check(recycler.adapter!!.itemCount >= 3)
            shadowOf(Looper.getMainLooper()).idleFor(700, java.util.concurrent.TimeUnit.MILLISECONDS)
            for (i in 0 until recycler.childCount) {
                val holder = recycler.getChildViewHolder(recycler.getChildAt(i))
                if (holder is GlobalSearchAdapter.ResultHolder)
                    holder.image.setImageBitmap(ShowsPosterGalleryTest.artwork(i % 6, false))
            }
            capture(panel.view, "shows-search", 393, 852)
        }
    }

    @Test fun sharing() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val item = NativeContentItem("category", "Funny", "https://crazyshit.com/cnt/funny",
                "", "", "", "")
            val ref = checkNotNull(SharedContentReference.fromItem(item))
            val sheet = ShitTokShareSheet(controller.get(), ref)
            sheet.show()
            val body = ReflectionHelpers.getField<View>(sheet, "content")
            capture(body.parent.parent.parent as View, "shows-share", 393, 750, false)
            sheet.dismiss()
        }
    }

    @Test fun collection() {
        ShowsDetailOledTest.Fixture(null, true).use { fixture ->
            for (i in 1..6) {
                val row = fixture.list.findViewHolderForAdapterPosition(i)
                if (row is NativeFeedAdapter.Holder && i != 4) {
                    row.image.setImageBitmap(ShowsPosterGalleryTest.artwork(i % 6, false))
                    row.play.visibility = View.GONE
                }
            }
            capture(fixture.root, "shows-series", 360, 800)
        }
    }

    @Test fun narrowShelfHeadings() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            val rows = android.widget.LinearLayout(host)
            rows.orientation = android.widget.LinearLayout.VERTICAL
            rows.setBackgroundColor(android.graphics.Color.BLACK)
            rows.setPadding(16, 8, 16, 8)
            for (name in ShowsShelfHeading.values()) {
                checkNotNull(ShowsWordmark.decode(host.resources, name.artwork))
                val heading = name.create(host)
                check(heading.text.toString() == name.title && heading.isAccessibilityHeading)
                rows.addView(heading, android.widget.LinearLayout.LayoutParams(-1, -2).apply {
                    setMargins(0, 6, 0, 6)
                })
            }
            capture(rows, "shows-shelf-headings", 288, 650, false)
        }
    }

    @Test fun home() {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val host = controller.get()
            ShowsWordmark.decode(host.resources, ShowsShelfHeading.CRAZY_CATEGORIES.artwork)
            ShowsWordmark.decode(host.resources, ShowsShelfHeading.BADDIEHUB.artwork)
            val hub = ShowsHubView(host, {}, {}, {})
            hub.setRetry {}
            capture(hub, "shows-loading", 393, 852)
            hub.finishLoading()
            capture(hub, "shows-retry", 393, 852)
            fun category(title: String, hostName: String) = NativeContentItem("category", title,
                "https://$hostName/category/" + title.lowercase().replace(" ", "-"), "", "", "", "")
            val crazy = listOf("Funny", "Gallery Dumps", "WTF", "Verified User Submissions")
                .map { category(it, "crazyshit.com") }
            val baddie = listOf("Outdoor", "Only Fans", "Muscle")
                .map { category(it, "baddiehub.com") }
            (crazy + baddie).forEach {
                for (banner in if (it == crazy[1]) listOf(false, true) else listOf(false)) {
                    val id = ShowsArtCatalog.lookup(it.url, it.title, banner)
                    check(id != 0)
                    ShowsWordmark.decode(host.resources, id)
                }
            }
            hub.setCategories(crazy)
            hub.setBaddieHubCategories(baddie)
            hub.finishLoading()
            ReflectionHelpers.setField(hub, "heroItems", crazy)
            ReflectionHelpers.callInstanceMethod<Unit>(hub, "showHero",
                ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, 1),
                ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
            ReflectionHelpers.getField<ImageView>(hub, "heroImage")
                .setImageBitmap(ShowsPosterGalleryTest.artwork(1, false))
            hub.measure(View.MeasureSpec.makeMeasureSpec(393, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1330, View.MeasureSpec.EXACTLY))
            hub.layout(0, 0, 393, 1330)
            // Keep landscape source art on the first rail to exercise portrait cropping.
            for ((field, portraitSource) in listOf("categoryShelf" to false, "baddieHubCategoryShelf" to true)) {
                val shelf = ReflectionHelpers.getField<Any>(hub, field)
                val rail = ReflectionHelpers.getField<RecyclerView>(shelf, "rail")
                check(rail.childCount >= 3)
                for (i in 0 until rail.childCount) {
                    val holder = rail.getChildViewHolder(rail.getChildAt(i))
                    ReflectionHelpers.getField<ImageView>(holder, "image")
                        .setImageBitmap(ShowsPosterGalleryTest.artwork(i % 6, portraitSource))
                }
            }
            capture(hub, "shows-shelves", 393, 1330)
        }
    }

    private fun capturePicker(name: String, selectRange: String? = null) {
        Robolectric.buildActivity(ShowsToolkitActivity::class.java).setup().use { controller ->
            val activity = controller.get()
            activity.openPicker()
            var dialog = ShadowDialog.getLatestDialog()
            if (selectRange != null) {
                shadowOf(Looper.getMainLooper()).idle()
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
                // Capture at the target viewport, independent of the dialog parent’s wrap measurement.
                (sheet.parent as ViewGroup).removeView(sheet)
                capture(sheet, name, 393, 700, false)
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
