package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;

import androidx.core.graphics.ColorUtils;

/**
 * App-owned appearance state. Shares the existing app_prefs store so upgrades
 * retain settings and backups can keep their existing compatibility behavior.
 */
final class AppearanceTheme {
    static final String KEY_MODE = "appearance_theme_mode";
    static final String KEY_ACCENT = "appearance_accent";
    static final String KEY_BRANDED_TITLES = "appearance_branded_titles";
    static final String KEY_INTERFACE_STYLE = "appearance_interface_style";
    static final String KEY_GLASS = "appearance_glass_intensity";
    static final String KEY_MENU_TINT = "appearance_menu_tint";
    static final String KEY_GLASS_PRESET = "appearance_glass_preset";
    static final String KEY_GLASS_TRANSPARENCY = "appearance_glass_transparency";
    static final String KEY_GLASS_BLUR = "appearance_glass_blur";
    static final String KEY_GLASS_REFRACTION = "appearance_glass_refraction";
    static final String KEY_GLASS_VIBRANCY = "appearance_glass_vibrancy";
    static final String KEY_GLASS_EDGE = "appearance_glass_edge_light";
    static final String KEY_GLASS_SPLIT = "appearance_glass_color_splitting";
    private static final String PREFS = "app_prefs";
    private static final int CYAN = 0xFF0892D0;

    enum Mode {
        FOLLOW_SYSTEM("Follow System"),
        LIGHT("Light"),
        DARK("Dark"),
        OLED("OLED Black");

        final String label;
        Mode(String label) { this.label = label; }
    }

    enum Accent {
        CYAN("Cyan", 0xFF0892D0),
        PURPLE("Purple", 0xFFA06CFF),
        BLUE("Blue", 0xFF4A89FF),
        GREEN("Green", 0xFF42D39B),
        RED("Red", 0xFFFF5B65),
        PINK("Pink", 0xFFFF69B6),
        WHITE("White", 0xFFFFFFFF);

        final String label;
        final int color;
        Accent(String label, int color) { this.label = label; this.color = color; }
    }

    enum GlassPreset {
        OFF("Off"), FAST("Fast"), BALANCED("Balanced"), QUALITY("Quality"), CUSTOM("Custom");
        final String label;
        GlassPreset(String label) { this.label = label; }
    }

    private AppearanceTheme() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean brandedTitles(Context context) {
        return prefs(context).getBoolean(KEY_BRANDED_TITLES, false);
    }

    static InterfaceStyle interfaceStyle(Context context) {
        String saved = prefs(context).getString(KEY_INTERFACE_STYLE, null);
        if (saved != null) try { return InterfaceStyle.valueOf(saved); }
        catch (IllegalArgumentException ignored) { }
        return InterfaceStyle.ZEROCHILL;
    }

    static void setInterfaceStyle(Context context, InterfaceStyle style) {
        if (style.name().equals(prefs(context).getString(KEY_INTERFACE_STYLE, null))) return;
        prefs(context).edit().putString(KEY_INTERFACE_STYLE, style.name()).apply();
    }

    // Legacy Mode values are retained only for importing earlier preview backups.
    // ZEROCHILL has one appearance: OLED black, with configurable accent colors.
    static Mode mode(Context context) { return Mode.OLED; }

    static void setMode(Context context, Mode ignored) {
        prefs(context).edit().putString(KEY_MODE, Mode.OLED.name())
                .putBoolean("oled_black_enabled", true).apply();
    }

    /** Native XML overlays have a fixed set of styles. Dynamic controls use the
     * exact chosen color. Cache the palette lookup outside the draw path. */
    private record Palette(String key, int color, Accent overlay) {}
    private static volatile Palette lastPalette = new Palette(Accent.CYAN.name(), CYAN, Accent.CYAN);

