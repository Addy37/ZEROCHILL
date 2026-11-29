package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Install-local guide state and the preferences explicitly changed during the wizard. */
final class SmartCacheGuide {
    private static final String STORE = "guided_experience";
    private static final String INTRODUCED = "smart_cache_introduced";
    static final String LEGACY_CREATOR_TIP = "creator_prepare_tip_seen_v1";
    static final String INTRO = "Prepare creator galleries so their items and previews are ready when you return.";
    static final String PREPARE = "Tap Prepare gallery on a creator or Add galleries here.";
    private SmartCacheGuide() {}

    static boolean introduced(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE).getBoolean(INTRODUCED, false)
                || context.getSharedPreferences("smart_cache_settings", Context.MODE_PRIVATE)
                .getBoolean(LEGACY_CREATOR_TIP, false);
    }

    static void markIntroduced(Context context) {
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().putBoolean(INTRODUCED, true).apply();
    }

    static boolean offerDashboardIntro(Context context, boolean hasExistingQueue) {
        return !hasExistingQueue && !introduced(context);
    }

    static void showHelp(Activity activity, boolean fromDashboard) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout text = new LinearLayout(activity);
        text.setOrientation(LinearLayout.VERTICAL);
        int padding = ZeroChillUi.dimension(activity, R.dimen.zc_space_xl);
        text.setPadding(padding, padding / 2, padding, padding / 2);
        scroll.addView(text);
        section(text, "Prepare a gallery", INTRO + " " + PREPARE
                + " Prepared items and previews use cache storage. Video playback still uses its source.");
        section(text, "Automatic preparation", "You choose whether to prepare favorites, creators you visit often, or checks for new content. Set these in Smart Cache settings.");
        section(text, "Connection, battery and storage", "Use Wi-Fi only, Only while charging, Protect battery and the storage limit to choose when preparation can run. Adaptive Turbo adjusts available slots as conditions change.");
        section(text, "Pause or resume", "Use the dashboard’s pause control to pause background preparation and resume from saved progress. The dashboard shows what is waiting and why.");
        ZeroChillDialog.Builder dialog = new ZeroChillDialog.Builder(activity);
        dialog.setTitle("Smart Cache help").setView(scroll).setPositiveButton("Done", null);
        if (!fromDashboard) dialog.setNeutralButton("Open dashboard", (ignored, which) ->
                activity.startActivity(new Intent(activity, SmartCacheActivity.class)));
        dialog.show();
        markIntroduced(activity);
    }

    private static void section(LinearLayout host, String title, String body) {
        Context context = host.getContext();
        TextView heading = new TextView(context);
        heading.setText(title);
        heading.setTextColor(AppearanceTheme.accent(context));
        heading.setTextSize(16);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        host.addView(heading, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView copy = new TextView(context);
        copy.setText(body);
        copy.setTextColor(AppearanceTheme.primaryText(context));
        copy.setTextSize(14);
        int spacing = ZeroChillUi.dimension(context, R.dimen.zc_space_lg);
        copy.setPadding(0, spacing / 4, 0, spacing);
        host.addView(copy);
    }

    static final class Setup {
        private final Bundle choices;

        Setup(Bundle saved) {
            choices = saved == null ? new Bundle() : new Bundle(saved);
        }

        boolean current(Context context, String option) {
            return choices.getBoolean(option, SmartCacheAutomation.FAVORITES.equals(option)
                    ? SmartCacheAutomation.enabled(context, option) : SmartCachePolicy.enabled(context, option));
        }

        void choose(String option, boolean enabled) { choices.putBoolean(option, enabled); }

        Bundle snapshot() { return new Bundle(choices); }

        void apply(Context context) {
            for (String option : new String[] {SmartCachePolicy.WIFI_ONLY, SmartCachePolicy.CHARGING_ONLY,
                    SmartCachePolicy.PROTECT_BATTERY}) {
                if (choices.containsKey(option)) SmartCachePolicy.set(context, option, choices.getBoolean(option));
            }
            if (choices.containsKey(SmartCacheAutomation.FAVORITES)) {
                context.getSharedPreferences("smart_cache_settings", Context.MODE_PRIVATE).edit()
                        .putBoolean(SmartCacheAutomation.FAVORITES, choices.getBoolean(SmartCacheAutomation.FAVORITES))
                        .apply();
                SmartCacheAutomation.schedule(context, true);
            }
        }
    }
}
