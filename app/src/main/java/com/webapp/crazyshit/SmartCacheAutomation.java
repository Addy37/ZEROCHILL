package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;
import androidx.work.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Opt-in scheduler. All network preparation stays in the existing queue. */
public final class SmartCacheAutomation extends Worker {
    static final String FAVORITES = "auto_favorites", RECENT = "auto_recent", REFRESH = "auto_refresh";
    private static final String WORK = "smart-cache-automation", ONCE = WORK + "-once", IDLE = WORK + "-charging-idle";
    private static final String RETRY = WORK + "-retry";
    private static final String VISITS = "smart_cache_visits_v1", SUPPRESS = "smart_cache_suppressed_v1";
    public SmartCacheAutomation(Context c, WorkerParameters p) { super(c,p); }
    static boolean enabled(Context c, String mode) {
        return c.getSharedPreferences("smart_cache_settings",0).getBoolean(mode,false);
    }
    static String owner(Context c) { return c.getSharedPreferences("creator_favorites",0).getString("account_owner",""); }
    static boolean allowed(Context c,String mode,String owner) {
        return mode.isEmpty() || (enabled(c,mode) && owner(c).equals(owner));
    }
    private static boolean any(Context c) { return enabled(c,FAVORITES)||enabled(c,RECENT)||enabled(c,REFRESH); }
    private static final java.util.concurrent.ScheduledExecutorService REFILL=java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
    private static final Object REFILL_LOCK=new Object();
    private static java.util.concurrent.ScheduledFuture<?> pending;
    private static final java.util.concurrent.atomic.AtomicInteger observedCapacity =
            new java.util.concurrent.atomic.AtomicInteger(-1);

