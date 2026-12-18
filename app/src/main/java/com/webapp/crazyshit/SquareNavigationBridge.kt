package com.webapp.crazyshit

import android.app.Activity
import android.app.Application
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.selected
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.webapp.crazyshit.glass.*
import com.webapp.crazyshit.glass.backdrop.Backdrop
import com.webapp.crazyshit.glass.backdrop.backdrops.emptyBackdrop
import kotlin.math.roundToInt

/** Only the navbar is Compose. Existing Activity, pager, menus and data remain Views. */
internal class SquareNavigationBridge(private val nav: ZeroChillBottomNavigationView) {
    private val activity: Activity = generateSequence(nav.context) {
        (it as? android.content.ContextWrapper)?.baseContext
    }.filterIsInstance<Activity>().first()
    private var page by mutableStateOf<Backdrop>(emptyBackdrop())
    private val position = mutableFloatStateOf(0f)
    private val pagerInMotion = mutableStateOf(false)
    private val committedIndex = mutableIntStateOf(0)
    private val collapse = mutableFloatStateOf(0f)
    private val unread = mutableStateOf(false)
    private var caching by mutableStateOf(false)
    private var download by mutableStateOf(DockChrome())
    private val callbacks = DockCallbacks(
        select = nav::selectSquareTab, dragStart = nav::startSquareDrag, drag = nav::dragSquareBy,
        dragEnd = nav::endSquareDrag, dispatch = nav::dispatchDockAction,
        cycle = nav::cycle, controls = nav::openControls,
    )
    private val appearanceRevision = mutableIntStateOf(0)
    private val appearancePrefs = AppearanceTheme.prefs(activity)
    private val appearanceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == AppearanceTheme.KEY_MODE || key == AppearanceTheme.KEY_ACCENT ||
            key == AppearanceTheme.KEY_MENU_TINT || key?.startsWith("appearance_glass_") == true ||
            key?.startsWith("appearance_dock_") == true || key == "immersive_motion_enabled" || key == "haptics_enabled") {
            appearanceRevision.intValue++
        }
    }
    private var owner: NavOwner? = null
    private var view: ComposeView? = null

    fun attach() {
        if (view != null) return
        appearancePrefs.registerOnSharedPreferenceChangeListener(appearanceListener)
        val lifecycle = NavOwner(activity)
        owner = lifecycle
        // WindowRecomposer is installed on the Activity content root, above ComposeView.
        // The legacy Activity has no AndroidX owners, so expose the same local owner
        // there as well. No Activity superclass or Back behavior changes.
        activity.window.decorView.setViewTreeLifecycleOwner(lifecycle)
        activity.window.decorView.setViewTreeSavedStateRegistryOwner(lifecycle)
        view = ComposeView(activity).also { compose ->
            compose.setViewTreeLifecycleOwner(lifecycle)
            compose.setViewTreeSavedStateRegistryOwner(lifecycle)
            compose.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            compose.clipChildren = false
            compose.clipToPadding = false
            compose.setContent {
                appearanceRevision.intValue
                val selected = Color(AppearanceTheme.accent(activity))
                val scheme = darkColorScheme(
                    primary = selected,
                    surface = Color(AppearanceTheme.surface(activity)),
                    onSurface = Color(AppearanceTheme.primaryText(activity)),
                )
                val font = AppearanceFont.read(activity, AppearanceFont.KEY_APP)
                MaterialTheme(colorScheme = scheme, typography = appearanceTypography(font)) { Navigation() }
            }
            nav.addView(compose, FrameLayout.LayoutParams(-1, -1))
        }
    }

    fun update(backdrop: ViewPageBackdrop?, pagerPosition: Float, moving: Boolean, folded: Float, hasUnread: Boolean, cacheIndicator: Boolean) {
        page = backdrop ?: emptyBackdrop()
        position.floatValue = pagerPosition
        pagerInMotion.value = moving
        if (!moving && kotlin.math.abs(pagerPosition - pagerPosition.roundToInt()) < .001f) {
            committedIndex.intValue = pagerPosition.roundToInt().coerceIn(0, 3)
        }
        collapse.floatValue = folded
        unread.value = hasUnread
        caching = cacheIndicator
    }
    fun updateDownload(item: DockItem?, complete: Boolean, heightPx: Int, targetPx: Int, kind: String, multiple: Boolean) {
        download = DockChrome(item, complete, heightPx, targetPx, kind, multiple)
    }
    fun dispatchInsets() { view?.setPadding(0, 0, 0, 0) }
    fun detach() {
        appearancePrefs.unregisterOnSharedPreferenceChangeListener(appearanceListener)
        view?.let { it.disposeComposition(); nav.removeView(it) }
        view = null
        owner?.close()
        owner = null
    }

    @Composable private fun Navigation() {
        val theme = remember(appearanceRevision.intValue) { DockTheme.read(activity) }
        val optics = remember(theme) { navigationGlassConfig(activity, theme) }
        DockSurface(theme, optics, download, callbacks, page, committedIndex.intValue,
            collapse.floatValue, unread.value, caching, remember { { position.floatValue } },
            remember { { pagerInMotion.value } })
    }

    companion object {
        const val SELECTED_ARGB = 0xFF0892D0.toInt()
        const val INACTIVE_ARGB = 0xFFB8C0CC.toInt()
        val SelectedInk = Color(SELECTED_ARGB)
        val InactiveInk = Color(INACTIVE_ARGB)
        val Labels = arrayOf("Shows", "ShitTok", "OnlyFap", "Library")
        val Icons = intArrayOf(R.drawable.ic_nav_series, R.drawable.ic_nav_chaos,
            R.drawable.ic_nav_onlyfap, R.drawable.ic_more_library)
    }
}

