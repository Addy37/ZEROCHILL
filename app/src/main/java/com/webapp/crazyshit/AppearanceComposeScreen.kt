package com.webapp.crazyshit

import android.content.Context
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** One draft drives both the real dock preview and the editor. Only Apply changes active settings. */
object AppearanceComposeScreen {
    private val Black = Color.Black
    private val Surface = Color(0xFF101216)
    private val Raised = Color(0xFF1B2027)
    private val Stroke = Color(0xFF303841)
    private val Ink = Color(0xFFF5F7FA)
    private val Secondary = Color(0xFFB8C0CC)
    private val Muted = Color(0xFF929DAC)

    @JvmStatic
    fun mount(activity: AppearanceActivity) {
        val compose = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { CompositionLocalProvider(LocalContentColor provides Ink) { AppearancePage(activity) } }
        }
        activity.setContentView(compose)
    }

    @JvmStatic
    fun hapticsEnabled(context: Context): Boolean =
        AppearanceTheme.prefs(context).getBoolean("haptics_enabled", true)

    @JvmStatic
    fun setHapticsEnabled(context: Context, enabled: Boolean) {
        AppearanceTheme.prefs(context).edit().putBoolean("haptics_enabled", enabled).apply()
    }

    private enum class Page(val label: String) { THEMES("Themes"), DOCK("Dock"), GLASS("Glass"), MOTION("Motion") }
    private enum class Prompt { RESET, DISCARD, SAVE, COLOR }

    @Composable
    private fun AppearancePage(activity: AppearanceActivity) {
        var applied by remember { mutableStateOf(DockTheme.read(activity)) }
        var draft by rememberSaveable { mutableStateOf(applied) }
        var appliedStyle by remember { mutableStateOf(AppearanceTheme.interfaceStyle(activity)) }
        var draftStyle by rememberSaveable { mutableStateOf(appliedStyle) }
        var focusHaptics by rememberSaveable {
            mutableStateOf(activity.intent.getBooleanExtra(AppearanceActivity.EXTRA_FOCUS_HAPTICS, false))
        }
        var page by rememberSaveable { mutableStateOf(if (focusHaptics) Page.MOTION else Page.THEMES) }
        var prompt by rememberSaveable { mutableStateOf<Prompt?>(null) }
        var saved by remember { mutableStateOf(DockTheme.saved(activity)) }
        var deleting by rememberSaveable { mutableStateOf<String?>(null) }
        val view = LocalView.current
        val dirty = draft != applied || draftStyle != appliedStyle
        val accent = Color(draft.accent)
        fun tick() {
            if (draft.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        fun back() {
            if (dirty) prompt = Prompt.DISCARD else activity.finish()
        }
        if (dirty) DisposableEffect(activity) {
            val callback = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() { prompt = Prompt.DISCARD }
            }
            activity.onBackPressedDispatcher.addCallback(activity, callback)
            onDispose { callback.remove() }
        }
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = accent, onPrimary = Black, background = Black, onBackground = Ink,
                surface = Surface, onSurface = Ink, surfaceContainerHigh = Raised,
                onSurfaceVariant = Secondary, outline = Muted,
            ),
        ) {
            Column(Modifier.fillMaxSize().background(Black)
                .padding(WindowInsets.safeDrawing.asPaddingValues()).padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(min = 60.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::back) {
                        Icon(painterResource(R.drawable.ic_player_back), "Back")
                    }
                    Text("Appearance", fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).padding(end = 4.dp))
                    Button(
                        onClick = {
                            if (draft != applied) {
                                draft.apply(activity, draftStyle.takeIf { it != appliedStyle })
                                AppearanceTheme.applyRuntimeTheme(activity)
                            } else if (draftStyle != appliedStyle) {
                                AppearanceTheme.setInterfaceStyle(activity, draftStyle)
                            }
                            applied = DockTheme.read(activity)
                            draft = applied
                            appliedStyle = AppearanceTheme.interfaceStyle(activity)
                            draftStyle = appliedStyle
                            tick()
                            ZeroChillToast.makeText(activity, "Appearance applied", ZeroChillToast.LENGTH_SHORT).show()
                        },
                        enabled = dirty,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(disabledContainerColor = Raised,
                            disabledContentColor = Secondary),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    ) { Text("Apply", fontWeight = FontWeight.Bold) }
                }
                BoxWithConstraints(Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f)) {
                    // Keep the working surface in sight while tuning on a phone. Short windows
                    // and large type get a single scroll area so all settings remain reachable.
                    val pin = maxHeight >= 530.dp && LocalDensity.current.fontScale <= 1.4f
                    val scroll = key(page) { rememberScrollState() }
                    Column(Modifier.fillMaxSize().then(if (pin) Modifier else Modifier.verticalScroll(scroll))) {
                        DockStudioPreview(draft, Modifier.fillMaxWidth())
                        Sections(page, accent) { page = it }
                        val editor = if (pin) Modifier.weight(1f).verticalScroll(scroll) else Modifier
                        Column(editor.fillMaxWidth().padding(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            when (page) {
                                Page.THEMES -> {
                                    InterfaceStyles(draftStyle, accent) { draftStyle = it; tick() }
                                    Themes(draft, saved, { prompt = Prompt.SAVE },
                                        { prompt = Prompt.COLOR }, { deleting = it }) { draft = it; tick() }
                                }
                                Page.DOCK -> Dock(draft) { draft = it }
                                Page.GLASS -> Glass(draft) { draft = it }
                                Page.MOTION -> Motion(draft, focusHaptics, { focusHaptics = false }) {
                                    val vibrate = !draft.haptics && it.haptics
                                    draft = it
                                    if (vibrate) tick()
                                }
                            }
                            TextButton(onClick = { prompt = Prompt.RESET }, modifier = Modifier.fillMaxWidth()) {
                                Text("Reset appearance to defaults", color = Secondary, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            when (prompt) {
                Prompt.DISCARD -> Confirm("Discard changes?", "Your current appearance will stay in place.",
                    "Discard", { prompt = null }, "Keep editing") { activity.finish() }
                Prompt.RESET -> Confirm("Preview default appearance?",
                    "Restore the original interface, colors and glass. Your saved themes, animation and haptic preferences stay intact.",
                    "Reset", { prompt = null }) {
                        draft = DockTheme.defaults().copy(motion = draft.motion, haptics = draft.haptics,
                            animation = draft.animation)
                        draftStyle = InterfaceStyle.ZEROCHILL
                        prompt = null
                    }
                Prompt.COLOR -> AccentDialog(draft.accent, { prompt = null }) {
                    draft = draft.copy(accent = it)
                    prompt = null
                }
                Prompt.SAVE -> SaveDialog(saved.keys, { prompt = null }) { name ->
                    DockTheme.save(activity, name, draft).also { ok ->
                        if (ok) {
                            saved = DockTheme.saved(activity)
                            prompt = null
                            tick()
                            ZeroChillToast.makeText(activity, "Theme saved", ZeroChillToast.LENGTH_SHORT).show()
                        }
                    }
                }
                null -> Unit
            }
            deleting?.let { name ->
                Confirm("Delete saved theme?", "Remove “$name” from your saved themes? Your active settings stay the same.",
                    "Delete", { deleting = null }) {
                    DockTheme.delete(activity, name)
                    saved = DockTheme.saved(activity)
                    deleting = null
                }
            }
        }
    }

    @Composable
    private fun Sections(page: Page, accent: Color, change: (Page) -> Unit) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            val compact = maxWidth < 220.dp * LocalDensity.current.fontScale + 8.dp
            val tabScroll = rememberScrollState(if (page == Page.MOTION) Int.MAX_VALUE else 0)
            LaunchedEffect(compact, page) {
                if (compact) tabScroll.scrollTo(if (page.ordinal < 2) 0 else tabScroll.maxValue)
            }
            Row(Modifier.fillMaxWidth().selectableGroup().clip(RoundedCornerShape(16.dp))
                .background(Surface).then(if (compact) Modifier.horizontalScroll(tabScroll) else Modifier)) {
                Page.values().forEach { tab ->
                    val active = page == tab
                    Box(Modifier.then(if (compact) Modifier else Modifier.weight(1f))
                        .heightIn(min = 48.dp).selectable(active, role = Role.Tab) { change(tab) }
                        .padding(4.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.then(if (compact) Modifier else Modifier.fillMaxWidth())
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) accent.copy(alpha = .19f) else Color.Transparent)
                            .padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(tab.label, color = if (active) accent else Secondary, fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = if (compact) 12.dp else 0.dp))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun InterfaceStyles(selected: InterfaceStyle, accent: Color, change: (InterfaceStyle) -> Unit) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Title("Interface style", Modifier.padding(start = 4.dp, top = 8.dp))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 330.dp || LocalDensity.current.fontScale > 1.35f
                Row(Modifier.fillMaxWidth().selectableGroup()
                    .then(if (compact) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InterfaceStyle.values().forEach { style ->
                        val active = selected == style
                        val shape = RoundedCornerShape(18.dp)
                        val modifier = if (compact) Modifier.width(144.dp) else Modifier.weight(1f)
                        Column(modifier.heightIn(min = 128.dp).clip(shape)
                            .background(Surface)
                            .border(if (active) 2.dp else 1.dp, if (active) accent else Stroke, shape)
                            .selectable(active, role = Role.RadioButton) { change(style) }
                            .padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            InterfaceStylePreview(style, accent)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(style.label, modifier = Modifier.weight(1f), fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold, color = if (active) accent else Ink)
                                if (active) Box(Modifier.size(18.dp).background(accent, CircleShape),
                                    contentAlignment = Alignment.Center) { Check() }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun InterfaceStylePreview(style: InterfaceStyle, accent: Color) {
        val branded = style == InterfaceStyle.ZEROCHILL
        val material = style == InterfaceStyle.MATERIAL_3
        val corner = if (material) 12.dp else if (branded) 4.dp else 6.dp
        val shape = RoundedCornerShape(corner)
        val hero = when (style) {
            InterfaceStyle.ZEROCHILL -> Brush.linearGradient(
                listOf(Color(0xff25173c), accent.copy(alpha = .40f), Color(0xff111023)))
            InterfaceStyle.CLASSIC -> Brush.verticalGradient(
                listOf(Color(0xff3c4a57), Color(0xff20272d), Black))
            InterfaceStyle.MATERIAL_3 -> Brush.verticalGradient(
                listOf(accent.copy(alpha = .23f), Color(0xff242731)))
        }

        // Abstract cover art uses the same hierarchy as the landing screens.
        Column(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(8.dp))
            .background(Black).padding(4.dp).clearAndSetSemantics {},
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.fillMaxWidth().height(if (branded) 43.dp else 40.dp)
                .clip(shape).background(hero).padding(horizontal = 5.dp, vertical = 3.dp)) {
                Box(Modifier.width(16.dp).height(3.dp).align(Alignment.TopStart)
                    .background(Secondary, CircleShape))
                Text("Shows", color = if (branded) Color.White else Ink,
                    fontSize = if (branded) 13.sp else 10.sp,
                    fontWeight = if (branded) FontWeight.Black else FontWeight.SemiBold,
                    modifier = Modifier.align(if (branded) Alignment.Center else Alignment.CenterStart))
                Box(Modifier.width(if (material) 24.dp else 18.dp).height(4.dp)
                    .align(if (material) Alignment.BottomEnd else Alignment.BottomStart)
                    .background(if (material || branded) accent else Secondary, CircleShape))
            }
            Box(Modifier.width(if (branded) 38.dp else 25.dp).height(3.dp)
                .background(if (branded) accent else Secondary, CircleShape))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(if (branded) 3 else 2) { index ->
                    val colors = listOf(Color(0xff263b57), Color(0xff543b4e), Color(0xff29515a))
                    Box(Modifier.weight(1f).height(if (branded) 24.dp else 19.dp)
                        .clip(shape).background(if (material) Raised else colors[index]))
                }
            }
        }
    }

    @Composable
    private fun Themes(theme: DockTheme, saved: Map<String, DockTheme>, save: () -> Unit, pick: () -> Unit,
                       remove: (String) -> Unit, change: (DockTheme) -> Unit) {
        val accent = Color(theme.accent)
        val presets = remember { DockTheme.presets() }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title("Presets", Modifier.weight(1f).padding(start = 4.dp))
                TextButton(onClick = save) {
                    Icon(painterResource(R.drawable.ic_save_sheet_plus), null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Save theme", fontWeight = FontWeight.SemiBold)
                }
            }
            presets.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (name, preset) ->
                        val choice = preset.copy(motion = theme.motion, haptics = theme.haptics)
                        Choice(name, Color(choice.accent), choice.style, theme == choice, true, Modifier.weight(1f)) {
                            change(choice)
                        }
                    }
                }
            }
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title("Accent color", Modifier.weight(1f))
                Text(hex(theme.accent), fontSize = 13.sp, color = accent, fontWeight = FontWeight.SemiBold)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val colors = AppearanceTheme.Accent.values()
                val room = maxWidth >= 48.dp * colors.size
                Row(Modifier.fillMaxWidth().selectableGroup().then(
                    if (room) Modifier else Modifier.horizontalScroll(rememberScrollState())),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    colors.forEach { choice ->
                        val active = theme.accent == choice.color
                        val color = Color(choice.color)
                        Box(Modifier.size(48.dp).clip(CircleShape).semantics { contentDescription = choice.label }
                            .selectable(active, role = Role.RadioButton) { change(theme.copy(accent = choice.color)) },
                            contentAlignment = Alignment.Center) {
                            if (active) Box(Modifier.size(40.dp).border(2.dp, color, CircleShape))
                            Box(Modifier.size(30.dp).background(color, CircleShape))
                            if (active) Check()
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Raised)
                .clickable(role = Role.Button, onClick = pick).heightIn(min = 48.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).background(Brush.sweepGradient(HueWheel), CircleShape))
                Text("Custom color", modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Icon(painterResource(R.drawable.ic_more_chevron), null, tint = Secondary, modifier = Modifier.size(18.dp))
            }
        }
        if (saved.isNotEmpty()) Panel {
            Title("My themes")
            saved.forEach { (name, value) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                        .selectable(theme == value, role = Role.RadioButton) { change(value) },
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(30.dp).clip(CircleShape).background(Color(value.accent)),
                            contentAlignment = Alignment.Center) { if (theme == value) Check() }
                        Text(name, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 12.dp))
                    }
                    IconButton(onClick = { remove(name) }) {
                        Icon(painterResource(R.drawable.ic_more_close), "Delete $name",
                            modifier = Modifier.size(18.dp), tint = Secondary)
                    }
                }
            }
        }
    }

    @Composable
    private fun Choice(name: String, color: Color, style: DockStyle, active: Boolean,
                       preset: Boolean, modifier: Modifier, onClick: () -> Unit) {
        val shape = RoundedCornerShape(17.dp)
        val ink = if (active) color else Secondary
        Column(modifier.clip(shape).background(Surface)
            .background(Brush.linearGradient(listOf(color.copy(alpha = when {
                preset -> .32f
                active -> .18f
                else -> .04f
            }), Color.Transparent)))
            .border(if (active) 1.5.dp else 1.dp, if (active) color else Stroke, shape)
            .selectable(active, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val mini = RoundedCornerShape(if (style == DockStyle.SOLID) 6.dp else 12.dp)
                val fill = when (style) {
                    DockStyle.OLED -> Black
                    DockStyle.SOLID -> Raised
                    DockStyle.NEON -> color.copy(alpha = .24f)
                    DockStyle.FLOATING -> Color.White.copy(alpha = .1f)
                }
                Row(Modifier.width(68.dp).height(24.dp).background(fill, mini)
                    .border(1.dp, if (style == DockStyle.NEON) color else Secondary.copy(alpha = .42f), mini),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                    repeat(4) { i ->
                        Box(Modifier.width(if (i == 0) 13.dp else 5.dp).height(5.dp)
                            .background(if (i == 0) color else Secondary, CircleShape))
                    }
                }
                Spacer(Modifier.weight(1f))
                if (active) Box(Modifier.size(20.dp).background(color, CircleShape),
                    contentAlignment = Alignment.Center) { Check() }
            }
            Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (preset) Ink else ink)
        }
    }

    @Composable
    private fun Dock(theme: DockTheme, change: (DockTheme) -> Unit) {
        Title("Dock style", Modifier.padding(start = 4.dp, top = 8.dp))
        DockStyle.values().toList().chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { style ->
                    val name = when (style) {
                        DockStyle.FLOATING -> "Floating Glass"
                        DockStyle.OLED -> "OLED Minimal"
                        DockStyle.NEON -> "Neon"
                        DockStyle.SOLID -> "Solid"
                    }
                    Choice(name, Color(theme.accent), style, theme.style == style, false, Modifier.weight(1f)) {
                        change(theme.copy(style = style))
                    }
                }
            }
        }
        Panel {
            Adjust("Glow", theme.glow) { change(theme.copy(glow = it)) }
            Adjust("Corners", theme.corner, detail = "Move right for rounder corners.") { change(theme.copy(corner = it)) }
        }
    }

    @Composable
    private fun Glass(theme: DockTheme, change: (DockTheme) -> Unit) {
        fun custom() = theme.withGlass(AppearanceTheme.GlassPreset.CUSTOM)
        Panel {
            Title("Liquid glass")
            if (theme.style == DockStyle.OLED || theme.style == DockStyle.SOLID) {
                Detail("For a translucent dock, choose Floating Glass in Dock. Glass settings also affect the rest of the app.")
            }
            AppearanceTheme.GlassPreset.values().filter { it != AppearanceTheme.GlassPreset.CUSTOM }
                .chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { option ->
                            val selected = theme.preset == option
                            val color = if (selected) Color(theme.accent) else Secondary
                            val shape = RoundedCornerShape(14.dp)
                            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                                .background(if (selected) color.copy(alpha = .14f) else Raised)
                                .border(1.dp, if (selected) color else Stroke, shape)
                                .selectable(selected, role = Role.RadioButton) { change(theme.withGlass(option)) }
                                .padding(8.dp), contentAlignment = Alignment.Center) {
                                Text(option.label, fontSize = 14.sp, color = color, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            Adjust("Transparency", theme.transparency) { change(custom().copy(transparency = it)) }
            Adjust("Blur", theme.blur, 0f..12f, "dp") { change(custom().copy(blur = it)) }
            Adjust("Optical strength", theme.strength) { change(theme.copy(strength = it)) }
            Adjust("Menu tint", theme.tint, detail = "Darkens the background of menus.") { change(theme.copy(tint = it)) }
        }
        Panel {
            Title("Optics")
            Adjust("Refraction", theme.refraction, 0f..30f, "dp") { change(custom().copy(refraction = it)) }
            Adjust("Vibrancy", theme.vibrancy, 1f..2f, "×") { change(custom().copy(vibrancy = it)) }
            Adjust("Edge highlights", theme.edge) { change(custom().copy(edge = it)) }
            Toggle("Color splitting", "Rainbow edges on Android 13+", theme.splitting, Build.VERSION.SDK_INT >= 33) {
                change(custom().copy(splitting = it))
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Motion(theme: DockTheme, focusHaptics: Boolean, focused: () -> Unit, change: (DockTheme) -> Unit) {
        val requester = remember { BringIntoViewRequester() }
        var placed by remember { mutableStateOf(false) }
        LaunchedEffect(focusHaptics, placed) {
            if (focusHaptics && placed) {
                requester.bringIntoView()
                focused()
            }
        }
        Panel {
            Title("Motion & feedback")
            Box(Modifier.bringIntoViewRequester(requester).onGloballyPositioned { placed = true }) {
                Toggle("Haptic feedback", "Subtle vibration on supported actions", theme.haptics) {
                    change(theme.copy(haptics = it))
                }
            }
            Toggle("Animations", "Respects your Android motion settings", theme.motion) {
                change(theme.copy(motion = it))
            }
            Adjust("Animation intensity", theme.animation, enabled = theme.motion,
                detail = "Adjust how much the dock moves.") { change(theme.copy(animation = it)) }
        }
    }

    @Composable
    private fun Panel(content: @Composable ColumnScope.() -> Unit) {
        val shape = RoundedCornerShape(20.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(Surface)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .15f), shape)
            .padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
    }

    @Composable private fun Check() {
        Icon(painterResource(R.drawable.ic_save_sheet_check), null, tint = Black, modifier = Modifier.size(18.dp))
    }

    @Composable private fun Title(title: String, modifier: Modifier = Modifier) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink, modifier = modifier)
    }

    @Composable private fun Detail(text: String) {
        Text(text, fontSize = 12.sp, lineHeight = 17.sp, color = Secondary)
    }

    @Composable
    private fun Adjust(title: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f,
                       unit: String = "%", detail: String? = null, enabled: Boolean = true, onChange: (Float) -> Unit) {
        val label = if (unit == "%") (value * 100f).roundToInt().toString() + "%"
            else ((value * 10f).roundToInt() / 10f).toString() + " " + unit
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 14.sp, color = if (enabled) Ink else Muted, modifier = Modifier.weight(1f))
                Text(label, fontSize = 13.sp, color = Secondary)
            }
            if (detail != null) Detail(detail)
            Slider(value = value, onValueChange = onChange, valueRange = range, enabled = enabled,
                colors = SliderDefaults.colors(inactiveTrackColor = Stroke),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = title })
        }
    }

    @Composable
    private fun Toggle(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, color = Ink)
                Detail(detail)
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled,
                colors = SwitchDefaults.colors(checkedThumbColor = Black, uncheckedThumbColor = Secondary,
                    uncheckedTrackColor = Raised))
        }
    }

    @Composable
    private fun Confirm(title: String, message: String, positive: String, dismiss: () -> Unit,
                        negative: String = "Cancel", confirm: () -> Unit) {
        AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(message) },
            confirmButton = { TextButton(onClick = confirm) { Text(positive) } },
            dismissButton = { TextButton(onClick = dismiss) { Text(negative) } })
    }

    @Composable
    private fun SaveDialog(names: Set<String>, dismiss: () -> Unit, save: (String) -> Boolean) {
        var input by rememberSaveable { mutableStateOf("") }
        var error by rememberSaveable { mutableStateOf(false) }
        val name = input.trim()
        val replace = name in names
        val full = !replace && names.size >= DockTheme.MAX_SAVED
        AlertDialog(onDismissRequest = dismiss, title = { Text("Save theme") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = input, onValueChange = { input = DockTheme.truncateName(it); error = false },
                        label = { Text("Theme name") }, singleLine = true, isError = error || full,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Detail(when {
                        full -> "Your collection is full. Delete a theme or enter an existing name to replace it."
                        error -> "Couldn’t save this name. Try another."
                        replace -> "A theme with this name already exists. Replace it with this design?"
                        else -> "Save this design on your device. Tap Apply to use it across ZEROCHILL."
                    })
                }
            },
            confirmButton = {
                TextButton(onClick = { error = !save(name) }, enabled = name.isNotEmpty() && !full) {
                    Text(if (replace) "Replace" else "Save")
                }
            },
            dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
        )
    }
}
