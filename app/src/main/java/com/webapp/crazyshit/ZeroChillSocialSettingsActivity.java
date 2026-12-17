package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;

/** Account-scoped in-app alerts and blocked-user management. */
public final class ZeroChillSocialSettingsActivity extends Activity {
    static final String EXTRA_MODE = "zerochill_social_settings_mode";
    static final String MODE_NOTIFICATIONS = "notifications";
    static final String MODE_BLOCKED = "blocked";

    private LinearLayout content;
    private ProgressBar progress;
    private String accountId = "";
    private String mode = MODE_NOTIFICATIONS;
    private int generation;
    private boolean saving;
    private boolean updatingControls;
    private ZeroChillNotificationPreferences.Values preferenceValues;
    private final ArrayList<Switch> controls = new ArrayList<>();
    private final ArrayList<Switch> localControls = new ArrayList<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ZeroChillUi.applySystemBars(this);
        mode = MODE_BLOCKED.equals(getIntent().getStringExtra(EXTRA_MODE))
                ? MODE_BLOCKED : MODE_NOTIFICATIONS;
        buildShell();
        ResponsiveFitmentController.applySoon(this);
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!accountId.equals(ZeroChillSessionStore.currentUserId(this))) refresh();
    }

    @Override protected void onDestroy() {
        generation++;
        ResponsiveFitmentController.release(this);
        super.onDestroy();
    }

    private void buildShell() {
        LibraryDestinationChrome.prepareWindow(this);
        LinearLayout root = BrowseUi.screen(this);
        root.setBackgroundColor(AppearanceTheme.background(this));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10), 0, dp(20), 0);
        header.setMinimumHeight(dp(58));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));
        TextView back = label("‹", 31, AppearanceTheme.primaryText(this), false);
        back.setGravity(Gravity.CENTER);
        SecondaryScreenChrome.back(back, false);
        back.setOnClickListener(v -> finish());
        ZeroChillMotion.installPressFeedback(back);
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = label(MODE_BLOCKED.equals(mode) ? "Blocked users" : "Account notifications",
                19, AppearanceTheme.primaryText(this), true);
        title.setPadding(dp(6), dp(12), 0, dp(12));
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        SecondaryScreenChrome.header(header, title, false);
        LibrarySocialStyle.header(header, title, null);
        header.setPadding(dp(6), dp(6), dp(14), dp(6));
        title.setTextSize(21);

        FrameLayout body = new FrameLayout(this);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(24));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        progress = new ZeroChillProgressBar(this);
        ZeroChillUi.styleProgress(progress);
        FrameLayout.LayoutParams loading = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER);
        body.addView(progress, loading);
        setContentView(root);
        androidx.core.view.ViewCompat.requestApplyInsets(root);
    }

    private void refresh() {
        final int request = ++generation;
        accountId = ZeroChillSessionStore.currentUserId(this);
        content.removeAllViews();
        saving = false;
        if (accountId.isEmpty()) {
            progress.setVisibility(View.GONE);
            TextView message = label("Sign in to manage your social settings.", 15, AppearanceTheme.secondaryText(this), false);
            message.setGravity(Gravity.CENTER);
            LibrarySocialStyle.empty(message, R.drawable.ic_more_account);
            content.addView(message, new LinearLayout.LayoutParams(-1, -2));
            TextView signIn = action("SIGN IN");
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(48));
            params.topMargin = dp(16);
            content.addView(signIn, params);
            signIn.setOnClickListener(v -> startActivity(new Intent(this, ZeroChillAccountActivity.class)));
            return;
        }
        progress.setVisibility(View.VISIBLE);
        if (MODE_BLOCKED.equals(mode)) {
            ZeroChillSocialRepository.loadBlockedUsers(this, (users, error) ->
                    runOnUiThread(() -> {
                        if (!valid(request)) return;
                        progress.setVisibility(View.GONE);
                        if (error != null) showError(error, this::refresh);
                        else {
                            renderBlocked(users == null ? new ArrayList<>() : users, request);
                            ZeroChillMotion.staggerChildren(content, 0);
                        }
                    }));
        } else {
            ZeroChillNotificationPreferences.load(this, (values, error) ->
                    runOnUiThread(() -> {
                        if (!valid(request)) return;
                        progress.setVisibility(View.GONE);
                        if (error != null) showError(error, this::refresh);
                        else {
                            renderPreferences(values);
                            ZeroChillMotion.staggerChildren(content, 0);
                        }
                    }));
        }
    }

    private boolean valid(int request) {
        return !isFinishing() && !isDestroyed() && request == generation
                && accountId.equals(ZeroChillSessionStore.currentUserId(this));
    }

    private void renderBlocked(ArrayList<ZeroChillSocialRepository.PublicProfile> users, int request) {
        content.removeAllViews();
        if (users.isEmpty()) {
            TextView empty = label("You haven't blocked anyone.", 15, AppearanceTheme.secondaryText(this), false);
            empty.setGravity(Gravity.CENTER);
            LibrarySocialStyle.empty(empty, R.drawable.ic_action_block);
            content.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        section("BLOCKED USERS");
        for (ZeroChillSocialRepository.PublicProfile profile : users) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(11), dp(10), dp(11));
            row.setBackground(panel());
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.bottomMargin = dp(9);
            content.addView(row, rowParams);
            ImageView avatar = new ImageView(this);
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            AccountAvatarImages.track(avatar, profile.userId);
            String url = ZeroChillAccountRepository.avatarUrl(profile.avatarPath);
            if (url.isEmpty()) avatar.setImageDrawable(new LibrarySocialStyle.Initial(this,
                    SocialUi.name(profile.displayName, profile.username)));
            else AccountAvatarImages.bind(avatar, profile.userId, profile.avatarPath);
            avatar.setBackground(circle());
            avatar.setClipToOutline(true);
            avatar.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            });
            row.addView(avatar, new LinearLayout.LayoutParams(dp(45), dp(45)));
            LinearLayout names = new LinearLayout(this);
            names.setOrientation(LinearLayout.VERTICAL);
            names.setPadding(dp(10), 0, dp(5), 0);
            row.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
            names.addView(label(SocialUi.name(profile.displayName, profile.username), 15,
                    AppearanceTheme.primaryText(this), true));
            if (!profile.displayName.isEmpty()) names.addView(label(SocialUi.cleanName(profile.username),
                    11, AppearanceTheme.secondaryText(this), false));
            TextView unblock = label("Unblock", 12, AppearanceTheme.accent(this), true);
            unblock.setGravity(Gravity.CENTER);
            unblock.setPadding(dp(12), dp(5), dp(12), dp(5));
            unblock.setMinHeight(dp(48));
            unblock.setBackground(LibrarySocialStyle.card(this, true, 24));
            unblock.setContentDescription("Unblock " + SocialUi.name(profile.displayName, profile.username));
            row.addView(unblock, new LinearLayout.LayoutParams(-2, -2));
            ZeroChillMotion.installPressFeedback(unblock);
            unblock.setOnClickListener(v -> {
                unblock.setEnabled(false);
                ZeroChillSocialRepository.setBlocked(this, profile.userId, false, (blocked, error) ->
                        runOnUiThread(() -> {
                            if (!valid(request)) return;
                            if (error != null) {
                                unblock.setEnabled(true);
                                ZeroChillToast.makeText(this, error.getMessage(), ZeroChillToast.LENGTH_LONG).show();
                                return;
                            }
                            users.remove(profile);
                            if (ZeroChillMotion.animationsEnabled(this)) {
                                row.animate().alpha(0f).translationX(dp(22))
                                        .setDuration(ZeroChillMotion.QUICK_MS)
                                        .withEndAction(() -> { if (valid(request)) renderBlocked(users, request); })
                                        .start();
                            } else renderBlocked(users, request);
                        }));
            });
        }
    }

    private void renderPreferences(ZeroChillNotificationPreferences.Values values) {
        content.removeAllViews();
        if (values == null) return;
        preferenceValues = values;
        controls.clear();
        localControls.clear();
        TextView note = label(
                "Account alert choices sync with your ZEROCHILL ID. Message preview and grouping choices stay on this device.",
                12,
                AppearanceTheme.secondaryText(this),
                false
        );
        note.setLineSpacing(dp(2), 1f);
        note.setTextSize(13);
        note.setBackground(LibrarySocialStyle.card(this, true, 18));
        note.setPadding(dp(14), dp(14), dp(14), dp(14));
        content.addView(note);

        section("SOCIAL");
        toggle("Replies to my comments", values.replies, enabled -> save(new ZeroChillNotificationPreferences.Values(
                enabled, preferenceValues.likes, preferenceValues.directMessages,
                preferenceValues.creatorUpdates, preferenceValues.appUpdates)));
        toggle("Likes on my comments", values.likes, enabled -> save(new ZeroChillNotificationPreferences.Values(
                preferenceValues.replies, enabled, preferenceValues.directMessages,
                preferenceValues.creatorUpdates, preferenceValues.appUpdates)));

        section("MESSAGES");
        toggle("Direct messages", values.directMessages, enabled -> {
            if (enabled) NotificationCoordinator.requestPermissionFromSettings(this);
            save(new ZeroChillNotificationPreferences.Values(
                    preferenceValues.replies,
                    preferenceValues.likes,
                    enabled,
                    preferenceValues.creatorUpdates,
                    preferenceValues.appUpdates
            ));
        });
        android.content.SharedPreferences appPrefs = getSharedPreferences("app_prefs", MODE_PRIVATE);
        localToggle(
                "Show message previews",
                ZeroChillPushNotificationPresenter.PREF_MESSAGE_PREVIEWS,
                appPrefs.getBoolean(ZeroChillPushNotificationPresenter.PREF_MESSAGE_PREVIEWS, false),
                true
        );
        localToggle(
                "Group message notifications",
                ZeroChillPushNotificationPresenter.PREF_GROUP_MESSAGES,
                appPrefs.getBoolean(ZeroChillPushNotificationPresenter.PREF_GROUP_MESSAGES, true),
                false
        );
        TextView dmNote = label(
                "Previews show message text in Android notifications. Grouping keeps new messages from the same person in one notification.",
                12,
                AppearanceTheme.secondaryText(this),
                false
        );
        LinearLayout.LayoutParams dmParams = new LinearLayout.LayoutParams(-1, -2);
        dmParams.topMargin = dp(5);
        dmNote.setPadding(dp(6), 0, dp(6), 0);
        dmNote.setLineSpacing(dp(2), 1f);
        content.addView(dmNote, dmParams);

        section("CREATORS");
        toggle("Favorite creator updates", values.creatorUpdates, enabled -> save(new ZeroChillNotificationPreferences.Values(
                preferenceValues.replies, preferenceValues.likes, preferenceValues.directMessages,
                enabled, preferenceValues.appUpdates)));

        section("APP");
        toggle("ZEROCHILL app updates", values.appUpdates, enabled -> save(new ZeroChillNotificationPreferences.Values(
                preferenceValues.replies, preferenceValues.likes, preferenceValues.directMessages,
                preferenceValues.creatorUpdates, enabled)));
    }

    private void save(ZeroChillNotificationPreferences.Values values) {
        if (saving) return;
        saving = true;
        final int request = generation;
        setControlsEnabled(false);
        ZeroChillNotificationPreferences.save(this, values, (saved, error) -> runOnUiThread(() -> {
            if (!valid(request)) return;
            saving = false;
            if (error != null) {
                ZeroChillToast.makeText(this, error.getMessage(), ZeroChillToast.LENGTH_LONG).show();
                applyChecks(preferenceValues);
            } else {
                preferenceValues = saved;
                applyChecks(saved);
            }
            setControlsEnabled(true);
        }));
    }

    private void setControlsEnabled(boolean enabled) {
        for (Switch control : controls) {
            control.setEnabled(enabled);
            if (control.getParent() instanceof View) ((View) control.getParent()).setEnabled(enabled);
        }
        for (Switch control : localControls) {
            control.setEnabled(enabled);
            if (control.getParent() instanceof View) ((View) control.getParent()).setEnabled(enabled);
        }
    }

    private void applyChecks(ZeroChillNotificationPreferences.Values values) {
        if (values == null || controls.size() != 5) return;
        updatingControls = true;
        controls.get(0).setChecked(values.replies);
        controls.get(1).setChecked(values.likes);
        controls.get(2).setChecked(values.directMessages);
        controls.get(3).setChecked(values.creatorUpdates);
        controls.get(4).setChecked(values.appUpdates);
        updatingControls = false;
    }

    private interface ToggleAction { void changed(boolean enabled); }

    private Switch switchRow(String title, boolean checked) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(7), dp(12), dp(7));
        row.setMinimumHeight(dp(56));
        row.setBackground(LibrarySocialStyle.card(this, false, 16));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(6);
        content.addView(row, params);
        TextView name = label(title, 15, AppearanceTheme.primaryText(this), false);
        name.setPadding(0, 0, dp(12), 0);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch toggle = new ZeroChillSwitch(this, true);
        toggle.setChecked(checked);
        toggle.setContentDescription(title);
        row.addView(toggle);
        row.setOnClickListener(v -> toggle.setChecked(!toggle.isChecked()));
        ZeroChillMotion.installPressFeedback(row);
        return toggle;
    }

    private void toggle(String title, boolean checked, ToggleAction action) {
        Switch toggle = switchRow(title, checked);
        controls.add(toggle);
        toggle.setOnCheckedChangeListener((button, enabled) -> {
            if (!updatingControls && !saving) action.changed(enabled);
        });
    }

    private void localToggle(String title, String key, boolean checked, boolean requestPermission) {
        Switch toggle = switchRow(title, checked);
        localControls.add(toggle);
        toggle.setOnCheckedChangeListener((button, enabled) -> {
            getSharedPreferences("app_prefs", MODE_PRIVATE).edit().putBoolean(key, enabled).apply();
            if (requestPermission && enabled) NotificationCoordinator.requestPermissionFromSettings(this);
        });
    }

    private void section(String title) {
        TextView label = label(title, 12, AppearanceTheme.accent(this), true);
        int icon = "SOCIAL".equals(title) ? R.drawable.ic_action_comments
                : "MESSAGES".equals(title) ? R.drawable.ic_action_message
                : "CREATORS".equals(title) ? R.drawable.ic_action_heart_outline
                : "APP".equals(title) ? R.drawable.ic_more_update : R.drawable.ic_action_block;
        LibrarySocialStyle.icon(label, icon, 17, false);
        androidx.core.view.ViewCompat.setAccessibilityHeading(label, true);
        label.setLetterSpacing(.07f);
        label.setPadding(dp(4), 0, 0, 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(14);
        params.bottomMargin = dp(10);
        content.addView(label, params);
    }

    private void showError(Exception error, Runnable retry) {
        content.removeAllViews();
        TextView message = label(error.getMessage() == null ? "Unable to load settings." : error.getMessage(),
                15, AppearanceTheme.secondaryText(this), false);
        message.setGravity(Gravity.CENTER);
        LibrarySocialStyle.empty(message, R.drawable.ic_more_settings);
        content.addView(message, new LinearLayout.LayoutParams(-1, -2));
        TextView again = action("TRY AGAIN");
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(48));
        params.topMargin = dp(16);
        content.addView(again, params);
        again.setOnClickListener(v -> retry.run());
    }

    private TextView action(String value) {
        TextView view = label(value, 12, AppearanceTheme.onAccent(this), true);
        view.setGravity(Gravity.CENTER);
        GradientDrawable background = new GradientDrawable();
        background.setColor(AppearanceTheme.accent(this));
        background.setCornerRadius(dp(16));
        view.setBackground(background);
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(null, android.graphics.Typeface.BOLD);
        return text;
    }

    private GradientDrawable panel() {
        return LibrarySocialStyle.card(this, false, 18);
    }

    private GradientDrawable circle() {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(AppearanceTheme.raised(this));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
