package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;

/** Local preparation preferences; checked at work boundaries, including existing queued work. */
final class SmartCachePolicy {
    static final String WIFI_ONLY = "wifi_only";
    static final String CHARGING_ONLY = "charging_only";
    static final String PROTECT_BATTERY = "protect_battery";
    static final String PAUSED = "paused";
    private SmartCachePolicy() {}
    private static long powerCheckedAt = -1;
    private static boolean externalPower;

    static synchronized void invalidatePowerState() {
        powerCheckedAt = -1;
    }

    // Consult the sticky battery snapshot rather than relying only on isCharging(),
    // which may be false while charge is limited or the battery is already full.
    // Bound binder queries even when multiple preview workers check policy.
    static synchronized boolean onExternalPower(Context context) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (powerCheckedAt >= 0 && now - powerCheckedAt < 1000) return externalPower;
        int plugged = -1;
        try {
            android.content.Intent state = context.getApplicationContext().registerReceiver(
                    null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
            if (state != null) plugged = state.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
        } catch (RuntimeException ignored) {}
        BatteryManager battery = context.getSystemService(BatteryManager.class);
        externalPower = GalleryIndexQueue.externalPower(plugged, battery != null && battery.isCharging());
        powerCheckedAt = now;
        return externalPower;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("smart_cache_settings", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context, String key) {
        return prefs(context).getBoolean(key, WIFI_ONLY.equals(key) || PROTECT_BATTERY.equals(key));
    }

    static void set(Context context, String key, boolean enabled) {
        prefs(context).edit().putBoolean(key, enabled).apply();
    }

    static String blocked(Context context, int thermal) {
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        Network network = connectivity == null ? null : connectivity.getActiveNetwork();
        NetworkCapabilities capabilities = network == null ? null : connectivity.getNetworkCapabilities(network);
        boolean connected = capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        boolean wifi = capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        BatteryManager battery = context.getSystemService(BatteryManager.class);
        PowerManager power = context.getSystemService(PowerManager.class);
        boolean charging = onExternalPower(context);
        int percent = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        boolean low = (percent >= 0 && percent <= 15) || (power != null && power.isPowerSaveMode());
        return GalleryIndexQueue.blocked(enabled(context, PAUSED), connected,
                enabled(context, WIFI_ONLY), wifi, enabled(context, CHARGING_ONLY), charging,
                enabled(context, PROTECT_BATTERY), low, thermal);
    }
}
