package com.webapp.crazyshit;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Bounded pagination history is part of the durable queue record. */
final class SmartCacheStall {
    static final int MAX_UNPRODUCTIVE_RUNS = 3;
    private static final int MAX_EMPTY_PAGES = 24;
    private static final int CURSOR_HISTORY = 8;

    private SmartCacheStall() { }

    static boolean canRetry(int failures) {
        return failures < SmartCacheAutomationPolicy.MAX_ATTEMPTS;
    }

    static boolean recordUnproductiveRun(JSONObject task) throws JSONException {
        int runs = task.optInt("unproductiveRuns") + 1;
        task.put("unproductiveRuns", runs);
        return runs >= MAX_UNPRODUCTIVE_RUNS;
    }

    static boolean recordPage(JSONObject task, int oldCount, int count, String oldCursor, String cursor,
            boolean sourceSweep) throws JSONException {
        if (count > oldCount) {
            task.remove("recentCursors");
            task.remove("emptyPages");
            task.remove("repeatedPages");
            return false;
        }
        JSONArray history = task.optJSONArray("recentCursors");
        String fingerprint = Integer.toHexString(cursor == null ? 0 : cursor.hashCode());
        boolean seen = java.util.Objects.equals(oldCursor, cursor);
        JSONArray next = new JSONArray();
        if (history != null) for (int i = Math.max(0, history.length() - CURSOR_HISTORY + 1); i < history.length(); i++) {
            String prior = history.optString(i);
            seen |= fingerprint.equals(prior);
            next.put(prior);
        }
        int repeated = seen ? task.optInt("repeatedPages") + 1 : 0;
        int empty = task.optInt("emptyPages") + 1;
        task.put("recentCursors", next.put(fingerprint)).put("repeatedPages", repeated).put("emptyPages", empty);
        // Explicit source sweeps can legitimately advance through already cached items.
        return repeated >= GalleryIndexQueue.MAX_EMPTY_BATCHES || (!sourceSweep && empty >= MAX_EMPTY_PAGES);
    }
}
