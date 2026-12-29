package com.webapp.crazyshit;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

/** Display-only filename cleanup. Source items and persisted titles are never rewritten. */
final class BunkrAlbumTitles {
    private BunkrAlbumTitles() { }

    static String display(NativeContentItem item) {
        if (item == null) return "";
        String original = item.title;
        if (!item.isVideo() || !BunkrRepository.isBunkrUrl(item.url)) return original;
        String title = original.replaceFirst("(?i)\\.(mp4|m4v|mov|webm|mkv|avi|mpeg|mpg|wmv|ts)\\s*$", "");
        boolean filename = !title.equals(original) || title.contains("_");
        if (!filename) return original;
        title = title.replaceAll("_+", " ");
        // Some Android ICU versions reject Unicode property lookbehinds.
        // Inspect adjacent code points so decimals and punctuation remain intact.
        StringBuilder display = new StringBuilder(title);
        for (int dot = title.indexOf('.'); dot >= 0; dot = title.indexOf('.', dot + 1)) {
            if (dot == 0 || dot + 1 == title.length()) continue;
            int before = title.codePointBefore(dot);
            int after = title.codePointAt(dot + 1);
            if ((Character.isLetter(before) && Character.isLetterOrDigit(after))
                    || (Character.isDigit(before) && Character.isLetter(after))) {
                display.setCharAt(dot, ' ');
            }
        }
        title = display.toString().replaceAll("\\s+", " ").trim();
        return title.isEmpty() ? original : title;
    }

    static void showOriginal(Context context, NativeContentItem item) {
        new ZeroChillDialog.Builder(context).setTitle("Original filename")
                .setMessage(item.title)
                .setPositiveButton("Copy", (dialog, which) -> {
                    ((ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE))
                            .setPrimaryClip(ClipData.newPlainText("Filename", item.title));
                    ZeroChillToast.makeText(context, "Filename copied", ZeroChillToast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Close", null).show();
    }
}
