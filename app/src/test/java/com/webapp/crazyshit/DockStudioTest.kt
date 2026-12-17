package com.webapp.crazyshit

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w392dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DockStudioTest {
    @org.junit.Before fun advanceWithLooper() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @Test fun squareAndRoundCornerExtremesAreSharedByDockAndSelector() {
        val height = 61.dp
        assertEquals(0f, dockCorner(height, 0f).value)
        assertEquals(30.5f, dockCorner(height, 1f).value)
        assertEquals(androidx.compose.foundation.shape.RoundedCornerShape(0), dockIndicatorShape(0f))
        assertEquals(androidx.compose.foundation.shape.RoundedCornerShape(15), dockIndicatorShape(.3f))
    }

    @Test fun previewActionsAreLocalAndOnlyApplyChangesTheRealDock() {
        val app = RuntimeEnvironment.getApplication()
        val original = DockTheme.read(app)
        val host = Robolectric.buildActivity(AppearanceActivity::class.java).setup()
        try {
            val root = host.get().window.decorView
            settle()
            capture(root, "themes")
            tap(root, "ShitTok")
            tap(root, "Like preview")
            action(root, "Unlike preview")
            presets(root).config[SemanticsActions.ScrollToIndex].action!!.invoke(3)
            settle()
            tap(root, "Afterglow")
            tap(root, "Dock")
            tap(root, "Pause")
            capture(root, "paused")
            tap(root, "Play")
            tap(root, "Solid")
            tap(root, "Preview download")
            capture(root, "solid")
            tap(root, "Cancel")
            tap(root, "Preview cache")
            tap(root, "Pause")
            tap(root, "Resume")
            tap(root, "Preview message")
            tap(root, "Reply")
            tap(root, "Preview undo")
            tap(root, "Undo")
            tap(root, "Square")
            assertEquals(original, DockTheme.read(app))
            tap(root, "Apply")
            assertEquals(DockStyle.SOLID, DockTheme.read(app).style)
            assertEquals(0f, DockTheme.read(app).corner)
            assertEquals(DockTheme.presets().getValue("Afterglow").accent, AppearanceTheme.accent(app))
        } finally {
            host.pause().stop().destroy()
            settle()
            original.apply(app)
        }
    }

    @Test @Config(qualifiers = "w320dp-h700dp-mdpi")
    fun largeTypeCanSwitchModesAndKeepABoundedPreview() {
        RuntimeEnvironment.setFontScale(1.3f)
        val host = Robolectric.buildActivity(AppearanceActivity::class.java).setup()
        try {
            val root = host.get().window.decorView
            settle()
            tap(root, "Dock")
            // Draw the newly mounted preview before interacting with its controls in Robolectric.
            capture(root, "compact-dock")
            tap(root, "Preview cache")
            capture(root, "compact")
            assertTrue(action(root, "Pause").boundsInWindow.width >= 46f)
            assertTrue(action(root, "Stop").boundsInWindow.right <= root.width)
            assertTrue(action(root, "Preview undo").boundsInWindow.width >= 46f)
        } finally {
            host.pause().stop().destroy()
            settle()
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    private fun semantics(root: View): SemanticsNode {
        fun owner(view: View): SemanticsOwner? {
            view.javaClass.methods.firstOrNull { it.name == "getSemanticsOwner" && it.parameterCount == 0 }
                ?.let { return it.invoke(view) as? SemanticsOwner }
            if (view is ViewGroup) for (i in 0 until view.childCount) owner(view.getChildAt(i))?.let { return it }
            return null
        }
        return requireNotNull(owner(root)).rootSemanticsNode
    }

    private fun find(node: SemanticsNode, predicate: (SemanticsNode) -> Boolean): SemanticsNode? =
        if (predicate(node)) node else node.children.firstNotNullOfOrNull { find(it, predicate) }

    private fun presets(root: View) = requireNotNull(find(semantics(root)) {
        it.config.getOrNull(SemanticsProperties.TestTag) == "theme-rail"
    })

    private fun action(root: View, label: String): SemanticsNode =
        requireNotNull(find(semantics(root)) { node ->
            node.config.getOrNull(SemanticsActions.OnClick)?.action != null &&
                (label in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label })
        }) { "Missing action $label" }

    private fun tap(root: View, label: String) {
        assertTrue(action(root, label).config[SemanticsActions.OnClick].action!!.invoke())
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        settle()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
    private fun capture(root: View, name: String) {
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val out = File("build/reports/visual-tests/dock-$name.png")
        out.parentFile!!.mkdirs()
        out.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }
}
