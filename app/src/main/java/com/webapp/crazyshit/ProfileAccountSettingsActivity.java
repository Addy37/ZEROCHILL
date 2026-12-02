package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.TextView;

/** A bounded account settings screen, independent of profile gallery pagination. */
public final class ProfileAccountSettingsActivity extends Activity {
    private static final int SECURITY = 1, GUIDE = 2;
    private String owner;
    private TextView identity;
    private boolean signingOut;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ZeroChillUi.applySystemBars(this);
        owner = ZeroChillSessionStore.currentUserId(this);
        if (owner.isEmpty()) { finish(); return; }

        ProfileEditorPage page = new ProfileEditorPage(this, "Profile settings", this::finish, true);
        int accent = AppearanceTheme.accent(this);
        identity = page.secondary("Your ZEROCHILL account");
        ProfilePresentation.add(page.body, identity, 4);
        heading(page, "PROFILE");
        row(page, "Profile privacy", "Choose who can see your profile and manage follow approval.",
                ProfileGlyph.Kind.LOCK, () -> guide(1));
        row(page, "Profile help", "Reopen the profile setup guide.",
                ProfileGlyph.Kind.IDENTITY, () -> guide(0));
        row(page, "Notifications & follow requests", "See your requests and recent activity.",
                ProfileGlyph.Kind.RELATIONSHIPS, () -> startActivity(new Intent(this, UpdateInboxActivity.class)));
        heading(page, "ACCOUNT & SECURITY");
        row(page, "Change email", "", ProfileGlyph.Kind.IDENTITY, () -> security("email"));
        row(page, "Change password", "", ProfileGlyph.Kind.LOCK, () -> security("password"));
        row(page, "Notification preferences", "", ProfileGlyph.Kind.PALETTE,
                () -> startActivity(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.EXTRA_SECTION, "Notifications")));
        row(page, "Blocked users", "", ProfileGlyph.Kind.LOCK,
                () -> startActivity(new Intent(this, ZeroChillSocialSettingsActivity.class)
                        .putExtra(ZeroChillSocialSettingsActivity.EXTRA_MODE, "blocked")));
        row(page, "Delete account", "", ProfileGlyph.Kind.LOCK, () -> security("delete"));
        TextView signOut = page.action("Sign out", accent, false, this::confirmSignOut);
        signOut.setTextColor(Color.rgb(228,138,138));
        setContentView(page);
        ProfileEditorPage.fitStandalone(getWindow(),page);
        page.playEntrance(false);
        loadIdentity();
    }

    private void heading(ProfileEditorPage page, String title) {
        TextView view = page.secondary(title);
        view.setLetterSpacing(.08f);
        ProfilePresentation.add(page.body, view, 20);
    }

    private void row(ProfileEditorPage page, String label, String detail, ProfileGlyph.Kind kind, Runnable action) {
        android.widget.LinearLayout card = new android.widget.LinearLayout(this);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        card.setPadding(page.dp(14),page.dp(12),page.dp(14),page.dp(12));
        card.setMinimumHeight(page.dp(48));
        card.setBackground(ProfilePresentation.panel(this,AppearanceTheme.outline(this)));
        TextView title = page.label(label,15,true);
        ProfileGlyph glyph = new ProfileGlyph(kind, AppearanceTheme.accent(this));
        glyph.setBounds(0,0,page.dp(21),page.dp(21));
        title.setCompoundDrawablesRelative(glyph,null,null,null);
        title.setCompoundDrawablePadding(page.dp(10));
        card.addView(title);
        if (!detail.isEmpty()) ProfilePresentation.add(card,page.secondary(detail),5);
        card.setContentDescription(label);
        card.setOnClickListener(v -> { if (current() && !signingOut) action.run(); });
        ZeroChillMotion.installPressFeedback(card);
        ProfilePresentation.add(page.body,card,8);
    }

    private boolean current() {
        return !isFinishing() && !isDestroyed() && owner.equals(ZeroChillSessionStore.currentUserId(this));
    }

    private void loadIdentity() {
        ZeroChillAccountRepository.current(this,(state,error) -> runOnUiThread(() -> {
            if (current() && state != null && state.signedIn && owner.equals(state.userId))
                identity.setText("@" + state.username + (state.email.isEmpty() ? "" : "\n" + state.email));
        }));
    }

    @Override protected void onResume() {
        super.onResume();
        if (owner != null && !current() && !signingOut) finish();
    }

    private void security(String mode) {
        startActivityForResult(new Intent(this,ZeroChillAccountSecurityActivity.class)
                .putExtra(ZeroChillAccountSecurityActivity.EXTRA_MODE,mode),SECURITY);
    }

    private void guide(int step) {
        startActivityForResult(new Intent(this,ProfileSetupActivity.class)
                .putExtra(ProfileSetupActivity.EXTRA_START_STEP,step),GUIDE);
    }

    private void confirmSignOut() {
        if (!current() || signingOut) return;
        new ZeroChillDialog.Builder(this).setTitle("Sign out?")
                .setMessage("Your local favorites, downloads and history stay on this device.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Sign out",(dialog,which) -> {
                    if (!current() || signingOut) return;
                    signingOut = true;
                    ZeroChillAccountRepository.signOut(this,(ignored,error) -> runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        setResult(RESULT_OK);
                        finish();
                    }));
                }).show();
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (!current()) { finish(); return; }
        if (result == RESULT_OK && (request == SECURITY || request == GUIDE)) {
            setResult(RESULT_OK);
            if (request == SECURITY) loadIdentity();
        }
    }
}
