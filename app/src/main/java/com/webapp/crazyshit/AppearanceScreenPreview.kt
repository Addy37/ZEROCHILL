package com.webapp.crazyshit

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class PreviewScreen(val label: String, @param:DrawableRes val icon: Int) {
    SHITTOK("ShitTok", R.drawable.ic_nav_chaos),
    SHOWS("Shows", R.drawable.ic_nav_series),
    ONLYFAP("OnlyFap", R.drawable.ic_nav_onlyfap),
    LIBRARY("Library", R.drawable.ic_more_library),
}

private val ThemeDescriptions = mapOf(
    "Zero" to "Signature cyan",
    "Midnight" to "Polished graphite",
    "Overdrive" to "Electric cyan",
    "Afterglow" to "Ultraviolet haze",
    "Lagoon" to "Deep teal",
    "Inferno" to "Ember red",
    "Toxic" to "Acid green",
    "Glacier" to "Frosted blue",
)

@Composable
internal fun ThemeCard(name: String, theme: DockTheme, style: InterfaceStyle, selected: Boolean, choose: () -> Unit) {
    val accent = Color(theme.accent)
    val roles = AppearanceTheme.roles(theme.accent)
    val shape = RoundedCornerShape(19.dp)
    val description = ThemeDescriptions.getValue(name)
    Column(Modifier.width(162.dp).clip(shape).background(Color(roles.surface()))
        .border(if (selected) 2.dp else 1.dp, if (selected) accent else Color(roles.outline()), shape)
        .selectable(selected, role = Role.RadioButton, onClick = choose)
        .semantics { contentDescription = name }
        .padding(9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(94.dp).clearAndSetSemantics {}) {
            SampleScreen(theme, style, PreviewScreen.SHOWS, Modifier.fillMaxSize(), compact = true)
            if (selected) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                .background(accent, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_save_sheet_check), null,
                    Modifier.size(15.dp), tint = Color(AppearanceTheme.onAccent(theme.accent)))
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp).clearAndSetSemantics {}) {
            Text(name, color = Color(roles.primary()), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(description, color = Color(roles.secondary()), fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}

@Composable
internal fun AppearanceScreenPreview(
    theme: DockTheme, style: InterfaceStyle, modifier: Modifier = Modifier, brandedTitles: Boolean = false,
    headingFont: AppearanceFont = AppearanceFont.MATCH_LAYOUT,
    appFont: AppearanceFont = AppearanceFont.MATCH_LAYOUT,
) {
    var screen by rememberSaveable { mutableStateOf(PreviewScreen.SHOWS) }
    var reacted by rememberSaveable { mutableStateOf(false) }
    var saved by rememberSaveable { mutableStateOf(false) }
    val roles = AppearanceTheme.roles(theme.accent)
    val accent = Color(theme.accent)
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.clip(shape).background(Color(roles.surface())).border(1.dp, Color(roles.outline()), shape)) {
        Text("Live preview", Modifier.padding(start = 14.dp, top = 11.dp),
            color = Color(roles.primary()), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
            .padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            PreviewScreen.entries.forEach { choice ->
                val selected = choice == screen
                Box(Modifier.heightIn(min = 48.dp).widthIn(min = 56.dp).clip(RoundedCornerShape(10.dp))
                    .selectable(selected, role = Role.Tab) { screen = choice }
                    .padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                    Text(choice.label, color = if (selected) accent else Color(roles.secondary()),
                        fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        Box(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
            SampleScreen(theme, style, screen, Modifier.fillMaxWidth().height(146.dp),
                liked = reacted, onReaction = { reacted = it }, saved = saved, onSave = { saved = it },
                brandedTitles = brandedTitles,
                headingFont = headingFont, appFont = appFont)
        }
    }
}

/** Offline samples share the production color and shape roles and use synthetic artwork. */
@Composable
private fun SampleScreen(
    theme: DockTheme,
    style: InterfaceStyle,
    screen: PreviewScreen,
    modifier: Modifier,
    compact: Boolean = false,
    liked: Boolean = false,
    onReaction: ((Boolean) -> Unit)? = null,
    saved: Boolean = false,
    onSave: ((Boolean) -> Unit)? = null,
    brandedTitles: Boolean = false,
    headingFont: AppearanceFont = AppearanceFont.MATCH_LAYOUT,
    appFont: AppearanceFont = AppearanceFont.MATCH_LAYOUT,
) {
    val roles = AppearanceTheme.roles(theme.accent)
    val accent = Color(theme.accent)
    val reaction = Color(AppearanceTheme.reaction(theme.accent))
    val isBrowse = screen == PreviewScreen.SHOWS || screen == PreviewScreen.ONLYFAP
    val radius = when {
        !isBrowse -> 10.dp
        style == InterfaceStyle.MATERIAL_3 -> 13.dp
        style == InterfaceStyle.CLASSIC -> 5.dp
        else -> 8.dp
    }
    val card = RoundedCornerShape(radius)
    val selected = Color(roles.selection(theme.accent))
    Column(modifier.clip(RoundedCornerShape(11.dp)).background(Color.Black)
        .padding(if (compact) 5.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!compact) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(screen.icon), null, Modifier.size(14.dp), tint = accent)
            Spacer(Modifier.width(5.dp))
            Text(screen.label, Modifier.weight(1f), fontFamily = headingFont.family() ?: FontFamily.Default, color = Color(roles.primary()), fontSize = 12.sp,
                fontWeight = FontWeight.Bold)
            Icon(painterResource(R.drawable.ic_more_view_style), null, Modifier.size(15.dp),
                tint = Color(roles.secondary()))
        }
        when (screen) {
            PreviewScreen.SHITTOK -> Box(Modifier.weight(1f).fillMaxWidth().clip(card)) {
                DockLandscape(accent, Modifier.fillMaxSize())
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = .75f)))))
                Text("Night drive", Modifier.align(Alignment.BottomStart).padding(7.dp),
                    fontFamily = headingFont.family() ?: FontFamily.Default, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 12.sp)
                if (onReaction != null && onSave != null) {
                    Row(Modifier.align(Alignment.CenterEnd)) {
                        PreviewRailAction(ShitTokRailIcon.HEART, theme.accent, liked,
                            if (liked) "Unlike preview" else "Like preview", onReaction)
                        PreviewRailAction(ShitTokRailIcon.WATCH_LATER, theme.accent, saved,
                            if (saved) "Remove from Watch Later" else "Save to Watch Later", onSave)
                    }
                }
            }
            PreviewScreen.SHOWS, PreviewScreen.ONLYFAP -> {
                Box(Modifier.weight(1f).fillMaxWidth().clip(card)) {
                    DockLandscape(accent, Modifier.fillMaxSize())
                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                        listOf(Color.Black.copy(alpha = .78f), Color.Transparent))))
                    Text(if (screen == PreviewScreen.SHOWS) "Night drive" else "Featured creators",
                        Modifier.align(if (style == InterfaceStyle.ZEROCHILL) Alignment.Center
                        else Alignment.CenterStart).padding(horizontal = 7.dp), maxLines = 1,
                        fontFamily = if (brandedTitles) FontFamily.Default else headingFont.family() ?: FontFamily.Default,
                        fontWeight = if (brandedTitles) FontWeight.Black else FontWeight.Bold,
                        fontStyle = if (brandedTitles && screen == PreviewScreen.ONLYFAP)
                            androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
                        color = if (brandedTitles) Color(ShowsWordmark.titleInk(theme.accent)) else Color.White,
                        fontSize = if (compact) 10.sp else if (brandedTitles) 17.sp else 14.sp)
                }
                if (brandedTitles) {
                    val filter = remember(theme.accent) {
                        ColorFilter.colorMatrix(ColorMatrix(ShowsWordmark.titleMatrix(theme.accent)))
                    }
                    Image(painterResource(if (screen == PreviewScreen.SHOWS) R.drawable.show_weekly_wide
                        else R.drawable.onlyfap_shelf_discover), null,
                        Modifier.width(104.dp).height(19.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        alignment = Alignment.CenterStart, colorFilter = filter)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(if (style == InterfaceStyle.CLASSIC) 2 else 3) { index ->
                        Box(Modifier.weight(1f).height(if (compact) 11.dp else 22.dp).clip(card)
                            .background(when (index) {
                                0 -> selected
                                1 -> Color(roles.raised())
                                else -> Color(roles.floating())
                            })) {
                            if (index == 0 && appFont != AppearanceFont.MATCH_LAYOUT) {
                                Text("Browse", Modifier.align(Alignment.CenterStart).padding(start = 6.dp),
                                    fontFamily = appFont.family() ?: FontFamily.Default, color = Color(roles.primary()), fontSize = 10.sp,
                                    maxLines = 1)
                            } else if (index == 0) Box(Modifier.align(Alignment.CenterStart).padding(start = 6.dp)
                                .width(if (compact) 10.dp else 21.dp).height(3.dp).background(accent, CircleShape))
                        }
                    }
                }
            }
            PreviewScreen.LIBRARY -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Favorites" to R.drawable.ic_action_heart_filled, "Downloads" to R.drawable.ic_action_download)
                    .forEachIndexed { index, (name, icon) ->
                        Row(Modifier.weight(1f).fillMaxWidth().clip(card)
                            .background(if (index == 0) selected else Color(roles.raised()))
                            .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(icon), null, Modifier.size(14.dp), tint = if (index == 0) reaction else accent)
                            Text(name, Modifier.padding(start = 7.dp), fontFamily = appFont.family() ?: FontFamily.Default, color = Color(roles.primary()), fontSize = 11.sp)
                        }
                    }
            }
        }
        SampleDock(theme, screen, compact)
    }
}

