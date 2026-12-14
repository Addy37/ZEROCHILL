package com.webapp.crazyshit;

import android.app.DownloadManager;
import org.junit.Test;
import static org.junit.Assert.*;

public class DownloadIndicatorStateTest {
    @Test public void successfulPublicationAloneReaches100() {
        assertEquals(64, DownloadIndicatorState.percent(DownloadManager.STATUS_RUNNING, 64, 100));
        assertEquals(99, DownloadIndicatorState.percent(DownloadManager.STATUS_RUNNING, 100, 100));
        assertEquals(99, DownloadIndicatorState.percent(DownloadManager.STATUS_RUNNING, 120, 100));
        assertEquals(100, DownloadIndicatorState.percent(DownloadManager.STATUS_SUCCESSFUL, 0, -1));
        assertEquals(-1, DownloadIndicatorState.percent(DownloadManager.STATUS_RUNNING, 10, -1));
        assertEquals(0, DownloadIndicatorState.percent(DownloadManager.STATUS_RUNNING, -1, 100));
    }

    @Test public void realTransferStatesControlProgressAndLabels() {
        assertTrue(DownloadIndicatorState.active(-1, DownloadManager.STATUS_PENDING));
        assertTrue(DownloadIndicatorState.active(-1, DownloadManager.STATUS_RUNNING));
        assertFalse(DownloadIndicatorState.active(-1, DownloadManager.STATUS_PAUSED));
        assertTrue(DownloadIndicatorState.active(1, DownloadManager.STATUS_PAUSED));
        assertFalse(DownloadIndicatorState.active(1, DownloadManager.STATUS_SUCCESSFUL));
        assertFalse(DownloadIndicatorState.active(1, DownloadManager.STATUS_FAILED));
        assertEquals("Saving video…", DownloadIndicatorState.label(-1, DownloadManager.STATUS_RUNNING, 100, 100, 1));
        assertEquals("Downloading…", DownloadIndicatorState.label(-1, DownloadManager.STATUS_RUNNING, 10, -1, 1));
        assertEquals("64%  Downloading… (2)", DownloadIndicatorState.label(-1, DownloadManager.STATUS_RUNNING, 64, 100, 2));
    }

    @Test public void aRetryInvalidatesAnOlderCancelOrCompletion() {
        long id = -401;
        DownloadIndicatorState.accepted(id);
        long first = DownloadIndicatorState.snapshot().get(id);
        DownloadIndicatorState.accepted(id);
        long second = DownloadIndicatorState.snapshot().get(id);
        try {
            assertNotEquals(first, second);
            assertFalse(DownloadIndicatorState.current(id, first));
            assertFalse(DownloadIndicatorState.finish(id, first));
            assertTrue(DownloadIndicatorState.current(id, second));
            assertTrue(DownloadIndicatorState.finish(id, second));
            assertFalse(DownloadIndicatorState.finish(id, second));
        } finally { DownloadIndicatorState.finish(id, second); }
    }

    @Test public void finishingOneDownloadDoesNotRemoveAnother() {
        long a = -402, b = -403;
        DownloadIndicatorState.accepted(a);
        DownloadIndicatorState.accepted(b);
        long ta = DownloadIndicatorState.snapshot().get(a);
        long tb = DownloadIndicatorState.snapshot().get(b);
        try {
            assertTrue(DownloadIndicatorState.finish(a, ta));
            assertTrue(DownloadIndicatorState.current(b, tb));
            DownloadIndicatorState.restore(b);
            assertTrue(DownloadIndicatorState.current(b, tb));
        } finally {
            DownloadIndicatorState.finish(a, ta);
            DownloadIndicatorState.finish(b, tb);
        }
    }
}
