package com.webapp.crazyshit;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.browser.customtabs.CustomTabsIntent;
import androidx.media3.common.PlaybackException;
import androidx.media3.datasource.HttpDataSource;

import org.jsoup.HttpStatusException;

import java.time.Instant;

/** User-copyable diagnostics for Bunkr playback and refresh failures. */
final class BunkrPlaybackDiagnostics {
    private static final int MAX_CAUSES = 8;

    private BunkrPlaybackDiagnostics() { }

    static String report(
            String phase,
            String pageUrl,
            String mediaUrl,
            PlaybackException playbackError,
            Throwable refreshError,
            int playbackState,
            long playbackPositionMs
    ) {
        StringBuilder report = new StringBuilder();
        report.append("ZEROCHILL ").append(BuildConfig.VERSION_NAME)
                .append(" (").append(BuildConfig.VERSION_CODE).append(")")
                .append("\nSource: ").append(BuildConfig.SOURCE_REVISION)
                .append("\nAndroid ").append(android.os.Build.VERSION.RELEASE)
                .append(" / ").append(android.os.Build.MODEL)
                .append("\nCaptured: ").append(Instant.now())
                .append("\n\nBunkr playback failure");
        // A refresh refusal supersedes the connection failure that prompted it.
        boolean playerDenied = forbidden(playbackError);
        boolean denied = refreshError == null ? playerDenied : forbidden(refreshError);
        if (denied || PlaybackRecovery.malformedTlsPacket(playbackError)) {
            report.append(denied ? "\nBunkr denied this playback request (HTTP 403)."
                    : "\nA secure connection to the video server failed.");
            report.append(canOpenPage(pageUrl) ? " Try again later or open the Bunkr page."
                    : " Try again later.");
        }
        report.append("\nPhase: ").append(value(phase))
                .append("\nItem page: ").append(safeUrl(pageUrl));

        if (!value(mediaUrl).isEmpty()) {
            Uri parsed = Uri.parse(mediaUrl);
            report.append("\nMedia: ").append(safeUrl(mediaUrl));
            if (parsed.getHost() != null) report.append("\nMedia host: ").append(parsed.getHost());
            String path = value(parsed.getPath()).toLowerCase(java.util.Locale.US);
            report.append("\nMP4 repair wrapper eligible: ").append(path.endsWith(".mp4") ? "yes" : "no");
        } else {
            report.append("\nMedia: unavailable before failure");
        }
        report.append("\nPlayer state: ").append(playerState(playbackState))
                .append("\nPlayer position: ").append(Math.max(0L, playbackPositionMs)).append(" ms");

        if (playbackError != null) {
            report.append("\nMedia3 error: ").append(playbackError.getErrorCodeName())
                    .append(" (").append(playbackError.errorCode).append(")");
            appendCauses(report, "Playback", playbackError, playerDenied || denied);
        }
        if (refreshError != null) appendCauses(report, "Refresh", refreshError, denied);
        return report.toString();
    }

    private static boolean forbidden(Throwable error) {
        for (int depth = 0; error != null && depth < MAX_CAUSES; depth++, error = error.getCause()) {
            if (error instanceof HttpStatusException http) return http.getStatusCode() == 403;
            if (error instanceof HttpDataSource.InvalidResponseCodeException http) return http.responseCode == 403;
        }
        return false;
    }

    private static boolean canOpenPage(String pageUrl) {
        return pageUrl != null && BunkrRepository.isBunkrUrl(pageUrl)
                && "https".equalsIgnoreCase(Uri.parse(pageUrl).getScheme());
    }

    static void show(Activity activity, String report) {
        show(activity, report, "");
    }

    /** A resolver failure has no player yet, so include a browser fallback on the same dialog. */
    static void show(Activity activity, String report, String pageUrl) {
        if (activity == null || activity.isFinishing() || report == null || report.isEmpty()) return;
        ZeroChillDialog.Builder dialog = new ZeroChillDialog.Builder(activity);
        dialog.setTitle("Bunkr playback diagnostics")
                .setMessage(report)
                .setPositiveButton("Copy", (ignored, which) -> copy(activity, report))
                .setNegativeButton("Close", null);
        if (canOpenPage(pageUrl)) {
            dialog.setNeutralButton("Open page", (ignored, which) -> openPage(activity, pageUrl));
        } else {
            dialog.setNeutralButton("Share", (ignored, which) -> share(activity, report));
        }
        dialog.show();
    }

    /** Let the user complete Bunkr's verification in a real browser, without bypassing it. */
    static void openPage(Activity activity, String pageUrl) {
        if (activity == null || (!BunkrRepository.isBunkrUrl(pageUrl)
                && !BunkrRepository.isBalbumsUrl(pageUrl))) return;
        Uri uri = Uri.parse(pageUrl);
        if (!"https".equalsIgnoreCase(uri.getScheme())) return;
        // Use a full browser first. A Custom Tab can trigger a different Bunkr security
        // response from the full Chrome session that the user previously verified.
        try {
            Intent browser = new Intent(Intent.ACTION_VIEW, uri);
            browser.addCategory(Intent.CATEGORY_BROWSABLE);
            activity.startActivity(browser);
        } catch (Exception error) {
            try {
                new CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(activity, uri);
            } catch (Exception ignored) {
                ZeroChillToast.makeText(activity, "No browser is available.",
                        ZeroChillToast.LENGTH_SHORT).show();
            }
        }
    }

    private static void copy(Activity activity, String report) {
        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(
                Context.CLIPBOARD_SERVICE
        );
        if (clipboard == null) {
            ZeroChillToast.makeText(activity, "Clipboard isn't available.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("ZEROCHILL Bunkr diagnostics", report));
        ZeroChillToast.makeText(activity, "Bunkr diagnostics copied.", ZeroChillToast.LENGTH_SHORT).show();
    }

    private static void share(Activity activity, String report) {
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_SUBJECT, "ZEROCHILL Bunkr playback diagnostics");
        share.putExtra(Intent.EXTRA_TEXT, report);
        activity.startActivity(Intent.createChooser(share, "Share diagnostics"));
    }

    private static void appendCauses(StringBuilder report, String label, Throwable error, boolean denied) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < MAX_CAUSES) {
            report.append("\n").append(label).append(" cause ").append(depth).append(": ")
                    .append(current.getClass().getName());
            // A denial or its wrapper may echo signed request data outside a URL.
            String message = denied ? "" : sanitizeText(current.getMessage());
            if (!message.isEmpty()) report.append(": ").append(message);
            current = current.getCause();
            depth++;
        }
    }

    private static String safeUrl(String raw) {
        String clean = value(raw);
        int query = clean.indexOf('?');
        int fragment = clean.indexOf('#');
        int cut = clean.length();
        if (query >= 0) cut = Math.min(cut, query);
        if (fragment >= 0) cut = Math.min(cut, fragment);
        return clean.substring(0, cut);
    }

    private static String sanitizeText(String raw) {
        return value(raw).replaceAll(
                "(https?://[^\\s?#]+)(?:\\?[^\\s#]*)?(?:#[^\\s]*)?",
                "$1"
        );
    }

    private static String playerState(int state) {
        switch (state) {
            case 1: return "IDLE";
            case 2: return "BUFFERING";
            case 3: return "READY";
            case 4: return "ENDED";
            default: return String.valueOf(state);
        }
    }

    private static String value(String value) {
        return value == null ? "" : value.trim();
    }
}
