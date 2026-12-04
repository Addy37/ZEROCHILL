package com.webapp.crazyshit;

import android.content.Context;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Process-local, account-scoped upload queue. Only its serial worker accesses the queue. */
final class ZeroChillVideoViewQueue {
    static final int BATCH_LIMIT = 20;
    static final int PENDING_LIMIT = 120;
    static final long FLUSH_DELAY_MS = 30_000L;
    private static final int MAX_RECENT = 240;
    private static final long[] RETRY_MS = {30_000L, 120_000L, 300_000L};
    private static final long MISSING_RPC_COOLDOWN_MS = 15 * 60_000L;
    private static final ScheduledThreadPoolExecutor WORKER = new ScheduledThreadPoolExecutor(1);
    private static volatile ZeroChillVideoViewQueue instance;

    static {
        WORKER.setRemoveOnCancelPolicy(true);
    }

    static final class View {
        private final String key;
        private final LocalDate day;

        View(String key, LocalDate day) {
            this.key = key;
            this.day = day;
        }

        String key() { return key; }
        LocalDate day() { return day; }

        @Override public boolean equals(Object other) {
            return other instanceof View && key.equals(((View) other).key) && day.equals(((View) other).day);
        }

        @Override public int hashCode() { return 31 * key.hashCode() + day.hashCode(); }
    }

    interface Scheduler { Runnable schedule(Runnable task, long delayMs); }
    interface Submitter { int submit(String owner, long epoch, List<View> views) throws Exception; }

    private final Scheduler scheduler;
    private final LongSupplier now;
    private final LongSupplier sessionEpoch;
    private final Supplier<LocalDate> today;
    private final Supplier<String> currentOwner;
    private final Submitter submitter;
    private final LinkedHashSet<View> pending = new LinkedHashSet<>();
    private final LinkedHashSet<View> recent = new LinkedHashSet<>();
    private List<View> batch = Collections.emptyList();
    private Runnable cancelScheduled;
    private long epoch = -1L;
    private long resumeAfter;
    private long missingRpcAfter;
    private int retries;
    private String owner = "";

    ZeroChillVideoViewQueue(Scheduler scheduler, LongSupplier now, LongSupplier sessionEpoch,
            Supplier<LocalDate> today, Supplier<String> currentOwner, Submitter submitter) {
        this.scheduler = scheduler;
        this.now = now;
        this.sessionEpoch = sessionEpoch;
        this.today = today;
        this.currentOwner = currentOwner;
        this.submitter = submitter;
    }

    static void record(Context context, String key, LocalDate day, long epoch) {
        Context app = context.getApplicationContext();
        WORKER.execute(() -> {
            if (instance == null) instance = new ZeroChillVideoViewQueue((task, delay) -> {
                var future = WORKER.schedule(task, delay, TimeUnit.MILLISECONDS);
                return () -> future.cancel(false);
            }, SystemClock::elapsedRealtime, ZeroChillSessionStore::videoViewEpoch,
                    () -> LocalDate.now(ZoneOffset.UTC), () -> ZeroChillSessionStore.currentUserId(app),
                    (owner, measuredEpoch, views) -> {
                        JSONArray payload = new JSONArray();
                        for (View view : views) {
                            payload.put(new JSONObject().put("content_key", view.key())
                                    .put("view_day", view.day().toString()));
                        }
                        return ZeroChillSocialRepository.submitVideoViews(app, owner, measuredEpoch, payload);
                    });
            instance.enqueue(new View(key, day), epoch);
        });
    }

    static void sessionChanged() {
        if (instance != null) WORKER.execute(() -> instance.syncSession());
    }

    void enqueue(View view, long measuredEpoch) {
        syncSession();
        if (measuredEpoch != epoch || owner.isEmpty() || !eligible(view)
                || recent.contains(view) || batch.contains(view)) return;
        if (pending.size() >= PENDING_LIMIT || !pending.add(view)) return;
        if (pending.size() == BATCH_LIMIT && batch.isEmpty()) schedule(0L);
        else if (cancelScheduled == null) schedule(FLUSH_DELAY_MS);
    }

    private boolean eligible(View view) {
        LocalDate day = today.get();
        return !view.day().isBefore(day.minusDays(1)) && !view.day().isAfter(day);
    }

    private void syncSession() {
        long nextEpoch = sessionEpoch.getAsLong();
        if (nextEpoch == epoch) return;
        if (cancelScheduled != null) cancelScheduled.run();
        cancelScheduled = null;
        pending.clear();
        recent.clear();
        batch = Collections.emptyList();
        retries = 0;
        resumeAfter = 0L;
        owner = currentOwner.get();
        epoch = nextEpoch;
    }

    private void schedule(long delay) {
        if (cancelScheduled != null) cancelScheduled.run();
        long cooldown = Math.max(resumeAfter, missingRpcAfter) - now.getAsLong();
        cancelScheduled = scheduler.schedule(this::flush, Math.max(delay, cooldown));
    }

    private void flush() {
        cancelScheduled = null;
        syncSession();
        if (owner.isEmpty()) return;
        if (batch.isEmpty()) {
            pending.removeIf(view -> !eligible(view));
            ArrayList<View> next = new ArrayList<>(BATCH_LIMIT);
            var iterator = pending.iterator();
            while (iterator.hasNext() && next.size() < BATCH_LIMIT) {
                next.add(iterator.next());
                iterator.remove();
            }
            batch = next;
        } else {
            batch.removeIf(view -> !eligible(view));
        }
        if (!batch.isEmpty()) submit();
        if (cancelScheduled == null && !pending.isEmpty()) {
            schedule(pending.size() >= BATCH_LIMIT ? 0L : FLUSH_DELAY_MS);
        }
    }

    private void submit() {
        int status;
        try {
            status = submitter.submit(owner, epoch, batch);
        } catch (ZeroChillAccountRepository.SessionRefreshException error) {
            status = error.status == 404 ? 400 : error.status;
        } catch (IOException network) {
            status = 503;
        } catch (Exception invalid) {
            status = 400;
        }
        if (epoch != sessionEpoch.getAsLong()) {
            syncSession();
            return;
        }
        if (status == 404) {
            // The app can be installed before its additive migration.
            missingRpcAfter = now.getAsLong() + MISSING_RPC_COOLDOWN_MS;
            if (++retries <= RETRY_MS.length) {
                schedule(MISSING_RPC_COOLDOWN_MS);
                return;
            }
        } else if (status == 429 || status >= 500) {
            if (retries < RETRY_MS.length) {
                schedule(RETRY_MS[retries++]);
                return;
            }
            resumeAfter = now.getAsLong() + RETRY_MS[RETRY_MS.length - 1];
        } else if (status >= 200 && status < 300) {
            recent.addAll(batch);
            recent.removeIf(view -> !eligible(view));
            while (recent.size() > MAX_RECENT) recent.remove(recent.iterator().next());
        }
        batch = Collections.emptyList();
        retries = 0;
    }
}
