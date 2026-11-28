package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;

/** Exact-session indicator. Listens only while attached; never requests source content. */
final class SmartCacheIndicator extends LinearLayout {
    private final TextView label;
    private final SmartCacheProgressView progress;
    private String key = "";
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (p, changed) -> {
        if (changed == null || key.equals(changed)) render();
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener policy = (p, changed) -> {
        if (changed == null || SmartCachePolicy.PAUSED.equals(changed)) render();
    };
    SmartCacheIndicator(Context context) {
        super(context);
        setOrientation(VERTICAL);
        label = new TextView(context);
        label.setTextSize(11);
        label.setTextColor(AppearanceTheme.accent(context));
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        addView(label, new LayoutParams(-1, -2));
        progress = new SmartCacheProgressView(context);
        addView(progress, new LayoutParams(-1, Math.round(9 * getResources().getDisplayMetrics().density)));
        setVisibility(GONE);
    }
    void bind(String sessionKey) {
        key = sessionKey == null ? "" : sessionKey;
        render();
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        GalleryIndexWorker.preferences(getContext()).registerOnSharedPreferenceChangeListener(listener);
        getContext().getSharedPreferences("smart_cache_settings", 0).registerOnSharedPreferenceChangeListener(policy);
        render();
    }
    @Override protected void onDetachedFromWindow() {
        GalleryIndexWorker.preferences(getContext()).unregisterOnSharedPreferenceChangeListener(listener);
        getContext().getSharedPreferences("smart_cache_settings", 0).unregisterOnSharedPreferenceChangeListener(policy);
        super.onDetachedFromWindow();
    }
    private void render() {
        JSONObject task = key.isEmpty() ? null : GalleryIndexWorker.record(getContext(), key);
        if (!GalleryIndexWorker.active(task)) {
            setVisibility(GONE);
            progress.setProgress(-1, false);
            return;
        }
        String status = task.optString("status");
        boolean paused = SmartCachePolicy.enabled(getContext(), SmartCachePolicy.PAUSED);
        label.setText(GalleryIndexWorker.displayStatus(getContext(), task));
        progress.setProgress(SmartCachePresentation.fraction(status, task.optInt("ready"), task.optInt("total")),
                SmartCachePresentation.moving(status, paused));
        setVisibility(VISIBLE);
    }
}
