package com.webapp.crazyshit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun AppearanceFont.family(): FontFamily? =
    if (resource == 0) null else FontFamily(Font(resource))

@Composable
internal fun appearanceTypography(
    appFont: AppearanceFont,
    headingFont: AppearanceFont = AppearanceFont.MATCH_LAYOUT,
): Typography = remember(appFont, headingFont) {
    val default = Typography()
    val body = appFont.family()
    val heading = headingFont.family()
    if (body == null && heading == null) default else default.copy(
        displayLarge = default.displayLarge.copy(fontFamily = heading ?: FontFamily.Default),
        displayMedium = default.displayMedium.copy(fontFamily = heading ?: FontFamily.Default),
        displaySmall = default.displaySmall.copy(fontFamily = heading ?: FontFamily.Default),
        headlineLarge = default.headlineLarge.copy(fontFamily = heading ?: FontFamily.Default),
        headlineMedium = default.headlineMedium.copy(fontFamily = heading ?: FontFamily.Default),
        headlineSmall = default.headlineSmall.copy(fontFamily = heading ?: FontFamily.Default),
        titleLarge = default.titleLarge.copy(fontFamily = heading ?: FontFamily.Default),
        titleMedium = default.titleMedium.copy(fontFamily = heading ?: FontFamily.Default),
        titleSmall = default.titleSmall.copy(fontFamily = heading ?: FontFamily.Default),
        bodyLarge = default.bodyLarge.copy(fontFamily = body ?: FontFamily.Default),
        bodyMedium = default.bodyMedium.copy(fontFamily = body ?: FontFamily.Default),
        bodySmall = default.bodySmall.copy(fontFamily = body ?: FontFamily.Default),
        labelLarge = default.labelLarge.copy(fontFamily = body ?: FontFamily.Default),
        labelMedium = default.labelMedium.copy(fontFamily = body ?: FontFamily.Default),
        labelSmall = default.labelSmall.copy(fontFamily = body ?: FontFamily.Default),
    )
}

@Composable
internal fun AppearanceFontPicker(
    heading: Boolean,
    selected: AppearanceFont,
    close: () -> Unit,
    choose: (AppearanceFont) -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (heading) "Heading font" else "App font") },
        text = {
            LazyColumn(Modifier.heightIn(max = 410.dp).selectableGroup()) {
                items(AppearanceFont.values().asList(), key = { it.name }) { font ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .selectable(selected == font, role = Role.RadioButton) { choose(font) }
                            .padding(vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == font, onClick = null)
                        Column(Modifier.weight(1f)) {
                            Text(font.label, style = MaterialTheme.typography.labelMedium)
                            Text(
                                if (heading) "Night drive" else "Pick up where you left off.",
                                fontFamily = font.family() ?: FontFamily.Default,
                                fontSize = if (heading) 27.sp else 18.sp,
                                lineHeight = if (heading) 34.sp else 23.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
