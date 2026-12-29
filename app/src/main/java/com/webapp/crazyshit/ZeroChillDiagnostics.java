package com.webapp.crazyshit;

import android.content.Context;
import android.os.Build;
import android.util.AtomicFile;
import androidx.media3.common.PlaybackException;
import androidx.media3.datasource.HttpDataSource;
import com.webapp.crazyshit.SmartCacheDiagnostics.Failure;
import com.webapp.crazyshit.SmartCacheDiagnostics.Provider;
import java.io.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/** Local only. Neither callers nor restored files can inject arbitrary text into a report. */
final class ZeroChillDiagnostics {
    enum Area {
        PROVIDER("Providers"), PLAYBACK("Playback"), CACHE("Smart Cache"), DOWNLOAD("Downloads"),
        NAVIGATION("Navigation"), PERFORMANCE("Performance"), CRASH("Crashes"),
        BACKEND("Backend"), DOCK("Live Dock"), SEARCH("Spotlight"), ONLYFAP("OnlyFap"),
        SHITTOK("ShitTok"), SHOWS("Shows"), STORAGE("Storage"), LIBRARY("Library"),
        LIFECYCLE("App lifecycle"), CONFIG("Remote configuration");
        final String label;
        Area(String label) { this.label = label; }
    }
    enum Event {
        REQUEST_FAILED, PLAYER_ERROR, PREPARATION, TRANSFER_FAILED, RESOLVE_FAILED,
        HANDOFF_REJECTED, SESSION_MISMATCH, MISSING_SELECTION, BLOCKED, SLOW_OPERATION,
        FRAME_STALL, NULL_POINTER, ILLEGAL_STATE, OUT_OF_MEMORY, UNCAUGHT, NOTICE_SUPPRESSED,
        STALE_ACTION, TRANSFER_YIELDED,
        SEARCH_STARTED, LOCAL_RESULTS, LIVE_RESULTS, VISIBLE_RESULTS, SOURCES_COMPLETE, CREATOR_SELECTED,
        IDENTITY_ALIASES, IDENTITY_SEEDS, NUMBERED_HANDLE, QUERY_MATCHES_TITLE, BUNKR_SEARCH_PAGE,
        ALBUMS_RETURNED, ALBUMS_ACCEPTED, ALBUMS_REJECTED, ALBUMS_DUPLICATE, GALLERY_BATCH,
        GALLERY_END, GALLERY_INCOMPLETE, SESSION_REUSED, SESSION_REMAP, GALLERY_VISIBLE, GALLERY_ANCHOR_RESTORED,
        SHELF_RESULTS, SHELF_HIDDEN, ARTWORK_READY, MODE_CHANGED, FEED_RESULTS, JOB_STATE,
        JOB_ITEMS, JOB_PREVIEWS, JOB_TOTAL, DOWNLOAD_QUEUED, DOWNLOAD_STATE, DOWNLOAD_RECORD_REMOVED, STORAGE_BLOCK,
        LIBRARY_REFRESH, HTTP_RESULT, APP_CREATED, APP_RESUMED, APP_PAUSED, CONFIG_VERSION,
        CONFIG_ORIGIN, CONFIG_FAILED, PLAYBACK_STATE, AUTH_STATE, ARTWORK_OMITTED,
        SEARCH_CACHE_HIT, SEARCH_FAILURE, SOURCE_ELAPSED, GALLERY_FIRST_FRAME_MS, SCRUB_RELEASE,
        CREATOR_SWIPE_RELEASE, FOLLOWING_MOVES, DOCK_CYCLED, DOCK_CONTROLS,
        PROFILE_PREVIEW_REPAIR, GALLERY_PLAYER_BOUND, PROFILE_CREATOR_COVER,
        ALBUM_BOOKMARK, ALBUM_MATCHES, ALBUM_FILTER_RESULTS, ALBUM_MATCH_OPEN,
        COLLECTION_ARTWORK_MISSING, COLLECTION_ARTWORK_FAILED, COLLECTION_ARTWORK_REPAIR,
        COLLECTION_ORIGIN_ATTEMPT, COLLECTION_ORIGIN_RECOVERED, COLLECTION_ORIGIN_UNRESOLVED,
        COLLECTION_ORIGIN_AMBIGUOUS, COLLECTION_ORIGIN_CACHE_HIT, COLLECTION_ORIGIN_PROVIDER_FAILURE,
        COLLECTION_ORIGIN_DURATION_MS, COLLECTION_ORIGIN_NAVIGATION_FAILURE,
        COLLECTION_ORIGIN_CREATOR, COLLECTION_ORIGIN_ALBUM, COLLECTION_ORIGIN_LOCAL_FAILURE,
        COLLECTION_ORIGIN_LIBRARY_MATCH, COLLECTION_ORIGIN_GALLERY_MATCH, COLLECTION_ORIGIN_DEFERRED,
        NOTIFICATION_FOREGROUND, NOTIFICATION_SUMMARY, NOTIFICATION_SUPPRESSED,
        NOTIFICATION_TERMINAL, NOTIFICATION_REMOVED, JOB_STARTED, JOB_RELEASED, JOB_RESCAN_PAGE,
        BUNKR_TLS_REFRESH, BUNKR_TLS_ALTERNATE, PUSH_UNAVAILABLE, SCREEN_AWAKE, QUALITY_LIMIT,
        SHITTOK_HISTORY_DEFERRED, SHITTOK_CREATOR_FILTER, SHITTOK_FEEDBACK, SHITTOK_MIX_UPDATED,
        WINDOW_LAYER_DEFERRED;

