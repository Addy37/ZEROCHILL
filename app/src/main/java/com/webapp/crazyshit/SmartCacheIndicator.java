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
    private final TextView percent, acquired;
    private TextView feedback;
    private final Runnable feedbackTick = new Runnable() {
        @Override public void run() {
            if (feedback == null || !isAttachedToWindow()) return;
            renderFeedback(key.isEmpty() ? null : GalleryIndexWorker.record(getContext(), key));
            postDelayed(this, 2000);
        }
    };
    private final boolean ring;
    private boolean dashboardStable;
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
        acquired=new TextView(context);acquired.setTextSize(12);acquired.setTextColor(AppearanceTheme.accent(context));
        progress = new SmartCacheProgressView(context);
        progress.setRing(ring);
        if (ring) {
            addView(progress,new LayoutParams(-1,-1));
        } else {
            addView(acquired,new LayoutParams(-1,-2));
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
        String next=sessionKey==null?"":sessionKey;
        if(!next.equals(key))progress.resetProgress();
        key=next;
        render();
    }
    void setCompactRing() { progress.setCompactRing(); }
    void setDashboardStable(){
        dashboardStable=true;acquired.setSingleLine(true);acquired.setEllipsize(android.text.TextUtils.TruncateAt.END);
    }
    void showFeedback() {
        if (ring || feedback != null) return;
        feedback = new TextView(getContext());
        feedback.setTextSize(11);
        feedback.setTextColor(AppearanceTheme.mutedText(getContext()));
        feedback.setVisibility(dashboardStable?INVISIBLE:GONE);
        if(dashboardStable){feedback.setMinLines(2);feedback.setMaxLines(2);feedback.setEllipsize(android.text.TextUtils.TruncateAt.END);}
        addView(feedback, new LayoutParams(-1,-2));
        render();
        if (isAttachedToWindow()) post(feedbackTick);
    }
    private void renderFeedback(JSONObject task) {
        if (feedback == null) return;
        String value = SmartCacheFeedback.label(task, SmartCachePolicy.enabled(getContext(), SmartCachePolicy.PAUSED));
        if (!value.contentEquals(feedback.getText())) feedback.setText(value);
        feedback.setVisibility(value.isEmpty() ? (dashboardStable?INVISIBLE:GONE) : VISIBLE);
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        GalleryIndexWorker.preferences(getContext()).registerOnSharedPreferenceChangeListener(listener);
        getContext().getSharedPreferences("smart_cache_settings", 0).registerOnSharedPreferenceChangeListener(policy);
        render();
        if (feedback != null) { removeCallbacks(feedbackTick); post(feedbackTick); }
    }
    @Override protected void onDetachedFromWindow() {
        removeCallbacks(feedbackTick);
        GalleryIndexWorker.preferences(getContext()).unregisterOnSharedPreferenceChangeListener(listener);
        getContext().getSharedPreferences("smart_cache_settings", 0).unregisterOnSharedPreferenceChangeListener(policy);
        super.onDetachedFromWindow();
    }
    private void render() {
        JSONObject task = key.isEmpty() ? null : GalleryIndexWorker.record(getContext(), key);
        renderFeedback(task);
        if (!GalleryIndexWorker.active(task)) {
            if(dashboardStable&&task!=null){
                acquired.setText(SmartCachePresentation.found(task.optInt("items")));
                label.setText(GalleryIndexWorker.displayStatus(getContext(),task));percent.setVisibility(GONE);
                progress.setBlocked(true);progress.setVisibility(INVISIBLE);progress.setProgress(-1f,false);
                setVisibility(VISIBLE);return;
            }
            boolean ready=ring&&task!=null&&"Ready".equals(task.optString("status"));
            setVisibility(ready?VISIBLE:GONE);
            if(ready){progress.setBlocked(false);progress.setComplete(true);progress.setProgress(1f,false);setContentDescription("Gallery ready");}
            else progress.resetProgress();
            return;
        }
        progress.setComplete(false);
        String status = task.optString("status");
        boolean paused = SmartCachePolicy.enabled(getContext(), SmartCachePolicy.PAUSED);
        String message=GalleryIndexWorker.displayStatus(getContext(),task);
        String progressPhase = task.optBoolean("paginationFinished") && !task.optBoolean("refreshPending")
                ? "Preparing thumbnails" : status;
        boolean blocked=paused||"Waiting".equals(status)||"Stopping".equals(message)||message.startsWith("Waiting for");
        float fraction=SmartCachePresentation.visibleFraction(status,progressPhase,task.optInt("ready"),task.optInt("total"),blocked);
        int items=task.optInt("items"),ready=task.optInt("ready"),total=task.optInt("total");
        String count=SmartCachePresentation.found(items);
        acquired.setText(count);
        if(!blocked&&"Preparing thumbnails".equals(status)&&total>0)
            message=SmartCachePresentation.previewCount(ready,total);
        else if(!blocked&&"Fetching".equals(status)&&"Getting ready".equals(message))
            message=ready>0?SmartCachePresentation.foundPreviews(ready):"Finding content";
        label.setText(message);
        percent.setText(fraction>=0?Math.round(fraction*100)+"%":"");
        percent.setVisibility(fraction>=0?VISIBLE:GONE);
        setContentDescription(count+", "+message+(fraction>=0?", "+Math.round(fraction*100)+" percent":""));
        boolean moving=SmartCachePresentation.moving(status,blocked);
        progress.setBlocked(blocked);
        progress.setVisibility(ring||fraction>=0||moving?VISIBLE:dashboardStable?INVISIBLE:GONE);
        progress.setProgress(fraction,moving);
        setVisibility(VISIBLE);
    }
}
