package com.webapp.crazyshit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.function.Consumer

/**
 * Compose visual shell for Settings. The existing Java SettingsActivity owns
 * every action, account flow, notification preference and backup callback.
 */
object SettingsComposeScreen {
    private val Black = Color(0xFF000000)
    private val Surface: Color @Composable get() = MaterialTheme.colorScheme.surface
    private val Raised: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh
    private val Stroke: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
    private val Ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
    private val Secondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    private val Muted: Color @Composable get() = MaterialTheme.colorScheme.outline

    /** Java-facing model, intentionally independent of Android Views. */
    class Section @JvmOverloads constructor(
        val title: String,
        val summary: String = "",
        val icon: Int = R.drawable.ic_more_settings,
        val featured: Boolean = false,
        val directAction: Runnable? = null,
    ) {
        val items = mutableStateListOf<Item>()
        private var nextGroup = ""

        fun group(label: String) { nextGroup = label }

        fun addAction(title: String, subtitle: String, trailing: String, action: Runnable): Item {
            val row = Item(title, subtitle, trailing, null, action, null, nextGroup)
            items.add(row)
            return row
        }

        fun addSwitch(title: String, subtitle: String, checked: Boolean, onChange: Consumer<Boolean>): Item {
            val row = Item(title, subtitle, "", checked, null, onChange, nextGroup)
            items.add(row)
            return row
        }
    }

    class Item @JvmOverloads constructor(
        val title: String,
        subtitle: String,
        val trailing: String,
        initialChecked: Boolean?,
        val action: Runnable?,
        val onChange: Consumer<Boolean>?,
        val group: String = "",
    ) {
        var subtitle by mutableStateOf(subtitle)
        var checked by mutableStateOf(initialChecked)

        fun toggle(value: Boolean) {
            if (checked == value) return
            checked = value
            onChange?.accept(value)
        }
    }

    class Navigation(initialPage: String) {
        var page by mutableStateOf(SettingsComposeScreen.normalizePage(initialPage))
            private set
        var query by mutableStateOf("")
        var target by mutableStateOf("")
            private set

        fun open(section: String, item: String = "") {
            page = SettingsComposeScreen.normalizePage(section)
            target = item
            query = ""
        }

        fun back(): Boolean {
            if (page.isNotEmpty()) { open(""); return true }
            if (query.isNotEmpty()) { query = ""; return true }
            return false
        }
    }

    // Old saved pages and intent extras still resolve after category consolidation.
    @JvmStatic
    fun normalizePage(page: String): String = when (page) {
        "App updates", "Advanced" -> "App & system"
        "Help & guides" -> "Help & support"
        "About ZEROCHILL" -> "About"
        else -> page
    }

    /** Both search and the hub render this exact set; no duplicate destination list. */
    @JvmStatic
    fun visibleSections(sections: List<Section>): List<Section> =
        sections.filter { it.items.isNotEmpty() }

    @JvmStatic
    fun columnsFor(widthDp: Int, fontScale: Float): Int =
        if (widthDp < 360 || fontScale >= 1.3f) 1 else 2

