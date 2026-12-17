package com.webapp.crazyshit

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.semantics.*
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

    @Test fun previewActionsAreLocalAndOnlyApplyChangesTheRealDock() {
        val app = RuntimeEnvironment.getApplication()
        val original = DockTheme.read(app)
        val host = Robolectric.buildActivity(AppearanceActivity::class.java).setup()
        try {
            val root = host.get().window.decorView
            settle()
            capture(root, "themes")
            tap(root, "Pause")
            capture(root, "paused")
            tap(root, "Play")
            tap(root, "Afterglow")
            tap(root, "Dock")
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
            assertEquals(original, DockTheme.read(app))
            tap(root, "Apply")
            assertEquals(DockStyle.SOLID, DockTheme.read(app).style)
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
            tap(root, "Preview cache")
            tap(root, "Motion")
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

    private fun action(root: View, label: String): SemanticsNode {
        fun owner(view: View): SemanticsOwner? {
            view.javaClass.methods.firstOrNull { it.name == "getSemanticsOwner" && it.parameterCount == 0 }
                ?.let { return it.invoke(view) as? SemanticsOwner }
            if (view is ViewGroup) for (i in 0 until view.childCount) owner(view.getChildAt(i))?.let { return it }
            return null
        }
        fun find(node: SemanticsNode): SemanticsNode? {
            if (node.config.getOrNull(SemanticsActions.OnClick)?.action != null &&
                (label in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() ||
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label })) return node
            return node.children.firstNotNullOfOrNull(::find)
        }
        return requireNotNull(find(requireNotNull(owner(root)).rootSemanticsNode)) { "Missing action $label" }
    }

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
