package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import com.webapp.crazyshit.SearchPanel.Scope;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Device-local Spotlight history. Unscoped entries from older versions replay in the selected scope. */
final class RecentSearchStore {
    static final String PREFS = "recent_searches";
    private static final int LIMIT = 10, VISIT_LIMIT = 6;
    static final int PIN_LIMIT = 6;
    private RecentSearchStore() { }

    static final class Entry {
        final String query;
        final Scope scope;
        final boolean pinned;

        Entry(String query, Scope scope, boolean pinned) {
            this.query = query;
            this.scope = scope;
            this.pinned = pinned;
        }

        boolean matches(Scope source, String text) {
            return scope == source && query.equalsIgnoreCase(text);
        }

        boolean hidden(Context context) {
            // Old installs did not save a source. A legacy query could have come from Library.
            return SpotlightLinks.looksLikeLink(query)
                    || (scope == Scope.LIBRARY || scope == null) && LibraryPrivacy.enabled(context);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static boolean valid(String text) { return text.length() >= 2 && text.length() <= 200; }

    private static List<Entry> read(Context context) {
        SharedPreferences prefs = prefs(context);
        List<Entry> result = new ArrayList<>();
        try {
            JSONArray values = new JSONArray(prefs.getString("scoped", prefs.getString("queries", "[]")));
            for (int i = 0; i < values.length() && result.size() < LIMIT + PIN_LIMIT; i++) {
                Object raw = values.opt(i);
                Entry entry;
                if (raw instanceof String) {
                    entry = new Entry(((String) raw).trim(), null, false);
                } else if (raw instanceof JSONObject) {
                    JSONObject data = (JSONObject) raw;
                    try {
                        entry = new Entry(data.optString("q").trim(), Scope.valueOf(data.optString("scope")),
                                data.optBoolean("pinned"));
                    } catch (IllegalArgumentException unknownSource) { continue; }
                } else continue;
                if (valid(entry.query) && result.stream().noneMatch(e -> e.matches(entry.scope, entry.query)))
                    result.add(entry);
            }
        } catch (JSONException ignored) { }
        return result;
    }

    static List<Entry> entries(Context context) {
        List<Entry> entries = read(context);
        entries.removeIf(e -> e.hidden(context));
        return entries;
    }

    static List<String> load(Context context) { return suggestions(context, null); }

    static List<String> suggestions(Context context, Scope scope) {
        List<String> result = new ArrayList<>();
        for (Entry e : entries(context)) {
            if (scope != null && e.scope != null && e.scope != scope) continue;
            if (result.stream().noneMatch(q -> q.equalsIgnoreCase(e.query))) result.add(e.query);
        }
        return result;
    }

    static void remember(Context context, String text) { remember(context, null, text); }

    static synchronized void remember(Context context, Scope scope, String text) {
        String query = text == null ? "" : text.trim();
        Entry entry = new Entry(query, scope, false);
        if (!valid(query) || entry.hidden(context)) return;
        List<Entry> entries = read(context);
        if (!entries.isEmpty() && entries.get(0).scope == scope && entries.get(0).query.equals(query)) return;
        if (entries.stream().anyMatch(e -> e.pinned && e.matches(scope, query))) return;
        entries.removeIf(e -> e.matches(scope, query) || (!e.hidden(context) && e.matches(null, query)));
        entries.add(0, entry);
        save(context, entries);
    }

    static synchronized boolean togglePin(Context context, Entry entry, Scope current) {
        if (entry.hidden(context)) return false;
        List<Entry> entries = read(context);
        if (!entry.pinned && entries.stream().filter(e -> e.pinned).count() >= PIN_LIMIT) return false;
        Scope scope = entry.scope == null ? current : entry.scope;
        if (!entries.removeIf(e -> e.matches(entry.scope, entry.query))) return false;
        entries.removeIf(e -> e.matches(scope, entry.query));
        entries.add(0, new Entry(entry.query, scope, !entry.pinned));
        save(context, entries);
        return true;
    }

    static synchronized void remove(Context context, Entry entry) {
        List<Entry> entries = read(context);
        entries.removeIf(e -> !e.hidden(context) && e.matches(entry.scope, entry.query));
        save(context, entries);
    }

    static synchronized void remove(Context context, String query) {
        List<Entry> entries = read(context);
        entries.removeIf(e -> !e.hidden(context) && !e.pinned && e.query.equalsIgnoreCase(query));
        save(context, entries);
    }

    static synchronized void clear(Context context) {
        List<Entry> entries = read(context);
        entries.removeIf(e -> !e.hidden(context) && !e.pinned);
        save(context, entries);
    }

    private static void save(Context context, List<Entry> entries) {
        JSONArray values = new JSONArray();
        try {
            int recent = 0;
            for (Entry e : entries) {
                if (!e.pinned && ++recent > LIMIT) continue;
                if (e.scope == null) values.put(e.query);
                else values.put(new JSONObject().put("q", e.query).put("scope", e.scope.name()).put("pinned", e.pinned));
            }
            prefs(context).edit().putString("scoped", values.toString()).remove("queries").apply();
        } catch (JSONException ignored) { }
    }

    static List<NativeContentItem> visits(Context context) {
        if (!LibraryPrivacy.enabled(context)) {
            try {
                List<NativeContentItem> items = ContentItemCodec.decodeList(
                        new JSONArray(prefs(context).getString("visits", "[]")), VISIT_LIMIT);
                items.removeIf(item -> !validCreator(item));
                return items;
            } catch (JSONException ignored) { }
        }
        return new ArrayList<>();
    }

    private static boolean validCreator(NativeContentItem item) {
        return item != null && item.isCreator() && !item.url.isEmpty() && !item.title.trim().isEmpty()
                && !WikiFeetRepository.isRetiredItem(item);
    }

    static synchronized void visit(Context context, NativeContentItem item) {
        if (LibraryPrivacy.enabled(context) || !validCreator(item)) return;
        List<NativeContentItem> items = visits(context);
        String key = OnlyFapCreatorResults.key(item);
        items.removeIf(other -> OnlyFapCreatorResults.key(other).equals(key));
        // Keep the gallery identity, without media payloads, descriptions or result metadata.
        items.add(0, new NativeContentItem(item.kind, item.title, item.url, item.imageUrl, "",
                item.uploader, "", "", item.searchQuery)
                .withCreatorIdentity(item.creatorAliases, item.creatorProfileUrls));
        try {
            prefs(context).edit().putString("visits", ContentItemCodec.encodeList(items, VISIT_LIMIT).toString()).apply();
        } catch (JSONException ignored) { }
    }

    static synchronized void clearVisits(Context context) {
        prefs(context).edit().remove("visits").apply();
    }
}