    @JvmStatic
    fun mount(activity: SettingsActivity, sections: List<Section>, navigation: Navigation) {
        val view = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { SettingsPage(activity, sections, navigation) }
        }
        activity.setContentView(view)
    }

    @Composable
    private fun SettingsPage(activity: SettingsActivity, sections: List<Section>, navigation: Navigation) {
        val active = AppearanceTheme.accent(activity)
        val motion = ZeroChillMotion.animationsEnabled(activity)
        val accent by animateColorAsState(
            Color(active), tween(if (motion) 220 else 0), label = "settings accent"
        )
        val scheme = remember(active) { appearanceColorScheme(active) }
        val appFont = AppearanceFont.read(activity, AppearanceFont.KEY_APP)
        val headingFont = AppearanceFont.read(activity, AppearanceFont.KEY_HEADING)
        MaterialTheme(colorScheme = scheme.copy(primary = accent),
            typography = appearanceTypography(appFont, headingFont)) {
            val available = visibleSections(sections)
            val current = available.firstOrNull { it.title == navigation.page }
            val focus = LocalFocusManager.current
            // Keep the home scroll state alive while visiting a subsection.
            val hubScroll = rememberScrollState()
            if (current != null) {
                key(current.title, navigation.target) {
                    val groups = groupedItems(current, navigation.target)
                    val motion = ZeroChillMotion.animationsEnabled(activity)
                    val entrance = rememberSubmenuEntrance(motion, groups.values.sumOf { it.size })
                    OneHandedPage(current.title, current.summary, current.icon, accent,
                        onBack = activity::navigateBack) {
                        if (current.title == "Notifications") Text(
                            "Device alerts and account-synced preferences are separate controls.",
                            color = Secondary, fontSize = 13.sp, lineHeight = 18.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                        groups.forEach { (label, items) ->
                            val motionIndex = groups.entries.takeWhile { it.key != label }.sumOf { it.value.size }
                            val destructive = label == "Clear local data"
                            if (label.isNotBlank()) Text(label,
                                color = if (destructive) Color(0xFFFF9C9C) else accent,
                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 12.dp, bottom = 7.dp, top = 4.dp))
                            Column(Modifier.fillMaxWidth().libraryPanel(if (destructive) Color(0xFFFF9C9C) else accent)) {
                                items.forEachIndexed { index, item ->
                                    SettingRow(item, accent, destructive, Modifier.submenuEntrance(entrance, motionIndex + index, motion))
                                    if (index != items.lastIndex) SettingsDivider()
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                        if (current.title == "About") {
                            Column(Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Row {
                                    Text("ZERO", color = Ink, fontFamily = FontFamily.Default, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                    Text("CHILL", color = accent, fontFamily = FontFamily.Default, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(BuildConfig.VERSION_NAME, color = Muted, fontSize = 13.sp)
                                Text("NO LIMITS. ALL CONTENT.", color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().background(Black)
                        .padding(WindowInsets.safeDrawing.asPaddingValues())
                        .padding(horizontal = 16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))
                                .clickable { activity.navigateBack() }
                                .semantics { contentDescription = "Back" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ic_player_back), null,
                                tint = Ink, modifier = Modifier.size(24.dp))
                        }
                        Text("Settings", color = Ink, fontFamily = MaterialTheme.typography.titleLarge.fontFamily,
                            fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }
                    key(navigation.target) {
                        val fade = remember { Animatable(1f) }
                        LaunchedEffect(navigation.target) {
                            if (ZeroChillMotion.animationsEnabled(activity)) {
                                fade.snapTo(.76f)
                                fade.animateTo(1f, tween(260))
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f).fillMaxWidth()
                                .verticalScroll(hubScroll).alpha(fade.value).padding(bottom = 16.dp),
                        ) {
                            OutlinedTextField(
                                    value = navigation.query,
                                    onValueChange = { navigation.query = it },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    placeholder = { Text("Search settings", color = Muted) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ic_nav_search), null,
                                        tint = accent, modifier = Modifier.size(20.dp)) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(16.dp),
                                )
                                val query = navigation.query.trim()
                                if (query.isEmpty()) {
                                    SettingsHub(available, accent, ZeroChillMotion.animationsEnabled(activity)) { section ->
                                        val direct = section.directAction
                                        if (direct != null) direct.run() else navigation.open(section.title)
                                    }
                                    Column(Modifier.fillMaxWidth().padding(top = 22.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally) {
                                        Row {
                                            Text("ZERO", color = Ink, fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                            Text("CHILL", color = accent, fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                        }
                                        Text(BuildConfig.VERSION_NAME, color = Muted, fontSize = 11.sp)
                                    }
                                } else {
                                    val matches = available.flatMap { section ->
                                        section.items.filter { matchesSetting(section.title, it, query) }
                                            .map { section to it }
                                    }
                                    if (matches.isEmpty()) Text("No matching settings", color = Muted,
                                        modifier = Modifier.padding(16.dp))
                                    matches.forEach { (section, item) ->
                                        HubRow(item.title, section.title, section.icon, accent) {
                                            focus.clearFocus()
                                            if (section.directAction != null) item.action?.run()
                                            else navigation.open(section.title, item.title)
                                        }
                                        SettingsDivider()
                                    }
                                }
                        }
                    }
                }
            }
        }
    }

    /** Grouping changes presentation only; a search target is promoted, never filtered out. */
    @JvmStatic
    fun groupedItems(section: Section, target: String): Map<String, List<Item>> {
        val ordered = if (target.isBlank()) section.items.toList()
            else section.items.sortedBy { it.title != target }
        return ordered.groupBy { it.group }
    }

    @JvmStatic
    fun headerHeightDp(availableHeightDp: Int): Int =
        if (availableHeightDp < 420) 80 else (availableHeightDp * .30f).toInt().coerceIn(120, 260)

    @Composable
    internal fun OneHandedPage(title: String, summary: String, icon: Int, accent: Color,
                              onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
        val scroll = rememberScrollState()
        val density = LocalDensity.current
        BoxWithConstraints(Modifier.fillMaxSize().background(Black)
            .padding(WindowInsets.safeDrawing.asPaddingValues())
            .padding(horizontal = 16.dp)) {
            val bodyHeight = (maxHeight - 56.dp).coerceAtLeast(0.dp)
            val headerHeight = headerHeightDp(bodyHeight.value.toInt()).dp
            val compact = bodyHeight < 420.dp
            val collapseThreshold = with(density) { (headerHeight * .65f).toPx() }
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onBack)
                        .semantics { contentDescription = "Back" },
                        contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_player_back), null,
                            tint = Ink, modifier = Modifier.size(24.dp))
                    }
                    // Always reserve title space to avoid moving controls when the bar collapses.
                    val showTitle = compact || scroll.value >= collapseThreshold
                    Box(Modifier.weight(1f)) {
                        Text(title, color = Ink, fontFamily = MaterialTheme.typography.titleLarge.fontFamily, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.alpha(if (showTitle) 1f else 0f)
                                .then(if (showTitle) Modifier else Modifier.clearAndSetSemantics {}))
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)) {
                    if (!compact) {
                        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).heightIn(min = headerHeight)
                            .libraryPanel(accent, true)
                            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 18.dp),
                            verticalArrangement = Arrangement.Bottom) {
                            Box(Modifier.size(44.dp).clip(RoundedCornerShape(15.dp))
                                .background(accent.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
                                Icon(painterResource(icon), null, tint = accent, modifier = Modifier.size(24.dp))
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(title, color = Ink, fontFamily = MaterialTheme.typography.titleLarge.fontFamily, fontSize = 32.sp, fontWeight = FontWeight.Bold,
                                lineHeight = 37.sp)
                            Spacer(Modifier.height(5.dp))
                            Text(summary, color = Secondary, fontSize = 14.sp, lineHeight = 19.sp)
                        }
                    } else {
                        Text(summary, color = Secondary, fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                    }
                    Column(Modifier.fillMaxWidth().heightIn(min = bodyHeight)
                        .padding(bottom = 20.dp), content = content)
                }
            }
        }
    }

    @JvmStatic
    fun matchesSetting(section: String, item: Item, query: String): Boolean {
        fun normalize(value: String) = value.replace("’", "").replace("'", "")
        val haystack = normalize(listOf(section, item.title, item.subtitle, item.trailing).joinToString(" "))
        return normalize(query).trim().split(Regex("\\s+")).all { haystack.contains(it, ignoreCase = true) }
    }


    @Composable
    private fun SettingsHub(sections: List<Section>, accent: Color, motion: Boolean, open: (Section) -> Unit) {
        val columns = columnsFor(LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale)
        val featured = sections.filter { it.featured }
        val rows = sections.filterNot { it.featured }.chunked(columns)
        val entrance = rememberSubmenuEntrance(motion, featured.size + rows.size)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            featured.forEachIndexed { index, section ->
                Box(Modifier.fillMaxWidth().submenuEntrance(entrance, index, motion).libraryPanel(accent, true).padding(horizontal = 5.dp)) {
                    HubRow("Your profile", section.summary, section.icon, accent) { open(section) }
                }
            }
            rows.forEachIndexed { index, row ->
                val reveal = Modifier.submenuEntrance(entrance, featured.size + index, motion)
                if (columns == 1) {
                    CategoryCard(row.first(), accent, Modifier.fillMaxWidth().then(reveal)) { open(row.first()) }
                } else {
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min).then(reveal),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        row.forEach { section ->
                            CategoryCard(section, accent, Modifier.weight(1f).fillMaxHeight()) { open(section) }
                        }
                        if (row.size < columns) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    @Composable
    private fun Modifier.libraryPanel(accent: Color, featured: Boolean = false): Modifier {
        val shape = RoundedCornerShape(if (featured) 20.dp else 16.dp)
        return clip(shape).background(Surface)
            .background(Brush.linearGradient(listOf(
                accent.copy(alpha = if (featured) .22f else .085f),
                Color.Transparent, Black.copy(alpha = .3f))))
            .border(1.dp, accent.copy(alpha = if (featured) .26f else .095f), shape)
    }

    @Composable
    private fun CategoryCard(section: Section, accent: Color, modifier: Modifier, open: () -> Unit) {
        Column(
            modifier = modifier.heightIn(min = 130.dp).libraryPanel(accent)
                .clickable(onClick = open).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(Black.copy(alpha = .50f)),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(section.icon), null, tint = accent, modifier = Modifier.size(22.dp))
                }
                Icon(painterResource(R.drawable.ic_more_chevron), null, tint = Muted, modifier = Modifier.size(17.dp))
            }
            Text(section.title, color = Ink, fontFamily = MaterialTheme.typography.titleMedium.fontFamily, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
            Text(section.summary, color = Secondary, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }

    @Composable
    private fun SettingsDivider() {
        HorizontalDivider(color = Stroke.copy(alpha = .55f), thickness = .6.dp,
            modifier = Modifier.padding(horizontal = 12.dp))
    }

    @Composable
    private fun HubRow(title: String, summary: String, icon: Int, accent: Color, action: () -> Unit) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = action)
                .padding(horizontal = 8.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = .10f)),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, tint = accent, modifier = Modifier.size(23.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(summary, color = Secondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Icon(painterResource(R.drawable.ic_more_chevron), null, tint = accent, modifier = Modifier.size(18.dp))
        }
    }

    @Composable
    private fun SettingRow(item: Item, accent: Color, destructive: Boolean = false, modifier: Modifier = Modifier) {
        val isToggle = item.onChange != null
        val clickModifier = if (isToggle) {
            Modifier.clickable { item.toggle(item.checked != true) }
        } else {
            Modifier.clickable { item.action?.run() }
        }

        Row(
            modifier = modifier.fillMaxWidth().heightIn(min = 64.dp).then(clickModifier)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    item.title,
                    color = if (destructive) Color(0xFFFF9C9C) else Ink,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
                if (item.subtitle.isNotBlank()) {
                    Text(
                        item.subtitle,
                        color = Secondary, fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
                if (item.trailing.isNotBlank()) Text(item.trailing, color = accent,
                    fontSize = 13.sp, lineHeight = 18.sp)
            }
            if (isToggle) {
                Switch(
                    checked = item.checked == true,
                    onCheckedChange = item::toggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Black, checkedTrackColor = accent,
                        uncheckedTrackColor = Raised, uncheckedThumbColor = Secondary,
                    ),
                )
            } else {
                Icon(painterResource(R.drawable.ic_more_chevron), null, tint = Muted, modifier = Modifier.size(18.dp))
            }
        }
    }
}
