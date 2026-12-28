package com.webapp.crazyshit;

import androidx.activity.ComponentActivity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

public class SettingsActivity extends ComponentActivity {
    public static final String EXTRA_CHECK_FOR_UPDATES = "check_for_updates";
    public static final String EXTRA_SECTION = "settings_section";
    private SettingsComposeScreen.Navigation navigation;
    private static final int EXPORT_DIAGNOSTICS = 8652;

    private SharedPreferences prefs;
    private AppUpdater appUpdater;
    private AppBackupController backup;
    private SettingsComposeScreen.Item notificationStatusView;
    private SettingsComposeScreen.Item sourceConfigStatusView;
    private static final int PICK_DOWNLOAD_FOLDER = 8310;
    private SettingsComposeScreen.Item downloadLocationView;
    private String renderedAppearanceSignature;
    private String appliedNativeAppearance;
    private boolean notificationReceiverRegistered;

    private final BroadcastReceiver notificationCheckReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (notificationStatusView != null) {
                notificationStatusView.setSubtitle(
                        NotificationCoordinator.statusSummary(SettingsActivity.this)
                );
            }
            if (intent != null
                    && intent.getBooleanExtra(NotificationCoordinator.EXTRA_MANUAL_CHECK, false)) {
                ZeroChillToast.makeText(
                        SettingsActivity.this,
                        "Creator update check finished.",
                        ZeroChillToast.LENGTH_SHORT
                ).show();
            }
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("app_prefs", MODE_PRIVATE);
        appUpdater = new AppUpdater(this);
        backup = new AppBackupController(this);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        ZeroChillUi.applySystemBars(this);
        String page = state != null ? state.getString("settings_page", "")
                : getIntent().getStringExtra(EXTRA_SECTION);
        if (getIntent().getBooleanExtra(EXTRA_CHECK_FOR_UPDATES, false)) page = "App & system";
        navigation = new SettingsComposeScreen.Navigation(page == null ? "" : page);
        if (state != null) {
            navigation.open(navigation.getPage(), state.getString("settings_target", ""));
            navigation.setQuery(state.getString("settings_query", ""));
        }
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { navigateBack(); }
        });
        buildUi();
        renderedAppearanceSignature = AppearanceTheme.signature(this);
        appliedNativeAppearance = AppearanceTheme.nativeSignature(this);

        if (getIntent().getBooleanExtra(EXTRA_CHECK_FOR_UPDATES, false)) {
            getIntent().removeExtra(EXTRA_CHECK_FOR_UPDATES);
            getWindow().getDecorView().postDelayed(() -> {
                if (appUpdater != null) appUpdater.check(true);
            }, 250L);
        }
    }

    private final java.util.List<SettingsComposeScreen.Section> settingsSections = new java.util.ArrayList<>();

    /** Keep all original actions and preference keys; only the presentation changes. */
    private void buildUi() {
        settingsSections.clear();

        // This ordered registry is the single source for browsing and search.
        SettingsComposeScreen.Section privacy = addGroup("Account & privacy",
                "Profile, security and privacy", R.drawable.ic_more_account, true, null);
        SettingsComposeScreen.Section appearance = addGroup("Appearance",
                "Colors, glass and motion", R.drawable.ic_more_view_style, false,
                () -> openAppearance(false));
        SettingsComposeScreen.Section content = addGroup("Content & playback",
                "Preferences, preloading and blocked creators", R.drawable.ic_player_play);
        SettingsComposeScreen.Section smartCache = addGroup("Smart Cache",
                "Gallery preparation and automation", R.drawable.ic_smart_cache_bolt);
        SettingsComposeScreen.Section library = addGroup("Library & storage",
                "Downloads, history and backups", R.drawable.ic_more_library);
        SettingsComposeScreen.Section notifications = addGroup("Notifications",
                "Messages, creators and app alerts", R.drawable.ic_more_update);
        SettingsComposeScreen.Section system = addGroup("App & system",
                "Updates and diagnostics", R.drawable.ic_more_settings);
        SettingsComposeScreen.Section help = addGroup("Help & support",
                "Guides, feedback and startup tour", R.drawable.ic_more_help);
        SettingsComposeScreen.Section about = addGroup("About",
                "Version, release notes and support", R.drawable.ic_more_help);

        notifications.group("Account alerts");
        addAction(notifications, "Account notification preferences",
                "Comment replies, likes, direct messages, message previews, grouping, creator and app alerts.", "",
                () -> startActivity(new Intent(this, ZeroChillSocialSettingsActivity.class)
                        .putExtra(ZeroChillSocialSettingsActivity.EXTRA_MODE, ZeroChillSocialSettingsActivity.MODE_NOTIFICATIONS)));
        notifications.group("Creator updates");
        addSwitch(
                notifications,
                "Favorite creator updates",
                "Device alert for new content from favorite creators.",
                NotificationCoordinator.PREF_NEW_VIDEO_ALERTS,
                true
        );
        addAction(
                notifications,
                "Check frequency",
                "",
                NotificationCoordinator.frequencySummary(this),
                this::showNotificationFrequencyChoices
        );
        notificationStatusView = addAction(
                notifications,
                "Check creator updates",
                NotificationCoordinator.statusSummary(this),
                "",
                this::checkNotificationsNow
        );
        notifications.group("App alerts");
        addSwitch(
                notifications,
                "App update alerts",
                "Device alert when a new ZeroChill build is ready.",
                NotificationCoordinator.PREF_UPDATE_ALERTS,
                true
        );
        system.group("App updates");
        addAction(
                system,
                "Check for app update",
                "Installed version " + BuildConfig.VERSION_NAME,
                "",
                () -> {
                    if (appUpdater != null) appUpdater.check(true);
                }
        );
        if (getPackageName().endsWith(".dev")) {
            system.group("Beta tools");
            addAction(
                    system,
                    "Preview update experience",
                    "Test the floating update card, progress bar, and ready state. No APK is installed.",
                    "",
                    () -> {
                        AppUpdater.requestPreviewOnNextResume(this);
                        Intent intent = getPackageManager().getLaunchIntentForPackage(getPackageName());
                        if (intent != null) {
                            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                            startActivity(intent);
                        }
                        finish();
                    }
            );
        }

        content.group("Content");
        addAction(content, "Content preference", ContentPreference.get(this).label, "",
                () -> ContentPreferenceUi.chooseInSettings(this, this::recreate));
        addAction(content, "Video quality", "Limit resolution on adaptive streams. Single-file videos keep their original quality.",
                PlaybackQuality.label(this), () -> PlaybackQuality.choose(this, this::recreate));

        content.group("ShitTok");
        SettingsComposeScreen.Section playback = content;
        addAction(
                playback,
                "ShitTok preloading",
                "",
                ChaosPreloadPolicy.summary(this),
                this::showChaosPreloadChoices
        );
        addAction(
                playback,
                "Blocked ShitTok creators",
                "Unblock OnlyFap creators hidden from ShitTok.",
                ShitTokBlockedCreatorStore.summary(this),
                this::showBlockedShitTokCreators
        );

        addAction(appearance, "Customize appearance", "Themes, accent colors, glass, motion and animations.", "",
                () -> openAppearance(false));
        // Search opens the real Appearance control, not a second copy of the preference.
        addAction(appearance, "Haptic feedback", "Touch vibration and feedback.", "",
                () -> openAppearance(true));

        about.group("Release notes");
        addAction(about, "What’s New", "Highlights for your installed version.", "",
                () -> WhatsNewDialog.show(this, false));
        about.group("Support development");
        addAction(about, "Support development", "GitHub Sponsors or Cash App.", "",
                () -> LandscapeMoreDialog.createSupportDialog(this).show());
        help.group("Get support");
        addAction(help, "Feedback & support", "Send feedback or view your existing conversations.", "",
                () -> startActivity(new Intent(this, FeedbackActivity.class)));
        smartCache.group("Preparation");
        addAction(smartCache, "Smart Cache dashboard", "Preparation queue, previews and cache storage.", "",
                () -> GalleryIndexWorker.showQueue(this));
        addAction(smartCache, "Smart Cache help", "Gallery preparation, automatic options and storage limits.", "",
                () -> SmartCacheGuide.showHelp(this, false));
        help.group("Learn ZEROCHILL");
        addAction(help, "Gestures & playback", "ShitTok, player and gallery controls.", "",
                () -> GestureGuideDialog.show(this));
        addAction(
                help,
                "Startup tour",
                "Replay the ZEROCHILL introduction without resetting your data.",
                "",
                () -> {
                    Intent intent = new Intent(this, StartupWizardActivity.class);
                    intent.putExtra(StartupWizardPolicy.EXTRA_PREVIEW, true);
                    startActivity(intent);
                }
        );

        library.group("Downloads");
        addAction(library, "Downloads", "Manage downloaded videos and active transfers.", "",
                () -> startActivity(new Intent(this, DownloadedActivity.class)));
        downloadLocationView = addAction(library, "Download location", DownloadDestination.label(this), "",
                this::pickDownloadFolder);
        addAction(library, "Restore default location", "Use Android's Downloads folder for new downloads.", "",
                () -> {
                    DownloadDestination.reset(this);
                    refreshDownloadLocation();
                });
        library.group("Backup");
        addAction(
                library,
                "Backup & restore",
                "Save or restore favorites, Watch Later and settings.",
                "",
                this::showBackupRestore
        );
        library.group("Clear local data");
        addAction(
                library,
                "Manage history & Watch Later",
                "Clear local viewing or saved-item data.",
                "",
                this::showManageLibraryData
        );

        privacy.group("Account & security");
        addAction(privacy, "Your account", "ZEROCHILL ID, profile and account security.", "",
                () -> startActivity(new Intent(this, ZeroChillAccountActivity.class)));
        addAction(privacy, "Blocked users", "Manage accounts you have blocked.", "",
                () -> startActivity(new Intent(this, ZeroChillSocialSettingsActivity.class)
                        .putExtra(ZeroChillSocialSettingsActivity.EXTRA_MODE, ZeroChillSocialSettingsActivity.MODE_BLOCKED)));
        privacy.group("Clear local data");
        addAction(
                privacy,
                "Clear site data",
                "Sign out of websites and remove cookies and local storage.",
                "",
                this::confirmClearSiteData
        );

        system.group("Local metadata recovery");
        addAction(system, "Repair local discovery data",
                "Use a fresh discovery catalog without clearing saved data. Restart required.", "",
                () -> {
                    boolean enabled = DiscoveryMetadataRecovery.requested(this);
                    confirmDestructive(enabled ? "Return to original discovery data?" : "Repair local discovery data?",
                            "This changes only the discovery metadata used after a full app restart. Your original catalog, saved items and prepared data stay on the device. Force stop and reopen ZEROCHILL after confirming.",
                            () -> new Thread(() -> {
                                boolean saved = DiscoveryMetadataRecovery.request(this, !enabled);
                                runOnUiThread(() -> diagnosticsToast(saved
                                        ? "Setting saved. Force stop and reopen ZEROCHILL."
                                        : "Could not save the recovery setting. Nothing changed."));
                            }, "metadata-recovery").start());
                });
        system.group("Diagnostics");
        addAction(system, "ZEROCHILL Advanced Diagnostics", "Review bounded local reports for each subsystem.", "",
                this::showDiagnostics);
        system.addSwitch("Detailed troubleshooting", "Record extra decision checkpoints locally. No content URLs, search text or credentials.",
                ZeroChillDiagnostics.detailed(), checked -> {
                    ZeroChillDiagnostics.setDetailed(this, checked);
                    haptic(getWindow().getDecorView());
                });
        addAction(system, "Copy diagnostics", "Copy the redacted report to the clipboard.", "",
                () -> copyDiagnostics(ZeroChillDiagnostics.report()));
        addAction(system, "Export diagnostics", "Save a text report to a location you choose.", "", this::exportDiagnostics);
        addAction(system, "Clear diagnostic history", "Remove local events without changing downloads or Smart Cache jobs.", "",
                () -> confirmDestructive("Clear diagnostic history?", "This clears the local report. Existing support conversations and job records stay.",
                        () -> { ZeroChillDiagnostics.clear(); diagnosticsToast("Diagnostic history cleared."); }));
        sourceConfigStatusView = addAction(
                system,
                "Source configuration",
                sourceConfigSummary(),
                "",
                this::showSourceConfigDetails
        );
        addAction(
                system,
                "Performance details",
                "Loading and scrolling timings from this session.",
                "",
                this::showPerformanceDetails
        );
        addAction(
                system,
                "Test notification",
                "Preview a ZeroChill update alert and check notification access.",
                "",
                () -> NotificationCoordinator.showTestNotification(this)
        );

        SettingsComposeScreen.mount(this, new java.util.ArrayList<>(settingsSections), navigation);
    }

    void navigateBack() {
        if (navigation != null && navigation.back()) return;
        finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (navigation != null) {
            state.putString("settings_page", navigation.getPage());
            state.putString("settings_target", navigation.getTarget());
            state.putString("settings_query", navigation.getQuery());
        }
        super.onSaveInstanceState(state);
    }

    private SettingsComposeScreen.Section addGroup(String title, String summary, int icon) {
        return addGroup(title, summary, icon, false, null);
    }

    private SettingsComposeScreen.Section addGroup(String title, String summary, int icon,
                                                    boolean featured, Runnable directAction) {
        SettingsComposeScreen.Section section =
                new SettingsComposeScreen.Section(title, summary, icon, featured, directAction);
        settingsSections.add(section);
        return section;
    }

    private void openAppearance(boolean focusHaptics) {
        startActivity(new Intent(this, AppearanceActivity.class)
                .putExtra(AppearanceActivity.EXTRA_FOCUS_HAPTICS, focusHaptics));
    }

    private void addSwitch(
            SettingsComposeScreen.Section group,
            String title,
            String subtitle,
            String key,
            boolean defaultValue
    ) {
        group.addSwitch(title, subtitle, prefs.getBoolean(key, defaultValue), checked -> {
            prefs.edit().putBoolean(key, checked).apply();
            haptic(getWindow().getDecorView());

            if (NotificationCoordinator.isNotificationPreference(key)) {
                NotificationCoordinator.onPreferencesChanged(this);
                if (checked && (NotificationCoordinator.PREF_NEW_VIDEO_ALERTS.equals(key)
                        || NotificationCoordinator.PREF_UPDATE_ALERTS.equals(key))) {
                    NotificationCoordinator.requestPermissionFromSettings(this);
                }
            }
        });
    }

    private SettingsComposeScreen.Item addAction(
            SettingsComposeScreen.Section group,
            String title,
            String subtitle,
            String trailing,
            Runnable action
    ) {
        return group.addAction(title, subtitle, trailing, () -> {
            haptic(getWindow().getDecorView());
            action.run();
        });
    }

    private void checkNotificationsNow() {
        if (notificationStatusView != null) {
            notificationStatusView.setSubtitle("Checking favorite creators…");
        }
        boolean queued = NotificationCoordinator.checkNow(this) != null;
        if (!queued && notificationStatusView != null) {
            notificationStatusView.setSubtitle("Notification scheduler is unavailable. Try again.");
        }
        ZeroChillToast.makeText(
                this,
                queued ? "Checking supported creator sources."
                        : "Couldn't start the notification check. Try again.",
                ZeroChillToast.LENGTH_SHORT
        ).show();
    }

    private void showBackupRestore() {
        String[] actions = {"Export backup", "Restore backup"};
        new ZeroChillDialog.Builder(this).bottom()
                .setTitle("Backup & restore")
                .setItems(actions, (dialog, which) -> {
                    if (which == 0) backup.exportFile();
                    else backup.importFile();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showManageLibraryData() {
        String[] actions = {"Clear watch history", "Clear Watch Later"};
        new ZeroChillDialog.Builder(this).bottom()
                .setTitle("Manage history & Watch Later")
                .setItems(actions, (dialog, which) -> {
                    if (which == 0) {
                        confirmDestructive(
                                "Clear watch history?",
                                "This removes watched and Continue Watching state from this device.",
                                () -> {
                                    PlaybackHistoryStore.clear(this);
                                    ZeroChillToast.makeText(
                                            this,
                                            "Watch history cleared.",
                                            ZeroChillToast.LENGTH_SHORT
                                    ).show();
                                }
                        );
                    } else {
                        confirmDestructive(
                                "Clear Watch Later?",
                                "This removes every item saved to Watch Later on this device.",
                                () -> {
                                    FavoriteStore.clear(this);
                                    ZeroChillToast.makeText(
                                            this,
                                            "Watch Later cleared.",
                                            ZeroChillToast.LENGTH_SHORT
                                    ).show();
                                }
                        );
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmClearSiteData() {
        confirmDestructive(
                "Clear site data?",
                "This signs you out of websites and removes their cookies and local storage.",
                () -> {
                    CookieManager.getInstance().removeAllCookies(
                            value -> CookieManager.getInstance().flush()
                    );
                    WebStorage.getInstance().deleteAllData();
                    ZeroChillToast.makeText(this, "Site data cleared.", ZeroChillToast.LENGTH_SHORT).show();
                }
        );
    }

    private void confirmDestructive(String title, String message, Runnable action) {
        new ZeroChillDialog.Builder(this).destructive()
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear", (dialog, which) -> action.run())
                .show();
    }

    private void diagnosticsToast(String message) {
        if (!isFinishing() && !isDestroyed()) ZeroChillToast.makeText(this, message, ZeroChillToast.LENGTH_SHORT).show();
    }

    private void showDiagnostics() {
        ZeroChillDiagnostics.Area[] areas = ZeroChillDiagnostics.Area.values();
        String[] choices = new String[areas.length + 1];
        choices[0] = "All subsystems";
        for (int i = 0; i < areas.length; i++) choices[i + 1] = areas[i].label;
        new ZeroChillDialog.Builder(this).setTitle("ZEROCHILL Advanced Diagnostics")
                .setItems(choices, (dialog, which) -> showDiagnosticReport(choices[which],
                        which == 0 ? ZeroChillDiagnostics.report() : ZeroChillDiagnostics.report(areas[which - 1])))
                .setNegativeButton("Close", null).show();
    }

    private void showDiagnosticReport(String title, String report) {
        TextView details = new TextView(this);
        details.setText(report);
        details.setTextColor(AppearanceTheme.primaryText(this));
        details.setTextSize(13);
        details.setTextIsSelectable(true);
        details.setPadding(dp(20), dp(12), dp(20), dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(details);
        new ZeroChillDialog.Builder(this).setTitle(title).setView(scroll)
                .setNeutralButton("Copy", (dialog, which) -> copyDiagnostics(report))
                .setPositiveButton("Close", null).show();
    }

    private void copyDiagnostics(String report) {
        try {
            android.content.ClipData clip = android.content.ClipData.newPlainText("ZEROCHILL diagnostics", report);
            android.os.PersistableBundle extras = new android.os.PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
            if (android.os.Build.VERSION.SDK_INT < 33) diagnosticsToast("Diagnostics copied.");
        } catch (RuntimeException unavailable) {
            diagnosticsToast("Could not copy diagnostics.");
        }
    }

    private void exportDiagnostics() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                    .putExtra(Intent.EXTRA_TITLE, "ZEROCHILL-diagnostics.txt"), EXPORT_DIAGNOSTICS);
        } catch (android.content.ActivityNotFoundException unavailable) {
            diagnosticsToast("No file picker available.");
        }
    }

    private void showPerformanceDetails() {
        String report = ShitTokPoolDiagnostics.userReport();
        TextView details = new TextView(this);
        details.setText(report);
        details.setTextColor(UiPalette.TEXT_PRIMARY);
        details.setTextSize(12);
        details.setTextIsSelectable(true);
        details.setPadding(dp(20), dp(12), dp(20), dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(details);
        new ZeroChillDialog.Builder(this)
                .setTitle("Performance details")
                .setView(scroll)
                .setNeutralButton("Copy diagnostics", (dialog, which) -> {
                    android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                            getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("ZEROCHILL diagnostics", report));
                        ZeroChillToast.makeText(this, "Diagnostics copied.", ZeroChillToast.LENGTH_SHORT).show();
                    }
                })
                .setPositiveButton("Close", null)
                .show();
    }

    private String sourceConfigSummary() {
        RemoteSourceConfigManager.initialize(this);
        SourceConfig config = RemoteSourceConfigManager.snapshotOrNull();
        if (config == null) {
            return RemoteSourceConfigManager.statusSummary(this);
        }
        return "v" + config.configVersion
                + " • "
                + RemoteSourceConfigManager.statusSummary(this);
    }

    private String sourceConfigDetails() {
        RemoteSourceConfigManager.initialize(this);
        SourceConfig config = RemoteSourceConfigManager.snapshotOrNull();
        if (config == null) {
            return "No active source configuration.\n\nStatus: "
                    + RemoteSourceConfigManager.statusSummary(this);
        }

        return "Active config: v"
                + config.configVersion
                + " • "
                + RemoteSourceConfigManager.activeOrigin()
                + "\nKill switches: "
                + onOff(config.sourceKillSwitchesEnabled)
                + "\nFallbacks: "
                + onOff(config.fallbacksEnabled)
                + "\n\nFapello: "
                + onOff(config.fapello.enabled)
                + "\nBunkr: "
                + onOff(config.bunkr.enabled)
                + "\nWikiFeet X: "
                + onOff(config.wikiFeetX.enabled)
                + "\n\nStatus: "
                + RemoteSourceConfigManager.statusSummary(this);
    }

    private String onOff(boolean enabled) {
        return enabled ? "ON" : "OFF";
    }

    private void showSourceConfigDetails() {
        new ZeroChillDialog.Builder(this)
                .setTitle("Source configuration")
                .setMessage(sourceConfigDetails())
                .setNeutralButton(
                        "Refresh now",
                        (dialog, which) -> checkSourceConfigNow()
                )
                .setPositiveButton("Close", null)
                .show();
    }

    private void checkSourceConfigNow() {
        if (sourceConfigStatusView != null) {
            sourceConfigStatusView.setSubtitle("Refreshing source configuration…");
        }
        RemoteSourceConfigManager.refreshNow(this, success -> {
            if (sourceConfigStatusView != null) {
                sourceConfigStatusView.setSubtitle(sourceConfigSummary());
            }
            ZeroChillToast.makeText(
                    this,
                    success
                            ? "Source configuration refreshed."
                            : "Source configuration refresh failed.",
                    ZeroChillToast.LENGTH_SHORT
            ).show();
        });
    }

    private void showBlockedShitTokCreators() {
        java.util.List<ShitTokBlockedCreatorStore.BlockedCreator> blocked =
                ShitTokBlockedCreatorStore.all(this);
        if (blocked.isEmpty()) {
            ZeroChillToast.makeText(
                    this,
                    "No creators are blocked from ShitTok.",
                    ZeroChillToast.LENGTH_SHORT
            ).show();
            return;
        }

        String[] labels = new String[blocked.size()];
        for (int i = 0; i < blocked.size(); i++) labels[i] = blocked.get(i).label;
        new ZeroChillDialog.Builder(this).bottom()
                .setTitle("Blocked ShitTok creators")
                .setItems(labels, (dialog, which) -> {
                    if (which < 0 || which >= blocked.size()) return;
                    ShitTokBlockedCreatorStore.BlockedCreator creator = blocked.get(which);
                    ShitTokBlockedCreatorStore.unblock(this, creator.key);
                    ZeroChillToast.makeText(
                            this,
                            "Unblocked " + creator.label + ".",
                            ZeroChillToast.LENGTH_SHORT
                    ).show();
                    dialog.dismiss();
                    recreate();
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showChaosPreloadChoices() {
        String[] choices = {
                "Full",
                "Wi-Fi / unmetered only",
                "Minimal"
        };
        new ZeroChillDialog.Builder(this).bottom()
                .setTitle("ShitTok preloading")
                .setSingleChoiceItems(
                        choices,
                        ChaosPreloadPolicy.selectedIndex(this),
                        (dialog, which) -> {
                            ChaosPreloadPolicy.setMode(
                                    this,
                                    ChaosPreloadPolicy.modeForIndex(which)
                            );
                            dialog.dismiss();
                            recreate();
                        }
                )
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showNotificationFrequencyChoices() {
        int selectedHours = prefs.getInt(
                NotificationCoordinator.PREF_FREQUENCY_HOURS,
                1
        );
        int selected = selectedHours >= 6 ? 2 : selectedHours >= 3 ? 1 : 0;
        String[] choices = {
                "Every hour",
                "Every 3 hours",
                "Every 6 hours"
        };

        new ZeroChillDialog.Builder(this).bottom()
                .setTitle("Creator update frequency")
                .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                    int hours = which == 2 ? 6 : which == 1 ? 3 : 1;
                    NotificationCoordinator.setFrequency(this, hours);
                    dialog.dismiss();
                    recreate();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private void haptic(View view) {
        if (!prefs.getBoolean("haptics_enabled", true)) return;
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void pickDownloadFolder() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(DownloadDestination.ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        try {
            startActivityForResult(picker, PICK_DOWNLOAD_FOLDER);
        } catch (RuntimeException unavailable) {
            ZeroChillToast.makeText(this, "No folder picker is available.", ZeroChillToast.LENGTH_SHORT).show();
        }
    }

    private void refreshDownloadLocation() {
        if (downloadLocationView != null) downloadLocationView.setSubtitle(DownloadDestination.label(this));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == EXPORT_DIAGNOSTICS) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                android.net.Uri target = data.getData();
                String report = ZeroChillDiagnostics.report();
                new Thread(() -> {
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
                        if (out == null) throw new java.io.IOException();
                        out.write(report.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    } catch (Exception error) {
                        runOnUiThread(() -> diagnosticsToast("Could not export diagnostics."));
                        return;
                    }
                    runOnUiThread(() -> diagnosticsToast("Diagnostics exported."));
                }, "diagnostics-export").start();
            }
            return;
        }
        if (requestCode == PICK_DOWNLOAD_FOLDER) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                try {
                    DownloadDestination.select(this, data.getData(), data.getFlags());
                    refreshDownloadLocation();
                } catch (RuntimeException unavailable) {
                    ZeroChillToast.makeText(this, "Couldn't retain access to that folder. Choose another folder.",
                            ZeroChillToast.LENGTH_LONG).show();
                }
            }
            return;
        }
        if (backup != null) {
            backup.onResult(requestCode, resultCode, data);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDownloadLocation();
        String currentNativeAppearance = AppearanceTheme.nativeSignature(this);
        if (appliedNativeAppearance != null && !appliedNativeAppearance.equals(currentNativeAppearance)) {
            recreate();
            return;
        }
        String currentAppearance = AppearanceTheme.signature(this);
        if (renderedAppearanceSignature != null && !renderedAppearanceSignature.equals(currentAppearance)) {
            ZeroChillUi.applySystemBars(this);
            buildUi();
            renderedAppearanceSignature = currentAppearance;
        }
        if (appUpdater != null) {
            appUpdater.onHostResume();
        }
        if (notificationStatusView != null) {
            notificationStatusView.setSubtitle(
                    NotificationCoordinator.statusSummary(this)
            );
        }
        if (sourceConfigStatusView != null) {
            sourceConfigStatusView.setSubtitle(sourceConfigSummary());
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!notificationReceiverRegistered) {
            ContextCompat.registerReceiver(
                    this,
                    notificationCheckReceiver,
                    new IntentFilter(NotificationCoordinator.ACTION_CHECK_FINISHED),
                    ContextCompat.RECEIVER_NOT_EXPORTED
            );
            notificationReceiverRegistered = true;
        }
    }

    @Override
    protected void onStop() {
        if (notificationReceiverRegistered) {
            unregisterReceiver(notificationCheckReceiver);
            notificationReceiverRegistered = false;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (appUpdater != null) {
            appUpdater.close();
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
