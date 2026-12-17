package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;

/**
 * App-wide lifecycle hook. Native UI ordering lives in UiFoundationCoordinator so application
 * startup is no longer coupled to every visual/responsive controller.
 */
public final class CrazyShitApplication extends Application implements androidx.work.Configuration.Provider {
    private final java.util.concurrent.ExecutorService workExecutor=java.util.concurrent.Executors.newFixedThreadPool(
            GalleryIndexQueue.MAX_ACTIVE+2);
    @Override public androidx.work.Configuration getWorkManagerConfiguration(){
        return new androidx.work.Configuration.Builder().setExecutor(workExecutor).build();
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) ShowsWordmark.trim();
        if (level == TRIM_MEMORY_UI_HIDDEN) ZeroChillDiagnostics.background();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ZeroChillDiagnostics.initialize(this);
        CrashReporter.install(this);
        AppPerformance.begin();
        long initializationAt = android.os.SystemClock.elapsedRealtime();
        android.os.Trace.beginSection("zc.startup.application");

        SharedPreferences appPrefs = getSharedPreferences("app_prefs", MODE_PRIVATE);
        StartupWizardPolicy.markFreshStorageIfEmpty(appPrefs);

        PlaybackHistoryStore.initializeAsync(this);
        RemoteSourceConfigManager.initialize(this);
        RemoteSourceConfigManager.refreshInBackground(this);
        AnalyticsTracker.initialize(this);
        ZeroChillPushNotificationPresenter.initialize(this);
        ZeroChillPushRegistration.initialize(this);
        boolean needsMigration = appPrefs.getBoolean("minimize_on_back", true)
                || appPrefs.getBoolean("swipe_down_minimize", true)
                || appPrefs.contains("collapse_header_enabled")
                || !appPrefs.contains("native_view_home")
                || !appPrefs.contains("native_view_collection")
                || !appPrefs.contains("oled_black_enabled")
                || !appPrefs.contains(NotificationCoordinator.PREF_NEW_VIDEO_ALERTS)
                || !appPrefs.contains(NotificationCoordinator.PREF_CRAZYSHIT_ALERTS)
                || !appPrefs.contains(NotificationCoordinator.PREF_EFUKT_ALERTS)
                || !appPrefs.contains(NotificationCoordinator.PREF_UPDATE_ALERTS)
                || !appPrefs.contains(NotificationCoordinator.PREF_SHOW_TITLES)
                || !appPrefs.contains(NotificationCoordinator.PREF_FREQUENCY_HOURS)
                || appPrefs.contains("auto_update_enabled");
        if (needsMigration) migratePreferences(appPrefs);

        AppShortcuts.publishAsync(this);
        boolean startupWizardPending = StartupWizardPolicy.shouldShow(this);
        if (!startupWizardPending) {
            NotificationCoordinator.initialize(this);
        }

        SmartCacheAutomation.initialize(this);
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityPreCreated(Activity activity, Bundle savedInstanceState) {
                AppearanceTheme.applyRuntimeTheme(activity);
                PhoneOrientationPolicy.applyBrowsingOrientation(activity);
            }

            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                PhoneOrientationPolicy.applyBrowsingOrientation(activity);
                UiFoundationCoordinator.onActivityCreated(activity, savedInstanceState);
                AnalyticsTracker.onActivityCreated(activity, savedInstanceState);
            }

            @Override
            public void onActivityStarted(Activity activity) {
                GuidedPopups.activityStarted(activity);
                RatingFeedbackPrompt.onActivityStarted(activity);
                AnalyticsTracker.onStarted(activity);
                AppPerformance.started(activity);
            }

            @Override
            public void onActivityResumed(Activity activity) {
                PhoneOrientationPolicy.applyBrowsingOrientation(activity);
                ZeroChillToast.onResumed(activity);
                CrashReporter.resumed(activity);
                boolean setupComplete = !StartupWizardPolicy.shouldShow(activity);
                if (setupComplete) {
                    NotificationCoordinator.onAppForeground(activity);
                }
                UiFoundationCoordinator.onActivityResumed(activity);
                if (setupComplete) SocialActivityCoordinator.onResumed(activity);
            }

            @Override
            public void onActivityPaused(Activity activity) {
                CrashReporter.paused();
                ZeroChillToast.onPaused(activity);
                SocialActivityCoordinator.onPaused(activity);
                UiFoundationCoordinator.onActivityPaused(activity);
            }

            @Override
            public void onActivityStopped(Activity activity) {
                GuidedPopups.activityStopped(activity);
                RatingFeedbackPrompt.onActivityStopped(activity);
                AnalyticsTracker.onStopped(activity);
                AppPerformance.stopped(activity);
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
                PhoneOrientationPolicy.onActivityDestroyed(activity);
                UiFoundationCoordinator.onActivityDestroyed(activity);
            }
        });
        android.os.Trace.endSection();
        AppPerformance.record("Application initialization", android.os.SystemClock.elapsedRealtime() - initializationAt);
    }

    private void migratePreferences(SharedPreferences appPrefs) {
        SharedPreferences.Editor migration = appPrefs.edit()
                .putBoolean("minimize_on_back", false)
                .putBoolean("swipe_down_minimize", false)
                .remove("collapse_header_enabled");
        if (!appPrefs.contains("native_view_home"))
            migration.putInt("native_view_home", NativeFeedAdapter.VIEW_LIST);
        if (!appPrefs.contains("native_view_collection"))
            migration.putInt("native_view_collection", NativeFeedAdapter.VIEW_LIST);
        if (!appPrefs.contains("oled_black_enabled"))
            migration.putBoolean("oled_black_enabled", true);
        if (!appPrefs.contains(NotificationCoordinator.PREF_NEW_VIDEO_ALERTS))
            migration.putBoolean(NotificationCoordinator.PREF_NEW_VIDEO_ALERTS, true);
        if (!appPrefs.contains(NotificationCoordinator.PREF_CRAZYSHIT_ALERTS))
            migration.putBoolean(NotificationCoordinator.PREF_CRAZYSHIT_ALERTS, true);
        if (!appPrefs.contains(NotificationCoordinator.PREF_EFUKT_ALERTS))
            migration.putBoolean(NotificationCoordinator.PREF_EFUKT_ALERTS, true);
        if (!appPrefs.contains(NotificationCoordinator.PREF_UPDATE_ALERTS))
            migration.putBoolean(NotificationCoordinator.PREF_UPDATE_ALERTS,
                    appPrefs.getBoolean("auto_update_enabled", true));
        if (!appPrefs.contains(NotificationCoordinator.PREF_SHOW_TITLES))
            migration.putBoolean(NotificationCoordinator.PREF_SHOW_TITLES, true);
        if (!appPrefs.contains(NotificationCoordinator.PREF_FREQUENCY_HOURS))
            migration.putInt(NotificationCoordinator.PREF_FREQUENCY_HOURS, 1);
        migration.remove("auto_update_enabled").apply();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        UiFoundationCoordinator.onConfigurationChanged();
    }
}
