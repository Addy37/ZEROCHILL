package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Optional, opaque browsing cover. A reveal is never persisted, even on rotation. */
final class LibraryPrivacy extends LinearLayout implements Application.ActivityLifecycleCallbacks {
    private static final String SETTING = "library_discreet";
    private final Activity host;
    private final FrameLayout parent;
    private final boolean hub;
    private final java.util.Map<View, Integer> hidden = new java.util.WeakHashMap<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (prefs, key) -> {
        if (SETTING.equals(key)) conceal();
    };
    private boolean inScope = true;

    static boolean enabled(Context context) { return prefs(context).getBoolean(SETTING, false); }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE);
    }

    static void protectDestination(Activity host) {
        if (!enabled(host)) return;
        // Install after setContentView, before the window draws its first frame.
        View decor = host.getWindow().getDecorView();
        decor.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                decor.getViewTreeObserver().removeOnPreDrawListener(this);
                FrameLayout content = host.findViewById(android.R.id.content);
                if (!host.isFinishing() && content != null && content.findViewWithTag("library-curtain") == null)
                    install(host, content, false);
                return false;
            }
        });
    }

    static LibraryPrivacy install(Activity host, FrameLayout parent, boolean hub) {
        LibraryPrivacy cover = new LibraryPrivacy(host, parent, hub);
        parent.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        cover.conceal();
        return cover;
    }

    private LibraryPrivacy(Activity host, FrameLayout parent, boolean hub) {
        super(host);
        this.host = host;
        this.parent = parent;
        this.hub = hub;
        setTag("library-curtain");
        setOrientation(VERTICAL);
        setClickable(true);
        setGravity(Gravity.CENTER);
        setBackgroundColor(0xff05060a);
        setPadding(dp(20), 0, dp(20), 0);
        setElevation(dp(16));
        ImageView icon = new ImageView(host);
        icon.setImageResource(R.drawable.ic_action_hide);
        icon.setColorFilter(AppearanceTheme.accent(host));
        addView(icon, new LayoutParams(dp(32), dp(32)));
        TextView title = label("Library hidden", 21, AppearanceTheme.primaryText(host));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, dp(8), 0, dp(8));
        addView(title);
        TextView reveal = label("Tap to reveal", 15, AppearanceTheme.onAccent(host));
        reveal.setBackground(BrowseUi.rounded(host, AppearanceTheme.accent(host), 24));
        reveal.setPadding(dp(24), 0, dp(24), 0);
        reveal.setOnClickListener(v -> reveal());
        ZeroChillMotion.installPressFeedback(reveal);
        addView(reveal, new LayoutParams(-2, dp(48)));
        if (hub) {
            TextView disable = label("Turn off discreet mode", 14, AppearanceTheme.secondaryText(host));
            disable.setOnClickListener(v -> setEnabledSetting(false));
            addView(disable, new LayoutParams(-2, dp(48)));
        }
        setOnClickListener(v -> reveal());
    }

    private int dp(int value) { return BrowseUi.dp(host, value); }
    private TextView label(String copy, int size, int color) {
        TextView label = BrowseUi.text(host, copy, size, color);
        label.setGravity(Gravity.CENTER);
        return label;
    }

    void hideNow() {
        if (!enabled(host)) setEnabledSetting(true);
        conceal();
    }

    private void setEnabledSetting(boolean value) {
        prefs(host).edit().putBoolean(SETTING, value).apply();
        ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.LIBRARY, ZeroChillDiagnostics.Event.MODE_CHANGED,
                SmartCacheDiagnostics.Provider.UNKNOWN, value ? 1 : 0);
    }

    void scope(boolean library) {
        inScope = library;
        conceal();
    }

    void conceal() {
        if (!inScope || !enabled(host)) { reveal(); return; }
        for (int i = 0; i < parent.getChildCount(); ++i) {
            View child = parent.getChildAt(i);
            if (child == this) continue;
            hidden.putIfAbsent(child, child.getImportantForAccessibility());
            child.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        setVisibility(VISIBLE);
        bringToFront();
    }

    private void reveal() {
        hidden.forEach(View::setImportantForAccessibility);
        hidden.clear();
        setVisibility(GONE);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        host.getApplication().registerActivityLifecycleCallbacks(this);
        prefs(host).registerOnSharedPreferenceChangeListener(changes);
        conceal();
    }

    @Override protected void onDetachedFromWindow() {
        host.getApplication().unregisterActivityLifecycleCallbacks(this);
        prefs(host).unregisterOnSharedPreferenceChangeListener(changes);
        reveal();
        super.onDetachedFromWindow();
    }

    @Override public void onActivityPaused(Activity activity) { if (activity == host) conceal(); }
    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityResumed(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
