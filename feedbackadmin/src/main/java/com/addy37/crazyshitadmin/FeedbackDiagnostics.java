package com.addy37.crazyshitadmin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Decodes versioned diagnostic sections attached to the original manual bug report. */
final class FeedbackDiagnostics {
    private static final String MARKER = "\n\n[ZEROCHILL Diagnostics v1]\n";
    private static final Pattern HEADING = Pattern.compile("(?m)^\\[([A-Za-z][A-Za-z0-9 /&()-]{0,39})]$");

    static final class Section {
        final String title;
        final String details;

        private Section(String title, String details) {
            this.title = title;
            this.details = details;
        }
    }

    final String report;
    final List<Section> sections;

    private FeedbackDiagnostics(String report, List<Section> sections) {
        this.report = report;
        this.sections = sections;
    }

    static FeedbackDiagnostics parseOriginal(String type, String section, String original, String message) {
        if (!"bug_report".equals(type) || "Crash".equals(section) || !original.equals(message)) {
            return plain(message);
        }
        int start = message.lastIndexOf(MARKER);
        if (start < 5) return plain(message);
        String attachment = message.substring(start + MARKER.length());
        if (!attachment.startsWith("[App]\n")) return plain(message);

        ArrayList<Section> sections = new ArrayList<>();
        Matcher heading = HEADING.matcher(attachment);
        String title = null;
        int detailsStart = 0;
        while (heading.find()) {
            if (title != null) {
                String details = attachment.substring(detailsStart, heading.start()).trim();
                if (details.isEmpty()) return plain(message);
                sections.add(new Section(title, details));
            }
            title = heading.group(1);
            detailsStart = heading.end();
        }
        String details = attachment.substring(detailsStart).trim();
        if (title == null || details.isEmpty()) return plain(message);
        sections.add(new Section(title, details));
        return new FeedbackDiagnostics(message.substring(0, start), Collections.unmodifiableList(sections));
    }

    private static FeedbackDiagnostics plain(String message) {
        return new FeedbackDiagnostics(message, Collections.emptyList());
    }
}