        boolean checkpoint() { return ordinal() >= SEARCH_STARTED.ordinal(); }
    }

    static final int LIMIT = 64; // per subsystem, not global
    static final int TOTAL_LIMIT = LIMIT * Area.values().length;
    private static final String SETTINGS = "zerochill_diagnostics_settings";
    private static final String DETAILED = "detailed";
    private static volatile boolean detailed;
    private static final String HEADER = "\n\n[ZEROCHILL Diagnostics v1]\n[App]\n";
    private static final ScheduledExecutorService IO = Executors.newSingleThreadScheduledExecutor();
    private static final History HISTORY = new History();
    private static volatile File file;
    private static ScheduledFuture<?> pending;
    private static long generation;
    private static int navigations;
    private ZeroChillDiagnostics() {}

    record Entry(long time, Area area, Event event, Provider provider, SmartCacheDiagnostics.Stage stage,
                 SmartCacheDiagnostics.Reason reason, int http, int value, int count) {
        String line() {
            StringBuilder line = new StringBuilder(Instant.ofEpochMilli(time).toString())
                    .append(' ').append(event);
            if (provider != Provider.UNKNOWN) line.append(' ').append(provider);
            if (stage != null) line.append(' ').append(stage);
            if (reason != null) line.append(' ').append(reason);
            if (http >= 100 && http <= 599) line.append(" HTTP ").append(http);
            if (event == Event.GALLERY_FIRST_FRAME_MS || event == Event.COLLECTION_ORIGIN_DURATION_MS)
                line.append(" ms=").append(value);
            else if (event.checkpoint()) line.append(" value=").append(value);
            else if (value != 0) line.append(area == Area.PERFORMANCE ? " ms=" :
                    area == Area.CACHE ? " retries=" : " code=").append(value);
            if (count > 1) line.append(" x").append(count);
            return line.toString();
        }
    }

    static final class History {
        final ArrayDeque<Entry> events = new ArrayDeque<>();
        void add(Entry next) {
            for (Iterator<Entry> it = events.iterator(); it.hasNext();) {
                Entry old = it.next();
                if (next.time - old.time > 60000) break;
                if (next.area == old.area && next.event == old.event && next.provider == old.provider
                        && next.stage == old.stage && next.reason == old.reason && next.http == old.http
                        && (next.value == old.value || next.area == Area.PERFORMANCE)) {
                    it.remove();
                    next = new Entry(next.time, next.area, next.event, next.provider, next.stage,
                            next.reason, next.http, next.value, Math.min(999999, old.count + next.count));
                    break;
                }
            }
            events.addFirst(next);
            int count = 0;
            for (Iterator<Entry> it = events.iterator(); it.hasNext();) {
                if (it.next().area == next.area && ++count > LIMIT) { it.remove(); break; }
            }
            if (events.size() > TOTAL_LIMIT) events.removeLast();
        }

        void appendOlder(Entry entry) {
            int count = 0;
            for (Entry old : events) if (old.area == entry.area && ++count >= LIMIT) return;
            if (events.size() < TOTAL_LIMIT) events.addLast(entry);
        }

        void write(DataOutputStream out) throws IOException {
            out.writeInt(1);
            out.writeInt(events.size());
            for (Entry e : events) {
                out.writeLong(e.time);
                out.writeUTF(e.area.name());
                out.writeUTF(e.event.name());
                out.writeUTF(e.provider.name());
                out.writeUTF(e.stage == null ? "" : e.stage.name());
                out.writeUTF(e.reason == null ? "" : e.reason.name());
                out.writeInt(e.http);
                out.writeInt(e.value);
                out.writeInt(e.count);
            }
            out.flush();
        }