    private static Palette palette(Context context) {
        String saved = prefs(context).getString(KEY_ACCENT, Accent.CYAN.name());
        Palette current = lastPalette;
        if (current.key.equals(saved)) return current;
        if (saved == null) saved = Accent.CYAN.name();
        if (saved.length() == 7 && saved.charAt(0) == '#') {
            try {
                int color = DockTheme.safeAccent(Color.parseColor(saved));
                int min = Integer.MAX_VALUE;
                Accent nearest = Accent.CYAN;
                for (Accent candidate : Accent.values()) {
                    int r = Color.red(color) - Color.red(candidate.color);
                    int g = Color.green(color) - Color.green(candidate.color);
                    int b = Color.blue(color) - Color.blue(candidate.color);
                    int distance = r * r + g * g + b * b;
                    if (distance < min) {
                        min = distance;
                        nearest = candidate;
                    }
                }
                return lastPalette = new Palette(saved, color, nearest);
            } catch (IllegalArgumentException ignored) { }
        }
        Accent accent;
        try { accent = Accent.valueOf(saved); }
        catch (IllegalArgumentException ignored) { accent = Accent.CYAN; }
        return lastPalette = new Palette(saved, accent.color, accent);
    }

    static Accent accentChoice(Context context) { return palette(context).overlay; }

    static void setAccent(Context context, Accent accent) {
        prefs(context).edit().putString(KEY_ACCENT, accent.name()).apply();
    }

    static int accent(Context context) { return palette(context).color; }

    static boolean isLight(Context context) { return false; }

    static boolean isOled(Context context) { return true; }

    static float glassIntensity(Context context) {
        return clamp(prefs(context).getFloat(KEY_GLASS, 0.50f));
    }

    static float menuTint(Context context) {
        return clamp(prefs(context).getFloat(KEY_MENU_TINT, 0.50f));
    }

    static void setGlassIntensity(Context context, float value) {
        prefs(context).edit().putFloat(KEY_GLASS, clamp(value)).apply();
    }

    static void setMenuTint(Context context, float value) {
        prefs(context).edit().putFloat(KEY_MENU_TINT, clamp(value)).apply();
    }

    static GlassPreset glassPreset(Context context) {
        String name = prefs(context).getString(KEY_GLASS_PRESET, null);
        if (name != null) try { return GlassPreset.valueOf(name); }
        catch (IllegalArgumentException ignored) { }
        return GlassPreset.BALANCED;
    }

    static boolean hasAdvancedGlass(Context context) {
        return prefs(context).contains(KEY_GLASS_PRESET)
                || prefs(context).contains(KEY_GLASS_TRANSPARENCY)
                || prefs(context).contains(KEY_GLASS_REFRACTION);
    }

    static float glassTransparency(Context context) {
        return readFloat(context, KEY_GLASS_TRANSPARENCY, 0.78f, 0f, 1f);
    }

    static float glassBlur(Context context) {
        return readFloat(context, KEY_GLASS_BLUR, 0.7f, 0f, 12f);
    }

    static float glassRefraction(Context context) {
        return readFloat(context, KEY_GLASS_REFRACTION, 21f, 0f, 30f);
    }

    static float glassVibrancy(Context context) {
        return readFloat(context, KEY_GLASS_VIBRANCY, 1.2f, 1f, 2f);
    }

    static float glassEdge(Context context) {
        return readFloat(context, KEY_GLASS_EDGE, .70f, 0f, 1f);
    }

    static boolean glassColorSplitting(Context context) {
        return prefs(context).getBoolean(KEY_GLASS_SPLIT, false);
    }

    static void setGlassPreset(Context context, GlassPreset preset) {
        SharedPreferences.Editor edit = prefs(context).edit();
        DockTheme.read(context).withGlass(preset).writeGlass(edit);
        edit.apply();
    }

