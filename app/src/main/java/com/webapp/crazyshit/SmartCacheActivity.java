package com.webapp.crazyshit;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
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
    private LinearLayout batchCard;
    private TextView batchStatus, coverageStatus, batchCancel, batchDetails;
    private String displayedBatchId="";
    private View introduction;
    private boolean showingSettings;
    private TextView usage, readyCount, preparingCount, pauseAll, headline, batteryStatus;
    private SmartCacheProgressView storage;
    private TextView adaptiveTitle,adaptiveCount,adaptiveDetail;
    private SmartCacheProgressView adaptiveSlots;
    private ScrollView dashboardScroll;
    private LinearLayout activeSection,readySection,issueSection;
    private final java.util.Map<String,View> activeViews=new java.util.HashMap<>(),readyViews=new java.util.HashMap<>(),issueViews=new java.util.HashMap<>();
    private final java.util.Map<String,View> auxiliaryViews=new java.util.HashMap<>();
    private final java.util.ArrayList<String> activeOrder=new java.util.ArrayList<>(),readyOrder=new java.util.ArrayList<>(),issueOrder=new java.util.ArrayList<>();
    private long lastScrollAt;
    private boolean touching,stoppingAll;
    private TextView stopAllAction;
    private String last = "";
    private int showReady = 6, showActive = 6;
    private boolean showIssues;
    private boolean selecting;
    private int accent, ink, muted, surface, destructive;
    private boolean reading, readingDashboard;
    private long lastCoverageRead;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            showReady = state.getInt("show_ready", showReady);
            showActive = state.getInt("show_active", showActive);
            showIssues = state.getBoolean("show_issues");
        }
        ZeroChillUi.applySystemBars(this);
        accent = AppearanceTheme.accent(this);
        ink = AppearanceTheme.primaryText(this);
        muted = AppearanceTheme.secondaryText(this);
        surface = AppearanceTheme.surface(this);
        destructive = ZeroChillUi.color(this, R.color.zc_destructive);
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
        TextView back = SecondaryScreenChrome.iconAction(this,
                R.drawable.ic_player_back, "Back", false, v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("Smart Cache", 24, ink, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView help = SecondaryScreenChrome.iconAction(this,
                R.drawable.ic_more_help, "Smart Cache help", false, v -> {
            SmartCacheGuide.showHelp(this, true);
            if (introduction != null) introduction.setVisibility(View.GONE);
        });
        header.addView(help, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView gear = SecondaryScreenChrome.iconAction(this,
                R.drawable.ic_more_settings, "Smart Cache settings", false, v -> showSettings());
        gear.setTooltipText("Change when galleries prepare");
        header.addView(gear, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LibraryDestinationChrome.attachHeader(root, header, title);
        ScrollView scroll = new ScrollView(this);
        dashboardScroll=scroll;
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->{if(y!=oldY)lastScrollAt=android.os.SystemClock.uptimeMillis();});
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout body = vertical();
        body.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(body);
        LinearLayout overview = vertical();
        overview.setPadding(dp(14),dp(14),dp(14),dp(12));
        overview.setBackground(LibraryDestinationChrome.panel(this, 22, true));
        headline = text("Smart Cache", 16, ink, true);
        LinearLayout top=horizontal(); top.setGravity(Gravity.CENTER_VERTICAL);
        SmartCacheMascotView mascot=new SmartCacheMascotView(this);
        top.addView(mascot,new LinearLayout.LayoutParams(dp(56),dp(56)));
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
        readyCount=text("—",27,accent,true);preparingCount=text("—",27,ink,true);
        LinearLayout readyStat=statPanel();readyStat.addView(readyCount);readyStat.addView(text("Ready to browse",12,muted,false));
        LinearLayout preparingStat=statPanel();preparingStat.addView(preparingCount);preparingStat.addView(text("Getting ready",12,muted,false));
        LinearLayout.LayoutParams statSize = new LinearLayout.LayoutParams(0, -1, 1);
        statSize.setMarginEnd(dp(8));
        stats.addView(readyStat, statSize);
        stats.addView(preparingStat, new LinearLayout.LayoutParams(0, -1, 1));overview.addView(stats);
        coverageStatus=text("Checking favorites…",13,muted,false);
        LinearLayout.LayoutParams coverageParams=new LinearLayout.LayoutParams(-1,-2);
        coverageParams.topMargin=dp(12);overview.addView(coverageStatus,coverageParams);
        TextView coverageAction=action("View favorite details",this::showFavoriteCoverage);
        overview.addView(coverageAction,new LinearLayout.LayoutParams(-1,dp(48)));
        pauseAll = SecondaryScreenChrome.iconAction(this,
                R.drawable.ic_player_pause, "Pause Smart Cache", true, v -> {
            if (io.isShutdown()) return;
            boolean pause = !GalleryIndexWorker.paused(this);
            pauseAll.setEnabled(false);
            io.execute(() -> {
                boolean saved = GalleryIndexWorker.setPaused(getApplicationContext(), pause);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    notifyAction(saved ? (pause ? "Smart Cache paused" : "Smart Cache resumed")
                            : "Could not save Smart Cache setting. Try again.");
                    refresh();
                });
            });
        });
        pauseAll.setTooltipText("Pause or resume background preparation");
        top.addView(pauseAll,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout adaptive=vertical();adaptive.setPadding(dp(12),dp(10),dp(12),dp(10));
        GradientDrawable adaptiveBg=new GradientDrawable();adaptiveBg.setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(accent,20));adaptiveBg.setCornerRadius(dp(14));adaptive.setBackground(adaptiveBg);
        LinearLayout adaptiveLine=horizontal();adaptiveLine.setGravity(Gravity.CENTER_VERTICAL);
        adaptiveTitle=text("Adaptive preparation",14,accent,true);adaptiveCount=text("",14,ink,true);
        adaptiveLine.addView(adaptiveTitle,new LinearLayout.LayoutParams(0,-2,1));adaptiveLine.addView(adaptiveCount);adaptive.addView(adaptiveLine);
        adaptiveSlots=new SmartCacheProgressView(this);LinearLayout.LayoutParams slotParams=new LinearLayout.LayoutParams(-1,dp(6));slotParams.setMargins(0,dp(7),0,dp(7));adaptive.addView(adaptiveSlots,slotParams);
        adaptiveDetail=text("Checking preparation…",12,muted,false);adaptiveDetail.setMinLines(2);adaptive.addView(adaptiveDetail);
        LinearLayout.LayoutParams adaptiveParams=new LinearLayout.LayoutParams(-1,-2);adaptiveParams.topMargin=dp(12);overview.addView(adaptive,adaptiveParams);
        stopAllAction=action("Stop all preparations",this::confirmStopAll);
        stopAllAction.setTextColor(destructive);
        overview.addView(stopAllAction,new LinearLayout.LayoutParams(-1,dp(48)));
        body.addView(overview);
        introduction = buildIntroduction();
        introduction.setVisibility(View.GONE);
        body.addView(introduction);
        TextView repair=action("Verify & repair all favorites",()->chooseGalleries(true));
        ZeroChillUi.styleAction(repair, true);
        repair.setContentDescription("Verify and repair all favorite creators using existing cached items");
        LinearLayout.LayoutParams repairParams=new LinearLayout.LayoutParams(-1,-2);
        repairParams.topMargin=dp(12);body.addView(repair,repairParams);
        body.addView(action("More scan options",()->chooseGalleries(false)),new LinearLayout.LayoutParams(-1,dp(48)));
        batchCard=card();
        batchCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams batchParams=new LinearLayout.LayoutParams(-1,-2);
        batchParams.topMargin=dp(8);body.addView(batchCard,batchParams);
        batchStatus=text("",15,ink,true);batchStatus.setMinLines(3);batchCard.addView(batchStatus);
        LinearLayout batchActions=horizontal();
        batchDetails=action("Details",()->{});batchActions.addView(batchDetails,new LinearLayout.LayoutParams(0,dp(48),1));
        batchCancel=action("Stop this scan",()->confirmStopScan(displayedBatchId));
        batchActions.addView(batchCancel,new LinearLayout.LayoutParams(0,dp(48),1));
        batchCard.addView(batchActions);
        cards = vertical();
        activeSection=vertical();readySection=vertical();issueSection=vertical();
        cards.addView(activeSection);cards.addView(readySection);cards.addView(issueSection);
        body.addView(cards);
        setContentView(root);
        LibraryPrivacy.protectDestination(this);
        ViewCompat.requestApplyInsets(root);
        if (state != null && state.getBoolean("showing_settings")) showSettings();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("show_ready", showReady);
        state.putInt("show_active", showActive);
        state.putBoolean("show_issues", showIssues);
        state.putBoolean("showing_settings", showingSettings);
        super.onSaveInstanceState(state);
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
        if(!showingSettings){
            int action=event.getActionMasked();
            if(action==android.view.MotionEvent.ACTION_DOWN)touching=true;
            if(action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_CANCEL){
                touching=false;lastScrollAt=android.os.SystemClock.uptimeMillis();
            }
        }
        return super.dispatchTouchEvent(event);
    }
    private void confirmStopAll(){
        if(stoppingAll||io.isShutdown())return;
        com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel=sheetPanel(sheet,"Stop all preparations?");
        panel.addView(text("Stops the current scan and other queued or active preparations. Smart Cache stays paused until you resume it. Existing cached items are kept.",15,muted,false));
        addSheetButton(panel,"Keep preparing",true,accent,sheet::dismiss);
        addSheetButton(panel,"Stop all",false,destructive,()->{
            sheet.dismiss();if(stoppingAll||io.isShutdown())return;
            stoppingAll=true;stopAllAction.setEnabled(false);pauseAll.setEnabled(false);
            io.execute(()->{
                boolean stopped=GalleryIndexWorker.stopAll(getApplicationContext());
                runOnUiThread(()->{if(!isDestroyed()){
                    stoppingAll=false;pauseAll.setEnabled(true);stopAllAction.setEnabled(true);
                    ZeroChillToast.makeText(this,stopped?"All preparations stopped. Tap resume to start again.":"Could not stop every preparation. Try again.",ZeroChillToast.LENGTH_SHORT).show();refresh();
                }});
            });
        });
        showSheet(sheet,panel);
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

    private final CreatorProfileAvailability.Watch availabilityWatch =
            new CreatorProfileAvailability.Watch(() -> {
                last = "";
                refresh();
            });

    @Override protected void onResume() { super.onResume(); availabilityWatch.start(this); last = ""; updateBatteryStatus(); SmartCacheBatch.resumePending(this); SmartCacheAutomation.kick(this); GalleryIndexScheduler.kick(this); ui.removeCallbacks(tick); ui.post(tick); handleStopIntent(); }
    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);setIntent(intent);handleStopIntent();
    }
    private void handleStopIntent() {
        String id=getIntent().getStringExtra(GalleryIndexNotifications.EXTRA_STOP_BATCH);
        if(id==null||id.isEmpty())return;
        getIntent().removeExtra(GalleryIndexNotifications.EXTRA_STOP_BATCH);
        if(!io.isShutdown())io.execute(()->{
            SmartCacheBatch.Snapshot batch=SmartCacheBatch.snapshot(getApplicationContext());
            if(batch!=null&&id.equals(batch.id)&&!batch.stopped&&batch.pending+batch.running>0)
                runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())confirmStopScan(id);});
        });
    }
    private void confirmStopScan(String id) {
        if(id==null||id.isEmpty())return;
        com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel=sheetPanel(sheet,"Stop this scan?");
        SmartCacheMascotView mascot=new SmartCacheMascotView(this);
        LinearLayout.LayoutParams mascotParams=new LinearLayout.LayoutParams(dp(56),dp(56));
        mascotParams.gravity=Gravity.CENTER_HORIZONTAL;mascotParams.setMargins(0,dp(8),0,dp(8));
        panel.addView(mascot,mascotParams);
        panel.addView(text("Your cached items stay available. Other preparations will continue normally.",15,muted,false));
        addSheetButton(panel,"Keep scanning",true,accent,sheet::dismiss);
        addSheetButton(panel,"Stop scan",false,destructive,()->{
            sheet.dismiss();
            if(!io.isShutdown())io.execute(()->{
                SmartCacheBatch.cancel(getApplicationContext(),id);
                runOnUiThread(this::refresh);
            });
        });
        showSheet(sheet,panel);
    }
    @Override protected void onPause() { availabilityWatch.stop(); ui.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { io.shutdownNow(); super.onDestroy(); }

    private void showSettings() {
        showingSettings=true;
        LinearLayout root=vertical();
        root.setBackgroundColor(ZeroChillUi.background(this));
        ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom); return insets;
        });
        LinearLayout header=horizontal();
        TextView back = SecondaryScreenChrome.iconAction(this,
                R.drawable.ic_player_back, "Back", false, v -> closeSettings());
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        TextView title = text("Smart Cache settings",24,ink,true);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        LibraryDestinationChrome.attachHeader(root, header, title);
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
            option.setMinHeight(dp(48));
            limits.addView(option,new LinearLayout.LayoutParams(-1,-2));
            if(x==selected)limits.check(option.getId());
        }
        limits.setOnCheckedChangeListener((group,id)->{
            for(int x=0;x<group.getChildCount();x++)if(group.getChildAt(x).getId()==id){
                ZeroChillUi.tap(group.getChildAt(x));
                SmartCacheStorage.setLimit(this,x);io.execute(()->GalleryIndexWorker.cleanupIfIdle(getApplicationContext()));break;
            }
        });
        storageGroup.addView(limits);
        settingSwitch(storageGroup,"Automatic cleanup",prefs.getBoolean("automatic_cleanup",true),v->{
            prefs.edit().putBoolean("automatic_cleanup",v).apply();if(v)io.execute(()->GalleryIndexWorker.cleanupIfIdle(getApplicationContext()));
        });
        setContentView(root);
        LibraryPrivacy.protectDestination(this);ViewCompat.requestApplyInsets(root);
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
                ZeroChillToast.makeText(this,"Open Android settings, then Apps > ZeroChill > Battery.",ZeroChillToast.LENGTH_LONG).show();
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
        toggle.setMinHeight(dp(48));
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener((button, value) -> {
            ZeroChillUi.tap(button);
            callback.accept(value);
        });
        group.addView(toggle,new LinearLayout.LayoutParams(-1,-2));
    }
    private void closeSettings(){
        showingSettings=false;touching=false;batteryStatus=null;setContentView(dashboard);LibraryPrivacy.protectDestination(this);ViewCompat.requestApplyInsets(dashboard);last="";refresh();
    }
    @Override public void onBackPressed(){if(showingSettings)closeSettings();else super.onBackPressed();}

    private void showFavoriteCoverage() {
        if(io.isShutdown())return;
        io.execute(()->{
            ArrayList<String> lines=new ArrayList<>();
            try {
                ArrayList<JSONObject> records=GalleryIndexWorker.records(getApplicationContext());
                java.util.HashMap<String,JSONObject> byKey=new java.util.HashMap<>();
                for(JSONObject record:records)byKey.put(record.optString("key"),record);
                long now=System.currentTimeMillis();
                for(CreatorCatalog.FavoriteGroup group:CreatorCatalog.favoriteGroups(getApplicationContext())) {
                    CreatorGallerySpec spec=CreatorGallerySpec.from(group);
                    String key=GalleryIndexWorker.resolvedKey(spec.sessionKey,spec.profileHint,spec.cacheKey,spec.seedUrls,records);
                    JSONObject task = byKey.get(key);
                    String state = SmartCachePresentation.coverage(this, spec, key, task, now);
                    String reason = SmartCachePresentation.coverageReason(this, spec, task, state, now);
                    lines.add(spec.item.title + "\n" + SmartCachePresentation.coverageLabel(state) + (reason.isEmpty() ? "" : " · " + reason));
                }
            } catch (RuntimeException error) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) notifyAction("Could not check favorite preparation. Try again.");
                });
                return;
            }
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                android.widget.ListView list=new android.widget.ListView(this);
                list.setAdapter(new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,
                        lines.isEmpty()?java.util.Collections.singletonList("No favorite creators yet"):lines) {
                    @Override public View getView(int position,View convertView,android.view.ViewGroup parent) {
                        TextView row=(TextView)super.getView(position,convertView,parent);
                        row.setTextColor(ink);row.setTextSize(14);
                        row.setPadding(dp(16),dp(10),dp(16),dp(10));
                        row.setSingleLine(false);
                        return row;
                    }
                });
                list.setDividerHeight(dp(1));
                com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
                LinearLayout panel=sheetPanel(sheet,"Favorite preparation");
                panel.addView(text("See what is ready and what may need another check.",13,muted,false));
                panel.addView(list,new LinearLayout.LayoutParams(-1,Math.max(dp(100),getResources().getDisplayMetrics().heightPixels/3)));
                addSheetButton(panel,"Done",true,accent,sheet::dismiss);
                showSheet(sheet,panel);
            });
        });
    }

    private void chooseGalleries(boolean repairFavorites) {
        if(selecting||stoppingAll||io.isShutdown())return;
        selecting=true;
        io.execute(()->{
            ArrayList<SmartCacheBatch.Target> favorites=new ArrayList<>(),cached=new ArrayList<>();
            try {
                ArrayList<JSONObject> cachedRecords=GalleryIndexWorker.records(getApplicationContext());
                for(CreatorCatalog.FavoriteGroup group:CreatorCatalog.favoriteGroups(getApplicationContext())) {
                    CreatorGallerySpec spec=CreatorGallerySpec.from(group);
                    favorites.add(new SmartCacheBatch.Target(spec, GalleryIndexWorker.resolvedKey(spec.sessionKey,spec.profileHint,spec.cacheKey,spec.seedUrls,cachedRecords)));
                }
                for(JSONObject task:cachedRecords) cached.add(new SmartCacheBatch.Target(task));
            } catch (RuntimeException error) {
                runOnUiThread(() -> {
                    selecting = false;
                    if (!isFinishing() && !isDestroyed()) notifyAction("Could not load galleries for the scan. Try again.");
                });
                return;
            }
            ArrayList<SmartCacheBatch.Target> all=new ArrayList<>(favorites);all.addAll(cached);
            ArrayList<SmartCacheBatch.Target> choices=SmartCacheBatch.dedup(all);
            ArrayList<SmartCacheBatch.Target> favoriteChoices=SmartCacheBatch.dedup(favorites);
            ArrayList<SmartCacheBatch.Target> cachedChoices=SmartCacheBatch.dedup(cached);
            runOnUiThread(()->{
                selecting=false;if(isFinishing()||isDestroyed())return;
                if(repairFavorites) {
                    if(favoriteChoices.isEmpty()) {
                        ZeroChillToast.makeText(this,"No favorite creators to prepare",ZeroChillToast.LENGTH_SHORT).show();
                    } else {
                        startBatch(SmartCacheBatch.Mode.VERIFY,favoriteChoices);
                    }
                    return;
                }
                com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
                LinearLayout panel=sheetPanel(sheet,"Who should Smart Cache check?");
                panel.addView(text("Pick a group or choose individual creators.",13,muted,false));
                if(choices.isEmpty()) {
                    panel.addView(text("Save favorite creators or prepare a gallery to get started.",14,muted,false));
                    showSheet(sheet,panel);return;
                }
                if(!favoriteChoices.isEmpty())panel.addView(action("All favorites ("+favoriteChoices.size()+")",()->{
                    sheet.dismiss();chooseBatchMode(favoriteChoices);
                }),new LinearLayout.LayoutParams(-1,dp(48)));
                if(!cachedChoices.isEmpty())panel.addView(action("All cached galleries ("+cachedChoices.size()+")",()->{
                    sheet.dismiss();chooseBatchMode(cachedChoices);
                }),new LinearLayout.LayoutParams(-1,dp(48)));
                panel.addView(action("All creators ("+choices.size()+")",()->{
                    sheet.dismiss();chooseBatchMode(choices);
                }),new LinearLayout.LayoutParams(-1,dp(48)));
                panel.addView(action("Select creators",()->{
                    sheet.dismiss();
                    showCreatorPicker(choices);
                }),new LinearLayout.LayoutParams(-1,dp(48)));
                showSheet(sheet,panel);
            });
        });
    }

    private void showCreatorPicker(ArrayList<SmartCacheBatch.Target> choices) {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel=sheetPanel(sheet,"Select creators");
        String[] names=new String[choices.size()];
        boolean[] selected=new boolean[choices.size()];
        for(int x=0;x<choices.size();x++)names[x]=choices.get(x).title;
        android.widget.ListView list=new android.widget.ListView(this);
        list.setChoiceMode(android.widget.ListView.CHOICE_MODE_MULTIPLE);
        list.setAdapter(new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_list_item_multiple_choice,names) {
            @Override public View getView(int position,View convertView,android.view.ViewGroup parent) {
                android.widget.CheckedTextView row=(android.widget.CheckedTextView)super.getView(position,convertView,parent);
                row.setTextColor(ink);row.setTextSize(15);
                row.setCheckMarkTintList(ColorStateList.valueOf(accent));
                return row;
            }
        });
        TextView count=text("0 selected",13,muted,false);panel.addView(count);
        panel.addView(list,new LinearLayout.LayoutParams(-1,Math.max(dp(100),getResources().getDisplayMetrics().heightPixels/3)));
        TextView next=addSheetButton(panel,"Continue",true,accent,()->{
            ArrayList<SmartCacheBatch.Target> targets=new ArrayList<>();
            for(int x=0;x<selected.length;x++)if(selected[x])targets.add(choices.get(x));
            if(!targets.isEmpty()){sheet.dismiss();chooseBatchMode(targets);}
        });
        next.setEnabled(false);next.setAlpha(.5f);
        list.setOnItemClickListener((parent,view,position,id)->{
            ZeroChillUi.tap(view);
            selected[position]=list.isItemChecked(position);
            int chosen=0;for(boolean checked:selected)if(checked)chosen++;
            count.setText(chosen+" selected");next.setEnabled(chosen>0);next.setAlpha(chosen>0?1f:.5f);
        });
        addSheetButton(panel,"Cancel",false,muted,sheet::dismiss);
        showSheet(sheet,panel);
    }

    private void chooseBatchMode(ArrayList<SmartCacheBatch.Target> targets) {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel=sheetPanel(sheet,"Check "+targets.size()+" galleries");
        panel.addView(text("Your existing cached items stay. Your connection, battery and storage settings still apply.",13,muted,false));
        for(SmartCacheBatch.Mode mode:SmartCacheBatch.Mode.values()) {
            String title=mode==SmartCacheBatch.Mode.CHECK?"Check for new content":mode==SmartCacheBatch.Mode.VERIFY?"Verify and repair":"Deep rescan";
            String description=mode==SmartCacheBatch.Mode.CHECK?"Look for new items and keep what is already cached."
                    :mode==SmartCacheBatch.Mode.VERIFY?"Check saved previews, fix missing or damaged artwork, and prepare missing galleries."
                    :"Search the sources more thoroughly. May take longer.";
            boolean recommended=mode==SmartCacheBatch.Mode.VERIFY;
            LinearLayout option=vertical();option.setPadding(dp(14),dp(12),dp(14),dp(12));
            GradientDrawable bg=new GradientDrawable();bg.setColor(recommended?androidx.core.graphics.ColorUtils.setAlphaComponent(accent,22):surface);
            bg.setCornerRadius(dp(16));bg.setStroke(dp(1),recommended?accent:AppearanceTheme.outline(this));
            option.setBackground(ZeroChillUi.ripple(this, bg, R.dimen.zc_radius_medium));
            LinearLayout heading=horizontal();heading.setGravity(Gravity.CENTER_VERTICAL);
            heading.addView(text(title,16,recommended?accent:ink,true),new LinearLayout.LayoutParams(0,-2,1));
            android.widget.ImageView chevron = new android.widget.ImageView(this);
            chevron.setImageResource(R.drawable.ic_more_chevron);
            chevron.setColorFilter(muted);
            heading.addView(chevron, new LinearLayout.LayoutParams(dp(20), dp(20)));
            option.addView(heading);
            option.addView(text(description,13,muted,false));
            option.setContentDescription(title+". "+description);option.setFocusable(true);
            bindAction(option, () -> { sheet.dismiss(); startBatch(mode, targets); });
            ZeroChillMotion.installPressFeedback(option);
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.topMargin=dp(10);panel.addView(option,params);
        }
        showSheet(sheet,panel);
    }

    private void startBatch(SmartCacheBatch.Mode mode,ArrayList<SmartCacheBatch.Target> targets) {
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},9423);
        if(io.isShutdown()||stoppingAll)return;
        io.execute(()->{
            boolean started=SmartCacheBatch.start(getApplicationContext(),mode,targets);
            if(started)SmartCacheBatch.submitPending(getApplicationContext());
            runOnUiThread(()->{if(!isDestroyed()){
                ZeroChillToast.makeText(this,started?"Scan started":"Finish or stop the current scan first",ZeroChillToast.LENGTH_SHORT).show();refresh();
            }});
        });
    }

    private void refresh() {
        if(showingSettings)return;
        boolean paused = SmartCachePolicy.enabled(this, SmartCachePolicy.PAUSED);
        headline.setText(paused ? "Smart Cache paused" : "Smart Cache");
        String pauseLabel = paused ? "Resume Smart Cache" : "Pause Smart Cache";
        if (!pauseLabel.contentEquals(pauseAll.getContentDescription())) {
            SecondaryScreenChrome.setGlyph(pauseAll, paused ? R.drawable.ic_player_play : R.drawable.ic_player_pause,
                    pauseLabel, accent);
        }
        pauseAll.setEnabled(!stoppingAll);
        if (!reading && !io.isShutdown()) {
            reading = true;
            boolean scanCoverage=System.currentTimeMillis()-lastCoverageRead>=15000;
            if(scanCoverage)lastCoverageRead=System.currentTimeMillis();
            io.execute(() -> {
                long used = SmartCacheStorage.used(this), cap = SmartCacheStorage.limit(this);
                int favoriteTotal=0,covered=0;
                if(scanCoverage)try {
                    ArrayList<JSONObject> coverageRecords=GalleryIndexWorker.records(getApplicationContext());
                    java.util.HashMap<String,JSONObject> byKey=new java.util.HashMap<>();
                    for(JSONObject record:coverageRecords)byKey.put(record.optString("key"),record);
                    for(CreatorCatalog.FavoriteGroup group:CreatorCatalog.favoriteGroups(getApplicationContext())) {
                        CreatorGallerySpec spec=CreatorGallerySpec.from(group);
                        String resolved=GalleryIndexWorker.resolvedKey(spec.sessionKey,spec.profileHint,spec.cacheKey,spec.seedUrls,coverageRecords);
                        favoriteTotal++;
                        JSONObject record=byKey.get(resolved);
                        String coverage=SmartCachePresentation.coverage(this,spec,resolved,record,System.currentTimeMillis());
                        if("Fully prepared".equals(coverage))covered++;
                     }
                }catch(RuntimeException ignored){}
                final int totalFavorites=favoriteTotal, readyFavorites=covered;
                GalleryIndexWorker.creatorLimit(getApplicationContext());
                runOnUiThread(() -> {
                    reading = false;
                    if (isDestroyed()) return;
                    if(scanCoverage)coverageStatus.setText(SmartCachePresentation.favoriteSummary(readyFavorites,totalFavorites));
                    usage.setText(formatBytes(used) + " used" + (cap == 0 ? " · Unlimited" : " · " + formatBytes(cap) + " limit"));
                    storage.setVisibility(cap==0?View.GONE:View.VISIBLE);
                    storage.setProgress(cap == 0 ? 0f : Math.min(1f, used / (float) cap), false);
                });
            });
        }
        if(readingDashboard||io.isShutdown())return;
        readingDashboard=true;
        io.execute(()->{
            SmartCacheBatch.Snapshot batch=SmartCacheBatch.snapshot(getApplicationContext());
            ArrayList<JSONObject> tasks=GalleryIndexWorker.records(getApplicationContext());
            runOnUiThread(()->{
                readingDashboard=false;
                if(isDestroyed()||showingSettings)return;
                renderDashboard(batch,tasks,SmartCachePolicy.enabled(this,SmartCachePolicy.PAUSED));
            });
        });
    }

    private void renderDashboard(SmartCacheBatch.Snapshot batch,ArrayList<JSONObject> tasks,boolean paused) {
        displayedBatchId=batch==null?"":batch.id;
        batchCard.setVisibility(batch==null?View.GONE:View.VISIBLE);
        if(batch!=null) {
            int remaining=batch.pending+batch.running;
            String mode=batch.mode==SmartCacheBatch.Mode.CHECK?"Check for new content"
                    :batch.mode==SmartCacheBatch.Mode.VERIFY?"Verify and repair":"Deep rescan";
            String summary=SmartCachePresentation.batchSummary(batch.stopped,paused,remaining,batch.done,batch.total);
            setTextIfChanged(batchStatus, mode + "\n" + summary);
            batchCancel.setVisibility(remaining>0&&!batch.stopped?View.VISIBLE:View.GONE);
            bindAction(batchDetails, () -> showScanDetails(batch, mode));
        }
        introduction.setVisibility(SmartCacheGuide.offerDashboardIntro(this, !tasks.isEmpty()) ? View.VISIBLE : View.GONE);
        tasks.sort((a,b) -> {
            int order = Boolean.compare(b.optBoolean("pinned"), a.optBoolean("pinned"));
            return order != 0 ? order : Long.compare(b.optLong("lastAccess", b.optLong("created")), a.optLong("lastAccess", a.optLong("created")));
        });
        ArrayList<JSONObject> active = new ArrayList<>(), ready = new ArrayList<>(), other = new ArrayList<>();
        boolean hasFailedDiagnostics = false;
        boolean canManageFailed = false;
        StringBuilder version = new StringBuilder().append(showReady).append(':').append(showActive).append(':').append(showIssues);
        for (JSONObject task : tasks) {
            String status = task.optString("status");
            if (GalleryIndexWorker.active(task)) active.add(task);
            else if (SmartCachePresentation.browsable(status,task.optInt("items"))) ready.add(task);
            else {
                other.add(task);
                canManageFailed |= GalleryIndexWorker.failedEntry(task);
            }
            hasFailedDiagnostics |= SmartCacheDiagnostics.failed(task);
            // Do not recreate artwork and animations on every progress event.
            version.append('|').append(task.optString("key")).append(':')
                    .append(GalleryIndexWorker.active(task) ? "active" : status)
                    .append(':').append(task.optBoolean("pinned")).append(':').append(task.optInt("newItems"))
                    .append(':').append(GalleryIndexWorker.active(task)?0:task.optInt("items"));
        }
        version.append(':').append(hasFailedDiagnostics).append(':').append(canManageFailed);
        setTextIfChanged(readyCount,String.valueOf(ready.size()));setTextIfChanged(preparingCount,String.valueOf(active.size()));
        boolean stoppable=!active.isEmpty()||(batch!=null&&!batch.stopped&&batch.pending+batch.running>0);
        stopAllAction.setEnabled(stoppable&&!stoppingAll);stopAllAction.setAlpha(stoppable?1f:.45f);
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
        int activeWork = 0;
        for (JSONObject task : active) if (GalleryIndexWorker.claimed(task)) activeWork++;
        adaptiveCount.setText(running + " running · " + Math.max(0, active.size() - activeWork) + " queued");
        adaptiveSlots.setProgress(adaptive.limit>0?Math.min(1f,running/(float)adaptive.limit):0f,false);
        String detail = paused?"Preparation paused":active.isEmpty()?"No galleries currently preparing":
                running==0&&!waiting.isEmpty()?waiting:adaptive.detail;
        setTextIfChanged(adaptiveDetail, detail);
        if(last.equals(version.toString()))return;
        // Do not move structural rows under a finger or during a fling.
        if(!last.isEmpty()&&(touching||android.os.SystemClock.uptimeMillis()-lastScrollAt<700))return;
        last=version.toString();
        View anchor=visibleAnchor();
        int anchorTop=anchor==null?0:scrollTop(anchor);
        long scrollStamp=lastScrollAt;
        stableOrder(active,activeOrder);stableOrder(ready,readyOrder);stableOrder(other,issueOrder);
        renderActiveSection(active);
        renderReadySection(ready);
        renderIssueSection(other, hasFailedDiagnostics, canManageFailed);
        if(anchor!=null&&anchor.isAttachedToWindow()){
            android.view.ViewTreeObserver observer=dashboardScroll.getViewTreeObserver();
            observer.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
                @Override public boolean onPreDraw(){
                    if(dashboardScroll.getViewTreeObserver().isAlive())dashboardScroll.getViewTreeObserver().removeOnPreDrawListener(this);
                    if(anchor.isAttachedToWindow()&&!touching&&scrollStamp==lastScrollAt){
                        int delta=scrollTop(anchor)-anchorTop;
                        if(delta!=0)dashboardScroll.scrollTo(0,dashboardScroll.getScrollY()+delta);
                    }
                    return true;
                }
            });
        }
    }
    private void stableOrder(ArrayList<JSONObject> list,ArrayList<String> prior){
        java.util.ArrayList<String> keys=new java.util.ArrayList<>();
        java.util.HashMap<String,JSONObject> byKey=new java.util.HashMap<>();
        for(JSONObject task:list){String key=task.optString("key");keys.add(key);byKey.put(key,task);}
        java.util.ArrayList<String> ordered=SmartCacheDashboardOrder.retain(prior,keys);
        prior.clear();prior.addAll(ordered);
        list.clear();for(String key:ordered)list.add(byKey.get(key));
    }
    private int scrollTop(View v){
        android.graphics.Rect rect=new android.graphics.Rect(0,0,v.getWidth(),v.getHeight());
        dashboardScroll.offsetDescendantRectToMyCoords(v,rect);return rect.top;
    }
    private View visibleAnchor(){
        if(dashboardScroll==null)return null;
        int y=dashboardScroll.getScrollY();if(y<scrollTop(cards))return null;View best=null;int bestTop=Integer.MAX_VALUE;
        for(java.util.Map<String,View> views:java.util.Arrays.asList(activeViews,readyViews,issueViews)){
            for(View v:views.values())if(v.isAttachedToWindow()&&v.getHeight()>0){
                int top=scrollTop(v);
                if(top+v.getHeight()>y&&top<bestTop){best=v;bestTop=top;}
            }
        }
        return best;
    }
    private void reconcile(LinearLayout parent,java.util.List<View> desired){
        java.util.HashSet<View> keep=new java.util.HashSet<>(desired);
        for(int x=parent.getChildCount()-1;x>=0;x--)if(!keep.contains(parent.getChildAt(x)))parent.removeViewAt(x);
        for(int x=0;x<desired.size();x++){
            View view=desired.get(x);
            if(x<parent.getChildCount()&&parent.getChildAt(x)==view)continue;
            if(view.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)view.getParent()).removeView(view);
            parent.addView(view,x);
        }
    }
    private void setTextIfChanged(TextView view,String value){
        if(!value.contentEquals(view.getText()))view.setText(value);
    }
    private View sectionView(String key,String title,String trailing,Runnable click){
        LinearLayout row=(LinearLayout)auxiliaryViews.get(key);
        if(row==null){
            row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(12),0,dp(3));
            row.addView(text(title,19,ink,true),new LinearLayout.LayoutParams(0,-2,1));
            TextView end=action("",()->{});end.setTextSize(12);
            row.addView(end,new LinearLayout.LayoutParams(-2,dp(48)));
            auxiliaryViews.put(key,row);
        }
        TextView end=(TextView)row.getChildAt(1);
        setTextIfChanged(end,trailing);end.setTextColor(click==null?muted:accent);end.setVisibility(trailing.isEmpty()?View.INVISIBLE:View.VISIBLE);
        if (click == null) end.setOnClickListener(null);
        else bindAction(end, click);
        end.setClickable(click != null);
        end.setFocusable(click != null);
        return row;
    }
    private View moreView(String key,String label,Runnable click){
        TextView view=(TextView)auxiliaryViews.get(key);
        if(view==null){view=action(label,click);view.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(48)));auxiliaryViews.put(key,view);}
        setTextIfChanged(view,label);bindAction(view, click);return view;
    }
    private void renderActiveSection(ArrayList<JSONObject> active){
        ArrayList<View> desired=new ArrayList<>();
        java.util.HashSet<String> shown=new java.util.HashSet<>();
        if(!active.isEmpty()){
            desired.add(sectionView("activeHeader","Getting ready",active.size()+" galleries",null));
            for(int x=0;x<Math.min(showActive,active.size());x++){
                JSONObject task=active.get(x);String key=task.optString("key");shown.add(key);
                View view=activeViews.get(key);if(view==null){view=activeTile(task,true);activeViews.put(key,view);}
                bindAvailability(view, task);
                desired.add(view);
            }
            if(active.size()>showActive)desired.add(moreView("activeMore","Show more ("+(active.size()-showActive)+")",()->{showActive+=12;last="";refresh();}));
        }
        reconcile(activeSection,desired);activeViews.keySet().retainAll(shown);
    }
    private void renderReadySection(ArrayList<JSONObject> ready){
        ArrayList<View> desired=new ArrayList<>();
        java.util.HashSet<String> shown=new java.util.HashSet<>();
        desired.add(sectionView("readyHeader","Ready to browse",ready.size()>showReady?"See all":"",ready.size()>showReady?()->{showReady=ready.size();last="";refresh();}:null));
        if(ready.isEmpty()){
            View empty=auxiliaryViews.get("readyEmpty");
            if(empty==null){LinearLayout card=card();card.addView(text("Nothing ready yet",16,ink,true));card.addView(text("Tap Prepare gallery on a creator, or verify your favorites above.",14,muted,false));empty=card;auxiliaryViews.put("readyEmpty",empty);}
            desired.add(empty);
        }else{
            int limit=Math.min(showReady,ready.size());
            for(int offset=0;offset<limit;offset+=3){
                String rowKey="readyRow"+(offset/3);
                LinearLayout row=(LinearLayout)auxiliaryViews.get(rowKey);
                if(row==null){row=horizontal();row.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));auxiliaryViews.put(rowKey,row);}
                ArrayList<View> tiles=new ArrayList<>();
                for(int col=0;col<3;col++){
                    int idx=offset+col;
                    if(idx<limit){
                        JSONObject task=ready.get(idx);String key=task.optString("key");shown.add(key);
                        View tile=readyViews.get(key);
                        if(tile==null){
                            tile=readyTile(task);
                            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);params.setMargins(dp(3),dp(3),dp(3),dp(5));tile.setLayoutParams(params);
                            readyViews.put(key,tile);
                        }
                        bindAvailability(tile, task);
                        TextView state=tile.findViewWithTag("readyState");
                        if(state!=null)setTextIfChanged(state,readyLabel(task));
                        tiles.add(tile);
                    }else{
                        String placeholder=rowKey+"empty"+col;
                        View space=auxiliaryViews.get(placeholder);
                        if(space==null){space=new View(this);space.setLayoutParams(new LinearLayout.LayoutParams(0,1,1));auxiliaryViews.put(placeholder,space);}
                        tiles.add(space);
                    }
                }
                reconcile(row,tiles);desired.add(row);
            }
            if(limit<ready.size())desired.add(moreView("readyMore","Show more",()->{showReady+=12;last="";refresh();}));
        }
        reconcile(readySection,desired);
        readyViews.keySet().retainAll(shown);
        // Detached rows must not hold stale tiles or artwork after a scan.
        java.util.Iterator<java.util.Map.Entry<String,View>> it=auxiliaryViews.entrySet().iterator();
        while(it.hasNext()){
            java.util.Map.Entry<String,View> entry=it.next();
            if(entry.getKey().startsWith("readyRow")&&entry.getValue() instanceof LinearLayout&&!desired.contains(entry.getValue())){
                ((LinearLayout)entry.getValue()).removeAllViews();it.remove();
            }
        }
    }
    private void renderIssueSection(ArrayList<JSONObject> other, boolean hasFailedDiagnostics, boolean canManageFailed){
        ArrayList<View> desired=new ArrayList<>();java.util.HashSet<String> shown=new java.util.HashSet<>();
        if(!other.isEmpty()){
            desired.add(sectionView("issueHeader","Preparation details",showIssues?"Hide":"Show "+other.size(),()->{showIssues=!showIssues;last="";refresh();}));
        }
        if ((showIssues || other.isEmpty()) && (canManageFailed || hasFailedDiagnostics)) {
            desired.add(moreView("manageIssues", "Manage unfinished jobs", () -> manageFailed(canManageFailed)));
        }
        if (showIssues) {
            for(JSONObject task:other){
                String key=task.optString("key");shown.add(key);View view=issueViews.get(key);
                if(view==null){view=activeTile(task,false);issueViews.put(key,view);}
                bindAvailability(view, task);
                TextView state=view.findViewWithTag("issueState");if(state!=null)setTextIfChanged(state,GalleryIndexWorker.displayStatus(this,task));
                desired.add(view);
            }
        }
        reconcile(issueSection,desired);issueViews.keySet().retainAll(shown);
    }
    private void bindAvailability(View tile, JSONObject task) {
        TextView title = tile.findViewWithTag("galleryTitle");
        boolean missing = CreatorProfileAvailability.confirmedMissing(this, task.optString("profile"));
        setTextIfChanged(title, (missing ? "404 · " : "") + task.optString("title", "Gallery"));
    }

    private View activeTile(JSONObject task,boolean preparing) {
        LinearLayout tile=vertical();
        tile.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        tile.setPadding(0,dp(7),0,0);
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(avatar(task,true),new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout copy=vertical();copy.setPadding(dp(12),0,dp(4),dp(7));
        TextView name=text(task.optString("title","Gallery"),16,ink,true);name.setTag("galleryTitle");name.setMaxLines(2);copy.addView(name);
        if(preparing){
            SmartCacheIndicator indicator=new SmartCacheIndicator(this);
            indicator.setDashboardStable();indicator.showFeedback();
            copy.addView(indicator,new LinearLayout.LayoutParams(-1,-2));indicator.bind(task.optString("key"));
        }else{
            TextView state=text(GalleryIndexWorker.displayStatus(this,task),13,muted,false);state.setTag("issueState");copy.addView(state);
        }
        row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        TextView more = galleryOptions(task);
        row.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));tile.addView(row);
        View rule=new View(this);rule.setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(muted,32));
        LinearLayout.LayoutParams dividerParams=new LinearLayout.LayoutParams(-1,dp(1));dividerParams.setMarginStart(dp(60));tile.addView(rule,dividerParams);
        bindAction(tile, () -> open(task.optString("key")));
        return tile;
    }
    private String readyLabel(JSONObject task){
        return task.optInt("newItems")>0?"+"+task.optInt("newItems")+" new":SmartCachePresentation.loaded(task.optInt("items"));
    }
    private View readyTile(JSONObject task) {
        LinearLayout tile=vertical();
        tile.addView(avatar(task,false),new LinearLayout.LayoutParams(-1,dp(92)));
        TextView name=text(task.optString("title","Gallery"),13,ink,true);
        name.setTag("galleryTitle");
        name.setMinLines(2);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView state=text(readyLabel(task),11,accent,true);state.setTag("readyState");state.setMinLines(2);state.setMaxLines(2);
        tile.addView(name,new LinearLayout.LayoutParams(-1,-2));
        tile.addView(state,new LinearLayout.LayoutParams(-1,-2));
        bindAction(tile, () -> open(task.optString("key")));
        TextView more = LibraryOverlayActionCard.overflow(this,
                "Options for " + task.optString("title", "gallery"));
        more.setOnClickListener(v -> taskMenu(task.optString("key")));
        return LibraryOverlayActionCard.wrap(this, tile, more);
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

    private TextView galleryOptions(JSONObject task) {
        return SecondaryScreenChrome.iconAction(this, R.drawable.ic_more_overflow,
                "Options for " + task.optString("title", "gallery"), false,
                v -> taskMenu(task.optString("key")));
    }

    private void taskMenu(String key) {
        JSONObject task = GalleryIndexWorker.record(this, key);
        if (task == null) return;
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add("Open gallery"); actions.add(() -> open(key));
        labels.add(task.optBoolean("pinned") ? "Stop keeping ready" : "Keep ready");
        actions.add(() -> { GalleryIndexWorker.setPinned(this, key, !task.optBoolean("pinned")); refresh(); });
        labels.add("Copy diagnostics"); actions.add(() -> copyDiagnostics(key));
        if (GalleryIndexWorker.active(task)) {
            labels.add("Stop preparing"); actions.add(() -> { GalleryIndexWorker.cancel(this, task); refresh(); });
        } else {
            boolean ready = "Ready".equals(task.optString("status"));
            labels.add(ready ? "Check for new content" : "Try again");
            actions.add(() -> {
                boolean queued = ready ? GalleryIndexWorker.refresh(this, task) : GalleryIndexWorker.retry(this, task);
                notifyAction(queued ? (ready ? "Gallery check queued" : "Preparation queued")
                        : "Could not queue preparation. Try again.");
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
        panel.addView(text(GalleryIndexWorker.diagnostics(this, task),13,muted,false));
        for(int x=0;x<labels.size();x++){
            final int index=x;
            TextView row=action(labels.get(x),()->{sheet.dismiss();actions.get(index).run();});
            row.setGravity(Gravity.CENTER_VERTICAL);row.setTextColor(labels.get(x).equals("Remove cache") || labels.get(x).equals("Dismiss failed job") ? destructive : ink);
            panel.addView(row,new LinearLayout.LayoutParams(-1,-2));
        }
        androidx.core.widget.NestedScrollView options = new androidx.core.widget.NestedScrollView(this);
        options.addView(panel);
        showSheet(sheet,options);
    }

    private void manageFailed(boolean canManageFailed) {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet = new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel = sheetPanel(sheet, "Failed preparations");
        if (canManageFailed) {
            panel.addView(text("Retry or dismiss jobs with no prepared items. Ready galleries, favorites, history and downloads stay.", 14, muted, false));
            panel.addView(action("Retry all", () -> { sheet.dismiss(); runFailedAction(null, true); }), new LinearLayout.LayoutParams(-1, dp(48)));
        }
        panel.addView(action("Copy all failed diagnostics", () -> { sheet.dismiss(); copyDiagnostics(null); }),
                new LinearLayout.LayoutParams(-1, -2));
        if (canManageFailed) {
            TextView clear = action("Clear failed", () -> { sheet.dismiss(); confirmDismiss(null); });
            clear.setTextColor(destructive);
            panel.addView(clear, new LinearLayout.LayoutParams(-1, dp(48)));
        }
        showSheet(sheet, panel);
    }

    private void copyDiagnostics(String key) {
        if (io.isShutdown()) return;
        io.execute(() -> {
            String report;
            if (key == null) {
                ArrayList<String> reports = new ArrayList<>();
                for (JSONObject task : GalleryIndexWorker.records(getApplicationContext())) {
                    if (SmartCacheDiagnostics.failed(task)) reports.add(SmartCacheDiagnostics.report(task));
                }
                report = String.join("\n\n", reports);
            } else {
                JSONObject task = GalleryIndexWorker.record(getApplicationContext(), key);
                report = task == null ? "" : SmartCacheDiagnostics.report(task);
            }
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (report.isEmpty()) {
                    notifyAction(key == null ? "No failed preparation diagnostics to copy" : "Job diagnostics are unavailable");
                    return;
                }
                ClipboardManager clipboard = getSystemService(ClipboardManager.class);
                if (clipboard == null) {
                    notifyAction("Clipboard is unavailable");
                    return;
                }
                ClipData clip = ClipData.newPlainText("ZEROCHILL Smart Cache diagnostics", report);
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                clip.getDescription().setExtras(extras);
                try {
                    clipboard.setPrimaryClip(clip);
                } catch (RuntimeException ignored) {
                    notifyAction("Could not copy Smart Cache diagnostics");
                    return;
                }
                notifyAction("Smart Cache diagnostics copied");
            });
        });
    }

    private void confirmDismiss(String key) {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet = new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel = sheetPanel(sheet, key == null ? "Clear failed jobs?" : "Dismiss failed job?");
        panel.addView(text("Prepared files stay. Automatic preparation will not immediately recreate dismissed jobs. You can prepare them manually again.", 14, muted, false));
        TextView confirm = action(key == null ? "Clear failed" : "Dismiss", () -> { sheet.dismiss(); runFailedAction(key, false); });
        confirm.setTextColor(destructive);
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
                ZeroChillToast.makeText(this, changed == 0 ? "No eligible jobs changed; try again after stopping"
                        : changed + (retry ? " queued" : " dismissed"), ZeroChillToast.LENGTH_SHORT).show();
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
                        if (!removed) ZeroChillToast.makeText(this, "Finish active preparations or stop keeping this gallery ready first", ZeroChillToast.LENGTH_SHORT).show();
                        refresh();
                    }});
                });});
        remove.setTextColor(destructive);panel.addView(remove,new LinearLayout.LayoutParams(-1,dp(48)));
        panel.addView(action("Cancel",sheet::dismiss),new LinearLayout.LayoutParams(-1,dp(48)));
        showSheet(sheet,panel);
    }

    private void showScanDetails(SmartCacheBatch.Snapshot batch,String mode) {
        com.google.android.material.bottomsheet.BottomSheetDialog sheet=new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        LinearLayout panel=sheetPanel(sheet,mode);
        int processed=SmartCachePresentation.processed(batch.total,batch.pending,batch.running);
        panel.addView(text(processed+" of "+batch.total,28,accent,true));
        panel.addView(text("Creators processed",13,muted,false));
        SmartCacheProgressView bar=new SmartCacheProgressView(this);
        bar.setProgress(batch.total>0?processed/(float)batch.total:0f,false);
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,dp(6));bp.setMargins(0,dp(8),0,dp(12));panel.addView(bar,bp);
        addDetailRow(panel,"Completed",batch.done,0xff57cb92);
        addDetailRow(panel,"Preparing or queued",batch.running,accent);
        addDetailRow(panel,"Waiting to queue",batch.pending,muted);
        addDetailRow(panel,"Skipped",batch.declined+batch.missing,muted);
        addDetailRow(panel,"Needs another try",batch.failed,0xffe9b66a);
        addDetailRow(panel,"Stopped",batch.cancelled,muted);
        panel.addView(text("Processed includes completed, skipped, stopped and unfinished attempts. Cached items stay available.",12,muted,false));
        addSheetButton(panel,"Done",true,accent,sheet::dismiss);
        showSheet(sheet,panel);
    }
    private void addDetailRow(LinearLayout panel,String label,int value,int color) {
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(8),0,dp(8));
        row.addView(text(label,14,ink,false),new LinearLayout.LayoutParams(0,-2,1));
        row.addView(text(String.valueOf(value),16,color,true));
        panel.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    private TextView addSheetButton(LinearLayout panel,String label,boolean primary,int color,Runnable click) {
        TextView button=action(label,click);
        if (primary) ZeroChillUi.styleAction(button, true);
        else button.setTextColor(color);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = ZeroChillUi.dimension(this, R.dimen.zc_space_sm);
        panel.addView(button, params);
        return button;
    }
    private LinearLayout sheetPanel(com.google.android.material.bottomsheet.BottomSheetDialog sheet,String title){
        LinearLayout panel=vertical();panel.setPadding(dp(20),dp(12),dp(20),dp(20));
        panel.setBackground(ZeroChillUi.sheetGlass(this));
        View handle=new View(this);GradientDrawable grip=new GradientDrawable();grip.setColor(muted);grip.setCornerRadius(dp(3));handle.setBackground(grip);
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(34),dp(4));hp.gravity=Gravity.CENTER_HORIZONTAL;hp.bottomMargin=dp(12);panel.addView(handle,hp);
        TextView heading = new TextView(this);
        heading.setText(title);
        ZeroChillTypography.apply(heading, ZeroChillTypography.Role.SECTION);
        ViewCompat.setAccessibilityHeading(heading, true);
        panel.addView(heading);
        ViewCompat.setOnApplyWindowInsetsListener(panel,(v,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            panel.setPadding(dp(20)+safe.left,dp(12),dp(20)+safe.right,dp(20)+safe.bottom);return insets;
        });
        return panel;
    }
    private void showSheet(com.google.android.material.bottomsheet.BottomSheetDialog sheet,View panel){
        sheet.setDismissWithAnimation(ZeroChillMotion.animationsEnabled(this));sheet.setContentView(panel);sheet.show();
        View bottom=sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if(bottom!=null)bottom.setBackgroundColor(Color.TRANSPARENT);
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
    }

    private LinearLayout vertical() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private LinearLayout horizontal() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.HORIZONTAL); return view; }
    private LinearLayout statPanel() {
        LinearLayout stat = vertical();
        stat.setPadding(dp(12), dp(8), dp(8), dp(10));
        stat.setBackground(BrowseUi.rounded(this, 0x8004060c, 14));
        return stat;
    }

    private LinearLayout card() {
        LinearLayout card = vertical();
        card.setBackground(LibraryDestinationChrome.panel(this, 16, false));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        return card;
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(color);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }
    private TextView action(String title, Runnable click) {
        TextView view = new TextView(this);
        view.setText(title);
        ZeroChillUi.styleQuietAction(view);
        bindAction(view, click);
        return view;
    }
    private void bindAction(View view, Runnable click) {
        view.setOnClickListener(v -> {
            ZeroChillUi.tap(v);
            click.run();
        });
    }

    private void notifyAction(String message) {
        ZeroChillToast.makeText(this, message, ZeroChillToast.LENGTH_SHORT).show();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String formatBytes(long value) {
        return value >= SmartCacheStorage.GB ? String.format(Locale.US, "%.2f GB", value / (double) SmartCacheStorage.GB)
                : String.format(Locale.US, "%.1f MB", value / (1024.0 * 1024));
    }
}
