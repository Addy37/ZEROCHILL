package com.webapp.crazyshit

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.webapp.crazyshit.AppearanceTheme.GlassPreset
import org.json.JSONObject
import java.io.IOException
import java.io.Serializable
import java.util.function.Consumer

internal enum class DockStyle { FLOATING, OLED, NEON, SOLID }

/** An immutable Appearance draft. Previewing a theme has no preference or playback side effects. */
internal data class DockTheme(
    val accent: Int = AppearanceTheme.Accent.CYAN.color,
    val style: DockStyle = DockStyle.FLOATING,
    val glow: Float = .35f,
    val corner: Float = 1f,
    val animation: Float = .5f,
    val preset: GlassPreset = GlassPreset.BALANCED,
    val strength: Float = .5f,
    val tint: Float = .5f,
    val transparency: Float = .78f,
    val blur: Float = .7f,
    val refraction: Float = 21f,
    val vibrancy: Float = 1.2f,
    val edge: Float = .7f,
    val splitting: Boolean = false,
    val motion: Boolean = true,
    val haptics: Boolean = true,
    val advanced: Boolean = false,
) : Serializable {
    fun withGlass(preset: GlassPreset): DockTheme {
        val draft = copy(preset = preset, advanced = true, splitting = preset == GlassPreset.QUALITY)
        return when (preset) {
            GlassPreset.OFF -> draft.copy(transparency = .85f, blur = 0f, refraction = 0f, vibrancy = 1f, edge = 0f)
            GlassPreset.FAST -> draft.copy(transparency = .65f, blur = 0f, refraction = 0f, vibrancy = 1.1f, edge = .3f)
            GlassPreset.BALANCED -> draft.copy(transparency = .78f, blur = .7f, refraction = 21f, vibrancy = 1.2f, edge = .7f)
            GlassPreset.QUALITY -> draft.copy(transparency = .88f, blur = 1.1f, refraction = 30f, vibrancy = 1.5f, edge = 1f)
            GlassPreset.CUSTOM -> copy(preset = preset, advanced = true)
        }
    }

    fun apply(context: Context) = apply(context, null)

    internal fun apply(
        context: Context,
        interfaceStyle: InterfaceStyle?,
        brandedTitles: Boolean? = null,
        headingFont: AppearanceFont? = null,
        appFont: AppearanceFont? = null,
    ) {
        val editor = AppearanceTheme.prefs(context).edit()
        write(editor)
        if (interfaceStyle != null) editor.putString(AppearanceTheme.KEY_INTERFACE_STYLE, interfaceStyle.name)
        if (brandedTitles != null) editor.putBoolean(AppearanceTheme.KEY_BRANDED_TITLES, brandedTitles)
        headingFont?.let { AppearanceFont.write(editor, AppearanceFont.KEY_HEADING, it) }
        appFont?.let { AppearanceFont.write(editor, AppearanceFont.KEY_APP, it) }
        editor.apply()
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.DOCK, ZeroChillDiagnostics.Event.MODE_CHANGED, style.ordinal)
    }

    private fun write(editor: SharedPreferences.Editor) {
        val color = safeAccent(accent)
        val choice = AppearanceTheme.Accent.values().firstOrNull { it.color == color }
        editor.putString(AppearanceTheme.KEY_ACCENT, choice?.name ?: "#" + Integer.toHexString(color).substring(2))
            .putString(STYLE, style.name)
            .putFloat(GLOW, glow)
            .putFloat(CORNER, corner)
            .putFloat(ANIMATION, animation)
            .putFloat(AppearanceTheme.KEY_GLASS, strength)
            .putFloat(AppearanceTheme.KEY_MENU_TINT, tint)
            .putBoolean("immersive_motion_enabled", motion)
            .putBoolean("haptics_enabled", haptics)
        writeGlass(editor)
    }

    fun writeGlass(editor: SharedPreferences.Editor) {
        // A legacy installation uses the original optical formula until an advanced
        // control is explicitly selected. A color-only edit must leave it intact.
        if (!advanced) {
            AppearanceTheme.removeAdvancedGlass(editor)
            return
        }
        editor.putString(AppearanceTheme.KEY_GLASS_PRESET, preset.name)
            .putFloat(AppearanceTheme.KEY_GLASS_TRANSPARENCY, transparency)
            .putFloat(AppearanceTheme.KEY_GLASS_BLUR, blur)
            .putFloat(AppearanceTheme.KEY_GLASS_REFRACTION, refraction)
            .putFloat(AppearanceTheme.KEY_GLASS_VIBRANCY, vibrancy)
            .putFloat(AppearanceTheme.KEY_GLASS_EDGE, edge)
            .putBoolean(AppearanceTheme.KEY_GLASS_SPLIT, splitting)
    }

    private fun encode(): JSONObject = JSONObject()
        .put("accent", safeAccent(accent)).put("style", style.name).put("glow", glow)
        .put("corner", corner).put("animation", animation).put("glass", preset.name)
        .put("strength", strength).put("tint", tint).put("transparency", transparency)
        .put("blur", blur).put("refraction", refraction).put("vibrancy", vibrancy)
        .put("edge", edge).put("splitting", splitting).put("motion", motion)
        .put("haptics", haptics).put("advanced", advanced)

    companion object {
        const val STYLE = "appearance_dock_style"
        const val GLOW = "appearance_dock_glow"
        const val CORNER = "appearance_dock_corner"
        const val ANIMATION = "appearance_dock_animation"
        private const val SAVED = "appearance_saved_themes"
        const val MAX_SAVED = 12
        const val MAX_NAME = 32
        // Merging full libraries from different devices must still restore saved media.
        private const val IMPORT_LIMIT = 96
        fun truncateName(raw: String, limit: Int = MAX_NAME) = raw.take(limit).dropLastWhile { it.isHighSurrogate() }

        @JvmStatic fun defaults() = DockTheme()

        @JvmStatic fun presets(): Map<String, DockTheme> = linkedMapOf(
            "Zero" to defaults(),
            "Midnight" to DockTheme(accent = Color.WHITE, style = DockStyle.OLED, glow = 0f,
                corner = .30f, animation = .18f).withGlass(GlassPreset.OFF),
            "Overdrive" to DockTheme(accent = 0xFF35E6FF.toInt(), style = DockStyle.NEON,
                glow = .78f, corner = .72f, animation = .72f, strength = .68f).withGlass(GlassPreset.QUALITY),
            "Afterglow" to DockTheme(accent = 0xFFB686FF.toInt(), style = DockStyle.NEON,
                glow = .65f, animation = .70f, strength = .62f).withGlass(GlassPreset.BALANCED),
            "Lagoon" to DockTheme(accent = 0xFF49E5C0.toInt(), style = DockStyle.SOLID,
                glow = .18f, corner = .42f, animation = .40f).withGlass(GlassPreset.FAST),
            "Inferno" to DockTheme(accent = 0xFFFF8067.toInt(), style = DockStyle.SOLID,
                glow = .52f, corner = .20f, animation = .44f, tint = .72f).withGlass(GlassPreset.FAST),
            "Toxic" to DockTheme(accent = 0xFFC5FA64.toInt(), style = DockStyle.NEON,
                glow = .56f, corner = 0f, animation = .65f).withGlass(GlassPreset.FAST),
            "Glacier" to DockTheme(accent = 0xFF9ECFFF.toInt(), style = DockStyle.FLOATING,
                glow = .24f, animation = .32f, strength = .65f, tint = .62f)
                .withGlass(GlassPreset.QUALITY).copy(splitting = false),
        )

        @JvmStatic fun read(context: Context): DockTheme {
            val prefs = AppearanceTheme.prefs(context)
            val selected = prefs.getString(STYLE, null)
            fun bounded(key: String, fallback: Float) =
                prefs.getFloat(key, fallback).takeIf { it in 0f..1f } ?: fallback
            return DockTheme(
                accent = AppearanceTheme.accent(context),
                style = DockStyle.values().firstOrNull { it.name == selected } ?: DockStyle.FLOATING,
                glow = bounded(GLOW, .35f), corner = bounded(CORNER, 1f), animation = bounded(ANIMATION, .5f),
                preset = AppearanceTheme.glassPreset(context),
                strength = AppearanceTheme.glassIntensity(context),
                tint = AppearanceTheme.menuTint(context),
                transparency = AppearanceTheme.glassTransparency(context),
                blur = AppearanceTheme.glassBlur(context),
                refraction = AppearanceTheme.glassRefraction(context),
                vibrancy = AppearanceTheme.glassVibrancy(context),
                edge = AppearanceTheme.glassEdge(context),
                splitting = AppearanceTheme.glassColorSplitting(context),
                motion = prefs.getBoolean("immersive_motion_enabled", true),
                haptics = prefs.getBoolean("haptics_enabled", true),
                advanced = AppearanceTheme.hasAdvancedGlass(context),
            )
        }

        /** Leave the chosen hue alone when readable. Otherwise use the smallest tint
         * toward white that gives dark controls and accent text 4.5:1 contrast. */
        @JvmStatic fun safeAccent(argb: Int): Int {
            val color = argb or Color.BLACK
            fun readable(ink: Int) = ColorUtils.calculateContrast(ink, 0xFF1B2027.toInt()) >= 4.5
            if (readable(color)) return color
            var low = 1
            var high = 255
            while (low < high) {
                val mid = (low + high) / 2
                if (readable(ColorUtils.blendARGB(color, Color.WHITE, mid / 255f))) high = mid
                else low = mid + 1
            }
            return ColorUtils.blendARGB(color, Color.WHITE, high / 255f)
        }

        private fun validName(name: String) = name.length in 1..MAX_NAME && name == name.trim() &&
            name.none { it.isISOControl() } && name.toByteArray().toString(Charsets.UTF_8) == name

        @JvmStatic fun saved(context: Context): Map<String, DockTheme> {
            val json = AppearanceTheme.prefs(context).getString(SAVED, null) ?: return emptyMap()
            return try { decodeSaved(JSONObject(json)) } catch (_: Exception) { emptyMap() }
        }

        @JvmStatic @Synchronized
        fun save(context: Context, name: String, theme: DockTheme): Boolean {
            val key = name.trim()
            if (!validName(key)) return false
            val themes = saved(context)
            if (themes.size >= MAX_SAVED && key !in themes) return false
            AppearanceTheme.prefs(context).edit().putString(SAVED, encodeSaved(themes).put(key, theme.encode()).toString()).apply()
            return true
        }

        @JvmStatic @Synchronized
        fun delete(context: Context, name: String) {
            val themes = saved(context)
            if (name in themes) AppearanceTheme.prefs(context).edit()
                .putString(SAVED, encodeSaved(themes - name).toString()).apply()
        }

        private fun encodeSaved(themes: Map<String, DockTheme>) = JSONObject().also { json ->
            themes.forEach { (name, theme) -> json.put(name, theme.encode()) }
        }

        private fun decodeSaved(json: JSONObject): Map<String, DockTheme> {
            require(json.length() <= IMPORT_LIMIT)
            return json.keys().asSequence().associateWith { name ->
                require(validName(name))
                decode(json.getJSONObject(name))
            }
        }

        private fun decode(json: JSONObject): DockTheme {
            fun number(key: String, min: Double = 0.0, max: Double = 1.0): Float {
                val value = (json.get(key) as Number).toDouble()
                require(value in min..max)
                return value.toFloat()
            }
            val color = json.get("accent") as Int
            require(json.length() == 17 && safeAccent(color) == color)
            return DockTheme(
                color, DockStyle.valueOf(json.get("style") as String), number("glow"), number("corner"),
                number("animation"), GlassPreset.valueOf(json.get("glass") as String),
                number("strength"), number("tint"), number("transparency"), number("blur", max = 12.0),
                number("refraction", max = 30.0), number("vibrancy", 1.0, 2.0), number("edge"),
                json.get("splitting") as Boolean, json.get("motion") as Boolean,
                json.get("haptics") as Boolean, json.get("advanced") as Boolean,
            )
        }

        // Optional v1 extensions. Older apps can still read the allowlisted settings,
        // including the nearest built-in accent, and ignore these extra sections.
        @JvmStatic fun export(context: Context, document: JSONObject) {
            if (AppearanceTheme.prefs(context).contains(STYLE)) document.put("dock", read(context).encode())
            val themes = saved(context)
            if (themes.isNotEmpty()) document.put("savedThemes", encodeSaved(themes))
        }

        @JvmStatic fun validate(document: JSONObject) {
            try {
                if (document.has("dock")) decode(document.getJSONObject("dock"))
                if (document.has("savedThemes")) decodeSaved(document.getJSONObject("savedThemes"))
            } catch (failure: Exception) {
                throw IOException("Invalid appearance in backup.", failure)
            }
        }

        @JvmStatic fun prepareRestore(context: Context, document: JSONObject): Consumer<SharedPreferences.Editor> {
            val active = document.optJSONObject("dock")?.let(::decode)
            val merged = document.optJSONObject("savedThemes")?.let { incoming ->
                val themes = saved(context).toMutableMap()
                for ((name, theme) in decodeSaved(incoming)) {
                    // Keep local edits. Restoring the same file again reuses the same suffix.
                    var key = name
                    var index = 2
                    while (key in themes && themes[key] != theme) {
                        val suffix = " (${index++})"
                        key = truncateName(name, MAX_NAME - suffix.length).trimEnd() + suffix
                    }
                    themes[key] = theme
                    if (themes.size > IMPORT_LIMIT) throw IOException("The combined list exceeds $IMPORT_LIMIT saved themes.")
                }
                encodeSaved(themes).toString()
            }
            return Consumer { editor ->
                active?.write(editor)
                if (merged != null) editor.putString(SAVED, merged)
            }
        }
    }
}