    // Existing workers already evaluate admission at page/preview boundaries.
    // Detect an increased capacity there, even if a power broadcast was missed.
    static void observeCapacity(Context context,int limit){
        if (!any(context) || GalleryIndexWorker.paused(context)) return;
        int previous=observedCapacity.getAndSet(limit);
        if(GalleryIndexQueue.capacityIncreased(previous,limit))kick(context);
    }
    private static SharedPreferences.OnSharedPreferenceChangeListener changes;
    private static android.net.ConnectivityManager.NetworkCallback network;
    private static android.content.BroadcastReceiver powerChanges;
    // Coalesce bursts from sync, workers and power changes. Periodic WorkManager is the process-death fallback.
    static void kick(Context c){
        Context app=c.getApplicationContext();
        if (!any(app) || GalleryIndexWorker.paused(app)) return;
        synchronized(REFILL_LOCK){
            if(pending!=null&&!pending.isDone())return;
            pending=REFILL.schedule(()->{
                synchronized(REFILL_LOCK){pending=null;}
                try{runOnce(app);}catch(RuntimeException ignored){}
            },600,TimeUnit.MILLISECONDS);
        }
    }
    static synchronized void initialize(Context context){
        Context app=context.getApplicationContext();
        if(changes!=null)return;
        changes=(prefs,key)->{
            if("creators".equals(key)||"account_owner".equals(key)||FAVORITES.equals(key)
                    ||RECENT.equals(key)||REFRESH.equals(key)||SmartCachePolicy.PAUSED.equals(key)
                    ||SmartCachePolicy.WIFI_ONLY.equals(key)||SmartCachePolicy.CHARGING_ONLY.equals(key)
                    ||SmartCachePolicy.PROTECT_BATTERY.equals(key)||"limit_bytes".equals(key)) {
                GalleryIndexScheduler.kick(app);
                kick(app);
            }
        };
        app.getSharedPreferences("creator_favorites",0).registerOnSharedPreferenceChangeListener(changes);
        app.getSharedPreferences("smart_cache_settings",0).registerOnSharedPreferenceChangeListener(changes);
        powerChanges=new android.content.BroadcastReceiver(){
            @Override public void onReceive(Context c,android.content.Intent intent){
                String action=intent.getAction();
                SmartCachePolicy.invalidatePowerState();
                GalleryIndexScheduler.kick(app);
                if(android.content.Intent.ACTION_BATTERY_CHANGED.equals(action)){
                    GalleryIndexWorker.creatorLimit(app);
                }else{
                    // The delayed refill re-reads the sticky state after the plug transition.
                    kick(app);
                }
            }
        };
        android.content.IntentFilter filter=new android.content.IntentFilter();
        filter.addAction(android.content.Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(android.content.Intent.ACTION_POWER_CONNECTED);
        filter.addAction(android.content.Intent.ACTION_POWER_DISCONNECTED);
        filter.addAction(android.content.Intent.ACTION_BATTERY_OKAY);
        filter.addAction(android.content.Intent.ACTION_BATTERY_LOW);
        filter.addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        filter.addAction(android.content.Intent.ACTION_SCREEN_ON);
        filter.addAction(android.content.Intent.ACTION_SCREEN_OFF);
        try{androidx.core.content.ContextCompat.registerReceiver(app,powerChanges,filter,androidx.core.content.ContextCompat.RECEIVER_EXPORTED);}catch(RuntimeException ignored){}
        android.net.ConnectivityManager connectivity=app.getSystemService(android.net.ConnectivityManager.class);
        if(connectivity!=null)try{
            network=new android.net.ConnectivityManager.NetworkCallback(){
                @Override public void onAvailable(android.net.Network n){GalleryIndexScheduler.kick(app);kick(app);}
                @Override public void onLost(android.net.Network n){GalleryIndexScheduler.kick(app);}
                @Override public void onCapabilitiesChanged(android.net.Network n,android.net.NetworkCapabilities caps){GalleryIndexScheduler.kick(app);kick(app);}
            };
            connectivity.registerDefaultNetworkCallback(network);
        }catch(RuntimeException ignored){}
        android.os.PowerManager power=app.getSystemService(android.os.PowerManager.class);
        if(power!=null&&android.os.Build.VERSION.SDK_INT>=29)
            try{power.addThermalStatusListener(status->{GalleryIndexScheduler.kick(app);kick(app);});}catch(RuntimeException ignored){}
        GalleryIndexNotifications.removeOrphans(app);
        GalleryIndexScheduler.queueChanged(app);
        SmartCacheBatch.resumePending(app);
        schedule(app,false);kick(app);
    }
    private static String scoped(Context c,String key) { return owner(c)+":"+key; }
    static void suppress(Context c,String key,boolean manual) {
        c.getSharedPreferences(SUPPRESS,0).edit().putLong(scoped(c,key),manual?Long.MAX_VALUE:System.currentTimeMillis()+SmartCacheAutomationPolicy.WEEK).commit();
    }
    static void allowAgain(Context c,String key) {
        c.getSharedPreferences(SUPPRESS,0).edit().remove(scoped(c,key)).apply();
    }
    static boolean suppressed(Context c,String key,long now) {
        return c.getSharedPreferences(SUPPRESS,0).getLong(scoped(c,key),0)>now;
    }
    static boolean manuallyExcluded(Context c, String key) {
        return c.getSharedPreferences(SUPPRESS, 0).getLong(scoped(c, key), 0) == Long.MAX_VALUE;
    }
    static void schedule(Context c, boolean immediate) {
        Context app = c.getApplicationContext();
        REFILL.execute(() -> updateSchedule(app, immediate));
    }

    private static synchronized void updateSchedule(Context c, boolean immediate) {
        try {
            WorkManager wm=WorkManager.getInstance(c.getApplicationContext());
            wm.cancelUniqueWork(IDLE); // Retire the redundant second periodic wakeup.
            if (!any(c) || GalleryIndexWorker.paused(c)) {
                synchronized (REFILL_LOCK) {
                    if (pending != null) pending.cancel(false);
                    pending = null;
                }
                wm.cancelUniqueWork(WORK).getResult().get(10, TimeUnit.SECONDS);
                wm.cancelUniqueWork(ONCE).getResult().get(10, TimeUnit.SECONDS);
                wm.cancelUniqueWork(RETRY).getResult().get(10, TimeUnit.SECONDS);
                scheduledRetry = 0;
                return;
            }
            Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true).build();
            wm.enqueueUniquePeriodicWork(WORK,ExistingPeriodicWorkPolicy.KEEP,
                    new PeriodicWorkRequest.Builder(SmartCacheAutomation.class,6,TimeUnit.HOURS).setConstraints(constraints).build());
            if(immediate)kick(c);
            if (immediate) wm.enqueueUniqueWork(ONCE,ExistingWorkPolicy.KEEP,
                    new OneTimeWorkRequest.Builder(SmartCacheAutomation.class).setConstraints(constraints).build());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {}
    }
    static void clearRecent(Context c) { c.getSharedPreferences(VISITS,0).edit().clear().apply(); }
    private static boolean known(String p) {
        return p!=null && (FapelloRepository.isModelUrl(p)||OnlyHavenRepository.isOnlyHavenUrl(p)
                ||WikiFeetRepository.isXProfileUrl(p)||BunkrRepository.isAlbumUrl(p)||PawchiveRepository.isProfile(p));
    }
    static boolean eligible(String profile,List<String> urls) {
        if (known(profile)) return true;
        if (urls != null) for (String url : urls) if (known(url)) return true;
        return false;
    }

    static boolean recoverable(JSONObject task, long now) {
        if (task == null) return true;
        if (GalleryIndexWorker.active(task) || task.optBoolean("retriesExhausted")
                || task.optBoolean("unsupported") || (task.optBoolean("coverageLimited") && task.optBoolean("thumbnailsComplete"))
                || task.optLong("retryAt") > now) return false;
        String status = task.optString("status");
        return "Partial".equals(status) || "Failed".equals(status) || task.optBoolean("batchCancelled")
                || GalleryIndexWorker.automationPaused(task);
    }

    static long sourceCooldown(Context context, String profile) {
        String host = android.net.Uri.parse(profile).getHost();
        if (host == null || !known(profile)) return 0;
        return Math.max(0, context.getSharedPreferences("smart_cache_source_cooldowns", 0)
                .getLong(host, 0) - System.currentTimeMillis());
    }

    static void deferSource(Context context, String profile, long delay) {
        String host = android.net.Uri.parse(profile).getHost();
        if (host == null || !known(profile) || sourceCooldown(context, profile) >= delay) return;
        context.getSharedPreferences("smart_cache_source_cooldowns", 0).edit()
                .putLong(host, System.currentTimeMillis() + delay).commit();
    }

    private static long scheduledRetry;

    private static void scheduleRetry(Context context, long retryAt, long now) {
        if (GalleryIndexWorker.paused(context) || retryAt <= now || retryAt == Long.MAX_VALUE || scheduledRetry == retryAt) return;
        try {
            WorkManager.getInstance(context).enqueueUniqueWork(RETRY, ExistingWorkPolicy.REPLACE,
                    new OneTimeWorkRequest.Builder(SmartCacheAutomation.class)
                            .setInitialDelay(retryAt - now, TimeUnit.MILLISECONDS)
                            .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)
                                    .setRequiresBatteryNotLow(true).build()).build());
            scheduledRetry = retryAt;
        } catch (RuntimeException ignored) { }
    }
    static void visit(Context c,String key,String title,String query,String profile,String favorite,
            List<String> names,List<String> urls,List<String> images,List<String> aliases) {
        if (!enabled(c,RECENT)||key.isEmpty()||query.isEmpty()||!eligible(profile,urls)) return;
        SharedPreferences p=c.getSharedPreferences(VISITS,0);
        String id=scoped(c,key);
        long now=System.currentTimeMillis();
        try {
            JSONObject old=new JSONObject(p.getString(id,"{}"));
            long last=old.optLong("last");
            if (last>0 && now>=last && now-last<SmartCacheAutomationPolicy.VISIT_GAP) return;
            JSONObject v=new JSONObject().put("key",key).put("title",title).put("query",query).put("profile",profile)
                    .put("favorite",favorite).put("names",new JSONArray(names)).put("urls",new JSONArray(urls))
                    .put("images",new JSONArray(images)).put("aliases",new JSONArray(aliases)).put("owner",owner(c))
                    .put("last",now).put("visits",SmartCacheAutomationPolicy.visits(old.optInt("visits"),last,now));
            SharedPreferences.Editor edit=p.edit().putString(id,v.toString());
            ArrayList<String> keys=new ArrayList<>(p.getAll().keySet()); keys.remove(id);
            keys.sort((a,b)->Long.compare(last(p,b),last(p,a)));
            for (int i=0;i<keys.size();i++) if (i>=23 || now-last(p,keys.get(i))>SmartCacheAutomationPolicy.WEEK) edit.remove(keys.get(i));
            edit.apply();
        } catch (Exception ignored) {}
    }
    private static long last(SharedPreferences p,String key) {
        try { return new JSONObject(p.getString(key,"{}")).optLong("last"); } catch(Exception ignored){return 0;}
    }
    private static ArrayList<String> list(JSONObject v,String key) {
        ArrayList<String> out=new ArrayList<>(); JSONArray a=v.optJSONArray(key);
        if(a!=null) for(int i=0;i<a.length();i++) out.add(a.optString(i)); return out;
    }
    @Override public Result doWork() {
        if(!isStopped()) runOnce(getApplicationContext());
        return Result.success();
    }
    private static synchronized void runOnce(Context c) {
        if(!any(c)||SmartCachePolicy.enabled(c,SmartCachePolicy.PAUSED))return;
        PowerManager power=c.getSystemService(PowerManager.class);
        int thermal=power!=null&&android.os.Build.VERSION.SDK_INT>=29?power.getCurrentThermalStatus():0;
        if(!SmartCachePolicy.blocked(c,thermal).isEmpty())return;
        GalleryIndexWorker.cleanupIfIdle(c);
        if (SmartCacheStorage.belowDeviceReserve(c)) return;
        ArrayList<JSONObject> records=GalleryIndexWorker.records(c);
        HashMap<String, JSONObject> byKey = new HashMap<>();
        for (JSONObject task : records) byKey.put(task.optString("key"), task);
        int remaining=GalleryIndexWorker.creatorLimit(c);
        for(JSONObject t:records)if(GalleryIndexWorker.active(t)){
            if(t.optString("automation").isEmpty())return;
            remaining--;
        }
        if(remaining<=0)return;
        String owner=owner(c);long now=System.currentTimeMillis();
        HashSet<String> keys=new HashSet<>();
        LinkedHashMap<String, CreatorGallerySpec> favorites = new LinkedHashMap<>();
        if(enabled(c,FAVORITES)||enabled(c,REFRESH)) for(CreatorCatalog.FavoriteGroup group:CreatorCatalog.favoriteGroups(c)){
            CreatorGallerySpec spec=CreatorGallerySpec.from(group);
            if(!OnlyFapCreatorResults.unresolved(spec.item)&&eligible(spec.profileHint,spec.seedUrls)) {
                String key = byKey.containsKey(spec.sessionKey) ? spec.sessionKey : GalleryIndexWorker.resolvedKey(
                        spec.sessionKey, spec.profileHint, spec.cacheKey, spec.seedUrls, records);
                if (keys.add(key)) favorites.put(key, spec);
            }
        }
        ArrayList<JSONObject> recent=new ArrayList<>();
        if(enabled(c,RECENT))for(Object raw:c.getSharedPreferences(VISITS,0).getAll().values()){
            if(!(raw instanceof String))continue;
            try{
                JSONObject v=new JSONObject((String)raw);
                if(owner.equals(v.optString("owner"))&&SmartCacheAutomationPolicy.frequent(v.optInt("visits"),v.optLong("last"),now)
                        &&eligible(v.optString("profile"),list(v,"urls"))){recent.add(v);keys.add(v.optString("key"));}
            }catch(Exception ignored){}
        }
        recent.sort((a,b)->Long.compare(b.optLong("last"),a.optLong("last")));
        long nextRetry = Long.MAX_VALUE;
        for (String key : keys) {
            JSONObject task = byKey.get(key);
            if (task != null && !GalleryIndexWorker.active(task) && !task.optBoolean("retriesExhausted")
                    && !task.optBoolean("unsupported") && !suppressed(c, key, now) && task.optLong("retryAt") > now) nextRetry = Math.min(nextRetry, task.optLong("retryAt"));
        }
        scheduleRetry(c, nextRetry, now);
        // Admit new favorites first. A repeatedly failing source cannot hold the front of the queue.
        if(enabled(c,FAVORITES))for (Map.Entry<String, CreatorGallerySpec> favorite : favorites.entrySet()){
            if(!suppressed(c,favorite.getKey(),now) && byKey.get(favorite.getKey()) == null
                    && GalleryIndexWorker.prepareAutomatically(c,favorite.getValue(),owner)&&--remaining<=0)return;
        }
        if(enabled(c,FAVORITES))for (Map.Entry<String, CreatorGallerySpec> favorite : favorites.entrySet()){
            JSONObject task = byKey.get(favorite.getKey());
            if(task != null && !suppressed(c,favorite.getKey(),now) && recoverable(task, now)
                    && GalleryIndexWorker.prepareAutomatically(c,favorite.getValue(),owner)&&--remaining<=0)return;
        }
        if(enabled(c,REFRESH)){
            records.sort((a,b)->Long.compare(a.optLong("lastUpdated"),b.optLong("lastUpdated")));
            for(JSONObject t:records){String key=t.optString("key");
                boolean due = "Ready".equals(t.optString("status")) && SmartCacheAutomationPolicy.due(
                        t.optLong("lastSourceCheck", t.optLong("lastUpdated")), now);
                boolean retry = t.optInt("items") > 0 && recoverable(t, now);
                if((due || retry)&&keys.contains(key)&&!suppressed(c,key,now)
                        &&GalleryIndexWorker.refreshAutomatically(c,t,owner)&&--remaining<=0)return;}
        }
        if(enabled(c,RECENT))for(JSONObject v:recent){String key=v.optString("key");
            if(!suppressed(c,key,now)&&recoverable(byKey.get(key),now)&&GalleryIndexWorker.prepareAutomatically(c,v,owner)&&--remaining<=0)return;}
    }
}
