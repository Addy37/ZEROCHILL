package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Local ranking options. Interests never become provider queries, account data or diagnostic fields. */
final class ShitTokMixPreferences {
    enum Order {
        RECOMMENDED("Recommended"), VIEWS("Most viewed"), LIKES("Most liked");
        final String label;
        Order(String label) { this.label = label; }
    }

    static final int MAX_LENGTH = 160;
    private static final Pattern VIEW_COUNT = Pattern.compile(
            "(?i)^(?:views?\\s*:?\\s*)?([0-9]{1,15}|[0-9]{1,3}(?:,[0-9]{3}){1,4}|[0-9]{1,5}\\.[0-9]{1,2})\\s*([kmb]?)(?:\\s+views?)?$");
    static final ShitTokMixPreferences DEFAULT = new ShitTokMixPreferences(Order.RECOMMENDED, "");
    final Order order;
    final String interests;
    private final String[] words;

    ShitTokMixPreferences(Order order, String input) {
        this.order = order;
        String raw = input == null ? "" : input.substring(0, Math.min(MAX_LENGTH, input.length()));
        LinkedHashSet<String> entries = new LinkedHashSet<>();
        for (String phrase : raw.split("[,\\n]")) {
            String word = phrase.trim().toLowerCase(Locale.ROOT);
            if (!word.isEmpty()) entries.add(word);
            if (entries.size() == 8) break;
        }
        words = entries.toArray(new String[0]);
        interests = String.join(", ", words);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("shittok_discovery", Context.MODE_PRIVATE);
    }

    static ShitTokMixPreferences load(Context context) {
        SharedPreferences prefs = prefs(context);
        String value = prefs.getString("mix_order", "");
        Order order = Order.RECOMMENDED;
        for (Order option : Order.values()) if (option.name().equals(value)) order = option;
        return new ShitTokMixPreferences(order, prefs.getString("mix_interests", ""));
    }

    void save(Context context) {
        prefs(context).edit().putString("mix_order", order.name()).putString("mix_interests", interests).apply();
        ShitTokSmartRanker.setMix(this);
        ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.SHITTOK, ZeroChillDiagnostics.Event.SHITTOK_MIX_UPDATED);
    }

    boolean matches(String title, String creator) {
        if (words.length == 0) return false;
        String text = (title + "\n" + creator).toLowerCase(Locale.ROOT);
        for (String word : words) if (text.contains(word)) return true;
        return false;
    }

    // A card's views field may also contain a duration, photo count or other metadata.
    static long views(String label) {
        if (label == null || label.length() > 48) return -1;
        Matcher match = VIEW_COUNT.matcher(label.trim());
        if (!match.matches()) return -1;
        String number = match.group(1).replace(",", "");
        String unit = match.group(2).toLowerCase(Locale.ROOT);
        if (unit.isEmpty() && number.indexOf('.') >= 0) return -1;
        long multiplier = "k".equals(unit) ? 1_000L : "m".equals(unit) ? 1_000_000L
                : "b".equals(unit) ? 1_000_000_000L : 1L;
        return Math.round(Double.parseDouble(number) * multiplier);
    }
}
