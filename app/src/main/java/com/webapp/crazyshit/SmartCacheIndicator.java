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
    SmartCacheIndicator(Context context) { this(context,false); }
    SmartCacheIndicator(Context context, boolean ring) {
        super(context);
        setOrientation(VERTICAL);
        label = new TextView(context);
        label.setTextSize(11);
        label.setTextColor(AppearanceTheme.accent(context));
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        progress = new SmartCacheProgressView(context);
        progress.setRing(ring);
        if (ring) {
            addView(progress,new LayoutParams(-1,-1));
        } else {
            android.widget.FrameLayout capsule=new android.widget.FrameLayout(context);
            capsule.addView(progress,new android.widget.FrameLayout.LayoutParams(-1,-1));
            label.setTextColor(AppearanceTheme.isLight(context)?android.graphics.Color.BLACK:android.graphics.Color.WHITE);
            label.setGravity(android.view.Gravity.CENTER);
            label.setPadding(8,0,8,0);
            capsule.addView(label,new android.widget.FrameLayout.LayoutParams(-1,-1));
            addView(capsule,new LayoutParams(-1,Math.round(28*getResources().getDisplayMetrics().density)));
        }
        setClickable(false);
        setFocusable(false);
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
        String message=GalleryIndexWorker.displayStatus(getContext(),task);
        float fraction=SmartCachePresentation.fraction(status,task.optInt("ready"),task.optInt("total"));
        label.setText(message + (fraction>=0 ? "  ·  "+Math.round(fraction*100)+"%" : ""));
        setContentDescription(message);
        progress.setProgress(SmartCachePresentation.fraction(status, task.optInt("ready"), task.optInt("total")),
                SmartCachePresentation.moving(status, paused));
        setVisibility(VISIBLE);
    }
}