@Composable
private fun PreviewRailAction(icon: ShitTokRailIcon, accent: Int, selected: Boolean,
                              description: String, onChange: (Boolean) -> Unit) {
    androidx.compose.material3.IconToggleButton(checked = selected, onCheckedChange = onChange) {
        Icon(painterResource(icon.artwork(accent, selected)), description, Modifier.size(24.dp),
            tint = if (ShitTokRailIcon.usesMidnightArtwork(accent, selected)) Color.Unspecified
            else Color(icon.tint(accent, selected)))
    }
}

@Composable
private fun SampleDock(theme: DockTheme, screen: PreviewScreen, compact: Boolean) {
    val accent = Color(theme.accent)
    val roles = AppearanceTheme.roles(theme.accent)
    val height = if (compact) 16.dp else 22.dp
    val shape = RoundedCornerShape(dockCorner(height, theme.corner))
    val selectionShape = dockIndicatorShape(theme.corner)
    Row(Modifier.fillMaxWidth().height(height).clip(shape)
        .background(when (theme.style) {
            DockStyle.OLED -> Color.Black
            DockStyle.SOLID -> Color(roles.raised())
            DockStyle.NEON -> Color(roles.selection(theme.accent))
            DockStyle.FLOATING -> Color(roles.floating())
        }).border(1.dp, if (theme.style == DockStyle.NEON) accent.copy(alpha = .68f)
        else Color(roles.outline()), shape).padding(2.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        PreviewScreen.entries.forEach { tab ->
            val active = tab == screen
            Box(Modifier.weight(1f).fillMaxHeight().background(if (active) accent.copy(alpha = .19f)
                else Color.Transparent, selectionShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(tab.icon), null, Modifier.size(if (compact) 9.dp else 12.dp),
                    tint = if (active) accent else Color(roles.secondary()))
            }
        }
    }
}
