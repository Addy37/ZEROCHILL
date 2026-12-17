package com.webapp.crazyshit

import android.animation.ValueAnimator
import android.widget.ImageView
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import com.webapp.crazyshit.glass.shapes.ContinuousCapsule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.webapp.crazyshit.SquareNavigationBridge.Companion.Icons
import com.webapp.crazyshit.SquareNavigationBridge.Companion.Labels
import com.webapp.crazyshit.glass.*
import com.webapp.crazyshit.glass.backdrop.Backdrop
import com.webapp.crazyshit.glass.backdrop.backdrops.emptyBackdrop
import com.webapp.crazyshit.glass.backdrop.backdrops.layerBackdrop
import com.webapp.crazyshit.glass.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.roundToInt
import kotlin.math.sin

internal data class DockChrome(
    val item: DockItem? = null, val complete: Boolean = false,
    val heightPx: Int = 0, val targetPx: Int = 0, val kind: String = "idle",
    val multiple: Boolean = false
)

internal class DockCallbacks(
    val select: (Int) -> Unit,
    val dispatch: (DockItem, Runnable) -> Unit,
    val cycle: ((Int) -> Boolean)? = null,
    val controls: (() -> Unit)? = null,
    val dragStart: () -> Boolean = { false },
    val drag: (Float) -> Unit = {},
    val dragEnd: (Boolean) -> Unit = {},
)

internal fun activityRowHeight(fontScale: Float) = maxOf(64f, 38f * fontScale + 20f)

internal val DockTheme.movement: Float
    get() = if (motion && ValueAnimator.areAnimatorsEnabled()) animation else 0f

