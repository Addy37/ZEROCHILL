package com.webapp.crazyshit;

/** One manual page selection at a time. Called on the UI thread after holder/lease checks. */
final class ShitTokSwipeDiagnostics {
    private long down = -1, downAtSelection = -1, selected = -1, settled = -1;
    private boolean ready;
    private int selections, retained, rendered, interrupted;

    void down(long uptime) { down = uptime; }

    void select(long now, boolean prepared, boolean hasFrame) {
        cancel();
        selected = now;
        downAtSelection = down;
        ready = prepared;
        selections++;
        if (hasFrame) finish("retained", now);
    }

    void settle(long now, boolean hasFrame) {
        if (selected < 0 || settled >= 0) return;
        settled = now;
        // Surface had a frame at settle without an observed callback. Keep this separate.
        if (hasFrame) finish("available", now);
    }

    void frame(long now) {
        if (selected >= 0) finish("rendered", now);
    }

    void cancel() {
        if (selected >= 0) finish("interrupted", android.os.SystemClock.uptimeMillis());
    }

    private void finish(String outcome, long now) {
        if ("retained".equals(outcome)) retained++;
        if ("rendered".equals(outcome)) rendered++;
        if ("interrupted".equals(outcome)) interrupted++;
        String detail = "attempt=" + selections + " ready=" + ready + " outcome=" + outcome
                + " downMs=" + (downAtSelection < 0 ? -1 : now - downAtSelection)
                + " selectionMs=" + (now - selected) + " afterSettleMs=" + (settled < 0 ? -1 : now - settled);
        ShitTokPoolDiagnostics.record("swipe", detail);
        if (BuildConfig.DEBUG) android.util.Log.i("ZeroChillSwipe", detail);
        selected = settled = -1;
    }

    String summary() {
        return "swipes=" + selections + " retained=" + retained + " rendered=" + rendered
                + " interrupted=" + interrupted + " pending=" + (selected >= 0 ? 1 : 0)
                + " available=" + (selections - retained - rendered - interrupted - (selected >= 0 ? 1 : 0));
    }
}
