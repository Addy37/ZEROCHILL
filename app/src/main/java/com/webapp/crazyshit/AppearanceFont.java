package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.widget.TextView;

import androidx.core.content.res.ResourcesCompat;

/** Bundled OFL families from google/fonts at ff5f6bca9517e1875f133deba6cc680c1212a936. */
enum AppearanceFont {
    MATCH_LAYOUT("Match layout", 0, 0),
    GEIST("Geist", R.font.zc_geist, R.style.ZeroChillFontGeist),
    ATKINSON("Atkinson Hyperlegible Next", R.font.zc_atkinson, R.style.ZeroChillFontAtkinson),
    INSTRUMENT_SERIF("Instrument Serif", R.font.zc_instrument_serif, R.style.ZeroChillFontInstrumentSerif),
    CORMORANT("Cormorant Garamond", R.font.zc_cormorant, R.style.ZeroChillFontCormorant),
    ROAD_RAGE("Road Rage", R.font.zc_road_rage, R.style.ZeroChillFontRoadRage),
    METAL_MANIA("Metal Mania", R.font.zc_metal_mania, R.style.ZeroChillFontMetalMania),
    NEW_ROCKER("New Rocker", R.font.zc_new_rocker, R.style.ZeroChillFontNewRocker),
    NOSIFER("Nosifer", R.font.zc_nosifer, R.style.ZeroChillFontNosifer),
    CLIMATE_CRISIS("Climate Crisis", R.font.zc_climate_crisis, R.style.ZeroChillFontClimateCrisis),
    RUBIK_GLITCH("Rubik Glitch", R.font.zc_rubik_glitch, R.style.ZeroChillFontRubikGlitch),
    ARCHIVO_BLACK("Archivo Black", R.font.zc_archivo_black, R.style.ZeroChillFontArchivoBlack),
    BARLOW_CONDENSED("Barlow Condensed", R.font.zc_barlow_condensed, R.style.ZeroChillFontBarlowCondensed);

    static final String KEY_HEADING = "appearance_heading_font";
    static final String KEY_APP = "appearance_app_font";

    final String label;
    final int resource;
    private final int overlay;

    AppearanceFont(String label, int resource, int overlay) {
        this.label = label;
        this.resource = resource;
        this.overlay = overlay;
    }

    static AppearanceFont read(Context context, String key) {
        String value = AppearanceTheme.prefs(context).getString(key, MATCH_LAYOUT.name());
        try { return valueOf(value); }
        catch (IllegalArgumentException | NullPointerException ignored) { return MATCH_LAYOUT; }
    }

    static void write(SharedPreferences.Editor editor, String key, AppearanceFont font) {
        if (font == MATCH_LAYOUT) editor.remove(key);
        else editor.putString(key, font.name());
    }

    static void applyOverlay(Context context) {
        AppearanceFont font = read(context, KEY_APP);
        if (font.overlay != 0) context.getTheme().applyStyle(font.overlay, true);
    }

    static void heading(TextView view) {
        apply(view, KEY_HEADING);
    }

    static void body(TextView view) {
        apply(view, KEY_APP);
    }

    private static void apply(TextView view, String key) {
        Context context = view.getContext();
        AppearanceFont font = read(context, key);
        if (font.resource == 0) return;
        Typeface base = ResourcesCompat.getFont(context, font.resource);
        if (base == null) return;
        Typeface original = view.getTypeface();
        if (original != null && Build.VERSION.SDK_INT >= 28) {
            view.setTypeface(Typeface.create(base, original.getWeight(), original.isItalic()));
        } else {
            view.setTypeface(base, original == null ? Typeface.NORMAL : original.getStyle());
        }
    }
}
