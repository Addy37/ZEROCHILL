package com.webapp.crazyshit;

import org.junit.Test;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ZeroChillVideoViewQueueTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 4);

    private static final class Harness {
        long now;
        long nextRun;
        long epoch;
        String owner = "account-a";
        LocalDate day = DAY;
        Runnable task;
        int status = 200;
        boolean offline;
        final List<String> owners = new ArrayList<>();
        final List<List<ZeroChillVideoViewQueue.View>> sent = new ArrayList<>();
        final ZeroChillVideoViewQueue queue = new ZeroChillVideoViewQueue((next, delay) -> {
            task = next;
            nextRun = now + delay;
            return () -> task = null;
        }, () -> now, () -> epoch, () -> day, () -> owner, (account, measuredEpoch, batch) -> {
            owners.add(account);
            sent.add(List.copyOf(batch));
            if (offline) throw new IOException("Offline");
            return status;
        });

        void enqueue(String key) { queue.enqueue(new ZeroChillVideoViewQueue.View(key, day), epoch); }

        void runNext() {
            assertTrue("Expected a scheduled batch", task != null);
            now = nextRun;
            Runnable scheduled = task;
            task = null;
            scheduled.run();
        }
    }

    @Test public void batchesAreBoundedAndSuppressLocalDuplicates() {
        Harness h = new Harness();
        for (int i = 0; i < 500; i++) {
            h.enqueue("key-" + i);
            h.enqueue("key-" + i);
        }
        while (h.task != null) h.runNext();
        assertEquals(6, h.sent.size());
        for (var batch : h.sent) assertEquals(20, batch.size());
        h.enqueue("key-0");
        assertEquals(null, h.task);
        h.day = DAY.plusDays(1);
        h.enqueue("key-0");
        h.runNext();
        assertEquals(DAY.plusDays(1), h.sent.get(6).get(0).day());
    }

    @Test public void offlineAndRateLimitedRetriesPreserveOriginalDayAndBatch() {
        Harness h = new Harness();
        h.offline = true;
        h.enqueue("key");
        h.runNext();
        assertEquals(30_000L, h.now);
        h.enqueue("key"); // Deduplicate against the in-flight retry.
        h.offline = false;
        h.status = 429;
        h.day = DAY.plusDays(1);
        h.runNext();
        assertEquals(60_000L, h.now);
        h.status = 200;
        h.runNext();
        assertEquals(180_000L, h.now);
        assertEquals(3, h.sent.size());
        assertEquals(h.sent.get(0), h.sent.get(1));
        assertEquals(h.sent.get(0), h.sent.get(2));
        assertEquals(DAY, h.sent.get(2).get(0).day());
    }

    @Test public void expiredOfflineEventsAreDroppedWithoutSending() {
        Harness h = new Harness();
        h.offline = true;
        h.enqueue("key");
        h.runNext();
        h.day = DAY.plusDays(2);
        h.runNext();
        assertEquals(1, h.sent.size());
        assertEquals(null, h.task);
    }

    @Test public void oldPlaybackAndRetriesCannotTransferAcrossAccounts() {
        Harness h = new Harness();
        h.offline = true;
        h.enqueue("a");
        h.runNext();
        h.enqueue("a-pending");
        h.owner = "account-b";
        h.epoch++;
        h.queue.enqueue(new ZeroChillVideoViewQueue.View("a-stale-callback", DAY), 0);
        h.enqueue("b");
        h.offline = false;
        h.runNext();
        assertEquals(List.of("account-a", "account-b"), h.owners);
        assertEquals(List.of(new ZeroChillVideoViewQueue.View("b", DAY)), h.sent.get(1));
        assertEquals(null, h.task);
    }

    @Test public void guestsAndPermanentErrorsProduceNoRetry() {
        Harness h = new Harness();
        h.owner = "";
        h.enqueue("guest");
        assertEquals(null, h.task);
        h.owner = "account-a";
        h.epoch++;
        h.status = 400;
        h.enqueue("invalid");
        h.runNext();
        assertEquals(null, h.task);
        assertEquals(1, h.sent.size());
    }
}
