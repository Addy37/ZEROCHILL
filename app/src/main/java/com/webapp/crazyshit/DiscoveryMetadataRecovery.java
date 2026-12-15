package com.webapp.crazyshit;

import android.content.Context;

/** Opt-in, reversible local metadata isolation. Never clears an existing preference file. */
final class DiscoveryMetadataRecovery {
    private static final String PREFS = "discovery_metadata_recovery_v1";
    private static final String ENABLED = "enabled";
    private static Boolean active;
    private DiscoveryMetadataRecovery() { }

    static synchronized boolean active(Context context) {
        if (active == null) active = requested(context);
        return active;
    }

    static boolean requested(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, 0).getBoolean(ENABLED, false);
    }

    /** Pin the running process to its existing namespace; take effect on the next process start. */
    static synchronized boolean request(Context context, boolean enabled) {
        active(context);
        return context.getApplicationContext().getSharedPreferences(PREFS, 0)
                .edit().putBoolean(ENABLED, enabled).commit();
    }

    static String namespace(Context context, String original) {
        return active(context) ? recoveryName(original) : original;
    }

    static String recoveryName(String original) {
        return original + "_recovery_v1";
    }
}