        static History read(DataInputStream in) throws IOException {
            History history = new History();
            if (in.readInt() != 1) return history;
            int size = in.readInt();
            for (int i = 0; i < Math.min(TOTAL_LIMIT, size); i++) {
                long time = in.readLong();
                Area area = Area.valueOf(in.readUTF());
                Event event = Event.valueOf(in.readUTF());
                Provider provider = Provider.valueOf(in.readUTF());
                String stage = in.readUTF(), reason = in.readUTF();
                history.appendOlder(new Entry(time, area, event, provider,
                        stage.isEmpty() ? null : SmartCacheDiagnostics.Stage.valueOf(stage),
                        reason.isEmpty() ? null : SmartCacheDiagnostics.Reason.valueOf(reason),
                        in.readInt(), in.readInt(), in.readInt()));
            }
            return history;
        }
    }

    static synchronized void initialize(Context context) {
        if (file != null) return;
        file = new File(context.getNoBackupFilesDir(), "diagnostics-v1.bin");
        detailed = context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getBoolean(DETAILED, false);
        long start = generation;
        IO.execute(() -> {
            History prior = new History();
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(new AtomicFile(file).openRead()))) {
                prior = History.read(input);
            } catch (IOException | IllegalArgumentException ignored) { }
            File marker = crashMarker();
            boolean crashed = false;
            try (DataInputStream input = new DataInputStream(new FileInputStream(marker))) {
                prior.add(new Entry(input.readLong(), Area.CRASH, Event.valueOf(input.readUTF()),
                        Provider.UNKNOWN, null, null, 0, 0, 1));
                crashed = true;
            } catch (IOException | IllegalArgumentException ignored) { }
            synchronized (ZeroChillDiagnostics.class) {
                if (start != generation) return;
                for (Entry entry : prior.events) {
                    HISTORY.appendOlder(entry);
                }
                if (!crashed) return;
            }
            if (saveSnapshot()) marker.delete();

        });
    }

    private static File crashMarker() { return new File(file.getParentFile(), "diagnostics-crash.bin"); }

    // The fatal handler cannot depend on executor progress or an application lock.
    static void crash(Throwable error) {
        if (file == null) return;
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(crashMarker()))) {
            out.writeLong(System.currentTimeMillis());
            out.writeUTF((error instanceof OutOfMemoryError ? Event.OUT_OF_MEMORY :
                    error instanceof NullPointerException ? Event.NULL_POINTER :
                    error instanceof IllegalStateException ? Event.ILLEGAL_STATE : Event.UNCAUGHT).name());
        } catch (Throwable ignored) { }
    }

    private static boolean saveSnapshot() {
        History snapshot = new History();
        synchronized (ZeroChillDiagnostics.class) {
            snapshot.events.addAll(HISTORY.events);
            pending = null;
        }
        AtomicFile target = new AtomicFile(file);
        FileOutputStream stream = null;
        try {
            stream = target.startWrite();
            snapshot.write(new DataOutputStream(new BufferedOutputStream(stream)));
            target.finishWrite(stream);
            return true;
        } catch (IOException failure) {
            if (stream != null) target.failWrite(stream);
            return false;
        }
    }

    static synchronized void background() {
        if (pending != null && pending.cancel(false))
            pending = IO.schedule(ZeroChillDiagnostics::saveSnapshot, 0, TimeUnit.SECONDS);
    }

    static synchronized void clear() {
        if (pending != null) pending.cancel(false);
        pending = null;
        generation++;
        HISTORY.events.clear();
        navigations = 0;
        if (file != null) IO.execute(() -> {
            new AtomicFile(file).delete();
            crashMarker().delete();
        });
    }

    private static synchronized void add(Area area, Event event, Provider provider, Failure failure, int http, int value) {
        if (file == null) return;
        HISTORY.add(new Entry(System.currentTimeMillis(), area, event, provider,
                failure != null ? failure.stage() : null,
                failure == null ? null : failure.reason(), http, value, 1));
        if (pending != null) return;
        pending = IO.schedule(ZeroChillDiagnostics::saveSnapshot, 5, TimeUnit.SECONDS);
    }

    static void event(Area area, Event event) { add(area, event, Provider.UNKNOWN, null, 0, 0); }

    static boolean detailed() { return detailed; }
    static void setDetailed(Context context, boolean enabled) {
        detailed = enabled;
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putBoolean(DETAILED, enabled).apply();
    }
    static void metric(Area area, Event event, int value) {
        metric(area, event, Provider.UNKNOWN, value);
    }
    static void metric(Area area, Event event, Provider provider, int value) {
        add(area, event, provider, null, 0, value);
    }
    static void trace(Area area, Event event, Provider provider, int value) {
        if (detailed) metric(area, event, provider, value);
    }
    static void failure(Area area, Provider provider, SmartCacheDiagnostics.Stage stage, Throwable error) {
        if (file == null) return;
        Failure failure = SmartCacheDiagnostics.classify(provider, stage, error);
        add(area, Event.REQUEST_FAILED, failure.provider(), failure, failure.http(), 0);
    }
    static synchronized void navigation() { navigations++; }
    static void slow(Event event, long millis) {
        if (millis >= 700) add(Area.PERFORMANCE, event, Provider.UNKNOWN, null, 0, (int)Math.min(millis, 3600000));
    }
    static void backend(int status) {
        if (status == 0 || status >= 400) add(Area.BACKEND, Event.REQUEST_FAILED, Provider.UNKNOWN, null, status, 0);
        else trace(Area.BACKEND, Event.HTTP_RESULT, Provider.UNKNOWN, status);
    }
    static void provider(String url, Throwable error) {
        if (file == null) return;
        Failure failure = SmartCacheDiagnostics.classify(SmartCacheDiagnostics.provider(url),
                SmartCacheDiagnostics.Stage.PAGE, error);
        add(Area.PROVIDER, Event.REQUEST_FAILED, failure.provider(), failure, failure.http(), 0);
    }
    static void playback(PlaybackException error) {
        int status = 0;
        Throwable cause = error;
        for (int n = 0; n < 8 && cause != null; n++, cause = cause.getCause())
            if (cause instanceof HttpDataSource.InvalidResponseCodeException http) status = http.responseCode;
        add(Area.PLAYBACK, Event.PLAYER_ERROR, Provider.UNKNOWN, null, status, error == null ? 0 : error.errorCode);
    }
    static void cache(Failure failure, int retries) {
        if (failure != null) add(Area.CACHE, Event.PREPARATION, failure.provider(), failure, failure.http(), retries);
    }
    static void download(int status) { add(Area.DOWNLOAD, Event.TRANSFER_FAILED, Provider.UNKNOWN, null, status, 0); }

    static synchronized String attachment(Context context, int budget) {
        return render(HISTORY, navigations, Math.min(2000, budget), true);
    }
    static synchronized String report() {
        Runtime runtime = Runtime.getRuntime();
        return render(HISTORY, navigations, 131072, false)
                + "\n[Process snapshot]\nJava heap used MiB: " + (runtime.totalMemory() - runtime.freeMemory()) / 1048576L
                + "\nJava heap limit MiB: " + runtime.maxMemory() / 1048576L
                + "\nProcess CPU time ms: " + android.os.Process.getElapsedCpuTime();
    }
    static synchronized String report(Area area) {
        History selected = new History();
        for (Entry entry : HISTORY.events) if (entry.area == area) selected.events.addLast(entry);
        String result = render(selected, area == Area.NAVIGATION ? navigations : 0, 16384, false);
        return selected.events.isEmpty() && (area != Area.NAVIGATION || navigations == 0)
                ? result + "\n[" + area.label + "]\nNo events recorded." : result;
    }

    static String render(History history, int transitions, int budget, boolean attachment) {
        String head = (attachment ? HEADER : "ZEROCHILL Diagnostics v1\n[App]\n")
                + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ") · Android API " + Build.VERSION.SDK_INT;
        if (!attachment) head += "\nPackage: " + BuildConfig.APPLICATION_ID
                + " · Debug: " + BuildConfig.DEBUG + "\nSource: " + BuildConfig.SOURCE_REVISION
                + "\nDetailed capture: " + detailed;
        if (head.length() > budget) return "";
        StringBuilder result = new StringBuilder(head);
        String nav = "\nTab transitions this session: " + transitions;
        Map<Area, StringBuilder> sections = new LinkedHashMap<>();
        int remaining = budget - head.length();
        for (Entry entry : history.events) {
            if (attachment && entry.event.checkpoint()) continue;
            String line = "\n" + entry.line();
            String heading = sections.containsKey(entry.area) ? "" : "\n[" + entry.area.label + "]";
            if (heading.length() + line.length() > remaining) continue;
            sections.computeIfAbsent(entry.area, ignored -> new StringBuilder(heading)).append(line);
            remaining -= heading.length() + line.length();
        }
        if (transitions > 0 && nav.length() + 13 <= remaining)
            sections.computeIfAbsent(Area.NAVIGATION, ignored -> new StringBuilder("\n[Navigation]")).append(nav);
        for (StringBuilder section : sections.values()) result.append(section);
        return result.toString();
    }
}
