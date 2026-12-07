package com.webapp.crazyshit;

import android.content.Context;

import java.util.Locale;

/** Install-local Chaos choices. Bit assignments are part of the preference format. */
enum ChaosMix {
    CRAZYSHIT(1, "CrazyShit"),
    KAOTIC(2, "Kaotic"),
    EFUKT(4, "eFukt"),
    SHIT_SHOW(8, "ShitShow");

    static final String KEY = "shittok_chaos_mix";
    static final int DEFAULT = 15;
    final int bit;
    final String label;

    ChaosMix(int bit, String label) {
        this.bit = bit;
        this.label = label;
    }

    static int get(Context context) {
        int saved = ContentPreference.prefs(context).getInt(KEY, DEFAULT) & DEFAULT;
        return saved == 0 ? DEFAULT : saved;
    }

    static boolean set(Context context, int mask) {
        if (mask == 0 || (mask & DEFAULT) != mask || mask == get(context)) return false;
        ContentPreference.prefs(context).edit().putInt(KEY, mask).apply();
        return true;
    }

    boolean selected(int mask) { return (mask & bit) != 0; }

    boolean available() {
        SourceConfig config = RemoteSourceConfigManager.snapshotOrNull();
        return this != KAOTIC || config == null || config.kaotic.enabled;
    }

    boolean enabled(Context context) { return selected(get(context)) && available(); }

    static ChaosMix provider(String raw) {
        if (raw == null) return null;
        String source = raw.toLowerCase(Locale.US);
        if (source.contains("crazyshit")) return CRAZYSHIT;
        if (source.equals("kaotic") || source.endsWith("kaotic.com")) return KAOTIC;
        if (source.equals("efukt") || source.contains("efukt.")) return EFUKT;
        return source.equals("shit-show") ? SHIT_SHOW : null;
    }

    /** A returning session has already passed the category's source admission gate. */
    static boolean excludesAdmitted(Context context, NativeContentItem item) {
        ChaosMix provider = provider(ShitTokAspectPriority.sourceKey(item));
        return provider != null && !provider.enabled(context);
    }

    static boolean allows(Context context, NativeContentItem item) {
        ChaosMix provider = provider(ShitTokAspectPriority.sourceKey(item));
        return provider != null && provider.enabled(context);
    }
}
