package com.webapp.crazyshit

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** Real feed controls on a fixed synthetic frame, including the active finger states. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-rUS-w400dp-h800dp-night-mdpi",
    shadows = [ShitTokInteractionUiTest.Account::class, ShitTokInteractionUiTest.Social::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShitTokScreenshotTest {
    @Test fun midnightSelectedActionsKeepTheirFillAndEdge() {
        ShitTokInteractionUiTest.fixture().use { f ->
            val host = f.host.get()
            DockTheme.presets().getValue("Midnight").apply(host)
            val root = ShitTokInteractionUiTest.root(f.selected) as FrameLayout
            val item = ReflectionHelpers.getField<NativeContentItem>(f.selected, "item")
            FavoriteStore.add(host, item)
            ReflectionHelpers.setField(f.selected, "videoLiked", true)
            ReflectionHelpers.setField(f.selected, "videoLikeCount", 12)
            ReflectionHelpers.callInstanceMethod<Unit>(f.selected, "refreshVisualTheme")
            val poster = ReflectionHelpers.getField<ImageView>(f.selected, "poster")
            poster.setImageDrawable(GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xff5c6071.toInt(), 0xff0a0b0e.toInt())))
            poster.visibility = View.VISIBLE
            poster.alpha = 1f
            ReflectionHelpers.setField(f.selected, "stream", null)
            for (tag in listOf("shittok_like", "shittok_save", "shittok_landscape_like", "shittok_landscape_save")) {
                val action = root.findViewWithTag<TextView>(tag)
                check(action.isSelected)
                check(action.compoundDrawableTintList == null)
            }
            root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 400, 800)
            val bitmap = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val golden = File(System.getProperty("zerochill.visual.baselines"), "shittok-midnight-actions.png")
            if (System.getProperty("roborazzi.test.verify") == "true") check(golden.isFile)
            bitmap.captureRoboImage(golden)
            bitmap.recycle()
        }
    }

    @Test fun portraitGestures() {
        ShitTokInteractionUiTest.fixture().use { f ->
            val host = f.host.get()
            ContentPreference.prefs(host).edit().putBoolean("immersive_motion_enabled", false).apply()
            val root = ShitTokInteractionUiTest.root(f.selected) as FrameLayout
            val bar = ReflectionHelpers.getField<SeekBar>(f.selected, "seekBar")
            val video = ReflectionHelpers.getField<View>(f.selected, "playerView")
            val poster = ReflectionHelpers.getField<ImageView>(f.selected, "poster")
            poster.setImageDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff183049.toInt(), 0xff789baf.toInt(), 0xffece6d7.toInt())))
            poster.visibility = View.VISIBLE
            poster.alpha = 1f
            ReflectionHelpers.setField(f.selected, "stream", null)
            ReflectionHelpers.getField<TextView>(f.selected, "title").text = "Last light on the coast"
            val strip = ShitTokCategoryStrip(host)
            root.addView(strip, FrameLayout.LayoutParams(-1, 48))
            fun capture(name: String) {
                ShitTokInteractionUiTest.idle(120)
                root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, 400, 800)
                val bitmap = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bitmap))
                val golden = File(System.getProperty("zerochill.visual.baselines"), "shittok-$name.png")
                if (System.getProperty("roborazzi.test.verify") == "true") check(golden.isFile)
                bitmap.captureRoboImage(golden)
            }
            capture("watch")
            val down = SystemClock.uptimeMillis()
            ShitTokInteractionUiTest.event(bar, down, MotionEvent.ACTION_DOWN, 190f, 35f)
            ShitTokInteractionUiTest.event(bar, down, MotionEvent.ACTION_MOVE, 270f, 34f)
            ShitTokInteractionUiTest.event(bar, down, MotionEvent.ACTION_MOVE, 290f, -175f)
            check(root.findViewWithTag<View>("shittok_scrub_preview").visibility == View.VISIBLE)
            capture("seek")
            ShitTokInteractionUiTest.event(bar, down, MotionEvent.ACTION_CANCEL, 290f, -175f)
            val creator = NativeContentItem(NativeContentItem.KIND_CREATOR, "Nova", "https://example.invalid/nova", "", "", "", "")
            ReflectionHelpers.setField(f.selected, "creatorIdentity", creator)
            ReflectionHelpers.getField<TextView>(f.selected, "title").text = creator.title
            ReflectionHelpers.getField<View>(f.selected, "creatorAvatarControl").visibility = View.VISIBLE
            ReflectionHelpers.callInstanceMethod<Unit>(f.selected, "bindAccessPill",
                ReflectionHelpers.ClassParameter.from(NativeContentItem::class.java, ReflectionHelpers.getField(f.selected, "item")))
            ShitTokInteractionUiTest.event(video, down, MotionEvent.ACTION_DOWN, 330f, 270f)
            ShitTokInteractionUiTest.event(video, down, MotionEvent.ACTION_MOVE, 210f, 270f)
            check(root.findViewWithTag<View>("shittok_creator_pull").isSelected)
            capture("pull")
            ShitTokInteractionUiTest.event(video, down, MotionEvent.ACTION_CANCEL, 210f, 270f)
        }
    }
}
