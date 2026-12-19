package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.InputFilter;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

/** First-party ZeroChill account entry point. Existing app use remains account-optional. */
public final class ZeroChillAccountActivity extends Activity {
    static final String EXTRA_START_CREATE = "zerochill_account_start_create";
    static final String EXTRA_EDIT_PROFILE = "zerochill_account_edit_profile";
    private static final String STATE_CREATE_MODE = "state_create_mode";
    private static final int AVATAR_REQUEST = 6401;
    private static final int SECURITY_REQUEST = 6402;
    private static final int AVATAR_CROP_REQUEST = 6403;
    private static final int PUBLIC_PROFILE_REQUEST = 6404;
    private static final int PROFILE_SETTINGS_REQUEST = 6405;
    private static final int PROFILE_SETUP_REQUEST = 6406;
    private static final int PROFILE_BANNER_REQUEST = 6407;
    private String avatarOwner = "";
    private static final String DRAFT_USER = "draft_user";
    private static final String DRAFT_NAME = "draft_name";
    private static final String DRAFT_BIO = "draft_bio";

    private LinearLayout content;
    private LinearLayout profileShell;
    private FrameLayout editorHost;
    private ProfileEditorPage.Preview editorPreview;
    private ZeroChillSocialRepository.PublicProfile loadedStyle;
    private Bundle editorDraft;
    private Object editorBackCallback;
    private ScrollView profileScroll;
    private MemberProfilePanel memberPanel;
    private Bundle memberState;
    private ProgressBar progress;
    private boolean createMode;
    private int accountRequest;
    private PasswordRecovery recovery;
    private static final String RECOVERING = "recovering";
    private ZeroChillAccountRepository.AccountState account;
    private TextView screenTitle;
    private ImageView profileSettings;
    private View profileSetupBanner;
    private ProfilePresentation.Hero profileHero;
    private ProfileSharingEditor sharingEditor;
    private String renderedUserId = "";
    private EditText nameField;
    private EditText bioField;
    private String draftUser = "";
    private String draftName = "";
    private String draftBio = "";
    private boolean hasDraft;
    private boolean editingProfile;
    private boolean resumed;
    private LibrarySocialHubView socialHub;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener sessionListener =
            (prefs, key) -> runOnUiThread(this::refreshAccountIfChanged);

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        ZeroChillSessionStore.preferences(this).registerOnSharedPreferenceChangeListener(sessionListener);
        refreshAccountIfChanged();
        if (socialHub != null) socialHub.setActive(true);
        if (memberPanel != null) memberPanel.setActive(true);
    }

    @Override protected void onPause() {
        resumed = false;
        if (socialHub != null) socialHub.setActive(false);
        if (memberPanel != null) memberPanel.setActive(false);
        ZeroChillSessionStore.preferences(this).unregisterOnSharedPreferenceChangeListener(sessionListener);
        super.onPause();
    }

    private void refreshAccountIfChanged() {
        if (!resumed || isFinishing() || isDestroyed() || account == null) return;
        String current = ZeroChillSessionStore.currentUserId(this);
        String shown = account.signedIn ? account.userId : "";
        if (!current.equals(shown)) {
            closeSocialHub();
            closeSharingEditor();
            clearDraft();
            editingProfile = false;
            account = null;
            content.removeAllViews();
            loadAccount();
        }
    }

    private void closeSocialHub() {
        if (socialHub != null) socialHub.close();
        socialHub = null;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ZeroChillUi.applySystemBars(this);
        boolean requestedCreate = getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_START_CREATE, false);
        createMode = state == null
                ? requestedCreate
                : state.getBoolean(STATE_CREATE_MODE, requestedCreate);
        if (state == null && getIntent() != null) {
            editingProfile = getIntent().getBooleanExtra(EXTRA_EDIT_PROFILE, false);
        }
        if (state != null) {
            editingProfile = state.getBoolean("editing_profile", false);
            memberState = state.getBundle("member_profile_panel");
            editorDraft = state.getBundle("profile_editor");
            avatarOwner = state.getString("avatar_owner", "");
            draftUser = state.getString(DRAFT_USER, "");
            draftName = state.getString(DRAFT_NAME, "");
            draftBio = state.getString(DRAFT_BIO, "");
            hasDraft = state.containsKey(DRAFT_USER);
        }
        buildShell();
        ResponsiveFitmentController.applySoon(this);
        if (getLastNonConfigurationInstance() instanceof PasswordRecovery retained) {
            getIntent().setData(null);
            startRecovery(retained);
        } else if (state != null && state.getBoolean(RECOVERING)) {
            // Never put a bearer or a password into saved instance state. Fail closed after process loss.
            getIntent().setData(null);
            PasswordRecovery expired = new PasswordRecovery(this, "");
            expired.open(java.util.Collections.emptyMap());
            startRecovery(expired);
        } else if (!handleAuthRedirect(getIntent())) loadAccount();
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return recovery;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra(EXTRA_EDIT_PROFILE, false)) editingProfile = true;
        if (!handleAuthRedirect(intent)) loadAccount();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        captureDraft();
        out.putBoolean(RECOVERING, recovery != null);
        out.putBoolean("editing_profile", editingProfile);
        if (sharingEditor != null) out.putBundle("profile_editor", sharingEditor.saveDraft());
        if (memberPanel != null) memberState = memberPanel.saveState();
        if (memberState != null) out.putBundle("member_profile_panel", memberState);
        out.putString("avatar_owner", avatarOwner);
        out.putBoolean(STATE_CREATE_MODE, createMode);
        if (hasDraft) {
            out.putString(DRAFT_USER, draftUser);
            out.putString(DRAFT_NAME, draftName);
            out.putString(DRAFT_BIO, draftBio);
        }
        super.onSaveInstanceState(out);
    }

    private void captureDraft() {
        if (account == null || !account.signedIn || nameField == null || bioField == null) return;
        draftUser = account.userId;
        draftName = nameField.getText().toString();
        draftBio = bioField.getText().toString();
        hasDraft = true;
    }

    private boolean sameAccount(String userId) {
        return !isFinishing() && !isDestroyed() && account != null
                && account.signedIn && account.userId.equals(userId)
                && userId.equals(ZeroChillSessionStore.currentUserId(this));
    }

    private void clearDraft() {
        hasDraft = false;
        draftUser = draftName = draftBio = "";
        nameField = bioField = null;
    }

    private void closeSharingEditor() {
        if (memberPanel != null) {
            memberState = memberPanel.saveState();
            memberPanel.close();
            memberPanel = null;
        }
        if (sharingEditor != null) sharingEditor.close();
        sharingEditor = null;
        loadedStyle = null;
        setEditorVisible(false);
        editorHost.removeAllViews();
        editorPreview = null;
        profileHero = null;
    }

    @Override
    protected void onDestroy() {
        if (recovery != null) recovery.observe(null);
        closeSocialHub();
        closeSharingEditor();
        ResponsiveFitmentController.release(this);
        super.onDestroy();
    }

    private boolean handleAuthRedirect(Intent intent) {
        Uri uri = intent == null ? null : intent.getData();
        if (!ZeroChillAccountRepository.authRedirect(uri)) return false;
        intent.setData(null);
        java.util.Map<String, String> values = ZeroChillAccountRepository.redirectValues(uri);
        if (PasswordRecovery.handles(values)) {
            if (recovery != null && recovery.alreadyHandling(values)) return true;
            PasswordRecovery flow = new PasswordRecovery(this, "");
            flow.open(values);
            startRecovery(flow);
            return true;
        }
        if (recovery != null) {
            // An unrelated confirmation cannot replace an active password challenge.
            switch (recovery.step) {
                case CHECKING, RETRY, CHOOSE, SAVING -> { return true; }
                default -> recovery.observe(null);
            }
            recovery = null;
        }
        int request = ++accountRequest;
        showBusy(true);
        ZeroChillAccountRepository.completeAuthRedirect(
                this,
                uri,
                (state, error) -> runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || request != accountRequest) return;
                    showBusy(false);
                    if (error != null) {
                        ZeroChillToast.makeText(
                                this,
                                error.getMessage() == null ? "Email confirmation failed." : error.getMessage(),
                                ZeroChillToast.LENGTH_LONG
                        ).show();
                        createMode = false;
                        showAuth();
                    } else if (state != null && state.signedIn) {
                        account = state;
                        ZeroChillToast.makeText(this, "Email verified.", ZeroChillToast.LENGTH_SHORT).show();
                        showProfile(state);
                    } else {
                        showConfirmed();
                    }
                })
        );
        return true;
    }

    private void startRecovery(PasswordRecovery next) {
        if (recovery != null) recovery.observe(null);
        recovery = next;
        ++accountRequest;
        closeSocialHub();
        closeSharingEditor();
        clearDraft();
        memberState = editorDraft = null;
        account = null;
        avatarOwner = renderedUserId = "";
        createMode = false;
        profileSettings.setVisibility(View.GONE);
        screenTitle.setText("Account recovery");
        content.setEnabled(true);
        recovery.observe(this::renderRecovery);
    }

    private void leaveRecovery() {
        recovery.observe(null);
        recovery = null;
        loadAccount();
    }

    private void renderRecovery() {
        if (isFinishing() || isDestroyed()) return;
        PasswordRecovery flow = recovery;
        content.removeAllViews();
        profileScroll.scrollTo(0, 0);
        showBusy(false);
        switch (flow.step) {
            case SENDING, CHECKING, SAVING -> showBusy(true);
            case SENT -> {
                showStatusCard("Check your email", "PASSWORD RESET", flow.message,
                        "RESEND LINK", () -> flow.send(flow.email));
                recoveryBack();
            }
            case DONE -> showStatusCard("Password updated", "SUCCESS", flow.message,
                    ZeroChillAccountRepository.hasStoredSession(this) ? "DONE" : "SIGN IN", this::leaveRecovery);
            case LINK_ERROR -> showStatusCard("Link unavailable", "ACCOUNT LINK", flow.message,
                    "BACK TO ACCOUNT", this::leaveRecovery);
            case INVALID -> showStatusCard("Link unavailable", "ACCOUNT LINK", flow.message,
                    "REQUEST A NEW LINK", () -> startRecovery(new PasswordRecovery(this, "")));
            case RETRY -> showStatusCard("Couldn’t check link", "ACCOUNT LINK", flow.message,
                    "TRY AGAIN", flow::verify);
            case REQUEST, CHOOSE -> {
                boolean choose = flow.step == PasswordRecovery.Step.CHOOSE;
                addEyebrow(content, "PASSWORD RESET");
                content.addView(text(choose ? "Choose a new password" : "Forgot password?",
                        26, AppearanceTheme.primaryText(this), true));
                content.addView(text(choose ? "Use at least 8 characters."
                        : "Enter your email to request a reset link.", 14, AppearanceTheme.mutedText(this), false));
                int password = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
                EditText first = field(choose ? "New password" : "Email", choose ? password
                        : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
                first.setSaveEnabled(false);
                first.setAutofillHints(choose ? "newPassword" : View.AUTOFILL_HINT_EMAIL_ADDRESS);
                if (!choose) first.setText(flow.email);
                content.addView(first, fieldParams());
                TextView submit = primaryButton(choose ? "UPDATE PASSWORD" : "SEND RESET LINK");
                if (choose) {
                    EditText repeat = field("Confirm new password", password);
                    repeat.setSaveEnabled(false);
                    repeat.setAutofillHints("newPassword");
                    content.addView(repeat, fieldParams());
                    submit.setOnClickListener(v -> {
                        String value = first.getText().toString();
                        String confirmation = repeat.getText().toString();
                        String error = ZeroChillAccountValidation.passwordChange(value, confirmation);
                        if (!error.isEmpty()) {
                            (ZeroChillAccountValidation.password(value).isEmpty() ? repeat : first).setError(error);
                            return;
                        }
                        flow.save(value, confirmation);
                    });
                } else submit.setOnClickListener(v -> flow.send(first.getText().toString()));
                if (!flow.message.isEmpty()) {
                    TextView message = text(flow.message, 14, AppearanceTheme.primaryText(this), false);
                    message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                    content.addView(message);
                }
                content.addView(submit, fieldParams());
                recoveryBack();
            }
        }
    }

    private void recoveryBack() {
        TextView cancel = secondaryButton("CANCEL");
        content.addView(cancel, fieldParams());
        cancel.setOnClickListener(v -> leaveRecovery());
    }

    private void buildShell() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(AppearanceTheme.background(this));

        LinearLayout shell = new LinearLayout(this);
        profileShell = shell;
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(Color.TRANSPARENT);
        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(10), dp(3), dp(14), dp(3));
        top.setBackgroundColor(Color.TRANSPARENT);
        top.setElevation(0f);
        top.setMinimumHeight(dp(58));
        shell.addView(top, new LinearLayout.LayoutParams(-1, -2));

        TextView back = text("‹", 31, AppearanceTheme.primaryText(this), false);
        back.setGravity(Gravity.CENTER);
        SecondaryScreenChrome.back(back, false);
        back.setOnClickListener(v -> finish());
        ZeroChillMotion.installPressFeedback(back);
        top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(6), 0, 0, 0);
        top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));

        screenTitle = text("Account", 24, AppearanceTheme.primaryText(this), true);
        titles.addView(screenTitle);
        SecondaryScreenChrome.header(top, screenTitle, false);
        profileSettings = new ImageView(this);
        profileSettings.setImageResource(R.drawable.ic_more_settings);
        profileSettings.setColorFilter(AppearanceTheme.primaryText(this));
        profileSettings.setPadding(dp(12), dp(12), dp(12), dp(12));
        profileSettings.setContentDescription("Profile settings");
        profileSettings.setVisibility(View.GONE);
        profileSettings.setOnClickListener(v -> {
            if (account != null && sameAccount(account.userId))
                startActivityForResult(new Intent(this, ProfileAccountSettingsActivity.class), PROFILE_SETTINGS_REQUEST);
        });
        ZeroChillMotion.installPressFeedback(profileSettings);
        top.addView(profileSettings, new LinearLayout.LayoutParams(dp(48), dp(48)));

        profileScroll = new ProfileScrollView(this);
        profileScroll.setFillViewport(true);
        profileScroll.setClipToPadding(false);
        profileScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        shell.addView(profileScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(14), dp(16), dp(28));
        profileScroll.addView(content, new ScrollView.LayoutParams(-1, -2));

        editorHost = new FrameLayout(this);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(editorHost, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        editorHost.setVisibility(View.GONE);
        root.addView(editorHost, new FrameLayout.LayoutParams(-1, -1));

        progress = new ZeroChillProgressBar(this);
        ZeroChillUi.styleProgress(progress);
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(dp(42), dp(42));
        progressParams.gravity = Gravity.CENTER;
        root.addView(progress, progressParams);

        setContentView(root);
    }

    private void loadAccount() {
        if (recovery != null) return;
        int request = ++accountRequest;
        showBusy(true);
        if (!ZeroChillAccountRepository.isConfigured()) {
            showBusy(false);
            showMessage("Accounts are not configured in this build.");
            return;
        }
        ZeroChillAccountRepository.current(this, (value, error) -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || request != accountRequest) return;
            showBusy(false);
            if (error != null) {
                ZeroChillToast.makeText(this, error.getMessage() == null ? "Couldn't load your account." : error.getMessage(), ZeroChillToast.LENGTH_LONG).show();
                if (account != null && account.signedIn) return;
                if (ZeroChillAccountRepository.hasStoredSession(this)) {
                    showRetry();
                    return;
                }
            }
            String sessionUser = ZeroChillSessionStore.currentUserId(this);
            if (value != null && value.signedIn && !value.userId.equals(sessionUser)) {
                loadAccount();
                return;
            }
            if (value != null && value.signedIn) showProfile(value);
            else if (!sessionUser.isEmpty()) showRetry();
            else { account = value; clearDraft(); showAuth(); }
        }));
    }

    private void showAuth() {
        closeSocialHub();
        editingProfile = false;
        renderedUserId = "";
        screenTitle.setText("Account");
        profileSettings.setVisibility(View.GONE);
        profileSetupBanner = null;
        closeSharingEditor();
        nameField = bioField = null;
        content.removeAllViews();

        addEyebrow(content, createMode ? "NEW IDENTITY" : "WELCOME BACK");
        content.addView(wordmark(32f));

        TextView copy = text(
                createMode
                        ? "Build your ZEROCHILL identity once, then carry your creators and conversations with you."
                        : "Sign in to your ZEROCHILL identity and pick up where you left off.",
                13,
                ZeroChillUi.color(this, R.color.zc_text_secondary),
                false
        );
        copy.setLineSpacing(0f, 1.12f);
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(-1, -2);
        copyParams.topMargin = dp(9);
        copyParams.bottomMargin = dp(18);
        content.addView(copy, copyParams);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(12), dp(12), dp(14));
        panel.setBackground(panelBackground(20));
        content.addView(panel, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        panel.addView(tabs, new LinearLayout.LayoutParams(-1, dp(48)));

        TextView signInTab = tab("SIGN IN", !createMode);
        TextView createTab = tab("CREATE ACCOUNT", createMode);
        tabs.addView(signInTab, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams createParams = new LinearLayout.LayoutParams(0, -1, 1f);
        createParams.setMarginStart(dp(7));
        tabs.addView(createTab, createParams);
        signInTab.setOnClickListener(v -> {
            createMode = false;
            showAuth();
        });
        createTab.setOnClickListener(v -> {
            createMode = true;
            showAuth();
        });

        EditText email = field(
                "Email",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        );
        email.setAutofillHints(View.AUTOFILL_HINT_EMAIL_ADDRESS);
        panel.addView(email, fieldParams());

        EditText username = null;
        if (createMode) {
            username = field("Username", InputType.TYPE_CLASS_TEXT);
            username.setAutofillHints(View.AUTOFILL_HINT_USERNAME);
            panel.addView(username, fieldParams());
        }

        EditText password = field(
                "Password",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );
        password.setAutofillHints(createMode
                ? "newPassword"
                : View.AUTOFILL_HINT_PASSWORD);
        panel.addView(password, fieldParams());
        if (!createMode) {
            TextView forgot = text("Forgot password?", 14, AppearanceTheme.accent(this), true);
            forgot.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            forgot.setOnClickListener(v -> startRecovery(new PasswordRecovery(this, email.getText().toString())));
            panel.addView(forgot, new LinearLayout.LayoutParams(-1, dp(48)));
        }

        ZeroChillCheckBox adult = null;
        ZeroChillCheckBox terms = null;
        if (createMode) {
            adult = check("I confirm that I am 18 or older.");
            terms = check("I agree to the Terms and Community Rules.");
            panel.addView(adult);
            panel.addView(terms);
        }

        final EditText usernameField = username;
        final ZeroChillCheckBox adultCheck = adult;
        final ZeroChillCheckBox termsCheck = terms;

        TextView submit = primaryButton(createMode ? "CREATE ACCOUNT" : "SIGN IN");
        LinearLayout.LayoutParams submitParams = new LinearLayout.LayoutParams(-1, dp(50));
        submitParams.setMargins(0, dp(14), 0, 0);
        panel.addView(submit, submitParams);

        submit.setOnClickListener(v -> {
            int request = ++accountRequest;
            String emailValue = email.getText().toString();
            String passwordValue = password.getText().toString();
            if (createMode) {
                String usernameValue = usernameField == null ? "" : usernameField.getText().toString();
                String validation = ZeroChillAccountValidation.email(emailValue);
                if (validation.isEmpty()) validation = ZeroChillAccountValidation.username(usernameValue);
                if (validation.isEmpty()) validation = ZeroChillAccountValidation.password(passwordValue);
                if (!validation.isEmpty()) {
                    ZeroChillToast.makeText(this, validation, ZeroChillToast.LENGTH_LONG).show();
                    return;
                }
                setFormEnabled(false);
                ZeroChillAccountRepository.signUp(
                        this,
                        emailValue,
                        usernameValue,
                        passwordValue,
                        adultCheck != null && adultCheck.isChecked(),
                        termsCheck != null && termsCheck.isChecked(),
                        (state, error) -> runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed() || request != accountRequest) return;
                            setFormEnabled(true);
                            if (error != null) {
                                ZeroChillToast.makeText(this, error.getMessage(), ZeroChillToast.LENGTH_LONG).show();
                            } else if (state != null && state.pendingVerification) {
                                ProfileSetupActivity.rememberSignup(this, emailValue);
                                showVerification(state.email);
                            } else if (state != null && state.signedIn) {
                                ProfileSetupActivity.rememberSignup(this, emailValue);
                                account = state;
                                showProfile(state);
                            }
                        })
                );
            } else {
                setFormEnabled(false);
                ZeroChillAccountRepository.signIn(
                        this,
                        emailValue,
                        passwordValue,
                        (state, error) -> runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed() || request != accountRequest) return;
                            setFormEnabled(true);
                            if (error != null) {
                                ZeroChillToast.makeText(this, error.getMessage(), ZeroChillToast.LENGTH_LONG).show();
                            } else if (state != null && state.signedIn) {
                                account = state;
                                showProfile(state);
                            }
                        })
                );
            }
        });

        LinearLayout privacyCard = new LinearLayout(this);
        privacyCard.setOrientation(LinearLayout.HORIZONTAL);
        privacyCard.setGravity(Gravity.CENTER_VERTICAL);
        privacyCard.setPadding(dp(13), dp(11), dp(13), dp(11));
        privacyCard.setBackground(panelBackground(16));
        TextView lock = text("◆", 12, AppearanceTheme.mutedText(ZeroChillAccountActivity.this), true);
        lock.setGravity(Gravity.TOP);
        privacyCard.addView(lock, new LinearLayout.LayoutParams(dp(24), -2));
        TextView privacy = text(
                "Private by default. Your email is never shown on your public ZEROCHILL profile.",
                11,
                ZeroChillUi.color(this, R.color.zc_text_muted),
                false
        );
        privacy.setLineSpacing(0f, 1.08f);
        privacyCard.addView(privacy, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams privacyParams = new LinearLayout.LayoutParams(-1, -2);
        privacyParams.topMargin = dp(12);
        content.addView(privacyCard, privacyParams);
    }

    private void showVerification(String email) {
        showStatusCard(
                "CHECK YOUR EMAIL",
                "IDENTITY PENDING",
                "We sent a verification message to " + email
                        + ". Tap the link and ZEROCHILL will reopen automatically.",
                "GO TO SIGN IN",
                () -> {
                    createMode = false;
                    showAuth();
                }
        );
    }

    private void showConfirmed() {
        showStatusCard(
                "EMAIL VERIFIED",
                "IDENTITY READY",
                "Your email is confirmed. Sign in to finish opening your ZEROCHILL profile.",
                "SIGN IN",
                () -> {
                    createMode = false;
                    showAuth();
                }
        );
    }

    private void showStatusCard(
            String titleValue,
            String eyebrowValue,
            String bodyValue,
            String actionLabel,
            Runnable action
    ) {
        content.removeAllViews();
        addEyebrow(content, eyebrowValue);
        TextView title = text(titleValue, 28, AppearanceTheme.primaryText(this), true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(7);
        content.addView(title, titleParams);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(panelBackground(19));

        TextView copy = text(
                bodyValue,
                13,
                ZeroChillUi.color(this, R.color.zc_text_secondary),
                false
        );
        copy.setLineSpacing(0f, 1.12f);
        card.addView(copy);

        TextView button = primaryButton(actionLabel);
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-1, dp(48));
        buttonParams.topMargin = dp(16);
        card.addView(button, buttonParams);
        button.setOnClickListener(v -> action.run());

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.topMargin = dp(18);
        content.addView(card, cardParams);
    }

    private void showProfile(ZeroChillAccountRepository.AccountState state) {
        boolean firstOpen = !renderedUserId.equals(state.userId);
        if (renderedUserId.equals(state.userId)) captureDraft();
        else if (hasDraft && !draftUser.equals(state.userId)) clearDraft();
        boolean showEditor = editingProfile;
        closeSocialHub();
        closeSharingEditor();
        account = state;
        renderedUserId = state.userId;
        screenTitle.setText("My profile");
        profileSettings.setVisibility(View.VISIBLE);
        profileSetupBanner = null;
        content.removeAllViews();

        ProfilePresentation.Hero hero = new ProfilePresentation.Hero(this, state.userId, state.avatarPath,
                state.displayName, state.username, state.bio, null);
        profileHero = hero;
        ProfilePresentation.addFullWidth(content, hero, -14);

        int accent = AppearanceTheme.accent(this);
        MemberProfilePanel panel = new MemberProfilePanel(this, profileScroll, state.userId, true, accent,
                memberState, () -> profileHero == hero && sameAccount(state.userId), value -> {
            if (sharingEditor != null) sharingEditor.setMemberState(value, () -> {
                if (profileHero == hero && memberPanel != null) memberPanel.refresh();
            });
        });
        memberPanel = panel;
        hero.attachCounts(panel.counts());
        TextView editProfile = ProfilePresentation.action(this, "Edit profile", accent, true);
        TextView publicLink = ProfilePresentation.action(this, "View public profile", accent, false);
        boolean compact = getResources().getConfiguration().screenWidthDp < 358
                || getResources().getConfiguration().fontScale > 1.18f;
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(compact ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (compact) {
            ProfilePresentation.add(actions, editProfile, 0);
            ProfilePresentation.add(actions, publicLink, 7);
        } else {
            actions.addView(editProfile, new LinearLayout.LayoutParams(0, -1, 1f));
            LinearLayout.LayoutParams link = new LinearLayout.LayoutParams(0, -1, 1.18f);
            link.setMarginStart(dp(8));
            actions.addView(publicLink, link);
        }
        ProfilePresentation.add(content, actions, 12);
        publicLink.setOnClickListener(v -> {
            Intent intent = new Intent(this, ZeroChillPublicProfileActivity.class);
            intent.putExtra(ZeroChillPublicProfileActivity.EXTRA_USER_ID, state.userId);
            intent.putExtra(ZeroChillPublicProfileActivity.EXTRA_FROM_ACCOUNT, true);
            startActivityForResult(intent, PUBLIC_PROFILE_REQUEST);
        });
        hero.addBioTo(content);
        boolean newAccount = ProfileSetupActivity.isNewAccount(this, state);
        if (!ProfileSetupActivity.introduced(this, state.userId)) {
            addProfileSetupBanner(state.userId, newAccount);
            if (newAccount && firstOpen && !showEditor) {
                content.post(() -> {
                    if (sameAccount(state.userId) && !editingProfile
                            && !ProfileSetupActivity.introduced(this, state.userId)) openProfileSetup(true);
                });
            }
        }
        editProfile.setOnClickListener(v -> {
            if (sameAccount(state.userId)) setEditorVisible(true);
        });
        buildProfileEditor(state, hero, editProfile, panel);
        if (showEditor) setEditorVisible(true);
        sharingEditor.load(false);
        ProfilePresentation.addFullWidth(content, panel, 12);
        panel.setActive(resumed);
        panel.load();

        socialHub = new LibrarySocialHubView(this, "SOCIAL");
        LinearLayout.LayoutParams socialParams = new LinearLayout.LayoutParams(-1, -2);
        socialParams.topMargin = dp(24);
        content.addView(socialHub, socialParams);
        socialHub.setActive(resumed);

        if (firstOpen && !showEditor) ZeroChillMotion.staggerEntrance(hero, editProfile, publicLink);
    }

    private void openProfileSetup(boolean newAccount) {
        if (account == null || !sameAccount(account.userId)) return;
        startActivityForResult(new Intent(this, ProfileSetupActivity.class)
                .putExtra(ProfileSetupActivity.EXTRA_NEW_ACCOUNT,newAccount), PROFILE_SETUP_REQUEST);
    }

    private void addProfileSetupBanner(String owner, boolean newAccount) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14),dp(12),dp(14),dp(12));
        int accent = AppearanceTheme.accent(this);
        card.setBackground(ProfilePresentation.panel(this,accent));
        card.addView(text("Set up your profile",16,AppearanceTheme.primaryText(this),true));
        ProfilePresentation.add(card,text("Review your privacy and how you connect with friends.",13,
                AppearanceTheme.secondaryText(this),false),4);
        LinearLayout actions = new LinearLayout(this);
        TextView start = ProfilePresentation.action(this,"Get started",accent,true);
        TextView skip = ProfilePresentation.action(this,"Skip",accent,false);
        start.setOnClickListener(v -> openProfileSetup(newAccount));
        skip.setOnClickListener(v -> {
            if (!sameAccount(owner)) return;
            ProfileSetupActivity.markIntroduced(this,owner);
            card.setVisibility(View.GONE);
        });
        LinearLayout.LayoutParams startParams = new LinearLayout.LayoutParams(0,-2,2f);
        startParams.setMarginEnd(dp(8));
        actions.addView(start,startParams);
        actions.addView(skip,new LinearLayout.LayoutParams(0,-2,1f));
        ProfilePresentation.add(card,actions,10);
        profileSetupBanner=card;
        ProfilePresentation.add(content,card,12);
    }

    private void buildProfileEditor(ZeroChillAccountRepository.AccountState state, ProfilePresentation.Hero hero,
            TextView editProfile, MemberProfilePanel panel) {
        ProfileEditorPage page = new ProfileEditorPage(this, "Edit profile", this::leaveEditor, true);
        editorHost.addView(page, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout editor = page.body;
        editorPreview = new ProfileEditorPage.Preview(this,
                SocialUi.name(state.displayName, state.username), state.username);
        ProfilePresentation.add(editor, editorPreview, 0);
        updateEditorPreview();

        TextView section = page.label("Identity", 19, true);
        ZeroChillTypography.heading(section);
        ProfilePresentation.add(editor, section, 18);

        TextView nameLabel = text("Display name", 13, AppearanceTheme.secondaryText(this), true);
        LinearLayout.LayoutParams nameLabelParams = new LinearLayout.LayoutParams(-1, -2);
        nameLabelParams.topMargin = dp(12);
        editor.addView(nameLabel, nameLabelParams);
        EditText displayName = field("Display name (optional)", InputType.TYPE_CLASS_TEXT);
        displayName.setFilters(new InputFilter[]{codePointFilter(40)});
        displayName.setText(hasDraft && state.userId.equals(draftUser) ? draftName : state.displayName);
        displayName.setAutofillHints(View.AUTOFILL_HINT_NAME);
        displayName.setContentDescription("Display name");
        editor.addView(displayName, fieldParams());
        nameField = displayName;
        displayName.setId(View.generateViewId());
        nameLabel.setLabelFor(displayName.getId());
        displayName.setSaveEnabled(false); // Only the existing, owner-scoped editor draft may restore this field.
        editorPreview.setName(SocialUi.name(displayName.getText().toString(), state.username));
        displayName.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (profileHero == hero && editorPreview != null)
                    editorPreview.setName(SocialUi.name(s.toString(), state.username));
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        TextView bioLabel = text("Bio", 13, AppearanceTheme.secondaryText(this), true);
        LinearLayout.LayoutParams bioLabelParams = new LinearLayout.LayoutParams(-1, -2);
        bioLabelParams.topMargin = dp(12);
        editor.addView(bioLabel, bioLabelParams);
        EditText bio = field("Bio (optional)",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        bio.setSingleLine(false);
        bio.setMinLines(3);
        bio.setMaxLines(5);
        bio.setGravity(Gravity.TOP | Gravity.START);
        bio.setPadding(dp(15), dp(13), dp(15), dp(13));
        bio.setFilters(new InputFilter[]{codePointFilter(160)});
        bio.setText(hasDraft && state.userId.equals(draftUser) ? draftBio : state.bio);
        bio.setContentDescription("Bio");
        LinearLayout.LayoutParams bioParams = new LinearLayout.LayoutParams(-1, -2);
        bioParams.topMargin = dp(10);
        editor.addView(bio, bioParams);
        bioField = bio;
        bio.setId(View.generateViewId());
        bio.setSaveEnabled(false);
        bioLabel.setLabelFor(bio.getId());

        TextView counter = text(Character.codePointCount(bio.getText(), 0, bio.length()) + "/160", 11,
                ZeroChillUi.color(this, R.color.zc_text_muted), false);
        counter.setGravity(Gravity.END);
        editor.addView(counter);
        bio.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                counter.setText(Character.codePointCount(s, 0, s.length()) + "/160");
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        TextView save = ProfilePresentation.action(this, "Save profile", AppearanceTheme.accent(this), true);
        ProfilePresentation.add(editor, save, 10);
        save.setOnClickListener(v -> {
            String owner = state.userId;
            if (!sameAccount(owner)) return;
            String newName = displayName.getText().toString();
            String newBio = bio.getText().toString();
            save.setEnabled(false);
            ZeroChillAccountRepository.updateProfile(this, newName, newBio,
                    (updated, error) -> runOnUiThread(() -> {
                        if (!sameAccount(owner)) return;
                        save.setEnabled(true);
                        if (error != null) {
                            ZeroChillToast.makeText(this, error.getMessage(), ZeroChillToast.LENGTH_LONG).show();
                        } else if (updated != null) {
                            account = updated;
                            hasDraft = false;
                            draftUser = draftName = draftBio = "";
                            if (profileHero == hero) {
                                hero.setIdentity(updated.displayName, updated.username, updated.bio);
                                updateEditorPreview();
                            }
                            save.setText("Saved");
                            if (ZeroChillMotion.animationsEnabled(this)) {
                                save.setAlpha(0.6f);
                                save.animate().alpha(1f).setDuration(ZeroChillMotion.QUICK_MS).start();
                            }
                            save.postDelayed(() -> {
                                if (!isFinishing() && !isDestroyed()) save.setText("Save profile");
                            }, 1200L);
                            ZeroChillToast.makeText(this, "Profile updated.", ZeroChillToast.LENGTH_SHORT).show();
                        }
                    }));
        });

        sharingEditor = new ProfileSharingEditor(this, state.userId,
                () -> profileHero == hero && sameAccount(state.userId), profile -> {
                    loadedStyle = profile;
                    hero.setAvatarPath(account.avatarPath);
                    hero.setStyle(profile);
                    updateEditorPreview();
                    int profileAccent = ProfilePresentation.accent(this, profile.accentPreset);
                    ProfilePresentation.styleAction(this, editProfile, profileAccent, true);
                    panel.setAccent(profileAccent);
                }, this::chooseAvatar);
        sharingEditor.setBannerPicker(() -> {
            if (profileHero != hero || !sameAccount(state.userId)) return;
            captureDraft();
            startActivityForResult(new Intent(this, LibraryBannerActivity.class), PROFILE_BANNER_REQUEST);
        });
        sharingEditor.restoreDraft(editorDraft);
        editorDraft = null;
        ProfilePresentation.add(editor, sharingEditor, 22);
    }

    private void updateEditorPreview() {
        if (editorPreview == null) return;
        String avatar = loadedStyle == null ? "" : loadedStyle.avatarPreset;
        String banner = loadedStyle == null ? "" : loadedStyle.bannerPreset;
        String accent = loadedStyle == null ? "" : loadedStyle.accentPreset;
        String display = nameField == null ? account.displayName : nameField.getText().toString();
        editorPreview.setName(SocialUi.name(display, account.username));
        editorPreview.style(ProfilePresentation.Avatar.from(avatar), ProfilePresentation.Banner.from(banner),
                ProfilePresentation.accent(this, accent), account.userId, account.avatarPath, banner);
    }

    private void leaveEditor() {
        captureDraft();
        View focus = getCurrentFocus();
        if (focus != null) {
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
        setEditorVisible(false);
    }

    private void setEditorVisible(boolean visible) {
        if (visible && sharingEditor == null) return;
        boolean opening = visible && editorHost.getVisibility() != View.VISIBLE;
        if (!visible && editorHost.getChildCount() > 0 && editorHost.getChildAt(0) instanceof ProfileEditorPage)
            ((ProfileEditorPage) editorHost.getChildAt(0)).clearEntrance();
        editingProfile = visible;
        editorHost.setVisibility(visible ? View.VISIBLE : View.GONE);
        profileShell.setVisibility(visible ? View.INVISIBLE : View.VISIBLE);
        if (visible) {
            androidx.core.view.ViewCompat.requestApplyInsets(editorHost);
            editorHost.getChildAt(0).requestFocus();
            if (opening && editorHost.getChildAt(0) instanceof ProfileEditorPage)
                ((ProfileEditorPage) editorHost.getChildAt(0)).playEntrance(false);
        }
        if (sharingEditor != null) sharingEditor.setEditing(visible);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            if (visible && editorBackCallback == null) {
                android.window.OnBackInvokedCallback callback = this::leaveEditor;
                getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
                editorBackCallback = callback;
            } else if (!visible && editorBackCallback != null) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (android.window.OnBackInvokedCallback) editorBackCallback);
                editorBackCallback = null;
            }
        }
    }

    @Override public void onBackPressed() {
        if (editingProfile) leaveEditor();
        else super.onBackPressed();
    }

    static InputFilter codePointFilter(int maximum) {
        return (source, start, end, dest, dstart, dend) -> {
            String retained = dest.subSequence(0, dstart).toString() + dest.subSequence(dend, dest.length());
            int remaining = maximum - retained.codePointCount(0, retained.length());
            if (remaining <= 0) return "";
            int added = Character.codePointCount(source, start, end);
            if (added <= remaining) return null;
            int stop = Character.offsetByCodePoints(source, start, remaining);
            return source.subSequence(start, stop);
        };
    }

    private void section(String title) {
        TextView heading = text(title, 12, AppearanceTheme.mutedText(ZeroChillAccountActivity.this), true);
        heading.setLetterSpacing(0.11f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(25);
        params.bottomMargin = dp(7);
        content.addView(heading, params);
    }

    private void settingsRow(String label, int iconRes, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(7), dp(8), dp(7));
        row.setMinimumHeight(dp(52));
        row.setBackgroundColor(Color.TRANSPARENT);
        ImageView symbol = new ImageView(this);
        symbol.setImageResource(iconRes);
        symbol.setColorFilter(AppearanceTheme.secondaryText(ZeroChillAccountActivity.this));
        symbol.setPadding(dp(4), dp(4), dp(4), dp(4));
        row.addView(symbol, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView title = text(label, 14, AppearanceTheme.primaryText(this), true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1f);
        titleParams.setMarginStart(dp(10));
        row.addView(title, titleParams);
        row.addView(text("›", 24, ZeroChillUi.color(this, R.color.zc_text_muted), false));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(7);
        content.addView(row, rowParams);
        row.setContentDescription(label);
        row.setOnClickListener(v -> { captureDraft(); action.run(); });
        ZeroChillMotion.installPressFeedback(row);
    }

    private void openSecurity(String mode) {
        Intent intent = new Intent(this, ZeroChillAccountSecurityActivity.class);
        intent.putExtra(ZeroChillAccountSecurityActivity.EXTRA_MODE, mode);
        startActivityForResult(intent, SECURITY_REQUEST);
    }

    private void openSocial(String mode) {
        Intent intent = new Intent(this, ZeroChillSocialSettingsActivity.class);
        intent.putExtra(ZeroChillSocialSettingsActivity.EXTRA_MODE, mode);
        startActivity(intent);
    }

    private boolean avatarOwnerCurrent(String owner) {
        return !isFinishing() && !isDestroyed() && !owner.isEmpty()
                && owner.equals(ZeroChillSessionStore.currentUserId(this));
    }

    private void chooseAvatar() {
        if (account == null || !account.signedIn) return;
        avatarOwner = account.userId;
        captureDraft();
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        startActivityForResult(intent, AVATAR_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PROFILE_BANNER_REQUEST) {
            if (resultCode == RESULT_OK && account != null && sameAccount(account.userId) && sharingEditor != null)
                sharingEditor.load(false);
            return;
        }
        if (requestCode == PROFILE_SETUP_REQUEST || requestCode == PROFILE_SETTINGS_REQUEST) {
            if (account != null && sameAccount(account.userId)) {
                if (profileSetupBanner != null && ProfileSetupActivity.introduced(this, account.userId))
                    profileSetupBanner.setVisibility(View.GONE);
                if (resultCode == RESULT_OK) {
                    if (requestCode == PROFILE_SETTINGS_REQUEST) loadAccount();
                    else if (memberPanel != null) memberPanel.refresh();
                }
            }
            return;
        }
        if (requestCode == PUBLIC_PROFILE_REQUEST) {
            if (resultCode == RESULT_OK && account != null && sameAccount(account.userId)) {
                setEditorVisible(true);
            }
            return;
        }
        if (requestCode == SECURITY_REQUEST) {
            if (resultCode == RESULT_OK) loadAccount();
            return;
        }
        if (requestCode == AVATAR_REQUEST) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null && avatarOwnerCurrent(avatarOwner)) {
                startActivityForResult(CreatorAvatarCropActivity.createLocal(this, data.getData()), AVATAR_CROP_REQUEST);
            }
            return;
        }
        if (requestCode != AVATAR_CROP_REQUEST || resultCode != RESULT_OK || data == null) return;
        String owner = avatarOwner;
        java.io.File crop = new java.io.File(data.getStringExtra(CreatorAvatarCropActivity.EXTRA_CROPPED_FILE) == null
                ? "" : data.getStringExtra(CreatorAvatarCropActivity.EXTRA_CROPPED_FILE));
        try {
            java.io.File folder = new java.io.File(getCacheDir(), "profile-avatar-crops");
            if (!crop.getCanonicalFile().getParentFile().equals(folder.getCanonicalFile())) return;
            if (!avatarOwnerCurrent(owner)) { crop.delete(); return; }
            if (crop.length() == 0 || crop.length() > 512 * 1024) throw new java.io.IOException("Invalid crop.");
            byte[] jpeg = java.nio.file.Files.readAllBytes(crop.toPath());
            crop.delete();
            showBusy(true);
            ZeroChillAccountRepository.uploadAvatar(this, owner, jpeg, (updated, error) -> runOnUiThread(() -> {
                if (!avatarOwnerCurrent(owner)) return;
                showBusy(false);
                if (error != null) {
                    ZeroChillToast.makeText(this, error.getMessage(), ZeroChillToast.LENGTH_LONG).show();
                } else {
                    AccountAvatarImages.changed(owner, updated.avatarPath);
                    UpdateInboxStore.refreshActorAvatar(this, owner, updated.avatarPath);
                    if (sameAccount(owner) && sharingEditor != null) {
                        account = updated;
                        profileHero.setAvatarPath(updated.avatarPath);
                        profileHero.setStyle(loadedStyle);
                        updateEditorPreview();
                        sharingEditor.load(true);
                    }
                    ZeroChillToast.makeText(this, "Avatar updated.", ZeroChillToast.LENGTH_SHORT).show();
                }
            }));
        } catch (Exception error) {
            crop.delete();
            ZeroChillToast.makeText(this, "Couldn't read that crop.", ZeroChillToast.LENGTH_LONG).show();
        }
    }

    private EditText field(String hint, int inputType) {
        EditText view = new ZeroChillEditText(this);
        view.setHint(hint);
        view.setHintTextColor(ZeroChillUi.color(this, R.color.zc_text_muted));
        view.setTextColor(Color.rgb(242, 244, 247));
        view.setTextSize(14);
        view.setSingleLine(true);
        view.setInputType(inputType);
        view.setPadding(dp(15), 0, dp(15), 0);
        view.setBackgroundResource(R.drawable.zc_input_field);
        view.setSelectAllOnFocus(false);
        return view;
    }

    private LinearLayout.LayoutParams fieldParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(50));
        params.setMargins(0, dp(10), 0, 0);
        return params;
    }

    private ZeroChillCheckBox check(String label) {
        ZeroChillCheckBox view = new ZeroChillCheckBox(this);
        view.setText(label);
        view.setTextColor(ZeroChillUi.color(this, R.color.zc_text_secondary));
        view.setTextSize(12.5f);
        view.setPadding(0, dp(6), 0, 0);
        return view;
    }

    private TextView tab(String label, boolean selected) {
        TextView view = text(
                label,
                11,
                selected ? AppearanceTheme.accent(ZeroChillAccountActivity.this) : ZeroChillUi.color(this, R.color.zc_text_secondary),
                true
        );
        view.setGravity(Gravity.CENTER);
        view.setLetterSpacing(0.04f);
        view.setBackground(selected ? selectedTabBackground() : quietTabBackground());
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }

    private TextView primaryButton(String label) {
        TextView view = text(label, 14, AppearanceTheme.primaryText(ZeroChillAccountActivity.this), true);
        ZeroChillUi.styleAction(view, true);
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }

    private TextView secondaryButton(String label) {
        TextView view = text(label, 14, AppearanceTheme.primaryText(ZeroChillAccountActivity.this), true);
        ZeroChillUi.styleAction(view, false);
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }

    private void addEyebrow(LinearLayout parent, String value) {
        TextView eyebrow = text(value, 12, AppearanceTheme.mutedText(ZeroChillAccountActivity.this), true);
        eyebrow.setLetterSpacing(0.12f);
        parent.addView(eyebrow);
    }

    private LinearLayout wordmark(float size) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView zero = text("ZERO", Math.round(size), Color.rgb(243, 244, 246), true);
        TextView chill = text("CHILL", Math.round(size), UiPalette.PRIMARY, false);
        row.addView(zero);
        row.addView(chill);
        return row;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, android.graphics.Typeface.BOLD);
        return view;
    }

    private GradientDrawable panelBackground(int radiusDp) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(AppearanceTheme.surface(ZeroChillAccountActivity.this));
        background.setCornerRadius(dp(radiusDp));
        background.setStroke(dp(1), AppearanceTheme.outline(ZeroChillAccountActivity.this));
        return background;
    }

    private GradientDrawable selectedTabBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(ZeroChillUi.color(ZeroChillAccountActivity.this, R.color.zc_cyan_container));
        background.setCornerRadius(dp(12));
        background.setStroke(dp(1), AppearanceTheme.accent(ZeroChillAccountActivity.this));
        return background;
    }

    private GradientDrawable quietTabBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(AppearanceTheme.surface(ZeroChillAccountActivity.this));
        background.setCornerRadius(dp(12));
        background.setStroke(dp(1), AppearanceTheme.outline(ZeroChillAccountActivity.this));
        return background;
    }

    private void setFormEnabled(boolean enabled) {
        setEnabledRecursive(content, enabled);
        progress.setVisibility(enabled ? View.GONE : View.VISIBLE);
    }

    private void setEnabledRecursive(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (!(view instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup group = (android.view.ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            setEnabledRecursive(group.getChildAt(i), enabled);
        }
    }

    private void showBusy(boolean busy) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        content.setVisibility(busy ? View.INVISIBLE : View.VISIBLE);
        if (editingProfile && editorHost.getChildCount() > 0) {
            editorHost.setVisibility(busy ? View.INVISIBLE : View.VISIBLE);
        }
    }

    private void showRetry() {
        content.removeAllViews();
        content.addView(text("Couldn't load your account. Check your connection and try again.",
                14, ZeroChillUi.color(this, R.color.zc_text_secondary), false));
        TextView retry = primaryButton("TRY AGAIN");
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(48));
        params.topMargin = dp(20);
        content.addView(retry, params);
        retry.setOnClickListener(v -> loadAccount());
    }

    private void showMessage(String message) {
        content.removeAllViews();
        content.addView(text(message, 14, ZeroChillUi.color(this, R.color.zc_text_secondary), false));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

