package com.webapp.crazyshit

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.webapp.crazyshit.glass.liquidGlass
import com.webapp.crazyshit.glass.backdrop.backdrops.layerBackdrop
import com.webapp.crazyshit.glass.backdrop.backdrops.rememberLayerBackdrop

private enum class Scene(val kind: String, val label: String, val icon: Int) {
    TABS("tabs", "Navigation", R.drawable.ic_more_view_style),
    PLAYER("player", "Mini player", R.drawable.ic_player_play),
    DOWNLOAD("download", "Download", R.drawable.ic_action_download),
    CACHE("cache", "Smart Cache", R.drawable.ic_smart_cache_bolt),
    MESSAGE("message", "Message", R.drawable.ic_action_message),
    UNDO("undo", "Undo", R.drawable.ic_action_heart_filled),
    MENU("menu", "Menu", R.drawable.ic_nav_more)
}

/** Controlled examples only. All actions target the draft, never the real dock or providers. */
@Composable
internal fun DockStudioPreview(theme: DockTheme, modifier: Modifier = Modifier) {
    var scene by rememberSaveable { mutableStateOf(Scene.PLAYER) }
    var playing by rememberSaveable { mutableStateOf(true) }
    var preparing by rememberSaveable { mutableStateOf(true) }
    val tab = remember { mutableIntStateOf(0) }
    val accent = Color(theme.accent)
    val view = LocalView.current
    val feedback = rememberUpdatedState(theme.haptics)
    val tap = remember(view) { {
        if (feedback.value) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        Unit
    } }
    val actions = remember(tap) {
        DockCallbacks(select = { tab.intValue = it; tap() },
            dispatch = { _, action -> action.run(); tap() })
    }
    val item = remember(scene, playing, preparing) {
        val finish = Runnable { scene = Scene.TABS }
        when (scene) {
            Scene.TABS, Scene.MENU -> null
            Scene.PLAYER -> DockItem("Midnight drive", 47, if (playing) "Pause" else "Play",
                { playing = !playing }, "Close", finish, null, { playing = !playing }, playing)
            Scene.DOWNLOAD -> DockItem("68%  Downloading…", 68, "Cancel", finish, null, null, null, null)
            Scene.CACHE -> DockItem(if (preparing) "Smart Cache · 24 of 80" else "Smart Cache · Paused",
                30, if (preparing) "Pause" else "Resume", { preparing = !preparing }, "Stop", finish, null, null)
            Scene.MESSAGE -> DockItem("New message", -1, "Reply", finish, null, null, null, null)
            Scene.UNDO -> DockItem("Saved to Favorites", -1, "Undo", finish, null, null, null, null)
        }
    }
    val background = rememberLayerBackdrop()
    val roles = AppearanceTheme.roles(theme.accent)
    val optics = remember(theme) { dockGlassConfig(theme) }
    val full = activityRowHeight(LocalDensity.current.fontScale).dp
    val extra by animateDpAsState(if (item != null) full else 0.dp,
        tween(if (theme.movement == 0f) 0 else (130 + theme.movement * 120).toInt()), label = "dock height")
    val chrome = with(LocalDensity.current) {
        DockChrome(item, false, extra.roundToPx(), full.roundToPx(), scene.kind)
    }
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(Color(roles.surface()))) {
        Box(Modifier.fillMaxWidth().height(106.dp + full)) {
            DockLandscape(accent, Modifier.fillMaxSize().layerBackdrop(background))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(accent, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text("Live preview", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(scene.label, color = Color.White, fontSize = 12.sp, maxLines = 1)
            }
            if (scene == Scene.MENU) {
                val shape = RoundedCornerShape(15.dp)
                val rim = Color(roles.outline())
                Row(Modifier.align(Alignment.TopCenter).padding(top = 36.dp).clip(shape)
                    .liquidGlass(optics, shape, ownBackdrop = background)
                    .background(Color(roles.surface()).copy(alpha = .68f + theme.tint * .16f))
                    .border(1.dp, rim, shape).padding(horizontal = 11.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_save_sheet_check), null, Modifier.size(15.dp), tint = accent)
                    Text("Selected action", fontSize = 12.sp, color = Color(roles.primary()), fontWeight = FontWeight.SemiBold)
                    Text("Unavailable", fontSize = 12.sp, color = Color(roles.muted()))
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 9.dp, vertical = 8.dp)
                .fillMaxWidth().height(61.dp + extra)) {
                DockSurface(theme, optics, chrome, actions,
                    background, tab.intValue, 0f, scene == Scene.MESSAGE, scene == Scene.CACHE,
                    remember { { tab.intValue.toFloat() } }, remember { { false } })
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
            val capacity = (maxWidth / 48.dp).toInt().coerceAtLeast(1)
            val perRow = if (capacity >= Scene.entries.size) Scene.entries.size
                else minOf(capacity, (Scene.entries.size + 1) / 2)
            val tabWidth = maxWidth / perRow
            Column {
                Scene.entries.chunked(perRow).forEach { modes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        modes.forEach { mode ->
                            val active = mode == scene
                            Box(Modifier.width(tabWidth).height(48.dp)
                                .semantics { contentDescription = "Preview " + mode.kind }
                                .selectable(active, role = Role.Tab) {
                                    scene = mode
                                    tap()
                                }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(39.dp, 33.dp).background(
                                    if (active) Color(roles.selection(theme.accent)) else Color.Transparent,
                                    RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                    Icon(painterResource(mode.icon), null, Modifier.size(21.dp),
                                        tint = if (active) accent else Color(roles.secondary()))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A locally drawn dusk skyline puts real detail behind the preview's blur and refraction. */
@Composable
internal fun DockLandscape(accent: Color, modifier: Modifier) {
    val roles = AppearanceTheme.roles(accent.toArgb())
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val night = lerp(Color.Black, Color(roles.surface()), .74f)
        val dusk = lerp(Color(roles.floating()), accent, .55f)
        val horizon = lerp(dusk, Color(roles.secondary()), .33f)
        drawRect(Brush.verticalGradient(0f to night, .45f to dusk, .66f to horizon, 1f to night))
        val sun = Offset(w * .71f, h * .44f)
        val light = lerp(accent, Color(roles.primary()), .66f)
        drawCircle(Brush.radialGradient(listOf(light, Color.Transparent), sun, h * .42f), h * .42f, sun)
        drawCircle(light, h * .157f, sun)
        for (i in 1..42) {
            val point = Offset(w * (i * 71 % 113) / 113f, h * (i * 19 % 37) / 100f)
            drawCircle(Color.White.copy(alpha = .25f + i % 4 * .14f), (.34f + i % 3 * .19f).dp.toPx(), point)
        }
        fun ridge(ink: Color, vararg peaks: Float) {
            val path = Path().apply {
                moveTo(0f, h)
                peaks.forEachIndexed { index, y -> lineTo(w * index / peaks.lastIndex, y * h) }
                lineTo(w, h)
                close()
            }
            drawPath(path, ink)
        }
        ridge(lerp(night, dusk, .65f), .35f,.34f,.44f,.26f,.31f,.4f,.36f,.48f,.58f,.46f,.41f,.5f,.42f)
        ridge(lerp(night, dusk, .36f), .37f,.47f,.4f,.55f,.5f,.6f,.66f,.62f,.54f,.51f,.39f,.43f,.31f)
        ridge(night, .6f,.49f,.56f,.67f,.63f,.78f,.72f,.67f,.62f,.54f,.59f,.45f)
    }
}
