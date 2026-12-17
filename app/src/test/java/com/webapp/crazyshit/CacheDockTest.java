package com.webapp.crazyshit;

import java.util.List;
import java.util.UUID;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class CacheDockTest {
    @Test public void onlyIndividualManualWorkCanBecomeAnIndividualDockItem() throws Exception {
        JSONObject automatic = task("auto", "Preparing thumbnails").put("automation", "auto_favorites");
        JSONObject finished = task("done", "Ready");
        JSONObject batchEntry = task("batch-entry", "Fetching").put("batchId", "batch");
        assertNull(CacheDock.manual(null, List.of(automatic, finished, batchEntry), false));

        JSONObject manual = task("manual", "Preparing thumbnails").put("ready", 1).put("total", 4);
        CacheDock.Manual shown = CacheDock.manual(null, List.of(manual, automatic, finished), false);
        assertEquals("manual", shown.token());
        assertEquals(25, shown.percent());
        assertFalse(shown.paused());
    }

    @Test public void waitingAndStoppingDoNotInventAPercentage() throws Exception {
        JSONObject waiting = task("manual", "Waiting").put("detail", "Waiting for Wi-Fi")
                .put("ready", 1).put("total", 2);
        CacheDock.Manual shown = CacheDock.manual(null, List.of(waiting), false);
        assertEquals("Smart Cache · Waiting for Wi-Fi", shown.label());
        assertEquals(-1, shown.percent());

        CacheDock.Manual paused = CacheDock.manual(null, List.of(waiting), true);
        assertTrue(paused.paused());
        CacheDock.Manual stopping = CacheDock.manual(null, List.of(waiting.put("status", "Cancelling")), true);
        assertTrue(stopping.stopping());
        assertEquals("Smart Cache · Stopping", stopping.label());
    }

    @Test public void explicitBatchUsesLedgerProgressAndClearsWhenStopped() throws Exception {
        JSONObject batchEntry = task("batch-entry", "Fetching").put("batchId", "batch");
        SmartCacheBatch.Snapshot active = new SmartCacheBatch.Snapshot("batch", SmartCacheBatch.Mode.VERIFY,
                4, 2, 0, 0, 1, 0, 0, 1, 2, false);
        CacheDock.Manual shown = CacheDock.manual(active, List.of(batchEntry), false);
        assertEquals("batch", shown.token());
        assertEquals("", shown.key());
        assertEquals(25, shown.percent());

        SmartCacheBatch.Snapshot stopped = new SmartCacheBatch.Snapshot("batch", SmartCacheBatch.Mode.VERIFY,
                4, 2, 0, 0, 1, 0, 2, 1, 0, true);
        assertNull(CacheDock.manual(stopped, List.of(batchEntry), false));
    }

    @Test public void eachManualTokenOnlyExpandsOnceAcrossHosts() {
        String token = UUID.randomUUID().toString();
        assertFalse(CacheDock.firstPresentation(""));
        assertTrue(CacheDock.firstPresentation(token));
        assertFalse(CacheDock.firstPresentation(token));
        assertTrue(CacheDock.firstPresentation(UUID.randomUUID().toString()));
    }

    private static JSONObject task(String token, String status) throws Exception {
        return new JSONObject().put("token", token).put("key", token + "-key").put("status", status);
    }
}
