package com.webapp.crazyshit

import android.app.Activity
import android.app.Application
import android.content.SharedPreferences
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.webapp.crazyshit.glass.backdrop.backdrops.layerBackdrop
import com.webapp.crazyshit.glass.backdrop.backdrops.rememberLayerBackdrop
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
    private data class DownloadChrome(
        val item: DockItem? = null, val complete: Boolean = false,
        val heightPx: Int = 0, val targetPx: Int = 0
    )
    private var download by mutableStateOf(DownloadChrome())
    private val appearanceRevision = mutableIntStateOf(0)
    private val appearancePrefs = AppearanceTheme.prefs(activity)
    private val appearanceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == AppearanceTheme.KEY_MODE || key == AppearanceTheme.KEY_ACCENT ||
            key == AppearanceTheme.KEY_MENU_TINT || key?.startsWith("appearance_glass_") == true) {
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
                MaterialTheme(colorScheme = scheme) { Navigation() }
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
    fun updateDownload(item: DockItem?, complete: Boolean, heightPx: Int, targetPx: Int) {
        download = DownloadChrome(item, complete, heightPx, targetPx)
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
        val selectedIndex = remember { { committedIndex.intValue } }
        // A shared clock keeps the base and glass replica in sync. Start only on
        // a newly committed destination; never replay on draw, drag or initial composition.
        val iconProgress = remember { Animatable(1f) }
        var previousIndex by remember { mutableIntStateOf(committedIndex.intValue) }
        var animatedIndex by remember { mutableIntStateOf(-1) }
        val destination = committedIndex.intValue
        val navigating = pagerInMotion.value
        LaunchedEffect(destination, navigating) {
            iconProgress.snapTo(1f)
            animatedIndex = -1
            if (!navigating && previousIndex != destination) {
                previousIndex = destination
                if (ZeroChillMotion.animationsEnabled(activity) && nav.alpha > .01f) {
                    animatedIndex = destination
                    iconProgress.snapTo(0f)
                    iconProgress.animateTo(1f, tween(NavbarIconMotion.duration(destination), easing = LinearEasing))
                    animatedIndex = -1
                }
            }
        }
        val externalPosition = remember { { position.floatValue } }
        val moving = remember { { pagerInMotion.value } }
        val shell = rememberLayerBackdrop()
        val config = remember(appearanceRevision.intValue) { navigationGlassConfig(activity) }
        val selectedInk = Color(AppearanceTheme.accent(activity))
        val inactiveInk = Color(AppearanceTheme.secondaryText(activity))
        val height = (61f - 11f * collapse.floatValue).dp
        val chrome = download
        val extra = with(LocalDensity.current) { chrome.heightPx.toDp() }
        val expanded = chrome.heightPx > 0
        val shape = if (expanded) RoundedCornerShape(height / 2) else RoundedCornerShape(50)
        val completionGlow by animateFloatAsState(
            targetValue = if (expanded && chrome.complete) 1f else 0f,
            animationSpec = tween(if (ZeroChillMotion.animationsEnabled(activity)) 190 else 0),
            label = "downloadCompletionGlow")
        val film = Color.White.copy(alpha = .04f)
        CompositionLocalProvider(
            LocalAppBackdrop provides page,
            LocalGlassEffectConfig provides config,
            LocalLiquidBottomTabsSurfaceBackdrop provides shell,
        ) {
            Box(Modifier.fillMaxSize()) {
                // Square's GeometricFloatingTabBar captures the actual shell before its
                // selector siblings. Keep that ordering, without its player/search slots.
                Box(Modifier.fillMaxSize().layerBackdrop(shell)
                    .background(film, shape).clip(shape)
                    .liquidGlass(config, shape, highlightAlpha = glassRimAlpha(activity))
                    .then(if (expanded && completionGlow > 0f)
                        Modifier.background(selectedInk.copy(alpha = .15f * completionGlow), shape)
                            .border(1.dp, selectedInk.copy(alpha = .75f * completionGlow), shape)
                    else Modifier))
                if (expanded && chrome.item != null) {
                    ActivityHeader(chrome, selectedInk, extra, Modifier.fillMaxWidth().height(extra)
                        .clipToBounds())
                }
                LiquidBottomTabs(
                    selectedTabIndex = selectedIndex,
                    onTabSelected = nav::selectSquareTab,
                    backdrop = page,
                    tabsCount = 4,
                    accentColor = selectedInk,
                    containerColor = film,
                    indicatorColor = Color.Black.copy(alpha = .10f),
                    height = height,
                    lensDepth = 24.dp,
                    drawContainer = false,
                    pagerPosition = externalPosition,
                    isNavigationDragging = moving,
                    onNavigationDragStart = nav::startSquareDrag,
                    onNavigationDragBy = nav::dragSquareBy,
                    onNavigationDragEnd = nav::endSquareDrag,
                    modifier = Modifier.fillMaxWidth().padding(top = extra),
                ) {
                    val replica = LocalLiquidBottomTabsReplica.current
                    for (index in 0..3) {
                        val ink = if (replica || selectedIndex() == index) selectedInk else inactiveInk
                        LiquidBottomTab(
                            onClick = { nav.selectSquareTab(index) },
                            modifier = Modifier.semantics { selected = selectedIndex() == index },
                        ) {
                            Box {
                                val artwork = remember { NavbarIconMotion() }
                                if (animatedIndex == index) {
                                    Canvas(Modifier.size(26.dp).semantics { contentDescription = Labels[index] }) {
                                        drawIntoCanvas { canvas ->
                                            artwork.draw(canvas.nativeCanvas, index, iconProgress.value,
                                                ink.toArgb(), size.width, size.height)
                                        }
                                    }
                                } else {
                                    Icon(painterResource(Icons[index]), Labels[index], tint = ink,
                                        modifier = Modifier.size(26.dp))
                                }
                                if (index == 3 && caching) Box(Modifier.align(Alignment.TopStart)
                                    .size(5.dp).background(selectedInk.copy(alpha = .72f), RoundedCornerShape(50))
                                    .semantics { contentDescription = "Smart Cache active" })
                                if (index == 3 && unread.value) Box(Modifier.align(Alignment.TopEnd)
                                    .size(5.dp).background(selectedInk, RoundedCornerShape(50)))
                            }
                            // Preserve ZEROCHILL's four-icon collapse instead of Square's
                            // player/search fold. Expanded typography follows Square.
                            val labelFraction = (1f - collapse.floatValue * 1.45f).coerceIn(0f, 1f)
                            if (labelFraction > 0f) Text(Labels[index], color = ink,
                                fontSize = 9.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold,
                                style = LocalTextStyle.current.copy(platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                maxLines = 1,
                                modifier = Modifier.height((11f * labelFraction).dp)
                                    .graphicsLayer { alpha = labelFraction })
                        }
                    }
                }
            }
        }
    }
    @Composable private fun ActivityHeader(chrome: DownloadChrome, accent: Color,
                                           visibleHeight: androidx.compose.ui.unit.Dp, modifier: Modifier) {
        val density = LocalDensity.current
        val item = chrome.item ?: return
        val target = with(density) { chrome.targetPx.coerceAtLeast(chrome.heightPx).toDp() }
        val fraction = if (chrome.targetPx > 0)
            (chrome.heightPx.toFloat() / chrome.targetPx).coerceIn(0f, 1f) else 1f
        Box(modifier) {
            Column(Modifier.fillMaxWidth().requiredHeight(target)
                .align(Alignment.BottomCenter).graphicsLayer { alpha = fraction }) {
                Row(Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (chrome.complete) Arrangement.Center else Arrangement.Start) {
                    if (chrome.complete) {
                        Canvas(Modifier.size(18.dp)) {
                            val stroke = 2.dp.toPx()
                            drawLine(accent, androidx.compose.ui.geometry.Offset(size.width * .18f, size.height * .52f),
                                androidx.compose.ui.geometry.Offset(size.width * .42f, size.height * .75f),
                                strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                            drawLine(accent, androidx.compose.ui.geometry.Offset(size.width * .42f, size.height * .75f),
                                androidx.compose.ui.geometry.Offset(size.width * .85f, size.height * .25f),
                                strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    val enabled = fraction >= .98f && visibleHeight >= 44.dp
                    val open = item.expand
                    Row(Modifier.weight(1f, fill = !chrome.complete).fillMaxHeight()
                        .then(if (open == null) Modifier else Modifier.clickable(enabled = enabled,
                            role = Role.Button, onClickLabel = "Expand") { nav.dispatchDockAction(item, open) }),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (!item.thumbnailUrl.isNullOrBlank()) key(item.thumbnailUrl) {
                            androidx.compose.ui.viewinterop.AndroidView(
                                modifier = Modifier.size(34.dp).clip(RoundedCornerShape(7.dp)),
                                factory = { context ->
                                    android.widget.ImageView(context).also { image ->
                                        com.bumptech.glide.Glide.with(image).load(item.thumbnailUrl)
                                            .centerCrop().placeholder(android.R.drawable.ic_media_play).into(image)
                                    }
                                }, onRelease = { image -> com.bumptech.glide.Glide.with(image.context.applicationContext).clear(image) })
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(item.title, color = if (chrome.complete) accent else MaterialTheme.colorScheme.onSurface,
                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    DockAction(item, item.action, item.click, enabled, accent)
                    DockAction(item, item.second, item.secondary, enabled, accent)
                }
                if (item.percent >= 0) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .height(2.dp).background(accent.copy(alpha = .16f), RoundedCornerShape(1.dp))) {
                    Box(Modifier.fillMaxWidth(
                        item.percent.coerceIn(0, 100) / 100f).fillMaxHeight()
                        .background(accent, RoundedCornerShape(1.dp)))
                }
            }
        }
    }

    @Composable private fun DockAction(item: DockItem, label: String?, action: Runnable?,
                                       enabled: Boolean, accent: Color) {
        if (label == null) return
        Box(Modifier.heightIn(min = 44.dp).widthIn(min = 48.dp, max = 98.dp)
            .clickable(enabled = enabled && action != null, role = Role.Button) {
                nav.dispatchDockAction(item, action)
            }.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
            Text(label, color = accent.copy(alpha = if (action == null) .55f else 1f),
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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
internal fun navigationGlassConfig(activity: Activity): GlassEffectConfig {
    val intensity = AppearanceTheme.glassIntensity(activity)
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
    val configuredGlass = if (!AppearanceTheme.hasAdvancedGlass(activity)) clearGlass else {
        val profile = AppearanceTheme.glassPreset(activity)
        val optical = AppearanceTheme.glassRefraction(activity) / 48f
        val transparency = AppearanceTheme.glassTransparency(activity)
        clearGlass.copy(
            blurRadius = (AppearanceTheme.glassBlur(activity) * scale).coerceAtMost(12f),
            lensHeight = (optical * scale).coerceAtMost(.65f),
            lensAmount = (optical * 1.20f * scale).coerceAtMost(.9f),
            surfaceOpacity = (.07f + (1f - transparency) * .4f).coerceIn(.06f, .45f),
            vibrancy = AppearanceTheme.glassVibrancy(activity),
            highlightOpacity = .55f * (AppearanceTheme.glassEdge(activity) / .7f).coerceIn(0f, 1.6f),
            chromaticAberration = AppearanceTheme.glassColorSplitting(activity) &&
                android.os.Build.VERSION.SDK_INT >= 33,
            style = when (profile) {
                AppearanceTheme.GlassPreset.OFF, AppearanceTheme.GlassPreset.FAST -> GlassStyle.TRANSPARENT
                else -> GlassStyle.LIQUID
            },
        )
    }
    return if (BuildConfig.DEBUG && activity.intent.getBooleanExtra("probe_no_lens", false))
        configuredGlass.copy(lensHeight = 0f, lensAmount = 0f, centerMagnification = 1f)
    else configuredGlass
}

/** One rim strength for navbar and floating headers. */
internal fun glassRimAlpha(activity: Activity): Float {
    val original = .30f + ((AppearanceTheme.glassIntensity(activity) - .5f) * .40f).coerceIn(-.20f, .20f)
    return if (!AppearanceTheme.hasAdvancedGlass(activity)) original
        else original * (AppearanceTheme.glassEdge(activity) / .7f).coerceIn(0f, 1.5f)
}
