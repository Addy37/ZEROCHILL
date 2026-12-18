package com.webapp.crazyshit

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
            Column(Modifier.fillMaxSize().clip(RoundedCornerShape(11.dp)).background(Color.Black)
                .padding(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PreviewCover(theme.accent, PreviewScreen.SHOWS, Modifier.weight(1f).fillMaxWidth()
                    .clip(browsePreviewShape(style))) {
                    Text("Shows", Modifier.align(Alignment.BottomStart).padding(7.dp),
                        fontFamily = FontFamily.Default, color = Color.White, fontSize = 14.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                }
                SampleDock(theme, PreviewScreen.SHOWS, compact = true)
            }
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
                    .padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
                    Text(choice.label, Modifier.background(
                        if (selected) Color(roles.selection(theme.accent)) else Color.Transparent,
                        RoundedCornerShape(9.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
                        color = if (selected) accent else Color(roles.secondary()),
                        fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        val textRoom = ((LocalDensity.current.fontScale - 1f).coerceIn(0f, 1f) * 45).dp
        Box(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
            SampleScreen(theme, style, screen, Modifier.fillMaxWidth().height(181.dp + textRoom),
                liked = reacted, onReaction = { reacted = it }, saved = saved, onSave = { saved = it },
                brandedTitles = brandedTitles,
                headingFont = headingFont, appFont = appFont)
        }
    }
}

/** Offline samples of the real destinations and their current draft styling. */
@Composable
private fun SampleScreen(
    theme: DockTheme,
    style: InterfaceStyle,
    screen: PreviewScreen,
    modifier: Modifier,
    liked: Boolean,
    onReaction: (Boolean) -> Unit,
    saved: Boolean,
    onSave: (Boolean) -> Unit,
    brandedTitles: Boolean,
    headingFont: AppearanceFont,
    appFont: AppearanceFont,
) {
    val roles = AppearanceTheme.roles(theme.accent)
    val accent = Color(theme.accent)
    val heading = headingFont.family() ?: FontFamily.Default
    val body = appFont.family() ?: FontFamily.Default
    val card = browsePreviewShape(style)
    Column(modifier.clip(RoundedCornerShape(13.dp)).background(Color.Black).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(screen.icon), null, Modifier.size(15.dp), tint = accent)
            Text(screen.label, Modifier.weight(1f).padding(start = 6.dp), fontFamily = heading,
                color = Color(roles.primary()), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Icon(painterResource(R.drawable.ic_nav_search), null, Modifier.size(13.dp),
                tint = Color(roles.secondary()))
            Spacer(Modifier.width(8.dp))
            Icon(painterResource(R.drawable.ic_more_overflow), null, Modifier.size(13.dp),
                tint = Color(roles.secondary()))
        }
        when (screen) {
            PreviewScreen.SHITTOK -> PreviewCover(theme.accent, screen,
                Modifier.weight(1f).fillMaxWidth().clip(card)) {
                Text("Chaos", Modifier.align(Alignment.BottomStart).padding(9.dp),
                    fontFamily = heading, fontWeight = FontWeight.Bold,
                    color = Color.White, fontSize = 17.sp, maxLines = 1)
                Row(Modifier.align(Alignment.CenterEnd)) {
                    PreviewRailAction(ShitTokRailIcon.HEART, theme.accent, liked,
                        if (liked) "Unlike preview" else "Like preview", onReaction)
                    PreviewRailAction(ShitTokRailIcon.WATCH_LATER, theme.accent, saved,
                        if (saved) "Remove from Watch Later" else "Save to Watch Later", onSave)
                }
            }
            PreviewScreen.SHOWS, PreviewScreen.ONLYFAP -> {
                val shows = screen == PreviewScreen.SHOWS
                PreviewCover(theme.accent, screen, Modifier.weight(1f).fillMaxWidth().clip(card)) {
                    Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(.62f).padding(horizontal = 10.dp),
                        horizontalAlignment = if (style == InterfaceStyle.ZEROCHILL)
                            Alignment.CenterHorizontally else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (shows && brandedTitles && ShowsPosterImage.usesTitleArtwork(
                                style, brandedTitles, LocalDensity.current.fontScale)) {
                            Image(painterResource(R.drawable.show_cs_gallery_dumps_wide), "Gallery Dumps",
                                Modifier.height(26.dp).widthIn(max = 148.dp).fillMaxWidth(),
                                alignment = if (style == InterfaceStyle.ZEROCHILL) Alignment.Center else Alignment.CenterStart,
                                contentScale = ContentScale.Fit)
                        } else {
                            Text(if (shows) "Gallery Dumps" else "Featured Creators",
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontFamily = heading, fontWeight = FontWeight.Bold,
                                color = if (brandedTitles) Color(ShowsWordmark.titleInk(theme.accent)) else Color.White,
                                fontSize = if (style == InterfaceStyle.MATERIAL_3) 17.sp else 19.sp)
                        }
                        Row(Modifier.background(accent, RoundedCornerShape(if (style == InterfaceStyle.CLASSIC)
                            5.dp else 14.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val ink = Color(AppearanceTheme.onAccent(theme.accent))
                            Icon(painterResource(if (shows) R.drawable.ic_player_play else R.drawable.ic_more_account),
                                null, Modifier.size(10.dp), tint = ink)
                            Text(if (shows) "View show" else "View gallery", Modifier.padding(start = 4.dp),
                                fontFamily = body, fontWeight = FontWeight.SemiBold, fontSize = 10.sp,
                                color = ink, maxLines = 1)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 22.dp).padding(horizontal = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val shelf = if (shows) "This Week" else "Discover"
                    if ((style == InterfaceStyle.ZEROCHILL || brandedTitles) &&
                        LocalDensity.current.fontScale <= 1.3f) {
                        val filter = remember(theme.accent, brandedTitles) {
                            if (brandedTitles) ColorFilter.colorMatrix(ColorMatrix(
                                ShowsWordmark.titleMatrix(theme.accent))) else null
                        }
                        Image(painterResource(if (shows) R.drawable.show_weekly_wide else R.drawable.onlyfap_shelf_discover),
                            shelf, Modifier.width(90.dp).height(20.dp), contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart, colorFilter = filter)
                        Spacer(Modifier.weight(1f))
                    } else {
                        Text(shelf, Modifier.weight(1f), fontFamily = heading, fontSize = 13.sp,
                            fontWeight = FontWeight.Bold, color = Color(roles.primary()))
                    }
                    Text("View all", fontFamily = body, fontSize = 11.sp, color = accent)
                }
            }
            PreviewScreen.LIBRARY -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Watch Later" to R.drawable.ic_shittok_rail_bookmark,
                        "Favorites" to R.drawable.ic_action_heart_filled).forEach { (name, icon) ->
                        Row(Modifier.weight(1f).clip(card).background(Color(roles.raised()))
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(icon), null, Modifier.size(13.dp), tint = accent)
                            Text(name, Modifier.padding(start = 5.dp), fontFamily = body,
                                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = Color(roles.primary()))
                        }
                    }
                }
                Text("Continue Watching", fontFamily = heading, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold, color = Color(roles.primary()), maxLines = 1)
                Row(Modifier.weight(1f).fillMaxWidth().clip(card).background(Color(roles.raised())),
                    verticalAlignment = Alignment.CenterVertically) {
                    PreviewMascot(theme.accent, PreviewScreen.LIBRARY, Modifier.fillMaxHeight().width(63.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Shows", fontFamily = heading, color = Color(roles.primary()),
                            fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Box(Modifier.fillMaxWidth().height(3.dp).background(Color(roles.outline()), CircleShape)) {
                            Box(Modifier.fillMaxWidth(.44f).fillMaxHeight().background(accent, CircleShape))
                        }
                    }
                    Icon(painterResource(R.drawable.ic_player_play), null,
                        Modifier.padding(end = 4.dp).size(13.dp), tint = accent)
                    Text("Resume", Modifier.padding(end = 8.dp), fontFamily = body,
                        color = Color(roles.primary()), fontSize = 11.sp, maxLines = 1)
                }
            }
        }
        SampleDock(theme, screen, compact = false)
    }
}

private fun browsePreviewShape(style: InterfaceStyle) = RoundedCornerShape(when (style) {
    InterfaceStyle.MATERIAL_3 -> 14.dp
    InterfaceStyle.CLASSIC -> 5.dp
    InterfaceStyle.ZEROCHILL -> 9.dp
})

@Composable
private fun PreviewCover(
    accent: Int,
    screen: PreviewScreen,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val roles = AppearanceTheme.roles(accent)
    val backdrop = Brush.horizontalGradient(listOf(Color(0xff0a0b0e), Color(roles.raised())))
    Box(modifier.background(backdrop)) {
        PreviewMascot(accent, screen, Modifier.align(Alignment.CenterEnd)
            .fillMaxWidth(.46f).fillMaxHeight())
        content()
    }
}

@Composable
private fun PreviewMascot(accent: Int, screen: PreviewScreen, modifier: Modifier) {
    val context = LocalContext.current
    val artwork = remember(context, accent) { WizardMascotArt(context, accent) }
    val pose = when (screen) {
        PreviewScreen.SHITTOK -> WizardMascotArt.SWIPE
        PreviewScreen.SHOWS -> WizardMascotArt.POPCORN
        PreviewScreen.ONLYFAP -> WizardMascotArt.GALLERY
        PreviewScreen.LIBRARY -> WizardMascotArt.STACK
    }
    Canvas(modifier) {
        if (size.minDimension <= 0f) return@Canvas
        val reach = size.minDimension * .66f
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(accent).copy(alpha = .26f), Color.Transparent), center, reach,
            ),
            radius = reach,
        )
        val span = size.minDimension * 1.1f
        drawIntoCanvas { canvas ->
            artwork.draw(canvas.nativeCanvas, center.x - span / 2, center.y - span / 2,
                span, pose, 0f)
        }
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
