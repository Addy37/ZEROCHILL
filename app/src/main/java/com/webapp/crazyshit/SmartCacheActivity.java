package com.webapp.crazyshit;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.widget.Toast;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Locale;

/** Live, theme-aware dashboard for explicitly prepared galleries. */
public final class SmartCacheActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
    private LinearLayout cards, dashboard;
    private View introduction;
    private boolean showingSettings;
    private TextView usage, readyCount, preparingCount, pauseAll, headline, batteryStatus;
    private SmartCacheProgressView storage;
    private TextView adaptiveTitle,adaptiveCount,adaptiveDetail;
    private SmartCacheProgressView adaptiveSlots;
    private String last = "";
    private int showReady = 6;
    private boolean selecting;
    private int accent, ink, muted, surface;
    private boolean reading;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ZeroChillUi.applySystemBars(this);
        accent = AppearanceTheme.accent(this);
        boolean light = AppearanceTheme.isLight(this);
        ink = light ? 0xff16181c : Color.WHITE;
        muted = light ? 0xff575e68 : 0xffa5aab5;
        surface = AppearanceTheme.surface(this);
        LinearLayout root = vertical();
        dashboard=root;
        root.setBackgroundColor(ZeroChillUi.background(this));
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(8), dp(16), dp(8));
        TextView back = action("‹", () -> finish());
        back.setContentDescription("Back");
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(text("Smart Cache", 24, ink, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView help = action("?", () -> {
            SmartCacheGuide.showHelp(this, true);
            if (introduction != null) introduction.setVisibility(View.GONE);
        });
        help.setContentDescription("Smart Cache help");
        header.addView(help, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView gear = action("⚙", this::showSettings);
        gear.setTextSize(24);
        gear.setContentDescription("Smart Cache settings");
        gear.setTooltipText("Change when galleries prepare");
        header.addView(gear, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout body = vertical();
        body.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(body);
        LinearLayout overview = vertical();
        overview.setPadding(dp(14),dp(14),dp(14),dp(12));
        GradientDrawable overviewBg=new GradientDrawable();
        overviewBg.setColor(surface);overviewBg.setCornerRadius(dp(22));overview.setBackground(overviewBg);
        headline = text("Smart Cache active", 16, ink, true);
        LinearLayout top=horizontal(); top.setGravity(Gravity.CENTER_VERTICAL);
        SmartCacheMascotView mascot=new SmartCacheMascotView(this);
        top.addView(mascot,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout info=vertical();info.setPadding(dp(10),0,dp(4),0);
        info.addView(headline);
        usage=text("Checking storage…",12,muted,false);info.addView(usage);
        top.addView(info,new LinearLayout.LayoutParams(0,-2,1));overview.addView(top);
        storage = new SmartCacheProgressView(this);
        LinearLayout.LayoutParams storageParams = new LinearLayout.LayoutParams(-1, dp(6));
        storageParams.topMargin = dp(3);
        overview.addView(storage, storageParams);
        View rule=new View(this);rule.setBackgroundColor(AppearanceTheme.outline(this));
        LinearLayout.LayoutParams ruleParams=new LinearLayout.LayoutParams(-1,dp(1));ruleParams.setMargins(0,dp(12),0,dp(10));overview.addView(rule,ruleParams);
        LinearLayout stats=horizontal();
        readyCount=text("0",27,accent,true);preparingCount=text("0",27,ink,true);
        LinearLayout readyStat=vertical();readyStat.addView(readyCount);readyStat.addView(text("Ready to browse",12,muted,false));
        LinearLayout preparingStat=vertical();preparingStat.addView(preparingCount);preparingStat.addView(text("Getting ready",12,muted,false));
        stats.addView(readyStat,new LinearLayout.LayoutParams(0,-2,1));stats.addView(preparingStat,new LinearLayout.LayoutParams(0,-2,1));overview.addView(stats);
        pauseAll = action("", () -> {
            GalleryIndexWorker.setPaused(this, !SmartCachePolicy.enabled(this, SmartCachePolicy.PAUSED));
            refresh();
        });
        pauseAll.setTextSize(22);
        pauseAll.setTooltipText("Pause or resume background preparation");
        top.addView(pauseAll,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout adaptive=vertical();adaptive.setPadding(dp(12),dp(10),dp(12),dp(10));
        GradientDrawable adaptiveBg=new GradientDrawable();adaptiveBg.setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(accent,20));adaptiveBg.setCornerRadius(dp(14));adaptive.setBackground(adaptiveBg);
        LinearLayout adaptiveLine=horizontal();adaptiveLine.setGravity(Gravity.CENTER_VERTICAL);
        adaptiveTitle=text("Adaptive preparation",14,accent,true);adaptiveCount=text("",14,ink,true);
        adaptiveLine.addView(adaptiveTitle,new LinearLayout.LayoutParams(0,-2,1));adaptiveLine.addView(adaptiveCount);adaptive.addView(adaptiveLine);
        adaptiveSlots=new SmartCacheProgressView(this);LinearLayout.LayoutParams slotParams=new LinearLayout.LayoutParams(-1,dp(6));slotParams.setMargins(0,dp(7),0,dp(7));adaptive.addView(adaptiveSlots,slotParams);
        adaptiveDetail=text("Waiting for preparation",12,muted,false);adaptive.addView(adaptiveDetail);
        LinearLayout.LayoutParams adaptiveParams=new LinearLayout.LayoutParams(-1,-2);adaptiveParams.topMargin=dp(12);overview.addView(adaptive,adaptiveParams);
        body.addView(overview);
        introduction = buildIntroduction();
        introduction.setVisibility(View.GONE);
        body.addView(introduction);
        cards = vertical();
        body.addView(cards);
        TextView add = action("+  Add galleries", this::chooseGalleries);
        add.setTextSize(16);
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(-1, dp(52));
        addParams.topMargin = dp(16);
        body.addView(add, addParams);
        setContentView(root);
        ViewCompat.requestApplyInsets(root);
    }

    private View buildIntroduction() {
        LinearLayout intro = card();
        intro.addView(text("Get galleries ready", 16, ink, true));
        intro.addView(text(SmartCacheGuide.INTRO + " " + SmartCacheGuide.PREPARE, 14, muted, false));
        LinearLayout actions = horizontal();
        TextView help = action("How it works", () -> {
            SmartCacheGuide.showHelp(this, true);
            intro.setVisibility(View.GONE);
        });
        TextView done = action("Got it", () -> {
            SmartCacheGuide.markIntroduced(this);
            intro.setVisibility(View.GONE);
        });
        actions.addView(help, new LinearLayout.LayoutParams(0, dp(48), 1));
        actions.addView(done, new LinearLayout.LayoutParams(0, dp(48), 1));
        intro.addView(actions);
        return intro;
    }

    @Override protected void onResume() { super.onResume(); updateBatteryStatus(); SmartCacheAutomation.kick(this); GalleryIndexScheduler.kick(this); ui.removeCallbacks(tick); ui.post(tick); }
    @Override protected void onPause() { ui.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { io.shutdownNow(); super.onDestroy(); }

    private void showSettings() {
        showingSettings=true;
        LinearLayout root=vertical();
        root.setBackgroundColor(ZeroChillUi.background(this));
        ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom); return insets;
        });
        LinearLayout header=horizontal(); header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back=action("‹",this::closeSettings); back.setContentDescription("Back");
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(56)));
        header.addView(text("Smart Cache settings",22,ink,true),new LinearLayout.LayoutParams(0,-2,1));
        root.addView(header);
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout body=vertical();body.setPadding(dp(16),dp(8),dp(16),dp(24));scroll.addView(body);
        android.content.SharedPreferences prefs=getSharedPreferences("smart_cache_settings",0);
        LinearLayout auto=settingsGroup(body,"Automatic preparation");
        settingSwitch(auto,"Favorite creators",SmartCacheAutomation.enabled(this,SmartCacheAutomation.FAVORITES),v->{
            prefs.edit().putBoolean(SmartCacheAutomation.FAVORITES,v).apply();SmartCacheAutomation.schedule(this,true);
        });
        settingSwitch(auto,"Creators I visit often",SmartCacheAutomation.enabled(this,SmartCacheAutomation.RECENT),v->{
            prefs.edit().putBoolean(SmartCacheAutomation.RECENT,v).apply();if(!v)SmartCacheAutomation.clearRecent(this);SmartCacheAutomation.schedule(this,true);
        });
        settingSwitch(auto,"Check for new content",SmartCacheAutomation.enabled(this,SmartCacheAutomation.REFRESH),v->{
            prefs.edit().putBoolean(SmartCacheAutomation.REFRESH,v).apply();SmartCacheAutomation.schedule(this,true);
        });
        LinearLayout connection=settingsGroup(body,"Connection & battery");
        settingSwitch(connection,"Wi-Fi only",SmartCachePolicy.enabled(this,SmartCachePolicy.WIFI_ONLY),v->SmartCachePolicy.set(this,SmartCachePolicy.WIFI_ONLY,v));
        settingSwitch(connection,"Only while charging",SmartCachePolicy.enabled(this,SmartCachePolicy.CHARGING_ONLY),v->SmartCachePolicy.set(this,SmartCachePolicy.CHARGING_ONLY,v));
        settingSwitch(connection,"Protect battery",SmartCachePolicy.enabled(this,SmartCachePolicy.PROTECT_BATTERY),v->SmartCachePolicy.set(this,SmartCachePolicy.PROTECT_BATTERY,v));
        View batteryRule=new View(this);batteryRule.setBackgroundColor(AppearanceTheme.outline(this));
        LinearLayout.LayoutParams batteryRuleParams=new LinearLayout.LayoutParams(-1,dp(1));batteryRuleParams.setMargins(0,dp(8),0,dp(12));connection.addView(batteryRule,batteryRuleParams);
        connection.addView(text("Background processing",15,ink,true));
        TextView explanation=text("Allow Android to limit Smart Cache less often during overnight preparation. Optional; other battery protections remain active.",13,muted,false);
        explanation.setPadding(0,dp(4),0,dp(8));connection.addView(explanation);
        batteryStatus=text("",13,muted,false);connection.addView(batteryStatus);
        TextView manage=action("Manage battery restrictions",this::openBatterySettings);
        manage.setTextColor(accent);connection.addView(manage,new LinearLayout.LayoutParams(-1,dp(48)));
        updateBatteryStatus();
        LinearLayout storageGroup=settingsGroup(body,"Storage");
        storageGroup.addView(text("Maximum storage",14,ink,true));
        android.widget.RadioGroup limits=new android.widget.RadioGroup(this);
        limits.setOrientation(LinearLayout.VERTICAL);
        int selected=SmartCacheStorage.selected(this);
        for(int x=0;x<SmartCacheStorage.LABELS.length;x++){
            android.widget.RadioButton option=new android.widget.RadioButton(this);
            option.setId(View.generateViewId());option.setText(SmartCacheStorage.LABELS[x]);option.setTextColor(ink);
            option.setButtonTintList(ColorStateList.valueOf(accent));
            limits.addView(option,new LinearLayout.LayoutParams(-1,dp(40)));
            if(x==selected)limits.check(option.getId());
        }
        limits.setOnCheckedChangeListener((group,id)->{
            for(int x=0;x<group.getChildCount();x++)if(group.getChildAt(x).getId()==id){
                SmartCacheStorage.setLimit(this,x);io.execute(()->GalleryIndexWorker.cleanupIfIdle(getApplicationContext()));break;
            }
        });
        storageGroup.addView(limits);
        settingSwitch(storageGroup,"Automatic cleanup",prefs.getBoolean("automatic_cleanup",true),v->{
            prefs.edit().putBoolean("automatic_cleanup",v).apply();if(v)io.execute(()->GalleryIndexWorker.cleanupIfIdle(getApplicationContext()));
        });
        setContentView(root);ViewCompat.requestApplyInsets(root);
        ZeroChillMotion.staggerChildren(body, 0);
    }

    private void updateBatteryStatus(){
        if(batteryStatus==null||!showingSettings)return;
        android.os.PowerManager power=getSystemService(android.os.PowerManager.class);
        boolean exempt=power!=null&&power.isIgnoringBatteryOptimizations(getPackageName());
        batteryStatus.setText(exempt?"Battery optimization exemption enabled":"Battery optimization enabled");
        batteryStatus.setTextColor(exempt?accent:muted);
    }
    private void openBatterySettings(){
        try{
            startActivity(new android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }catch(android.content.ActivityNotFoundException|SecurityException unavailable){
            try{
                startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:"+getPackageName())));
            }catch(android.content.ActivityNotFoundException|SecurityException ignored){
                Toast.makeText(this,"Open Android settings, then Apps > ZeroChill > Battery.",Toast.LENGTH_LONG).show();
            }
        }
    }
    private LinearLayout settingsGroup(LinearLayout body,String name){
        TextView heading=text(name,14,accent,true);heading.setPadding(0,dp(14),0,dp(6));body.addView(heading);
        LinearLayout group=card();body.addView(group);return group;
    }
    private void settingSwitch(LinearLayout group,String name,boolean checked,java.util.function.Consumer<Boolean> callback){
        androidx.appcompat.widget.SwitchCompat toggle=new androidx.appcompat.widget.SwitchCompat(this);
        toggle.setText(name);toggle.setTextColor(ink);toggle.setTextSize(15);
        toggle.setThumbTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{accent,muted}));
        toggle.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
                new int[]{androidx.core.graphics.ColorUtils.setAlphaComponent(accent,110),AppearanceTheme.outline(this)}));
        toggle.setChecked(checked);toggle.setOnCheckedChangeListener((button,value)->callback.accept(value));
        group.addView(toggle,new LinearLayout.LayoutParams(-1,dp(48)));
    }
    private void closeSettings(){
        showingSettings=false;batteryStatus=null;setContentView(dashboard);ViewCompat.requestApplyInsets(dashboard);last="";refresh();
    }
    @Override public void onBackPressed(){if(showingSettings)closeSettings();else super.onBackPressed();}

    private void chooseGalleries() {
        if (selecting || io.isShutdown()) return;
        selecting = true;
        io.execute(() -> {
            ArrayList<CreatorGallerySpec> options = new ArrayList<>();
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            try {
                for (CreatorCatalog.FavoriteGroup group : CreatorCatalog.favoriteGroups(this)) {
                    CreatorGallerySpec spec = CreatorGallerySpec.from(group);
                    if (!OnlyFapCreatorResults.unresolved(spec.item) && seen.add(spec.sessionKey)
                            && (GalleryIndexWorker.record(this,spec.sessionKey)==null
                            || GalleryIndexWorker.automationPaused(GalleryIndexWorker.record(this,spec.sessionKey)))) options.add(spec);
                }
            } catch (RuntimeException ignored) {}
            runOnUiThread(() -> {
                selecting = false;
                if (isFinishing() || isDestroyed()) return;
                com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
                LinearLayout panel=sheetPanel(sheet,"Add galleries");
                if(options.isEmpty()){
                    panel.addView(text("Open any creator gallery and tap Prepare gallery, or save creators to your favorites.",14,muted,false));
                    panel.addView(action("Favorite creators",()->{sheet.dismiss();startActivity(new android.content.Intent(this,CreatorsActivity.class));}),new LinearLayout.LayoutParams(-1,dp(48)));
                    showSheet(sheet,panel);return;
                }
                boolean[] chosen=new boolean[options.size()];
                panel.addView(action("Prepare all favorites ("+options.size()+")",()->{
                    java.util.Arrays.fill(chosen,true);sheet.dismiss();prepareChosen(options,chosen);
                }),new LinearLayout.LayoutParams(-1,dp(48)));
                panel.addView(text("Or choose individual creators",13,muted,false));
                ScrollView scroll=new ScrollView(this);
                LinearLayout list=vertical();scroll.addView(list);
                panel.addView(scroll,new LinearLayout.LayoutParams(-1,Math.min(dp(options.size()*48),Math.max(dp(96),getResources().getDisplayMetrics().heightPixels/3))));
                for(int x=0;x<options.size();x++){
                    final int index=x;
                    android.widget.CheckBox box=new android.widget.CheckBox(this);
                    box.setText(options.get(x).item.title);box.setTextColor(ink);box.setButtonTintList(ColorStateList.valueOf(accent));
                    box.setOnCheckedChangeListener((button,checked)->chosen[index]=checked);
                    list.addView(box,new LinearLayout.LayoutParams(-1,dp(48)));
                }
                panel.addView(action("Prepare selected",()->{
                    boolean selected=false;for(boolean checked:chosen)selected|=checked;
                    if(!selected)return;
                    sheet.dismiss();
                    prepareChosen(options,chosen);
                }),new LinearLayout.LayoutParams(-1,dp(48)));
                showSheet(sheet,panel);
            });
        });
    }

    private void prepareChosen(ArrayList<CreatorGallerySpec> options,boolean[] chosen){
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},9423);
        io.execute(()->{
            int queued=0,requested=0;
            for(int x=0;x<chosen.length;x++)if(chosen[x]){
                requested++;if(GalleryIndexWorker.prepareFavorite(getApplicationContext(),options.get(x)))queued++;
            }
            final String message=queued+" of "+requested+" galleries queued";
            runOnUiThread(()->{if(!isDestroyed()){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();refresh();}});
        });
    }

    private void refresh() {
        if(showingSettings)return;
        boolean paused = SmartCachePolicy.enabled(this, SmartCachePolicy.PAUSED);
        headline.setText(paused ? "Smart Cache paused" : "Smart Cache active");
        pauseAll.setText(paused ? "▶" : "Ⅱ");
        pauseAll.setContentDescription(paused ? "Resume Smart Cache" : "Pause Smart Cache");
        if (!reading && !io.isShutdown()) {
            reading = true;
            io.execute(() -> {
                long used = SmartCacheStorage.used(this), cap = SmartCacheStorage.limit(this);
                GalleryIndexWorker.creatorLimit(getApplicationContext());
                runOnUiThread(() -> {
                    reading = false;
                    if (isDestroyed()) return;
                    usage.setText(formatBytes(used) + " used" + (cap == 0 ? " · Unlimited" : " · " + formatBytes(cap) + " limit"));
                    storage.setVisibility(cap==0?View.GONE:View.VISIBLE);
                    storage.setProgress(cap == 0 ? 0f : Math.min(1f, used / (float) cap), false);
                });
            });
        }
        ArrayList<JSONObject> tasks = GalleryIndexWorker.records(this);
        introduction.setVisibility(SmartCacheGuide.offerDashboardIntro(this, !tasks.isEmpty()) ? View.VISIBLE : View.GONE);
        tasks.sort((a,b) -> {
            int order = Boolean.compare(b.optBoolean("pinned"), a.optBoolean("pinned"));
            return order != 0 ? order : Long.compare(b.optLong("lastAccess", b.optLong("created")), a.optLong("lastAccess", a.optLong("created")));
        });
        ArrayList<JSONObject> active = new ArrayList<>(), ready = new ArrayList<>(), other = new ArrayList<>();
        StringBuilder version = new StringBuilder().append(showReady);
        for (JSONObject task : tasks) {
            String status = task.optString("status");
            if (GalleryIndexWorker.active(task)) active.add(task);
            else if (SmartCachePresentation.browsable(status,task.optInt("items"))) ready.add(task);
            else other.add(task);
            // Do not recreate artwork and animations on every progress event.
            version.append('|').append(task.optString("key")).append(':')
                    .append(GalleryIndexWorker.active(task) ? "active" : status)
                    .append(':').append(task.optBoolean("pinned")).append(':').append(task.optInt("newItems"))
                    .append(':').append(GalleryIndexWorker.active(task)?0:task.optInt("items"));
        }
        readyCount.setText(String.valueOf(ready.size()));preparingCount.setText(String.valueOf(active.size()));
        SmartCacheAdaptive.Status adaptive=SmartCacheAdaptive.status();
        int running = GalleryIndexWorker.runningCount();
        String waiting = "";
        for (JSONObject task : active) {
            if ("Waiting".equals(task.optString("status")) && !task.optString("detail").isEmpty()) {
                waiting = task.optString("detail").equals("Preparation paused") && !paused
                        ? "Waiting to resume preparation" : task.optString("detail");
                if (!"Waiting for preparation slot".equals(waiting)) break;
            }
        }
        adaptiveTitle.setText(adaptive.title);
        adaptiveCount.setText(adaptive.limit>0?running+" / "+adaptive.limit:running+" active");
        adaptiveSlots.setProgress(adaptive.limit>0?Math.min(1f,running/(float)adaptive.limit):0f,false);
        String detail = paused?"Preparation paused":active.isEmpty()?"No galleries currently preparing":
                running==0&&!waiting.isEmpty()?waiting:adaptive.detail;
        String feedback = SmartCacheFeedback.summary(active, paused);
        adaptiveDetail.setText(feedback.isEmpty() ? detail : detail + "\n" + feedback);
        if (last.equals(version.toString())) return;
        last = version.toString();
        cards.removeAllViews();
        if (!active.isEmpty()) {
            section("Getting ready",active.size()+" galleries");
            for (JSONObject task : active) addActive(task);
        }
        section("Ready to browse",ready.size()>showReady?"See all":"",()->{showReady=ready.size();refresh();});
        if (ready.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("Nothing ready yet", 16, ink, true));
            empty.addView(text("Tap Prepare gallery on a creator, or add your favorites below.", 14, muted, false));
            cards.addView(empty);
        } else {
            LinearLayout row = null;
            int shown = Math.min(showReady, ready.size());
            for (int i = 0; i < shown; i++) {
                if (i % 3 == 0) { row = horizontal(); cards.addView(row, new LinearLayout.LayoutParams(-1, -2)); }
                JSONObject task = ready.get(i);
                LinearLayout tile = readyTile(task);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
                params.setMargins(dp(3), dp(3), dp(3), dp(5));
                row.addView(tile, params);
            }
            if (row != null) for (int i = shown % 3; i != 0 && i < 3; i++)
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            if (shown < ready.size()) cards.addView(action("Show more", () -> { showReady += 12; refresh(); }), new LinearLayout.LayoutParams(-1, dp(44)));
        }
        if (!other.isEmpty()) {
            boolean hasFailed = false;
            for (JSONObject task : other) if (GalleryIndexWorker.failedEntry(task)) { hasFailed = true; break; }
            if (hasFailed) section("Try again", "Manage", this::manageFailed);
            else section("Try again");
            for (JSONObject task : other) addActive(task);
        }
    }

    private void section(String title){section(title,"",null);}
    private void section(String title,String trailing){section(title,trailing,null);}
    private void section(String title,String trailing,Runnable click){
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(12),0,dp(3));
        row.addView(text(title,19,ink,true),new LinearLayout.LayoutParams(0,-2,1));
        if(!trailing.isEmpty()){
            TextView end=click==null?text(trailing,12,muted,false):action(trailing,click);
            row.addView(end,new LinearLayout.LayoutParams(-2,click==null?-2:dp(44)));
        }
        cards.addView(row);
    }

    private void addActive(JSONObject task) {
        LinearLayout tile=vertical();
        tile.setPadding(0,dp(7),0,dp(7));
        cards.addView(tile,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView avatar = avatar(task, true);
        row.addView(avatar, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout copy = vertical();
        copy.setPadding(dp(12), 0, dp(4), 0);
        TextView name = text(task.optString("title", "Gallery"), 16, ink, true);
        name.setMaxLines(2);
        copy.addView(name);
        if (GalleryIndexWorker.active(task)) {
            SmartCacheIndicator indicator = new SmartCacheIndicator(this);
            indicator.showFeedback();
            copy.addView(indicator, new LinearLayout.LayoutParams(-1, -2));
            indicator.bind(task.optString("key"));
        } else copy.addView(text(GalleryIndexWorker.displayStatus(this, task), 13, muted, false));
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView more = action("⋮", () -> taskMenu(task.optString("key")));
        more.setTextSize(22);more.setTextColor(muted);
        more.setContentDescription("Gallery options");
        row.addView(more, new LinearLayout.LayoutParams(dp(44), dp(48)));
        tile.addView(row);
        View rule=new View(this);rule.setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(muted,32));
        LinearLayout.LayoutParams dividerParams=new LinearLayout.LayoutParams(-1,dp(1));dividerParams.setMarginStart(dp(60));cards.addView(rule,dividerParams);
        tile.setOnClickListener(v -> open(task.optString("key")));
    }

    private LinearLayout readyTile(JSONObject task) {
        LinearLayout tile = vertical();
        android.widget.ImageView image = avatar(task, false);
        tile.addView(image, new LinearLayout.LayoutParams(-1, dp(92)));
        TextView name = text(task.optString("title", "Gallery"), 13, ink, true);
        name.setMaxLines(2); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout footer = horizontal();
        footer.setGravity(Gravity.CENTER_VERTICAL);
        String label = task.optInt("newItems") > 0 ? "+" + task.optInt("newItems") + " new" : SmartCachePresentation.loaded(task.optInt("items"));
        TextView state = text(label, 11, accent, true);
        state.setMaxLines(2);
        footer.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView more = action("⋮", () -> taskMenu(task.optString("key")));
        more.setContentDescription("Gallery options");
        footer.addView(more, new LinearLayout.LayoutParams(dp(32), dp(40)));
        tile.addView(footer);
        tile.addView(state,new LinearLayout.LayoutParams(-1,-2));
        tile.setOnClickListener(v -> open(task.optString("key")));
        return tile;
    }

    private android.widget.ImageView avatar(JSONObject task, boolean circle) {
        android.widget.ImageView image = new android.widget.ImageView(this);
        image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(surface);
        mask.setCornerRadius(dp(circle ? 26 : 14));
        image.setBackground(mask);
        image.setClipToOutline(true);
        image.setImageResource(R.drawable.ic_more_account);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        String session = task.optString("session");
        // Use saved artwork only; opening the dashboard never triggers extra provider requests.
        io.execute(() -> {
            BunkrGallerySessionStore.Snapshot snapshot = BunkrGallerySessionStore.restore(getApplicationContext(), session);
            if (snapshot != null && task.optString("key").equals(snapshot.creatorQuery)) {
                GalleryIndexWorker.restoredProgress(getApplicationContext(), snapshot.creatorQuery, session,
                        BunkrGallerySessionStore.committedItemCount(session));
            }
            java.io.File result = null;
            if (snapshot != null) for (int i = 0; i < Math.min(100, snapshot.items.size()); i++) {
                result = PreparedGalleryThumbnails.cached(getApplicationContext(), snapshot.items.get(i));
                if (result != null) break;
            }
            final java.io.File file = result;
            runOnUiThread(() -> {
                if (isDestroyed() || !image.isAttachedToWindow()) return;
                if (file != null) {
                    com.bumptech.glide.Glide.with(image).load(file).centerCrop().dontAnimate().into(image);
                    return;
                }
                org.json.JSONArray images = task.optJSONArray("images");
                if (images == null) return;
                org.json.JSONArray urls = task.optJSONArray("urls");
                for (int i = 0; i < images.length(); i++) {
                    String url = images.optString(i);
                    if (!url.startsWith("https://")) continue;
                    String referer = urls == null ? task.optString("profile") : urls.optString(i, task.optString("profile"));
                    com.bumptech.glide.Glide.with(image).load(CreatorAvatarFallback.model(url, referer))
                            .onlyRetrieveFromCache(true).centerCrop().dontAnimate().error(R.drawable.ic_more_account).into(image);
                    break;
                }
            });
        });
        return image;
    }

    private void open(String key) {
        JSONObject current = GalleryIndexWorker.record(this, key);
        if (current != null) GalleryIndexWorker.openGallery(this, current);
    }

    private void taskMenu(String key) {
        JSONObject task = GalleryIndexWorker.record(this, key);
        if (task == null) return;
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add("Open gallery"); actions.add(() -> open(key));
        labels.add(task.optBoolean("pinned") ? "Stop keeping ready" : "Keep ready");
        actions.add(() -> { GalleryIndexWorker.setPinned(this, key, !task.optBoolean("pinned")); refresh(); });
        if (GalleryIndexWorker.active(task)) {
            labels.add("Stop preparing"); actions.add(() -> { GalleryIndexWorker.cancel(this, task); refresh(); });
        } else {
            boolean ready = "Ready".equals(task.optString("status"));
            labels.add(SmartCachePresentation.browsable(task.optString("status"),task.optInt("items")) ? "Check for new content" : "Try again");
            actions.add(() -> {
                boolean queued = ready ? GalleryIndexWorker.refresh(this, task) : GalleryIndexWorker.retry(this, task);
                if (!queued) Toast.makeText(this, "Could not prepare gallery", Toast.LENGTH_SHORT).show();
                refresh();
            });
            if (GalleryIndexWorker.failedEntry(task)) {
                labels.add("Dismiss failed job"); actions.add(() -> confirmDismiss(key));
            } else if (!task.optBoolean("pinned")) {
                labels.add("Remove cache"); actions.add(() -> confirmRemove(key));
            }
        }
        com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel=sheetPanel(sheet,task.optString("title","Gallery"));
        panel.addView(text(GalleryIndexWorker.displayStatus(this,task),13,muted,false));
        for(int x=0;x<labels.size();x++){
            final int index=x;
            TextView row=action(labels.get(x),()->{sheet.dismiss();actions.get(index).run();});
            row.setGravity(Gravity.CENTER_VERTICAL);row.setTextColor(labels.get(x).equals("Remove cache") || labels.get(x).equals("Dismiss failed job") ? 0xfff87171 : ink);
            panel.addView(row,new LinearLayout.LayoutParams(-1,dp(48)));
        }
        showSheet(sheet,panel);
    }

    private void manageFailed() {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet = new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel = sheetPanel(sheet, "Failed preparations");
        panel.addView(text("Retry or dismiss jobs with no prepared items. Ready galleries, favorites, history and downloads stay.", 14, muted, false));
        panel.addView(action("Retry all", () -> { sheet.dismiss(); runFailedAction(null, true); }), new LinearLayout.LayoutParams(-1, dp(48)));
        TextView clear = action("Clear failed", () -> { sheet.dismiss(); confirmDismiss(null); });
        clear.setTextColor(0xfff87171);
        panel.addView(clear, new LinearLayout.LayoutParams(-1, dp(48)));
        showSheet(sheet, panel);
    }

    private void confirmDismiss(String key) {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet = new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel = sheetPanel(sheet, key == null ? "Clear failed jobs?" : "Dismiss failed job?");
        panel.addView(text("Prepared files stay. Automatic preparation will not immediately recreate dismissed jobs. You can prepare them manually again.", 14, muted, false));
        TextView confirm = action(key == null ? "Clear failed" : "Dismiss", () -> { sheet.dismiss(); runFailedAction(key, false); });
        confirm.setTextColor(0xfff87171);
        panel.addView(confirm, new LinearLayout.LayoutParams(-1, dp(48)));
        panel.addView(action("Cancel", sheet::dismiss), new LinearLayout.LayoutParams(-1, dp(48)));
        showSheet(sheet, panel);
    }

    private void runFailedAction(String key, boolean retry) {
        if (io.isShutdown()) return;
        io.execute(() -> {
            int changed = key == null ? GalleryIndexWorker.manageFailed(getApplicationContext(), retry)
                    : GalleryIndexWorker.dismissFailed(getApplicationContext(), key) ? 1 : 0;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                Toast.makeText(this, changed == 0 ? "No eligible jobs changed; try again after stopping"
                        : changed + (retry ? " queued" : " dismissed"), Toast.LENGTH_SHORT).show();
                refresh();
            });
        });
    }

    private void confirmRemove(String key) {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel=sheetPanel(sheet,"Remove prepared gallery?");
        panel.addView(text("Favorites, history and downloads stay.",14,muted,false));
        TextView remove=action("Remove",()->{sheet.dismiss();io.execute(() -> {
                    boolean removed = GalleryIndexWorker.remove(getApplicationContext(), key);
                    runOnUiThread(() -> { if (!isDestroyed()) {
                        if (!removed) Toast.makeText(this, "Finish active preparations or stop keeping this gallery ready first", Toast.LENGTH_SHORT).show();
                        refresh();
                    }});
                });});
        remove.setTextColor(0xfff87171);panel.addView(remove,new LinearLayout.LayoutParams(-1,dp(48)));
        panel.addView(action("Cancel",sheet::dismiss),new LinearLayout.LayoutParams(-1,dp(48)));
        showSheet(sheet,panel);
    }

    private LinearLayout sheetPanel(com.google.android.material.bottomsheet.BottomSheetDialog sheet,String title){
        LinearLayout panel=vertical();panel.setPadding(dp(20),dp(12),dp(20),dp(20));
        GradientDrawable bg=new GradientDrawable();bg.setColor(surface);bg.setCornerRadius(dp(26));bg.setStroke(dp(1),AppearanceTheme.outline(this));panel.setBackground(bg);
        View handle=new View(this);GradientDrawable grip=new GradientDrawable();grip.setColor(muted);grip.setCornerRadius(dp(3));handle.setBackground(grip);
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(34),dp(4));hp.gravity=Gravity.CENTER_HORIZONTAL;hp.bottomMargin=dp(12);panel.addView(handle,hp);
        panel.addView(text(title,20,ink,true));
        ViewCompat.setOnApplyWindowInsetsListener(panel,(v,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            panel.setPadding(dp(20)+safe.left,dp(12),dp(20)+safe.right,dp(20)+safe.bottom);return insets;
        });
        return panel;
    }
    private void showSheet(com.google.android.material.bottomsheet.BottomSheetDialog sheet,LinearLayout panel){
        sheet.setDismissWithAnimation(ZeroChillMotion.animationsEnabled(this));sheet.setContentView(panel);sheet.show();
        View bottom=sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if(bottom!=null)bottom.setBackgroundColor(Color.TRANSPARENT);
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
        ZeroChillMotion.staggerChildren(panel, 2);
    }

    private LinearLayout vertical() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private LinearLayout horizontal() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.HORIZONTAL); return view; }
    private LinearLayout card() {
        LinearLayout card = vertical();
        GradientDrawable background = new GradientDrawable();
        background.setColor(surface); background.setCornerRadius(dp(18)); background.setStroke(dp(1), AppearanceTheme.outline(this));
        card.setBackground(background); card.setPadding(dp(12), dp(10), dp(12), dp(10));
        return card;
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(color);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }
    private TextView action(String title, Runnable click) {
        TextView view = text(title, 14, accent, true);
        view.setGravity(Gravity.CENTER); view.setPadding(dp(8), 0, dp(8), 0);
        GradientDrawable mask = new GradientDrawable(); mask.setColor(Color.WHITE); mask.setCornerRadius(dp(12));
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 34)), null, mask));
        view.setOnClickListener(v -> click.run());
        view.setFocusable(true);
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String formatBytes(long value) {
        return value >= SmartCacheStorage.GB ? String.format(Locale.US, "%.2f GB", value / (double) SmartCacheStorage.GB)
                : String.format(Locale.US, "%.1f MB", value / (1024.0 * 1024));
    }
}
