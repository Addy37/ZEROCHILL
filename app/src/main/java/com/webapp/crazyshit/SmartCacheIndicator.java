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
    private final TextView percent;
    private final boolean ring;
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
        this.ring=ring;
        setOrientation(VERTICAL);
        label = new TextView(context);
        label.setTextSize(11);
        label.setTextColor(AppearanceTheme.accent(context));
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        percent=new TextView(context);percent.setTextSize(11);percent.setTextColor(AppearanceTheme.accent(context));percent.setGravity(android.view.Gravity.END);
        progress = new SmartCacheProgressView(context);
        progress.setRing(ring);
        if (ring) {
            addView(progress,new LayoutParams(-1,-1));
        } else {
            LinearLayout line=new LinearLayout(context);line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            label.setTextColor(AppearanceTheme.mutedText(context));
            line.addView(label,new LayoutParams(0,-2,1));line.addView(percent,new LayoutParams(-2,-2));addView(line);
            LayoutParams bar=new LayoutParams(-1,Math.round(5*getResources().getDisplayMetrics().density));bar.topMargin=Math.round(4*getResources().getDisplayMetrics().density);
            addView(progress,bar);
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
        boolean blocked=paused||"Stopping".equals(message)||message.startsWith("Waiting for")||"Paused".equals(message);
        if("Fetching".equals(status)&&"Getting ready".equals(message))message="Finding content · "+task.optInt("items")+" found";
        label.setText(message);
        percent.setText(fraction>=0?Math.round(fraction*100)+"%":"");
        percent.setVisibility(fraction>=0?VISIBLE:GONE);
        setContentDescription(message+(fraction>=0?", "+Math.round(fraction*100)+" percent":""));
        boolean moving=SmartCachePresentation.moving(status,blocked);
        progress.setVisibility(ring||fraction>=0||moving?VISIBLE:GONE);
        progress.setProgress(fraction,moving);
        setVisibility(VISIBLE);
    }
}
