package com.webapp.crazyshit;

import static org.junit.Assert.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public class GalleryPageAccessTest {
    @Test public void foregroundGetsNextTurnAndPreparationContinuesAfterward() throws Exception {
        BunkrGallerySessionStore.PageAccess access = new BunkrGallerySessionStore.PageAccess();
        ExecutorService foreground = Executors.newSingleThreadExecutor();
        CountDownLatch allowForegroundToFinish = new CountDownLatch(1);
        assertTrue(access.tryAcquireBackground());
        boolean backgroundOwnsTurn = true;
        try {
            Future<?> loaded = foreground.submit(() -> {
                access.acquireForeground();
                try {
                    assertTrue(allowForegroundToFinish.await(5, TimeUnit.SECONDS));
                } finally {
                    access.release();
                }
                return null;
            });
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!access.foregroundWaiting() && System.nanoTime() < deadline) Thread.sleep(1);
            assertTrue(access.foregroundWaiting());
            access.release();
            backgroundOwnsTurn = false;
            assertFalse(access.tryAcquireBackground());

            allowForegroundToFinish.countDown();
            loaded.get(5, TimeUnit.SECONDS);
            assertTrue(access.tryAcquireBackground());
            backgroundOwnsTurn = true;
        } finally {
            if (backgroundOwnsTurn) access.release();
            allowForegroundToFinish.countDown();
            foreground.shutdownNow();
        }
    }

    @Test public void scheduledPreparationCanReuseAnOpenEmptyGallery() {
        String id = BunkrGallerySessionStore.createCreator("Open creator", "", "open-session");
        BunkrGallerySessionStore.pin(id);
        try {
            assertEquals(id, BunkrGallerySessionStore.pinLiveCreator("open-session"));
            BunkrGallerySessionStore.unpin(id);
            assertTrue(BunkrGallerySessionStore.isPinned(id));
        } finally {
            BunkrGallerySessionStore.unpin(id);
        }
        assertNull(BunkrGallerySessionStore.pinLiveCreator("open-session"));
    }

    @Test public void separateSessionsCanPageIndependentlyAndPinsAreReferenceCounted() throws Exception {
        String first = BunkrGallerySessionStore.createCreator("A", "", "A");
        String second = BunkrGallerySessionStore.createCreator("B", "", "B");
        BunkrGallerySessionStore.pin(first);
        try {
            BunkrGallerySessionStore.PageAccess firstAccess = BunkrGallerySessionStore.pageAccess(first);
            BunkrGallerySessionStore.PageAccess secondAccess = BunkrGallerySessionStore.pageAccess(second);
            try {
                firstAccess.acquireForeground();
                try {
                    assertTrue(secondAccess.tryAcquireBackground());
                    secondAccess.release();
                    for (int i = 0; i < 12; i++) BunkrGallerySessionStore.create("Other", "");
                    assertNotNull(BunkrGallerySessionStore.snapshot(first));
                } finally {
                    firstAccess.release();
                }
            } finally {
                BunkrGallerySessionStore.unpin(first);
                BunkrGallerySessionStore.unpin(second);
            }
            assertTrue(BunkrGallerySessionStore.isPinned(first));
        } finally {
            BunkrGallerySessionStore.unpin(first);
        }
        assertFalse(BunkrGallerySessionStore.isPinned(first));
    }
}
