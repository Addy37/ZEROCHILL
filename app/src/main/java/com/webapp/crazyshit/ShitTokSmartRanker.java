package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/** Lightweight local taste signal for ShitTok. Fast skips stay on-device and decay over time. */
final class ShitTokSmartRanker {
    static final long FAST_SKIP_MS = 2_500L;
    private static final long HALF_LIFE_MS = 7L * 24L * 60L * 60L * 1000L;
    private static final float SOURCE_SKIP_WEIGHT = 0.35f;
    private static final float CREATOR_SKIP_WEIGHT = 1.0f;
    private static final float SOURCE_PENALTY_WEIGHT = 0.55f;
    private static final float CREATOR_PENALTY_WEIGHT = 0.90f;
    private static final float MAX_SOURCE_SIGNAL = 4f;
    private static final float MAX_CREATOR_SIGNAL = 6f;
    private static final int MAX_FEATURES = 4096;
    private static final int MAX_SOURCE_SIGNALS = 64;
    private static final int MAX_CREATOR_SIGNALS = 384;
    private static final String PREFS = "shittok_smart_ranker_v1";
    private static final String KEY_SOURCES = "fast_skip_sources";
    private static final String KEY_CREATORS = "fast_skip_creators";
    private static final ExecutorService DISK = new java.util.concurrent.ThreadPoolExecutor(
            1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(1),
            new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());

