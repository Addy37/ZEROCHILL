package com.webapp.crazyshit;

import android.app.Application;
import com.webapp.crazyshit.ZeroChillDiagnostics.*;
import com.webapp.crazyshit.SmartCacheDiagnostics.Provider;
import java.io.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class ZeroChillDiagnosticsTest {
    private Entry entry(int index) {
        return new Entry(1700000000000L + index, Area.PLAYBACK, Event.PLAYER_ERROR,
                Provider.UNKNOWN, null, null, 403, index, 1);
    }

    @Test public void historyIsBoundedCoalescedAndSurvivesSerialization() throws Exception {
        History history = new History();
        for (int i = 0; i < 100; i++) history.add(entry(i));
        history.add(entry(99));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        history.write(new DataOutputStream(bytes));
        History restored = History.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(64, restored.events.size());
        assertEquals(2, restored.events.getFirst().count());
        assertEquals(36, restored.events.getLast().value());
        assertTrue(restored.events.getFirst().line().contains("HTTP 403"));
    }

    @Test public void noisySubsystemCannotEvictAnotherSubsystemAndZeroCountsAreVisible() throws Exception {
        History history = new History();
        history.add(new Entry(1700000000000L, Area.ONLYFAP, Event.ALBUMS_ACCEPTED,
                Provider.BUNKR, null, null, 0, 0, 1));
        for (int i = 0; i < 200; i++) history.add(entry(i));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        history.write(new DataOutputStream(bytes));
        History restored = History.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(65, restored.events.size());
        assertEquals(Area.ONLYFAP, restored.events.getLast().area());
        String report = ZeroChillDiagnostics.render(restored, 0, 32768, false);
        assertTrue(report.contains("ALBUMS_ACCEPTED BUNKR value=0"));
        assertTrue(report.contains("[Playback]"));
        assertFalse(ZeroChillDiagnostics.render(restored, 0, 2000, true).contains("ALBUMS_ACCEPTED"));
    }

    @Test public void albumEventsContainProviderAndCountsOnly() {
        History history = new History();
        for (Event event : new Event[]{ Event.ALBUM_BOOKMARK, Event.ALBUM_MATCHES,
                Event.ALBUM_MATCH_OPEN, Event.ALBUM_FILTER_RESULTS }) {
            history.add(new Entry(1700000000000L, Area.LIBRARY, event,
                    Provider.BUNKR, null, null, 0, 2, 1));
            assertTrue(history.events.getFirst().line().endsWith(event.name() + " BUNKR value=2"));
        }
        assertEquals(4, history.events.size());
    }

    @Test public void collectionRecoveryDistinguishesMissingArtworkFromFailedLoadsWithoutUrls() {
        History history = new History();
        for (Event event : new Event[]{Event.COLLECTION_ARTWORK_MISSING, Event.COLLECTION_ARTWORK_FAILED,
                Event.COLLECTION_ARTWORK_REPAIR}) {
            history.add(new Entry(1700000000000L, Area.LIBRARY, event,
                    Provider.BUNKR, null, null, 0, 1, 1));
            assertTrue(history.events.getFirst().line().endsWith(event.name() + " BUNKR value=1"));
        }
        assertEquals(3, history.events.size());
        assertFalse(ZeroChillDiagnostics.render(history, 0, 32768, true).contains("COLLECTION_ARTWORK"));
    }

    @Test public void everySubsystemHasItsOwnBoundedHistory() throws Exception {
        History history = new History();
        for (Area area : Area.values()) {
            for (int i = 0; i < 100; i++)
                history.add(new Entry(1700000000000L + i, area, Event.GALLERY_BATCH,
                        Provider.UNKNOWN, null, null, 0, i, 1));
        }
        // Performance coalesces changing values for the same event by design.
        assertTrue(history.events.size() <= ZeroChillDiagnostics.TOTAL_LIMIT);
        for (Area area : Area.values()) {
            long count = history.events.stream().filter(e -> e.area() == area).count();
            assertTrue(count > 0 && count <= ZeroChillDiagnostics.LIMIT);
        }
    }

    @Test public void profilePreviewAndPlayerBindingAreLocalOptInCheckpoints() {
        Application app = org.robolectric.RuntimeEnvironment.getApplication();
        ZeroChillDiagnostics.initialize(app);
        ZeroChillDiagnostics.setDetailed(app, false);
        ZeroChillDiagnostics.trace(Area.PLAYBACK, Event.GALLERY_PLAYER_BOUND, Provider.BUNKR, 1);
        ZeroChillDiagnostics.trace(Area.LIBRARY, Event.PROFILE_CREATOR_COVER, Provider.FAPELLO, 1);
        assertFalse(ZeroChillDiagnostics.report().contains("GALLERY_PLAYER_BOUND"));
        assertFalse(ZeroChillDiagnostics.report().contains("PROFILE_CREATOR_COVER"));
        ZeroChillDiagnostics.setDetailed(app, true);
        try {
            ZeroChillDiagnostics.trace(Area.PLAYBACK, Event.GALLERY_PLAYER_BOUND, Provider.BUNKR, 1);
            ZeroChillDiagnostics.trace(Area.LIBRARY, Event.PROFILE_PREVIEW_REPAIR, Provider.BUNKR, 0);
            ZeroChillDiagnostics.trace(Area.LIBRARY, Event.PROFILE_CREATOR_COVER, Provider.FAPELLO, 1);
            ZeroChillDiagnostics.trace(Area.LIBRARY, Event.PROFILE_CREATOR_COVER, Provider.UNKNOWN, 0);
            String report = ZeroChillDiagnostics.report();
            assertTrue(report.contains("PROFILE_CREATOR_COVER FAPELLO value=1"));
            assertTrue(report.contains("PROFILE_CREATOR_COVER value=0"));
            assertTrue(report.contains("GALLERY_PLAYER_BOUND BUNKR value=1"));
            assertTrue(report.contains("PROFILE_PREVIEW_REPAIR BUNKR value=0"));
            History history = new History();
            history.add(new Entry(1700000000000L, Area.LIBRARY, Event.PROFILE_PREVIEW_REPAIR,
                    Provider.BUNKR, null, null, 0, 0, 1));
            assertFalse(ZeroChillDiagnostics.render(history, 0, 2000, true).contains("PROFILE_PREVIEW_REPAIR"));
            history.add(new Entry(1700000000001L, Area.LIBRARY, Event.PROFILE_CREATOR_COVER,
                    Provider.FAPELLO, null, null, 0, 0, 1));
            assertFalse(ZeroChillDiagnostics.render(history, 0, 2000, true).contains("PROFILE_CREATOR_COVER"));
        } finally { ZeroChillDiagnostics.setDetailed(app, false); }
    }

    @Test public void fitsWholeSectionsWithinServerBudget() {
        History history = new History();
        history.add(entry(2001));
        history.add(new Entry(1700000000001L,Area.NAVIGATION, Event.BLOCKED,
                Provider.UNKNOWN,null,null,0,0,1));
        for (int budget = 0; budget <= 350; budget++) {
            String attachment = ZeroChillDiagnostics.render(history, 5, budget, true);
            assertTrue(attachment.length() <= budget);
            if (!attachment.isEmpty()) assertTrue(attachment.startsWith("\n\n[ZEROCHILL Diagnostics v1]\n[App]\n"));
            if (attachment.contains("[Playback]")) assertTrue(attachment.contains("code=2001"));
        }
        String report = ZeroChillDiagnostics.render(history, 5, 2000, true);
        assertEquals(report.indexOf("[Navigation]"), report.lastIndexOf("[Navigation]"));
        assertTrue(report.contains("Tab transitions this session: 5"));
    }

    @Test public void providerAndClipboardReportsExcludeRawValuesAndClearImmediately() {
        ZeroChillDiagnostics.initialize(org.robolectric.RuntimeEnvironment.getApplication());
        ZeroChillDiagnostics.provider("https://bunkr.test/private?token=secret",
                new IOException("HTTP 503 Cookie: secret private message john@example.org"));
        String report = ZeroChillDiagnostics.report();
        assertTrue(report.contains("BUNKR"));
        assertTrue(report.contains("HTTP 503"));
        for (String forbidden : new String[]{"private","secret","https","@","Cookie","token"})
            assertFalse(report.contains(forbidden));
        ZeroChillDiagnostics.clear();
        assertFalse(ZeroChillDiagnostics.report().contains("[Providers]"));
    }
}