/** A navbar-local lifecycle for the existing android.app.Activity host. */
internal class NavOwner(private val activity: Activity) : SavedStateRegistryOwner,
    Application.ActivityLifecycleCallbacks {
    override val lifecycle = LifecycleRegistry(this)
    private val state = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry get() = state.savedStateRegistry
    init {
        state.performAttach()
        state.performRestore(null)
        lifecycle.currentState = Lifecycle.State.RESUMED
        activity.application.registerActivityLifecycleCallbacks(this)
    }
    override fun onActivityStarted(a: Activity) { if (a === activity) lifecycle.currentState = Lifecycle.State.STARTED }
    override fun onActivityResumed(a: Activity) { if (a === activity) lifecycle.currentState = Lifecycle.State.RESUMED }
    override fun onActivityPaused(a: Activity) { if (a === activity) lifecycle.currentState = Lifecycle.State.STARTED }
    override fun onActivityStopped(a: Activity) { if (a === activity) lifecycle.currentState = Lifecycle.State.CREATED }
    override fun onActivityDestroyed(a: Activity) { if (a === activity) close() }
    override fun onActivityCreated(a: Activity, saved: Bundle?) {}
    override fun onActivitySaveInstanceState(a: Activity, out: Bundle) {}
    fun close() {
        activity.application.unregisterActivityLifecycleCallbacks(this)
        lifecycle.currentState = Lifecycle.State.DESTROYED
    }
}

/** One material definition for the navigation shell and pinned primary header. */
/**
 * Intensity boosts the optical refraction and rim, not the dark coating.
 * Midpoint keeps OG's approved clear material, while 100% is more reflective.
 */
internal fun navigationGlassConfig(activity: Activity, theme: DockTheme = DockTheme.read(activity)): GlassEffectConfig {
    val configuredGlass = dockGlassConfig(theme)
    return if (BuildConfig.DEBUG && activity.intent.getBooleanExtra("probe_no_lens", false))
        configuredGlass.copy(lensHeight = 0f, lensAmount = 0f, centerMagnification = 1f)
    else configuredGlass
}

internal fun dockGlassConfig(theme: DockTheme): GlassEffectConfig {
    val intensity = theme.strength
    val scale = (intensity * 2f).coerceIn(0f, 2f)
    val extra = ((intensity - .5f) * 2f).coerceIn(0f, 1f)
    val clearGlass = GlassEffectConfig(
        blurRadius = .7f * scale.coerceAtMost(1.4f),
        surfaceOpacity = if (scale == 0f) .10f else .16f - extra * .07f,
        lensHeight = (.44f * scale).coerceAtMost(.65f),
        lensAmount = (.60f * scale).coerceAtMost(.90f),
        centerMagnification = 1f + .025f * scale + .015f * extra,
        vibrancy = 1.2f + .3f * extra,
        highlightOpacity = .55f + .25f * extra,
        style = if (scale == 0f) GlassStyle.TRANSPARENT else GlassStyle.LIQUID,
    )
    return if (!theme.advanced) clearGlass else {
        val profile = theme.preset
        val optical = theme.refraction / 48f
        val transparency = theme.transparency
        clearGlass.copy(
            blurRadius = (theme.blur * scale).coerceAtMost(12f),
            lensHeight = (optical * scale).coerceAtMost(.65f),
            lensAmount = (optical * 1.20f * scale).coerceAtMost(.9f),
            surfaceOpacity = (.07f + (1f - transparency) * .4f).coerceIn(.06f, .45f),
            vibrancy = theme.vibrancy,
            highlightOpacity = .55f * (theme.edge / .7f).coerceIn(0f, 1.6f),
            chromaticAberration = theme.splitting &&
                android.os.Build.VERSION.SDK_INT >= 33,
            style = when (profile) {
                AppearanceTheme.GlassPreset.OFF, AppearanceTheme.GlassPreset.FAST -> GlassStyle.TRANSPARENT
                else -> GlassStyle.LIQUID
            },
        )
    }
}

/** One rim strength for navbar and floating headers. */
internal fun glassRimAlpha(activity: Activity): Float {
    val original = .30f + ((AppearanceTheme.glassIntensity(activity) - .5f) * .40f).coerceIn(-.20f, .20f)
    return if (!AppearanceTheme.hasAdvancedGlass(activity)) original
        else original * (AppearanceTheme.glassEdge(activity) / .7f).coerceIn(0f, 1.5f)
}
