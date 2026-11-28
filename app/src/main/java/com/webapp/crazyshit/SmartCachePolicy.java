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
        boolean charging = battery != null && battery.isCharging();
        int percent = battery == null ? -1 : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        boolean low = (percent >= 0 && percent <= 15) || (power != null && power.isPowerSaveMode());
        return GalleryIndexQueue.blocked(enabled(context, PAUSED), connected,
                enabled(context, WIFI_ONLY), wifi, enabled(context, CHARGING_ONLY), charging,
                enabled(context, PROTECT_BATTERY), low, thermal);
    }
}
