package com.webapp.crazyshit

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt

internal fun appearanceColorScheme(accent: Int): ColorScheme {
    val roles = AppearanceTheme.roles(accent)
    return darkColorScheme(
        primary = Color(accent), onPrimary = Color(AppearanceTheme.onAccent(accent)),
        primaryContainer = Color(roles.selection(accent)), onPrimaryContainer = Color(roles.primary()),
        background = Color.Black, onBackground = Color(roles.primary()),
        surface = Color(roles.surface()), onSurface = Color(roles.primary()),
        surfaceContainer = Color(roles.floating()), surfaceContainerHigh = Color(roles.raised()),
        surfaceTint = Color.Transparent, onSurfaceVariant = Color(roles.secondary()),
        outline = Color(roles.muted()), outlineVariant = Color(roles.outline()),
    )
}

internal val HueWheel = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
internal fun hex(argb: Int) = String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)

/** Preserve the raw picker position while showing the readable accent the app will use. */
@Composable
internal fun AccentDialog(initial: Int, dismiss: () -> Unit, choose: (Int) -> Unit) {
    var hsv by rememberSaveable { mutableStateOf(FloatArray(3).also { AndroidColor.colorToHSV(initial, it) }) }
    var input by rememberSaveable { mutableStateOf(hex(initial).drop(1)) }
    fun update(h: Float, s: Float, v: Float) {
        hsv = floatArrayOf(h, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
        input = hex(AndroidColor.HSVToColor(hsv)).drop(1)
    }
    val complete = input.length == 6
    val raw = AndroidColor.HSVToColor(hsv)
    val color = DockTheme.safeAccent(raw)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Custom color") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val hue = Color.hsv(hsv[0], 1f, 1f)
                Canvas(
                    Modifier.fillMaxWidth().height(142.dp).clip(RoundedCornerShape(14.dp))
                        .background(Brush.horizontalGradient(listOf(Color.White, hue)))
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                        .semantics {
                            contentDescription = "Saturation and brightness"
                            stateDescription = "${(hsv[1] * 100).roundToInt()}% saturation, ${(hsv[2] * 100).roundToInt()}% brightness"
                            customActions = listOf(
                                CustomAccessibilityAction("Increase saturation") { update(hsv[0], hsv[1] + .05f, hsv[2]); true },
                                CustomAccessibilityAction("Decrease saturation") { update(hsv[0], hsv[1] - .05f, hsv[2]); true },
                                CustomAccessibilityAction("Brighter") { update(hsv[0], hsv[1], hsv[2] + .05f); true },
                                CustomAccessibilityAction("Darker") { update(hsv[0], hsv[1], hsv[2] - .05f); true },
                            )
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                fun select(p: Offset) = update(hsv[0], p.x / size.width, 1f - p.y / size.height)
                                select(down.position)
                                down.consume()
                                while (true) {
                                    val point = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (!point.pressed) break
                                    select(point.position)
                                    point.consume()
                                }
                            }
                        }
                ) {
                    val r = 9.dp.toPx()
                    val xy = Offset((hsv[1] * size.width).coerceIn(r, size.width - r),
                        ((1f - hsv[2]) * size.height).coerceIn(r, size.height - r))
                    drawCircle(Color.Black, r, xy)
                    drawCircle(Color.White, r - 2.dp.toPx(), xy, style = Stroke(3.dp.toPx()))
                    drawCircle(Color(raw), r - 4.dp.toPx(), xy)
                }
                Box(contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 5.dp).height(14.dp)
                        .background(Brush.horizontalGradient(HueWheel), CircleShape))
                    Slider(value = hsv[0], valueRange = 0f..360f, onValueChange = { update(it, hsv[1], hsv[2]) },
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.Transparent,
                            inactiveTrackColor = Color.Transparent),
                        modifier = Modifier.semantics { contentDescription = "Hue" })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutlinedTextField(
                        value = input, onValueChange = { text ->
                            val value = text.trim().removePrefix("#").uppercase(Locale.ROOT)
                            if (value.length <= 6 && value.all { it in '0'..'9' || it in 'A'..'F' }) {
                                input = value
                                if (value.length == 6) hsv = FloatArray(3).also {
                                    AndroidColor.colorToHSV(AndroidColor.parseColor("#$value"), it)
                                }
                            }
                        },
                        singleLine = true, label = { Text("Hex color") }, prefix = { Text("#") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.size(48.dp).background(Color(color), RoundedCornerShape(14.dp)))
                }
                if (complete && raw != color) Text("Lightened to ${hex(color)} for readability.",
                    fontSize = 13.sp, color = Color(color))
            }
        },
        confirmButton = { TextButton(onClick = { choose(color) }, enabled = complete) { Text("Use color") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
