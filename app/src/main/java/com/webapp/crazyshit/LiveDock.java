package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;

/** Main-thread arbiter. Never retain or queue background previews while another owner is active. */
final class LiveDock {
    private enum Kind { UNDO, MESSAGE, UPDATE }
    private static WeakReference<LiveDock> foreground = new WeakReference<>(null);
    private final Activity host;
    private final ZeroChillBottomNavigationView nav;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable idle;
    private final CacheDock cacheSource;
    private final DownloadProgressStrip transfers;
    private DockItem notice, player, manual, transfer, visible;
    private Kind kind;
    private String messageId;
    private boolean resumed, cacheOpen, transferOpen, complete, indicator;
    private long transferToken;
    private final Runnable expire = this::dismiss;
    private final Runnable collapseCache = () -> { cacheOpen = false; render(); };
    private final Runnable yieldTransfer = () -> {
        if (player != null && transfer != null) ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOCK, ZeroChillDiagnostics.Event.TRANSFER_YIELDED);
        transferOpen = false;
        render();
    };

    LiveDock(Activity host, ZeroChillBottomNavigationView nav, DownloadProgressStrip transfers, Runnable idle) {
        this.host = host;
        this.nav = nav;
        this.transfers = transfers;
        this.idle = idle;
        cacheSource = new CacheDock(host, this);
    }

    void resume() {
        if (resumed) return;
        resumed = true;
        foreground = new WeakReference<>(this);
        transfers.resume();
        cacheSource.resume();
        render();
    }

    void pause() {
        resumed = false;
        if (foreground.get() == this) foreground.clear();
        main.removeCallbacksAndMessages(null);
        notice = manual = player = transfer = visible = null;
        kind = null;
        cacheOpen = transferOpen = indicator = false;
        cacheSource.pause();
        transfers.pause();
        nav.setCacheIndicator(false);
        nav.showItem(null, false, false);
    }

    void close() {
        if (resumed) pause();
        cacheSource.close();
        transfers.close();
    }

    private static LiveDock active(Context context) {
        LiveDock dock = foreground.get();
        if (Looper.myLooper() != Looper.getMainLooper() || dock == null || !dock.transfers.canPresent()) return null;
        while (context instanceof ContextWrapper && !(context instanceof Activity)) {
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base == context) break;
            context = base;
        }
        return context instanceof Activity && context != dock.host ? null : dock;
    }

    static boolean confirm(Context context, String title, Runnable undo) {
        LiveDock dock = active(context);
        return dock != null && dock.offer(Kind.UNDO, title, "Undo", undo);
    }

    static boolean message(Context context, String id, String title, Runnable reply) {
        LiveDock dock = active(context);
        if (dock == null || !dock.offer(Kind.MESSAGE, title, "Reply", reply)) return false;
        dock.messageId = id;
        return true;
    }

    static void preview(String id, String title) {
        LiveDock dock = foreground.get();
        if (dock == null || dock.kind != Kind.MESSAGE || !id.equals(dock.messageId)) return;
        dock.notice = new DockItem(title, -1, "Reply", dock.notice.click, null, null, null, null);
        dock.render();
    }

    static boolean update(Context context, String version, Runnable action) {
        LiveDock dock = active(context);
        return dock != null && dock.offer(Kind.UPDATE, "Update available · " + version, "View", action);
    }

    static void clearMessage() { clear(Kind.MESSAGE); }
    static void clearUpdate() { clear(Kind.UPDATE); }
    private static void clear(Kind expected) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(() -> clear(expected));
            return;
        }
        LiveDock dock = foreground.get();
        if (dock != null && dock.kind == expected) dock.dismiss();
    }

    private boolean offer(Kind next, String title, String label, Runnable action) {
        if (next != Kind.UNDO && (player != null || transfer != null || cacheOpen
                || kind == Kind.UNDO || (next == Kind.UPDATE && notice != null))) {
            ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOCK, ZeroChillDiagnostics.Event.NOTICE_SUPPRESSED);
            return false;
        }
        kind = next;
        notice = new DockItem(title, -1, label, () -> {
            dismiss();
            action.run();
        }, null, null, null, null);
        main.removeCallbacks(expire);
        main.postDelayed(expire, next == Kind.UPDATE ? 7000 : 4500);
        render();
        return true;
    }

    private void dismiss() {
        main.removeCallbacks(expire);
        kind = null;
        notice = null;
        render();
    }

    void player(DockItem item) {
        player = item;
        render();
    }

    void cache(DockItem item, boolean dot, boolean presentManual) {
        if (!resumed) return;
        manual = item;
        indicator = dot;
        if (item == null || presentManual) {
            main.removeCallbacks(collapseCache);
            cacheOpen = item != null;
            if (cacheOpen) {
                transferOpen = false;
                main.postDelayed(collapseCache, 8000);
            }
        }
        render();
    }

    void download(DockItem item, long token, boolean completed) {
        if (item == null || transfer == null || token != transferToken) {
            main.removeCallbacks(yieldTransfer);
            transferOpen = item != null;
            if (transferOpen) main.postDelayed(yieldTransfer, 5000);
        }
        transfer = item;
        transferToken = token;
        complete = completed;
        render();
    }

    private void render() {
        if (!resumed) return;
        boolean allowed = transfers.canPresent();
        if (!allowed || (kind != Kind.UNDO && (player != null || transfer != null || cacheOpen))) {
            main.removeCallbacks(expire);
            notice = null;
            kind = null;
        }
        DockItem next = !allowed ? null : notice != null ? notice
                : transferOpen ? transfer : cacheOpen ? manual : player != null ? player : transfer;
        nav.setCacheIndicator(indicator && (manual == null || next != manual));
        if (next != visible || !allowed) {
            visible = next;
            nav.showItem(next, next != null && next == transfer && complete, allowed);
        }
        main.removeCallbacks(idle);
        if (allowed && next == null) main.post(idle);
    }

    boolean showingTransfer() { return visible != null && visible == transfer; }
}
