package com.addy37.crazyshitadmin;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class FeedbackDiagnosticsTest {
    private static final String REPORT = "Playback stops when I switch pages.\nIt starts again after reopening.";
    private static final String MARKER = "\n\n[ZEROCHILL Diagnostics v1]\n";

    @Test public void separatesReportAndOrderedSections() {
        String message = REPORT + MARKER + "[App]\nVersion 8.4.0\n[Playback]\nPlayer stalls: 3\n[Live Dock]\nHidden";
        FeedbackDiagnostics parsed = FeedbackDiagnostics.parseOriginal("bug_report", "More", message, message);

        assertEquals(REPORT, parsed.report);
        assertEquals(3, parsed.sections.size());
        assertEquals("App", parsed.sections.get(0).title);
        assertEquals("Player stalls: 3", parsed.sections.get(1).details);
        assertEquals("Live Dock", parsed.sections.get(2).title);
    }

    @Test public void permitsAnAttachmentWithOnlyTheFirstSection() {
        String message = REPORT + MARKER + "[App]\nVersion 8.4.0";
        FeedbackDiagnostics parsed = FeedbackDiagnostics.parseOriginal("bug_report", "More", message, message);

        assertEquals(REPORT, parsed.report);
        assertEquals(1, parsed.sections.size());
    }

    @Test public void keepsUnexpectedTextIntact() {
        assertUnparsed("bug_report", "More", REPORT, REPORT);
        String withAttachment = REPORT + MARKER + "[App]\nVersion 8.4.0";
        assertUnparsed("general_feedback", "More", withAttachment, withAttachment);
        assertUnparsed("bug_report", "Crash", withAttachment, withAttachment);
        assertUnparsed("bug_report", "More", REPORT, withAttachment);
        String emptySection = REPORT + MARKER + "[App]\n[Playback]\nPlayer stalls: 3";
        assertUnparsed("bug_report", "More", emptySection, emptySection);
        String nextVersion = withAttachment.replace("Diagnostics v1", "Diagnostics v2");
        assertUnparsed("bug_report", "More", nextVersion, nextVersion);
    }

    private static void assertUnparsed(String type, String section, String original, String message) {
        FeedbackDiagnostics parsed = FeedbackDiagnostics.parseOriginal(type, section, original, message);
        assertEquals(message, parsed.report);
        assertTrue(parsed.sections.isEmpty());
    }
}