/** The production navbar and the Appearance sandbox share this whole surface. */
@Composable
internal fun DockSurface(
    theme: DockTheme, optics: GlassEffectConfig, chrome: DockChrome, actions: DockCallbacks,
    page: Backdrop, destination: Int, folded: Float, unread: Boolean, caching: Boolean,
    externalPosition: () -> Float, moving: () -> Boolean
) {
    val selected = rememberUpdatedState(destination)
    val selectedIndex = remember { { selected.value } }
    val motion = theme.movement
    val iconProgress = remember { Animatable(1f) }
    var previous by remember { mutableIntStateOf(destination) }
    var animatedIndex by remember { mutableIntStateOf(-1) }
    val navigating = moving()
    LaunchedEffect(destination, navigating, motion) {
        animatedIndex = -1
        if (!navigating && previous != destination) {
            previous = destination
            if (motion > 0f) {
                animatedIndex = destination
                iconProgress.snapTo(0f)
                val duration = (NavbarIconMotion.duration(destination) * (.65f + motion * .7f)).roundToInt()
                iconProgress.animateTo(1f, tween(duration, easing = LinearEasing))
                animatedIndex = -1
            }
        }
    }
    val shell = rememberLayerBackdrop()
    val selectedInk = Color(theme.accent)
    val roles = AppearanceTheme.roles(theme.accent)
    val inactiveInk = Color(roles.secondary())
    val height = (61f - 11f * folded).dp
    val extra = with(LocalDensity.current) { chrome.heightPx.toDp() }
    val shape = RoundedCornerShape(dockCorner(height, theme.corner))
    val indicator = dockIndicatorShape(height - 8.dp, theme.corner)
    val glass = theme.style == DockStyle.FLOATING || theme.style == DockStyle.NEON
    val neon = theme.style == DockStyle.NEON
    val film = when (theme.style) {
        DockStyle.OLED -> Color.Black
        DockStyle.SOLID -> Color(roles.raised())
        DockStyle.NEON -> Color(roles.surface()).copy(alpha = .65f)
        DockStyle.FLOATING -> Color.White.copy(alpha = .04f)
    }
    val rim = (.30f + (theme.strength - .5f) * .40f) *
        (if (theme.advanced) (theme.edge / .7f).coerceIn(0f, 1.5f) else 1f)
    val lit by animateFloatAsState(if (chrome.complete && chrome.item != null) 1f else 0f,
        tween(if (motion > 0f) 190 else 0), label = "transfer complete")
    val glow = theme.glow * (if (neon) 1f else .42f)
    val surface = if (glass) page else emptyBackdrop()
    val config = if (glass) optics else optics.copy(lensAmount = 0f, lensHeight = 0f)
    val edge = when (theme.style) {
        DockStyle.OLED -> Color.White.copy(alpha = .18f)
        DockStyle.SOLID -> Color.White.copy(alpha = .12f)
        DockStyle.NEON -> selectedInk.copy(alpha = .45f + glow * .50f)
        DockStyle.FLOATING -> Color.Transparent
    }
    CompositionLocalProvider(
        LocalAppBackdrop provides surface,
        LocalGlassEffectConfig provides config,
        LocalLiquidBottomTabsSurfaceBackdrop provides shell,
    ) {
        Box(Modifier.fillMaxSize()) {
            // Keep the shell capture below its selector and never sample the activity artwork itself.
            Box(Modifier.fillMaxSize().layerBackdrop(shell).clip(shape)
                .background(film)
                .then(if (glass) Modifier.liquidGlass(config, shape, highlightAlpha = rim) else Modifier)
                .then(if (glass) Modifier.background(Color.Black.copy(alpha =
                    if (neon) .54f else if (chrome.heightPx > 0) .34f else .12f)) else Modifier)
                .background(Brush.verticalGradient(listOf(
                    selectedInk.copy(alpha = .22f * glow + .14f * lit), Color.Transparent,
                    selectedInk.copy(alpha = glow * .09f))))
                .border(1.dp, lerp(edge, selectedInk.copy(alpha = .85f), lit), shape))
            if (chrome.heightPx > 0 && chrome.item != null) {
                ActivityHeader(chrome, actions, theme, extra)
            }
            LiquidBottomTabs(
                selectedTabIndex = selectedIndex,
                onTabSelected = actions.select,
                backdrop = surface,
                tabsCount = 4,
                accentColor = selectedInk,
                containerColor = film,
                indicatorColor = selectedInk.copy(alpha = .13f + glow * .13f),
                containerShape = shape,
                indicatorShape = indicator,
                motion = motion,
                height = height,
                lensDepth = 24.dp,
                drawContainer = false,
                pagerPosition = externalPosition,
                isNavigationDragging = moving,
                onNavigationDragStart = actions.dragStart,
                onNavigationDragBy = actions.drag,
                onNavigationDragEnd = actions.dragEnd,
                modifier = Modifier.fillMaxWidth().padding(top = extra),
            ) {
                val replica = LocalLiquidBottomTabsReplica.current
                for (index in 0..3) {
                    val ink = if (replica || selectedIndex() == index) selectedInk else inactiveInk
                    LiquidBottomTab(
                        onClick = { actions.select(index) },
                        shape = indicator,
                        modifier = Modifier.semantics {
                            this.selected = selectedIndex() == index
                            actions.controls?.let { controls -> onLongClick("Live Dock") { controls(); true } }
                        },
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
                            if (index == 3 && unread) Box(Modifier.align(Alignment.TopEnd)
                                .size(5.dp).background(selectedInk, RoundedCornerShape(50)))
                        }
                        // Preserve ZEROCHILL's four-icon collapse instead of Square's
                        // player/search fold. Expanded typography follows Square.
                        val labelFraction = (1f - folded * 1.45f).coerceIn(0f, 1f)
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

internal fun dockCorner(height: Dp, corner: Float): Dp = height * (corner.coerceIn(0f, 1f) / 2f)

internal fun dockIndicatorShape(height: Dp, corner: Float): Shape =
    if (corner >= 1f) ContinuousCapsule() else RoundedCornerShape(dockCorner(height, corner))

@Composable
private fun ActivityHeader(chrome: DockChrome, actions: DockCallbacks, theme: DockTheme, extra: Dp) {
    val item = chrome.item ?: return
    val target = with(LocalDensity.current) { maxOf(chrome.heightPx, chrome.targetPx).toDp() }
    val fraction = (chrome.heightPx / chrome.targetPx.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val accent = Color(theme.accent)
    val motion = theme.movement
    val reveal = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(chrome.kind) }
    // Animate the change of owner, never each progress update or an outgoing private title.
    LaunchedEffect(chrome.kind, motion) {
        if (previous != chrome.kind && motion > 0f) {
            previous = chrome.kind
            reveal.snapTo(0f)
            reveal.animateTo(1f, spring(.8f, 480f))
        } else reveal.snapTo(1f)
    }
    Box(Modifier.fillMaxWidth().height(extra).clipToBounds()) {
        Column(Modifier.fillMaxWidth().requiredHeight(target).align(Alignment.BottomCenter)
            .graphicsLayer {
                alpha = fraction * (.52f + .48f * reveal.value.coerceIn(0f, 1f))
                translationY = (1f - reveal.value) * 14.dp.toPx() * motion
            }.semantics {
                actions.controls?.let { open -> onLongClick("Live Dock") { open(); true } }
                if (chrome.multiple) actions.cycle?.let { cycle ->
                    customActions = listOf(
                        CustomAccessibilityAction("Next dock activity") { cycle(1) },
                        CustomAccessibilityAction("Previous dock activity") { cycle(-1) })
                }
            }) {
            val enabled = fraction >= .95f
            val release = chrome.kind == "update" || chrome.kind == "whats_new" || chrome.kind == "app_update"
            Row(Modifier.fillMaxWidth().weight(1f).padding(start = 12.dp, end = 7.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).fillMaxHeight()
                    .then(if (item.expand != null) Modifier.clickable(enabled, role = Role.Button) {
                        actions.dispatch(item, item.expand)
                    } else Modifier), verticalAlignment = Alignment.CenterVertically) {
                    val compactRelease = release && LocalDensity.current.fontScale > 1.2f
                    if (!compactRelease) {
                        DockBadge(chrome, accent, actions.controls == null)
                        Spacer(Modifier.width(9.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        if (chrome.kind == "player") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (item.playing) {
                                    Equalizer(accent, motion)
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(when {
                                    item.playing -> "PLAYING"
                                    item.action == "Pause" -> "LOADING"
                                    else -> "PAUSED"
                                }, color = accent, fontSize = 10.sp, letterSpacing = .65.sp,
                                    lineHeight = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                        val detail = if (release) item.title.substringAfter(" · ", "") else ""
                        val heading = if (release) item.title.substringBefore(" · ") else item.title
                        Text(heading, color = if (chrome.complete) accent else Color(0xfff5f7fa),
                            fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = if (chrome.kind == "player" || detail.isNotEmpty()) 1 else 2,
                            overflow = TextOverflow.Ellipsis)
                        if (detail.isNotEmpty()) {
                            Text(detail, color = accent, fontSize = 12.sp, lineHeight = 16.sp,
                                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                DockAction(item, item.action, item.click, enabled, accent, actions)
                DockAction(item, item.second, item.secondary, enabled, accent, actions)
            }
            DockProgress(chrome, accent, theme.glow, motion)
        }
    }
}

@Composable
private fun DockBadge(chrome: DockChrome, accent: Color, simulation: Boolean) {
    val poster = chrome.item?.thumbnailUrl
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
        .background(Brush.linearGradient(listOf(accent.copy(alpha = .29f), accent.copy(alpha = .09f)))),
        contentAlignment = Alignment.Center) {
        val icon = when {
            chrome.complete -> R.drawable.ic_save_sheet_check
            chrome.kind == "undo" -> R.drawable.ic_action_heart_filled
            chrome.kind == "player" -> R.drawable.ic_nav_series
            chrome.kind == "cache" -> R.drawable.ic_smart_cache_bolt
            chrome.kind == "whats_new" -> R.drawable.ic_release_spark
            chrome.kind == "update" -> R.drawable.ic_more_update
            chrome.kind == "message" -> R.drawable.ic_action_message
            else -> R.drawable.ic_action_download
        }
        Icon(painterResource(icon), null, tint = accent, modifier = Modifier.size(23.dp))
        if (simulation && chrome.kind == "player") {
            DockLandscape(accent, Modifier.fillMaxSize())
        } else if (!poster.isNullOrBlank()) key(poster) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    ImageView(context).also { image ->
                        Glide.with(image).load(poster).centerCrop().into(image)
                    }
                }, onRelease = { image -> Glide.with(image.context.applicationContext).clear(image) })
        }
    }
}

@Composable
private fun DockAction(item: DockItem, label: String?, action: Runnable?, enabled: Boolean,
                       accent: Color, actions: DockCallbacks) {
    if (label == null) return
    val icon = when (label) {
        "Play", "Resume" -> R.drawable.ic_player_play
        "Pause" -> R.drawable.ic_player_pause
        "Close", "Stop", "Cancel" -> R.drawable.ic_more_close
        else -> null
    }
    val primary = icon == R.drawable.ic_player_pause || icon == R.drawable.ic_player_play
    val install = item.readyToInstall
    val tap = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp, max = if (install) 134.dp else 94.dp)
        .clip(CircleShape).clickable(enabled && action != null, role = Role.Button) {
            if (action != null) actions.dispatch(item, action)
        }
    Box(tap, contentAlignment = Alignment.Center) {
        if (icon != null) {
            Box(Modifier.size(if (primary) 36.dp else 32.dp)
                .background(if (primary) accent else Color.White.copy(alpha = .09f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), label, tint = if (primary) Color.Black else Color.White,
                    modifier = Modifier.size(if (primary) 24.dp else 18.dp))
            }
        } else Text(label, color = if (install) Color.Black else accent.copy(alpha = if (action == null) .65f else 1f),
            modifier = Modifier.background(if (install) accent else accent.copy(alpha = .13f), CircleShape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DockProgress(chrome: DockChrome, accent: Color, glow: Float, motion: Float) {
    val percent = chrome.item?.percent ?: -1
    val level = key(chrome.kind) {
        animateFloatAsState(percent.coerceIn(0, 100) / 100f,
            tween(if (motion > 0f) 170 else 0), label = "progress")
    }
    Canvas(Modifier.fillMaxWidth().height(9.dp).padding(horizontal = 17.dp)) {
        val y = size.height * .52f
        val end = Offset(size.width, y)
        val start = Offset(0f, y)
        val known = percent >= 0
        val stroke = if (known) 2.dp.toPx() else 1.dp.toPx()
        drawLine(Color.White.copy(alpha = .13f), start, end, stroke, StrokeCap.Round)
        val distance = size.width * level.value
        if (known && distance > 0f) {
            val tip = Offset(distance, y)
            if (glow > 0f) {
                drawLine(accent.copy(alpha = .18f * glow), start, tip, 6.dp.toPx(), StrokeCap.Round)
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = glow * .7f),
                    Color.Transparent), tip, 13.dp.toPx()), 13.dp.toPx(), tip)
            }
            drawLine(accent, start, tip, stroke, StrokeCap.Round)
            drawCircle(lerp(accent, Color.White, .5f), 2.1.dp.toPx(), tip)
        }
        if (chrome.multiple) {
            val space = 6.dp.toPx()
            for (i in -1..1) {
                val center = Offset(size.width * .5f + i * space, y)
                drawCircle(Color(0xff11161e), 3.dp.toPx(), center)
                drawCircle(if (i == 0) accent else Color.LightGray, 1.6.dp.toPx(), center)
            }
        }
    }
}

/** A playback indicator. Animate only while Media3 reports isPlaying, without recording audio. */
@Composable
private fun Equalizer(accent: Color, motion: Float) {
    // Sample the animation at a modest cadence. Awaiting a composition frame also
    // suspends this loop while Appearance is in the background.
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(motion) {
        if (motion > 0f) {
            val period = (1440 - 620 * motion).toLong()
            while (true) {
                withFrameMillis { time -> phase.floatValue = (time % period) * 6.283185f / period }
                kotlinx.coroutines.delay(64L)
            }
        } else phase.floatValue = 0f
    }
    Canvas(Modifier.size(15.dp, 11.dp)) {
        for (i in 0..3) {
            val x = size.width * (i + .5f) / 4f
            val h = size.height * (.26f + .16f * sin(phase.floatValue * (i % 2 + 1) + i * 2.3f))
            drawLine(accent, Offset(x, size.height / 2 - h), Offset(x, size.height / 2 + h),
                2.dp.toPx(), StrokeCap.Round)
        }
    }
}