    private static Context app;
    private static SharedPreferences prefs;
    private static final LinkedHashMap<String, Feature> FEATURES =
            new LinkedHashMap<String, Feature>(128, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Feature> eldest) {
                    return size() > MAX_FEATURES;
                }
            };
    private static final LinkedHashMap<String, Signal> SOURCE_SIGNALS = new LinkedHashMap<>();
    private static final LinkedHashMap<String, Signal> CREATOR_SIGNALS = new LinkedHashMap<>();
    private static String activeUrl = "";
    private static long activeSinceElapsed;
    private static boolean dirty;
    enum Action { FAVORITE, CREATOR_FAVORITE, GALLERY, LIKE, NOT_INTERESTED }
    private static final LinkedHashMap<String, Signal> SOURCE_REWARDS = new LinkedHashMap<>();
    private static final LinkedHashMap<String, Signal> CREATOR_REWARDS = new LinkedHashMap<>();
    private static final java.util.LinkedHashSet<String> actions = new java.util.LinkedHashSet<>();
    private static long playedSince, watchedMs;
    private static boolean hasPlayed, completed, replayed, failed, endorsed;
    private static ShitTokMixPreferences mix = ShitTokMixPreferences.DEFAULT;
    private static final String KEY_SOURCE_REWARDS = "source_rewards_v2", KEY_CREATOR_REWARDS = "creator_rewards_v2";
    // Central tuning: observed viewing outweighs taps; each selected clip earns at most once.
    private static final float WATCH_REWARD = 1.2f, COMPLETE_REWARD = 1.8f, REPLAY_REWARD = .3f;

    static synchronized void playback(String url, boolean playing) {
        playbackAt(url, playing, SystemClock.elapsedRealtime());
    }
    static synchronized void playbackAt(String url, boolean playing, long elapsed) {
        if (!clean(url).equals(activeUrl)) return;
        accountPlayback(elapsed);
        playedSince = playing ? elapsed : 0;
        if (playing) hasPlayed = true;
    }
    private static void accountPlayback(long elapsed) {
        if (playedSince > 0) watchedMs += Math.max(0, elapsed - playedSince);
        playedSince = 0;
    }
    static synchronized void endSession() {
        // Leaving the screen is not a fast swipe. Retain meaningful watching only.
        failed = true;
        leaveAt(SystemClock.elapsedRealtime(), System.currentTimeMillis());
    }
    static synchronized void leaveSelection() {
        leaveAt(SystemClock.elapsedRealtime(), System.currentTimeMillis());
    }
    static synchronized void leaveAt(long elapsed, long wall) {
        finishViewing(elapsed, wall);
        activeUrl = "";
    }
    private static void finishViewing(long elapsed, long wall) {
        accountPlayback(elapsed);
        Feature feature = FEATURES.get(activeUrl);
        // Buffering, failed streams and paused/background time are never disinterest.
        if (hasPlayed && !failed && !completed && !endorsed && watchedMs > 0 && watchedMs <= FAST_SKIP_MS
                && elapsed - activeSinceElapsed <= FAST_SKIP_MS + 500L)
            recordSkipLocked(feature, wall);
        else if (!completed && watchedMs >= 8_000L) reward(feature, WATCH_REWARD, wall);
        playedSince = watchedMs = 0;
        hasPlayed = completed = replayed = failed = endorsed = false;
    }
    static synchronized void alreadyLiked(String url) {
        if (clean(url).equals(activeUrl)) endorsed = true;
    }
    static synchronized void failed(String url) {
        if (clean(url).equals(activeUrl)) failed = true;
    }
    static synchronized void completion(String url, long duration) {
        completionAt(url, duration, SystemClock.elapsedRealtime(), System.currentTimeMillis());
    }
    static synchronized void completionAt(String url, long duration, long elapsed, long wall) {
        if (!clean(url).equals(activeUrl)) return;
        boolean playing = playedSince > 0;
        accountPlayback(elapsed);
        if (playing) playedSince = elapsed;
        // Short loops can complete before the viewer has had time to swipe away.
        if (duration <= 0 || watchedMs <= FAST_SKIP_MS
                || watchedMs < Math.min(8_000L, duration * 8 / 10)) return;
        if (!completed) { reward(FEATURES.get(url), COMPLETE_REWARD, wall); completed = true; }
        else if (!replayed && watchedMs >= duration * 18 / 10) {
            reward(FEATURES.get(url), REPLAY_REWARD, wall); replayed = true;
        }
    }
    static synchronized void action(NativeContentItem item, Action action) {
        actionAt(item, action, System.currentTimeMillis());
    }
    static synchronized void actionAt(NativeContentItem item, Action action, long wall) {
        if (item == null || clean(item.url).isEmpty()) return;
        register(item);
        float passiveReward = 0f;
        if (action == Action.NOT_INTERESTED && item.url.equals(activeUrl)) {
            // Playback can loop while the viewer opens Share. Offset this clip's
            // automatic rewards, preserving explicit likes and other clips' history.
            if (completed) passiveReward = COMPLETE_REWARD + (replayed ? REPLAY_REWARD : 0f);
            activeUrl = "";
            playedSince = watchedMs = 0;
            hasPlayed = completed = replayed = failed = endorsed = false;
        } else if (action != Action.GALLERY && item.url.equals(activeUrl)) endorsed = true;
        String key = item.url + "|" + action;
        if (!actions.add(key)) return;
        while (actions.size() > 512) actions.remove(actions.iterator().next());
        if (action == Action.NOT_INTERESTED) {
            recordSkipLocked(FEATURES.get(item.url), wall, passiveReward);
            return;
        }
        float weight = action == Action.FAVORITE ? 2f : action == Action.CREATOR_FAVORITE ? 2.5f
                : action == Action.LIKE ? 1.6f : .25f;
        reward(FEATURES.get(item.url), weight, wall);
    }
    private static void reward(Feature feature, float weight, long wall) {
        if (feature == null) return;
        putSignal(SOURCE_REWARDS, feature.source, weight * .25f, 4f, MAX_SOURCE_SIGNALS, wall);
        putSignal(CREATOR_REWARDS, feature.creatorKey, weight, 6f, MAX_CREATOR_SIGNALS, wall);
        dirty = true;
    }
    static synchronized float localScoreAt(NativeContentItem item, long wall) {
        if (item == null || clean(item.url).isEmpty()) return 0f;
        register(item);
        Feature feature = FEATURES.get(item.url);
        float creator = decayed(CREATOR_REWARDS.get(feature.creatorKey), wall)
                + decayed(CREATOR_REWARDS.get(feature.legacyRewardKey), wall);
        return Math.min(4f, Math.min(.65f, decayed(SOURCE_REWARDS.get(feature.source), wall) * .55f)
                + creator * .9f) - penaltyLocked(feature, wall);
    }

    private ShitTokSmartRanker() {}

    static synchronized void initialize(Context context) {
        if (context == null) return;
        Context next = context.getApplicationContext();
        if (app == next && prefs != null) return;
        ShitTokRecommendationReset.run(next);
        app = next;
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        mix = ShitTokMixPreferences.load(next);
        FEATURES.clear();
        SOURCE_SIGNALS.clear();
        CREATOR_SIGNALS.clear();
        activeUrl = "";
        activeSinceElapsed = 0L;
        dirty = false;
        readSignals(KEY_SOURCES, SOURCE_SIGNALS, MAX_SOURCE_SIGNALS);
        readSignals(KEY_CREATORS, CREATOR_SIGNALS, MAX_CREATOR_SIGNALS);
        SOURCE_REWARDS.clear(); CREATOR_REWARDS.clear(); actions.clear();
        playedSince = watchedMs = 0;
        hasPlayed = completed = replayed = failed = endorsed = false;
        readSignals(KEY_SOURCE_REWARDS, SOURCE_REWARDS, MAX_SOURCE_SIGNALS);
        readSignals(KEY_CREATOR_REWARDS, CREATOR_REWARDS, MAX_CREATOR_SIGNALS);
    }

    static synchronized void register(NativeContentItem item) {
        if (item == null || clean(item.url).isEmpty()) return;
        if (FEATURES.get(item.url) == null) FEATURES.put(item.url, Feature.from(item));
    }

    static synchronized void setMix(ShitTokMixPreferences next) {
        mix = next;
        for (Feature feature : FEATURES.values()) feature.interestChecked = false;
    }

    static synchronized void onViewed(String pageUrl) {
        selectAt(pageUrl, SystemClock.elapsedRealtime(), System.currentTimeMillis());
    }
    static synchronized void selectAt(String pageUrl, long elapsed, long wall) {
        String url = clean(pageUrl);
        if (url.isEmpty() || url.equals(activeUrl)) return;
        finishViewing(elapsed, wall);
        activeUrl = url;
        activeSinceElapsed = elapsed;
    }

    static synchronized float score(NativeContentItem item) {
        if (item == null || clean(item.url).isEmpty()) return 0f;
        ShitTokCommunityPopularity.refreshAsync();
        register(item);
        Feature feature = FEATURES.get(item.url);
        if (!feature.interestChecked) {
            feature.interest = mix.matches(item.title, feature.creator);
            feature.interestChecked = true;
        }
        float local = localScoreAt(item, System.currentTimeMillis());
        float community = ShitTokCommunityPopularity.score(feature.contentKey);
        // A popular upload from a frequently skipped creator shouldn't outrank a neutral peer.
        float personal = local + Math.min(local < -.65f ? .25f : 2f, community);
        if (mix.order == ShitTokMixPreferences.Order.RECOMMENDED)
            return personal + (feature.interest ? 1.5f : 0f);
        long count;
        if (mix.order == ShitTokMixPreferences.Order.LIKES) {
            count = ShitTokCommunityPopularity.likes(feature.contentKey);
        } else {
            if (feature.views == Long.MIN_VALUE) feature.views = ShitTokMixPreferences.views(item.views);
            count = feature.views;
        }
        // Keep priorities inside the bounded [-2, 2] contribution used by admission.
        return (count < 0 ? personal * .06f : .5f + .035f * (float) Math.log1p(count))
                + (feature.interest ? .2f : 0f);
    }

    static synchronized float penalty(NativeContentItem item) {
        if (item == null || clean(item.url).isEmpty()) return 0f;
        register(item);
        return penaltyLocked(FEATURES.get(item.url), System.currentTimeMillis());
    }

    static synchronized void onViewedAt(String pageUrl, long nowElapsed, long nowWall) {
        String url = clean(pageUrl);
        if (url.isEmpty()) return;
        if (url.equals(activeUrl)) return;

        if (!activeUrl.isEmpty() && activeSinceElapsed > 0L) {
            long dwell = Math.max(0L, nowElapsed - activeSinceElapsed);
            if (dwell > 0L && dwell <= FAST_SKIP_MS) {
                Feature skipped = FEATURES.get(activeUrl);
                if (skipped != null) recordSkipLocked(skipped, nowWall);
            }
        }
        activeUrl = url;
        activeSinceElapsed = nowElapsed;
    }

    private static float penaltyLocked(Feature feature, long nowWall) {
        if (feature == null) return 0f;
        float source = decayed(SOURCE_SIGNALS.get(feature.source), nowWall) * SOURCE_PENALTY_WEIGHT;
        float creator = (decayed(CREATOR_SIGNALS.get(feature.creatorKey), nowWall)
                + decayed(CREATOR_SIGNALS.get(feature.creator), nowWall)) * CREATOR_PENALTY_WEIGHT;
        return Math.min(6f, Math.min(.65f, source) + creator);
    }

    private static void recordSkipLocked(Feature feature, long nowWall) {
        recordSkipLocked(feature, nowWall, 0f);
    }

    private static void recordSkipLocked(Feature feature, long nowWall, float passiveReward) {
        if (feature == null) return;
        if (!feature.source.isEmpty()) {
            putSignal(SOURCE_SIGNALS, feature.source, SOURCE_SKIP_WEIGHT + passiveReward * .25f, MAX_SOURCE_SIGNAL,
                    MAX_SOURCE_SIGNALS, nowWall);
        }
        if (!feature.creatorKey.isEmpty()) {
            putSignal(CREATOR_SIGNALS, feature.creatorKey, CREATOR_SKIP_WEIGHT + passiveReward, MAX_CREATOR_SIGNAL,
                    MAX_CREATOR_SIGNALS, nowWall);
        }
        dirty = true;
    }

    private static void putSignal(
            LinkedHashMap<String, Signal> target,
            String key,
            float increment,
            float cap,
            int limit,
            long nowWall
    ) {
        if (key.isEmpty() || key.length() > 256) return;
        float next = Math.min(cap, decayed(target.get(key), nowWall) + increment);
        target.remove(key);
        target.put(key, new Signal(next, nowWall));
        while (target.size() > limit) target.remove(target.keySet().iterator().next());
    }

    private static float decayed(Signal signal, long nowWall) {
        if (signal == null || signal.value <= 0f) return 0f;
        long age = Math.max(0L, nowWall - signal.atWall);
        if (age <= 0L) return signal.value;
        double halves = age / (double) HALF_LIFE_MS;
        return (float) (signal.value * Math.pow(0.5d, halves));
    }

    private static void readSignals(String prefKey, LinkedHashMap<String, Signal> target, int limit) {
        if (prefs == null) return;
        try {
            JSONArray rows = new JSONArray(prefs.getString(prefKey, "[]"));
            int start = Math.max(0, rows.length() - limit);
            for (int i = start; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String key = clean(row.optString("key", ""));
                float value = (float) row.optDouble("value", 0d);
                long at = row.optLong("at", 0L);
                if (!key.isEmpty() && key.length() <= 256 && Float.isFinite(value) && value > 0f && at > 0L)
                    target.put(key, new Signal(Math.min(6f, value), at));
            }
        } catch (Exception ignored) {
        }
    }

    static synchronized void flush() {
        if (!dirty || prefs == null) return;
        dirty = false;
        ArrayList<Map.Entry<String, Signal>> sourceSnapshot = new ArrayList<>(SOURCE_SIGNALS.entrySet());
        ArrayList<Map.Entry<String, Signal>> creatorSnapshot = new ArrayList<>(CREATOR_SIGNALS.entrySet());
        ArrayList<Map.Entry<String, Signal>> sourceRewards = new ArrayList<>(SOURCE_REWARDS.entrySet());
        ArrayList<Map.Entry<String, Signal>> creatorRewards = new ArrayList<>(CREATOR_REWARDS.entrySet());
        SharedPreferences target = prefs;
        DISK.execute(() -> target.edit()
                .putString(KEY_SOURCES, encode(sourceSnapshot))
                .putString(KEY_CREATORS, encode(creatorSnapshot))
                .putString(KEY_SOURCE_REWARDS, encode(sourceRewards))
                .putString(KEY_CREATOR_REWARDS, encode(creatorRewards))
                .commit());
    }

    private static String encode(ArrayList<Map.Entry<String, Signal>> entries) {
        JSONArray rows = new JSONArray();
        for (Map.Entry<String, Signal> entry : entries) {
            try {
                rows.put(new JSONObject()
                        .put("key", entry.getKey())
                        .put("value", entry.getValue().value)
                        .put("at", entry.getValue().atWall));
            } catch (Exception ignored) {
            }
        }
        return rows.toString();
    }

    static synchronized void resetForTest(Context context) {
        initialize(context);
        if (prefs != null) prefs.edit().clear().commit();
        FEATURES.clear(); SOURCE_SIGNALS.clear(); CREATOR_SIGNALS.clear();
        SOURCE_REWARDS.clear(); CREATOR_REWARDS.clear(); actions.clear();
        activeUrl = ""; playedSince = watchedMs = activeSinceElapsed = 0L;
        hasPlayed = completed = replayed = failed = endorsed = dirty = false;
        mix = ShitTokMixPreferences.DEFAULT;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class Feature {
        final String source;
        final String creator;
        final String contentKey, creatorKey, legacyRewardKey;
        boolean interestChecked, interest;
        long views = Long.MIN_VALUE;

        Feature(String source, String creator, String url) {
            this.source = source; this.creator = creator;
            this.contentKey = ZeroChillSocialRepository.contentKey(url);
            String identity = creator.isEmpty() ? "" : CreatorIdentity.key(creator);
            this.creatorKey = identity.isEmpty() ? "" : ZeroChillSocialRepository.contentKey("creator|" + identity);
            this.legacyRewardKey = creator.isEmpty() ? "" : ZeroChillSocialRepository.contentKey(source + "|" + creator);
        }

        static Feature from(NativeContentItem item) {
            if (item == null) return new Feature("", "", "");
            String source = clean(ShitTokAspectPriority.sourceKey(item)).toLowerCase(Locale.US);
            String creator = clean(ShitTokCreatorMetadata.creatorName(item)).toLowerCase(Locale.US);
            return new Feature(source, creator, item.url);
        }
    }

    private static final class Signal {
        final float value;
        final long atWall;

        Signal(float value, long atWall) {
            this.value = value;
            this.atWall = atWall;
        }
    }
}
