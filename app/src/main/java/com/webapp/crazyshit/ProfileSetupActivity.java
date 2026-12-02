package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;

/** Four-step, account-scoped profile setup. Draft choices never change the server until Finish. */
public final class ProfileSetupActivity extends Activity {
    static final String EXTRA_NEW_ACCOUNT = "profile_setup_new_account";
    static final String EXTRA_START_STEP = "profile_setup_start_step";
    private static final String STORE = "guided_experience";
    private static final String PENDING = "profile_setup_pending_signup";
    private static final String[] KEYS = {"creators","liked","saved","collections","relationships"};
    private static final String[] LABELS = {"Favorite creators","Liked videos","Watch Later","Collections","Follower counts"};
    private static final String[] VALUES = {"private","friends","everyone"};
    private static final String[] AUDIENCES = {"Only me","Friends only","Everyone"};
    private static final ProfileGlyph.Kind[] ICONS = {ProfileGlyph.Kind.CREATORS,ProfileGlyph.Kind.LIKED,
            ProfileGlyph.Kind.SAVED,ProfileGlyph.Kind.COLLECTIONS,ProfileGlyph.Kind.RELATIONSHIPS};
    private static final String APPROVAL = "require_follow_approval", SYNC = "bookmark_sync";
    private String owner;
    private int step;
    private Bundle choices = new Bundle(), touched = new Bundle();
    private boolean newAccount, ready, saving, legacyCreators, complete, recovering;
    private ProfileEditorPage page;

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(STORE,Context.MODE_PRIVATE);
    }
    static boolean introduced(Context context,String owner) {
        return prefs(context).getBoolean("profile_setup_v1_" + owner,false);
    }
    static void markIntroduced(Context context,String owner) {
        prefs(context).edit().putBoolean("profile_setup_v1_" + owner,true)
                .remove("profile_setup_new_" + owner).apply();
    }
    static void rememberSignup(Context context,String email) {
        prefs(context).edit().putString(PENDING,email.trim().toLowerCase(java.util.Locale.ROOT)).apply();
    }
    static boolean isNewAccount(Context context,ZeroChillAccountRepository.AccountState state) {
        SharedPreferences p = prefs(context);
        if (!state.email.isEmpty() && state.email.trim().toLowerCase(java.util.Locale.ROOT)
                .equals(p.getString(PENDING,""))) {
            p.edit().remove(PENDING).putBoolean("profile_setup_new_" + state.userId,true).apply();
        }
        return p.getBoolean("profile_setup_new_" + state.userId,false) && !introduced(context,state.userId);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ZeroChillUi.applySystemBars(this);
        owner = ZeroChillSessionStore.currentUserId(this);
        if (owner.isEmpty() || (state != null && !owner.equals(state.getString("owner","")))) { finish(); return; }
        newAccount = getIntent().getBooleanExtra(EXTRA_NEW_ACCOUNT,false);
        step = Math.max(0,Math.min(3,getIntent().getIntExtra(EXTRA_START_STEP,0)));
        if (state != null) {
            step = state.getInt("step",step);
            choices = state.getBundle("choices");
            touched = state.getBundle("touched");
            if (choices == null) choices = new Bundle();
            if (touched == null) touched = new Bundle();
            ready = state.getBoolean("ready");
            legacyCreators = state.getBoolean("legacy_creators");
            complete = state.getBoolean("complete");
            recovering = state.getBoolean("saving");
        }
        if (complete) showComplete();
        else if (ready && !recovering) render();
        else load();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("owner",owner); out.putInt("step",step); out.putBundle("choices",choices);
        out.putBundle("touched",touched); out.putBoolean("ready",ready);
        out.putBoolean("legacy_creators",legacyCreators); out.putBoolean("complete",complete);
        out.putBoolean("saving",saving || recovering);
        super.onSaveInstanceState(out);
    }

    private boolean current() {
        return !isFinishing() && !isDestroyed() && owner != null
                && owner.equals(ZeroChillSessionStore.currentUserId(this));
    }
    @Override protected void onResume() {
        super.onResume();
        if (!current()) finish();
    }

    private void load() {
        page = new ProfileEditorPage(this,"Profile setup",this::back,true);
        page.describe("Loading your current privacy settings…");
        page.action("Skip for now",AppearanceTheme.accent(this),false,this::skip);
        setContentView(page);
        ProfileEditorPage.fitStandalone(getWindow(),page);
        MemberProfileRepository.loadState(this,owner,(state,error) -> runOnUiThread(() -> {
            if (!current()) return;
            if (error != null || state == null || state.requireFollowApproval == null
                    || !hasAudiences(state)) {
                page.body.removeAllViews();
                page.describe("Couldn't load your profile settings. Your privacy hasn't changed.");
                page.action("Try again",AppearanceTheme.accent(this),true,this::load);
                return;
            }
            if (recovering) {
                recovering = false;
                if (matches(state)) { markIntroduced(this,owner); showComplete(); return; }
            }
            if (!ready) {
                legacyCreators = state.legacyCreatorsShared;
                boolean untouched = !legacyCreators && !state.bookmarkSync && state.requireFollowApproval;
                for (String key : KEYS) {
                    String value = state.visibility.optString(key,"private");
                    choices.putString(key,value);
                    untouched &= "private".equals(value);
                }
                choices.putBoolean(APPROVAL,state.requireFollowApproval);
                choices.putBoolean(SYNC,state.bookmarkSync);
                if (newAccount && untouched) recommend();
                ready = true;
            }
            render();
        }));
    }

    private static boolean hasAudiences(MemberProfileRepository.State state) {
        for (String key : KEYS) if (!state.visibility.has(key)) return false;
        return true;
    }

    private boolean matches(MemberProfileRepository.State state) {
        for (String key : KEYS) {
            if (touched.containsKey(key) && !choices.getString(key,"private")
                    .equals(state.visibility.optString(key,"private"))) return false;
        }
        return (!touched.containsKey(APPROVAL) || choices.getBoolean(APPROVAL) == state.requireFollowApproval)
                && (!touched.containsKey(SYNC) || choices.getBoolean(SYNC) == state.bookmarkSync);
    }

    private void recommend() {
        for (String key : KEYS) {
            choices.putString(key,"friends");
            touched.putBoolean(key,true);
        }
        choices.putBoolean(APPROVAL,true); touched.putBoolean(APPROVAL,true);
        choices.putBoolean(SYNC,false); touched.putBoolean(SYNC,true);
    }

    private void render() {
        if (!current() || !ready) return;
        int accent = AppearanceTheme.accent(this);
        page = new ProfileEditorPage(this,"Profile setup",this::back,true);
        TextView position = page.secondary("Step " + (step+1) + " of 4");
        position.setGravity(Gravity.CENTER);
        ProfilePresentation.add(page.body,position,0);
        LinearLayout bars = new LinearLayout(this);
        for (int i=0;i<4;i++) {
            View bar = new View(this);
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(i<=step?accent:AppearanceTheme.outline(this));
            fill.setCornerRadius(page.dp(4)); bar.setBackground(fill);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0,page.dp(5),1);
            bp.setMarginEnd(i==3?0:page.dp(5)); bars.addView(bar,bp);
        }
        ProfilePresentation.add(page.body,bars,12);
        if (step == 0) {
            WizardMascotArt.Welcome mascot = new WizardMascotArt.Welcome(this,accent);
            page.body.addView(mascot,new LinearLayout.LayoutParams(-1,page.dp(180)));
            title("Set up your profile");
            page.describe("Your profile brings together your creators, likes, saved videos and collections. You control who can see each section.");
            page.describe("Your existing privacy choices stay in place unless you change them here.");
        } else if (step == 1) {
            title("Your privacy");
            page.describe("Only me keeps a section private. Friends only means people you both follow. Everyone means signed-in ZEROCHILL members.");
            for (int i=0;i<KEYS.length;i++) {
                final int at=i;
                row(LABELS[i],audience(choices.getString(KEYS[i],"private")),ICONS[i],() -> select(at));
            }
            if (legacyCreators && !touched.containsKey("creators")) page.describe("Previously shared creator highlights stay as they are until you choose an audience.");
            TextView recommended = ProfilePresentation.action(this,"Use recommended Friends-only settings",accent,false);
            recommended.setOnClickListener(v -> {
                if (saving) return;
                for (String key : KEYS) { choices.putString(key,"friends"); touched.putBoolean(key,true); }
                render();
            });
            ProfilePresentation.add(page.body,recommended,12);
        } else if (step == 2) {
            title("Your connections");
            page.describe("A friend is someone you follow who also follows you. Each person controls their own approval settings.");
            toggleRow("Require follow approval","Review incoming requests before members follow you.",APPROVAL);
            toggleRow("Watch Later sync","Sync supported saves to your account across devices.",SYNC);
            page.describe("Watch Later is visible on your profile only when sync is enabled and your audience allows it. Downloads and watch history stay private.");
        } else {
            title("Review & finish");
            page.describe("Review your choices. Nothing changes until you tap Finish.");
            for (int i=0;i<KEYS.length;i++) {
                String value = audience(choices.getString(KEYS[i],"private"));
                if (i==0 && legacyCreators && !touched.containsKey(KEYS[i])) value="Keep existing highlights";
                row(LABELS[i],value,ICONS[i],null);
            }
            row("Follow approval",choices.getBoolean(APPROVAL)?"On":"Off",ProfileGlyph.Kind.LOCK,null);
            row("Watch Later sync",choices.getBoolean(SYNC)?"On":"Off",ProfileGlyph.Kind.SAVED,null);
        }
        TextView next = page.action(step==0?"Get started":step==3?"Finish":"Next",accent,true,() -> {
            if (saving) return;
            if (step==3) save(); else { step++; render(); }
        });
        next.setEnabled(!saving);
        page.action(step==0?"Skip for now":"Back",accent,false,this::back);
        setContentView(page);
        ProfileEditorPage.fitStandalone(getWindow(),page);
        page.playEntrance(false);
    }

    private void title(String label) {
        TextView view = page.label(label,27,true);
        ProfilePresentation.add(page.body,view,18);
    }

    private void row(String label,String detail,ProfileGlyph.Kind kind,Runnable action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(page.dp(13),page.dp(11),page.dp(13),page.dp(11));
        card.setBackground(ProfilePresentation.panel(this,AppearanceTheme.outline(this)));
        TextView heading = page.label(label,15,true);
        ProfileGlyph glyph = new ProfileGlyph(kind,AppearanceTheme.accent(this));
        glyph.setBounds(0,0,page.dp(20),page.dp(20));
        heading.setCompoundDrawablesRelative(glyph,null,null,null);
        heading.setCompoundDrawablePadding(page.dp(8));
        card.addView(heading);
        ProfilePresentation.add(card,page.secondary(detail),4);
        if (action != null) {
            card.setContentDescription(label + ", " + detail + ", change");
            card.setOnClickListener(v -> { if (!saving && current()) action.run(); });
            ZeroChillMotion.installPressFeedback(card);
        }
        ProfilePresentation.add(page.body,card,9);
    }

    private void select(int index) {
        String key=KEYS[index];
        int selected=java.util.Arrays.asList(VALUES).indexOf(choices.getString(key,"private"));
        new ZeroChillDialog.Builder(this).setTitle(LABELS[index])
                .setSingleChoiceItems(AUDIENCES,selected,(dialog,which) -> {
                    choices.putString(key,VALUES[which]); touched.putBoolean(key,true);
                    dialog.dismiss(); render();
                }).setNegativeButton("Cancel",null).show();
    }

    private void toggleRow(String label,String detail,String key) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(page.dp(13),page.dp(11),page.dp(13),page.dp(11));
        card.setBackground(ProfilePresentation.panel(this,AppearanceTheme.outline(this)));
        android.widget.Switch control = new android.widget.Switch(this);
        control.setText(label);
        control.setTextColor(AppearanceTheme.primaryText(this));
        control.setTextSize(15);
        control.setMinHeight(page.dp(48));
        int accent=AppearanceTheme.accent(this);
        int[][] states={{android.R.attr.state_checked},{}};
        control.setThumbTintList(new android.content.res.ColorStateList(states,
                new int[]{accent,AppearanceTheme.secondaryText(this)}));
        control.setTrackTintList(new android.content.res.ColorStateList(states,
                new int[]{androidx.core.graphics.ColorUtils.setAlphaComponent(accent,110),AppearanceTheme.outline(this)}));
        control.setChecked(choices.getBoolean(key));
        control.setOnCheckedChangeListener((button,checked) -> {
            if (!saving && current()) { choices.putBoolean(key,checked); touched.putBoolean(key,true); }
        });
        card.addView(control);
        ProfilePresentation.add(card,page.secondary(detail),5);
        ProfilePresentation.add(page.body,card,9);
    }
    private static String audience(String value) {
        int i=java.util.Arrays.asList(VALUES).indexOf(value);
        return AUDIENCES[i<0?0:i];
    }

    private void save() {
        if (!current() || saving) return;
        java.util.Map<String,Object> changed = new java.util.LinkedHashMap<>();
        for (String key : KEYS) if (touched.containsKey(key)) changed.put(key,choices.getString(key,"private"));
        if (touched.containsKey(APPROVAL)) changed.put(APPROVAL,choices.getBoolean(APPROVAL));
        if (touched.containsKey(SYNC)) changed.put(SYNC,choices.getBoolean(SYNC));
        if (changed.isEmpty()) { markIntroduced(this,owner); showComplete(); return; }
        saving=true; render();
        MemberProfileRepository.savePrivacy(this,new JSONObject(changed),(ok,error) -> runOnUiThread(() -> {
            if (!current()) return;
            saving=false;
            if (error == null && Boolean.TRUE.equals(ok)) {
                markIntroduced(this,owner); showComplete();
            } else {
                render();
                ZeroChillToast.makeText(this,"Couldn't save profile settings. Try again.",ZeroChillToast.LENGTH_LONG).show();
            }
        }));
    }

    private void showComplete() {
        complete=true;
        setResult(RESULT_OK);
        int accent=AppearanceTheme.accent(this);
        page=new ProfileEditorPage(this,"Profile setup",this::finish,true);
        page.body.addView(new WizardMascotArt.Welcome(this,accent),new LinearLayout.LayoutParams(-1,page.dp(180)));
        title("You're all set!");
        page.describe("Your profile is ready. Change your choices anytime from Profile settings.");
        page.action("Done",accent,true,this::finish);
        setContentView(page);
        ProfileEditorPage.fitStandalone(getWindow(),page); page.playEntrance(false);
    }
    private void skip() {
        if (saving || !current()) return;
        markIntroduced(this,owner); finish();
    }
    private void back() {
        if (saving) return;
        if (complete) finish();
        else if (!ready || step==0) skip();
        else {step--;render();}
    }
    @Override public void onBackPressed() { back(); }
}