    static void setGlassFloat(Context context, String key, float value) {
        float min = KEY_GLASS_VIBRANCY.equals(key) ? 1f : 0f;
        float max = KEY_GLASS_BLUR.equals(key) ? 12f
                : KEY_GLASS_REFRACTION.equals(key) ? 30f
                : KEY_GLASS_VIBRANCY.equals(key) ? 2f : 1f;
        if (!isGlassFloatKey(key)) throw new IllegalArgumentException("Unknown glass preference");
        prefs(context).edit().putFloat(key, Math.max(min, Math.min(max, Float.isNaN(value) ? min : value)))
                .putString(KEY_GLASS_PRESET, GlassPreset.CUSTOM.name()).apply();
    }

    static void setGlassColorSplitting(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_GLASS_SPLIT, enabled)
                .putString(KEY_GLASS_PRESET, GlassPreset.CUSTOM.name()).apply();
    }

    static boolean isGlassFloatKey(String key) {
        return KEY_GLASS_TRANSPARENCY.equals(key) || KEY_GLASS_BLUR.equals(key)
                || KEY_GLASS_REFRACTION.equals(key) || KEY_GLASS_VIBRANCY.equals(key)
                || KEY_GLASS_EDGE.equals(key);
    }

    static boolean validGlassFloat(String key, double value) {
        if (!isGlassFloatKey(key) || !Double.isFinite(value)) return false;
        double min = KEY_GLASS_VIBRANCY.equals(key) ? 1d : 0d;
        double max = KEY_GLASS_BLUR.equals(key) ? 12d
                : KEY_GLASS_REFRACTION.equals(key) ? 30d
                : KEY_GLASS_VIBRANCY.equals(key) ? 2d : 1d;
        return value >= min && value <= max;
    }

    private static float readFloat(Context context, String key, float fallback, float min, float max) {
        float saved = prefs(context).getFloat(key, fallback);
        return Float.isNaN(saved) ? fallback : Math.max(min, Math.min(max, saved));
    }

    static void reset(Context context) {
        SharedPreferences.Editor edit = prefs(context).edit()
                .putString(KEY_MODE, Mode.OLED.name()).putBoolean("oled_black_enabled", true)
                .remove(KEY_ACCENT).remove(KEY_GLASS).remove(KEY_MENU_TINT)
                .remove(KEY_INTERFACE_STYLE).remove(KEY_BRANDED_TITLES)
                .remove(AppearanceFont.KEY_HEADING).remove(AppearanceFont.KEY_APP)
                .remove(DockTheme.STYLE).remove(DockTheme.GLOW)
                .remove(DockTheme.CORNER).remove(DockTheme.ANIMATION);
        removeAdvancedGlass(edit);
        // Reset visual settings only. Retain motion, haptics and named themes.
        edit.apply();
    }

    static void removeAdvancedGlass(SharedPreferences.Editor edit) {
        edit.remove(KEY_GLASS_PRESET)
                .remove(KEY_GLASS_TRANSPARENCY)
                .remove(KEY_GLASS_BLUR)
                .remove(KEY_GLASS_REFRACTION)
                .remove(KEY_GLASS_VIBRANCY)
                .remove(KEY_GLASS_EDGE)
                .remove(KEY_GLASS_SPLIT);
    }

    /** Values requiring new native View colors. The glass sliders update live. */
    static String colorSignature(Context context) {
        return palette(context).key;
    }

    static String nativeSignature(Context context) {
        return colorSignature(context) + "/" + AppearanceFont.read(context, AppearanceFont.KEY_HEADING)
                + "/" + AppearanceFont.read(context, AppearanceFont.KEY_APP);
    }

    /** Apply accent overlays before inflation, while keeping OG's OLED theme. */
    static void applyRuntimeTheme(Activity activity) {
        // Older previews could save Light or Dark. Convert those preferences to OLED
        // without touching account data, media, favorites, downloads or backups.
        if (!prefs(activity).getBoolean("oled_black_enabled", true)
                || !Mode.OLED.name().equals(prefs(activity).getString(KEY_MODE, Mode.OLED.name()))) {
            setMode(activity, Mode.OLED);
        }
        // Every app Activity, including native viewers, uses the same accent overlay.
        // These styles contain colors only; translucent media windows keep their theme.
        applyAccentOverlay(activity);
        AppearanceFont.applyOverlay(activity);
    }

    static void applyAccentOverlay(Context context) {
        switch (accentChoice(context)) {
            case PURPLE: context.getTheme().applyStyle(R.style.ZeroChillAccentPurple, true); break;
            case BLUE: context.getTheme().applyStyle(R.style.ZeroChillAccentBlue, true); break;
            case GREEN: context.getTheme().applyStyle(R.style.ZeroChillAccentGreen, true); break;
            case RED: context.getTheme().applyStyle(R.style.ZeroChillAccentRed, true); break;
            case PINK: context.getTheme().applyStyle(R.style.ZeroChillAccentPink, true); break;
            case WHITE: context.getTheme().applyStyle(R.style.ZeroChillAccentWhite, true); break;
            default: context.getTheme().applyStyle(R.style.ZeroChillAccentCyan, true); break;
        }
    }

    static String signature(Context context) {
        DockTheme theme = DockTheme.read(context);
        return colorSignature(context) + "/" + theme.getStyle() + "/" + theme.getGlow()
                + "/" + theme.getCorner() + "/" + theme.getAnimation()
                + "/" + theme.getMotion() + "/" + theme.getHaptics() + "/" + theme.getAdvanced()
                + "/" + theme.getStrength() + "/" + theme.getTint() + "/" + theme.getPreset()
                + "/" + theme.getTransparency() + "/" + theme.getBlur() + "/" + theme.getRefraction()
                + "/" + theme.getVibrancy() + "/" + theme.getEdge() + "/" + theme.getSplitting();
    }

    /** OLED stays black. Preset colors carry their own material through menus and raised surfaces. */
    record Roles(int surface, int raised, int floating, int outline, int primary, int secondary, int muted) {
        int selection(int accent) {
            return accent == CYAN ? 0xFF0C3841 : ColorUtils.blendARGB(surface, accent, .14f);
        }
    }

    private static final Roles DEFAULT_ROLES = new Roles(
            0xFF101216, 0xFF1B2027, 0xFF242A32, 0xFF293039, 0xFFF5F7FA, 0xFFB8C0CC, 0xFF929DAC);
    private static final Roles MIDNIGHT_ROLES = new Roles(
            0xFF101011, 0xFF1D1D20, 0xFF262629, 0xFF39393E, 0xFFF8F8FA, 0xFFC2C2CA, 0xFF9C9CA6);
    private static final Roles OVERDRIVE_ROLES = new Roles(
            0xFF091419, 0xFF102128, 0xFF132D36, 0xFF25505D, 0xFFECFAFF, 0xFFB3CFDA, 0xFF8DA9B5);
    private static final Roles AFTERGLOW_ROLES = new Roles(
            0xFF140E1C, 0xFF21172D, 0xFF302040, 0xFF48345C, 0xFFF8F2FF, 0xFFD0C0DF, 0xFFAB9DBD);
    private static final Roles LAGOON_ROLES = new Roles(
            0xFF0B1514, 0xFF142521, 0xFF1A322D, 0xFF2C4E46, 0xFFEAFBF5, 0xFFB4D4C8, 0xFF8DAEA3);
    private static final Roles INFERNO_ROLES = new Roles(
            0xFF180F0E, 0xFF281916, 0xFF39221D, 0xFF56332B, 0xFFFFF4EC, 0xFFE3C2B6, 0xFFBE9D91);
    private static final Roles TOXIC_ROLES = new Roles(
            0xFF11160A, 0xFF1A2310, 0xFF273017, 0xFF435229, 0xFFF4FBE7, 0xFFCBD9AE, 0xFFA7B88B);
    private static final Roles GLACIER_ROLES = new Roles(
            0xFF0D151F, 0xFF152332, 0xFF1D3044, 0xFF324B65, 0xFFF0F8FF, 0xFFB8D2E8, 0xFF94AFC8);

    // Resolve from the existing saved color. Old backups and named themes need no schema change.
    static Roles roles(int accent) {
        return switch (accent) {
            case Color.WHITE -> MIDNIGHT_ROLES;
            case 0xFF35E6FF -> OVERDRIVE_ROLES;
            case 0xFFB686FF -> AFTERGLOW_ROLES;
            case 0xFF49E5C0 -> LAGOON_ROLES;
            case 0xFFFF8067 -> INFERNO_ROLES;
            case 0xFFC5FA64 -> TOXIC_ROLES;
            case 0xFF9ECFFF -> GLACIER_ROLES;
            default -> DEFAULT_ROLES;
        };
    }

    private static Roles roles(Context context) { return roles(accent(context)); }

    static int background(Context context) { return Color.BLACK; }
    static int surface(Context context) { return roles(context).surface(); }
    static int raised(Context context) { return roles(context).raised(); }
    static int floating(Context context) { return roles(context).floating(); }
    static int primaryText(Context context) { return roles(context).primary(); }
    static int secondaryText(Context context) { return roles(context).secondary(); }
    static int mutedText(Context context) { return roles(context).muted(); }
    static int outline(Context context) { return roles(context).outline(); }

    static int selectionSurface(Context context) {
        int accent = accent(context);
        return roles(accent).selection(accent);
    }

    static int onAccent(int accent) { return accent == Color.WHITE ? 0xFF15202E : 0xFF020F17; }
    static int onAccent(Context context) { return onAccent(accent(context)); }

    /** Preserve a distinct filled reaction when the chosen accent is close to white. */
    static int reaction(int accent) {
        int high = Math.max(Color.red(accent), Math.max(Color.green(accent), Color.blue(accent)));
        int low = Math.min(Color.red(accent), Math.min(Color.green(accent), Color.blue(accent)));
        return low >= 195 && high - low <= 35 ? 0xFFFF628E : accent;
    }

    static int reaction(Context context, boolean active) {
        return active ? reaction(accent(context)) : Color.WHITE;
    }

    static Integer colorOverride(Context context, int resource) {
        if (resource == R.color.zc_background || resource == R.color.app_background) return background(context);
        if (resource == R.color.zc_surface || resource == R.color.app_surface
                || resource == R.color.zc_surface_glass) return surface(context);
        if (resource == R.color.zc_surface_raised || resource == R.color.zc_surface_glass_strong
                || resource == R.color.app_surface_variant) return raised(context);
        if (resource == R.color.zc_surface_floating) return floating(context);
        if (resource == R.color.zc_text_primary || resource == R.color.app_on_surface) return primaryText(context);
        if (resource == R.color.zc_text_secondary || resource == R.color.app_on_surface_variant) return secondaryText(context);
        if (resource == R.color.zc_text_muted || resource == R.color.app_on_surface_muted) return mutedText(context);
        if (resource == R.color.zc_edge || resource == R.color.zc_divider) return outline(context);
        if (resource == R.color.zc_cyan || resource == R.color.app_primary) return accent(context);
        if (resource == R.color.zc_cyan_dim) return (accent(context) & 0x00FFFFFF) | 0x99000000;
        if (resource == R.color.app_primary_dim) return accent(context);
        if (resource == R.color.zc_surface_pressed) return raised(context);
        if (resource == R.color.zc_cyan_container || resource == R.color.app_primary_container)
            return (accent(context) & 0x00FFFFFF) | 0x33000000;
        if (resource == R.color.app_on_primary) return onAccent(context);
        if (resource == R.color.zc_disabled) return mutedText(context);
        if (resource == R.color.zc_ripple) return isLight(context) ? 0x24000000 : 0x24FFFFFF;
        return null;
    }

    private static float clamp(float value) {
        return Float.isNaN(value) ? 0.5f : Math.max(0f, Math.min(1f, value));
    }
}
