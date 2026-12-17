package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;

/** Main-thread arbiter. Never retain or queue background previews while another owner is active. */
final class LiveDock {
    private enum Kind { UNDO, MESSAGE, UPDATE, WHATS_NEW }
    // Select an owner, never a frozen action or progress snapshot.
    private enum Slot { NOTICE, PLAYER, DOWNLOAD, CACHE, APP_UPDATE }
    private Slot selected;
    private DockControls controls;
    private static WeakReference<LiveDock> foreground = new WeakReference<>(null);
    private final Activity host;
    private final ZeroChillBottomNavigationView nav;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable idle;
    private final CacheDock cacheSource;
    private final DownloadProgressStrip transfers;
    private DockItem notice, player, manual, transfer, appUpdate, visible;
    private Kind kind;
    private String messageId;
    private boolean resumed, cacheOpen, transferOpen, complete, indicator;
    private long transferToken;
    private final Runnable expire = this::expireNotice;
    private final Runnable followPriority = () -> { selected = null; render(); };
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
        nav.setLiveDock(this);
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
        closeControls();
        selected = null;
        messageId = null;
        notice = manual = player = transfer = appUpdate = visible = null;
        kind = null;
        cacheOpen = transferOpen = indicator = false;
        cacheSource.pause();
        transfers.pause();
        nav.setCacheIndicator(false);
        nav.setDockKind("idle", false);
        nav.showItem(null, false, false);
    }

    void close() {
        if (resumed) pause();
        nav.setLiveDock(null);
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

    /** An app update is independent of media downloads. Only its owner may replace or clear it. */
    static boolean updateTransfer(Context context, DockItem item) {
        LiveDock dock = foreground.get();
        if (Looper.myLooper() != Looper.getMainLooper() || dock == null || dock.host != context
                || !dock.resumed || dock.host.isDestroyed() || dock.host.isFinishing()) return false;
        if (item != null && dock.appUpdate == null && !dock.transfers.canPresent()) return false;
        if (dock.appUpdate != item) {
            dock.appUpdate = item;
            dock.render();
        }
        return true;
    }

    static boolean whatsNew(Context context, Runnable open) {
        LiveDock dock = active(context);
        return dock != null && dock.offer(Kind.WHATS_NEW, "What’s new · " + BuildConfig.VERSION_NAME, "View", open);
    }

    void deferWhatsNew() {
        if (kind == Kind.WHATS_NEW) dismiss();
    }

    private void closeWhatsNew() {
        if (kind != Kind.WHATS_NEW) return;
        WhatsNewPolicy.suppressForCurrentVersion(host);
        dismiss();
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
        if (next != Kind.UNDO && (player != null || transfer != null || appUpdate != null || cacheOpen || selected == Slot.CACHE
                || kind == Kind.UNDO || (next != Kind.MESSAGE && notice != null))) {
            ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOCK, ZeroChillDiagnostics.Event.NOTICE_SUPPRESSED);
            return false;
        }
        clearSelection();
        messageId = null;
        kind = next;
        Runnable launch = () -> {
            dismiss();
            action.run();
        };
        boolean news = next == Kind.WHATS_NEW;
        notice = new DockItem(title, -1, label, launch, news ? "Close" : null,
                news ? this::closeWhatsNew : null, null, news || next == Kind.UPDATE ? launch : null);
        main.removeCallbacks(expire);
        int duration = news ? 12000 : next == Kind.UPDATE ? 7000 : 4500;
        if (news && android.os.Build.VERSION.SDK_INT >= 29) {
            android.view.accessibility.AccessibilityManager accessibility =
                    host.getSystemService(android.view.accessibility.AccessibilityManager.class);
            if (accessibility != null) duration = accessibility.getRecommendedTimeoutMillis(duration,
                    android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS
                    | android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT);
        }
        main.postDelayed(expire, duration);
        render();
        return true;
    }

    private void expireNotice() {
        if (kind == Kind.WHATS_NEW && interactive() && visible == notice && host.hasWindowFocus()) {
            WhatsNewPolicy.markAnnounced(host);
        }
        dismiss();
    }

    private void dismiss() {
        main.removeCallbacks(expire);
        kind = null;
        messageId = null;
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
                clearSelection();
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
            if (transferOpen) {
                clearSelection();
                main.postDelayed(yieldTransfer, 5000);
            }
        }
        transfer = item;
        transferToken = token;
        complete = completed;
        render();
    }

    private DockItem item(Slot slot) {
        return switch (slot) {
            case NOTICE -> notice;
            case PLAYER -> player;
            case DOWNLOAD -> transfer;
            case CACHE -> manual;
            case APP_UPDATE -> appUpdate;
        };
    }

    private int activeCount() {
        return (notice == null ? 0 : 1) + (player == null ? 0 : 1)
                + (transfer == null ? 0 : 1) + (manual == null ? 0 : 1) + (appUpdate == null ? 0 : 1);
    }

    private boolean interactive() {
        return resumed && foreground.get() == this && transfers.canPresent()
                && !host.isFinishing() && !host.isDestroyed();
    }

    boolean canCycle() { return visible != null && activeCount() > 1 && interactive(); }

    boolean cycle(int direction) {
        if (direction == 0 || !canCycle()) return false;
        Slot[] order = Slot.values();
        for (int i = 0; i < order.length; i++) {
            if (item(order[i]) != visible) continue;
            for (int step = 1; step < order.length; step++) {
                Slot candidate = order[Math.floorMod(i + Integer.signum(direction) * step, order.length)];
                if (item(candidate) == null) continue;
                clearSelection();
                selected = candidate;
                // Never extend a notice or reset a source's normal lifetime.
                main.postDelayed(followPriority, 8000);
                ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.DOCK,
                        ZeroChillDiagnostics.Event.DOCK_CYCLED, activeCount());
                render();
                return true;
            }
        }
        return false;
    }

    private void clearSelection() {
        selected = null;
        main.removeCallbacks(followPriority);
    }

    void openControls() {
        if (!interactive() || controls != null) return;
        controls = new DockControls(host, this);
        updateControls();
        controls.show();
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.DOCK,
                ZeroChillDiagnostics.Event.DOCK_CONTROLS, activeCount());
    }

    private void closeControls() {
        DockControls current = controls;
        controls = null;
        if (current != null) current.dismiss();
    }

    void closed(DockControls source) {
        if (source == controls) controls = null;
    }

    // The sheet can also control live items that aren't at the front of the dock.
    void dispatch(DockControls source, DockItem snapshot, Runnable action) {
        if (source == null || source != controls || !interactive() || !source.isShowing() || action == null
                || (snapshot != null && snapshot != player && snapshot != transfer
                && snapshot != manual && snapshot != notice && snapshot != appUpdate)) {
            ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOCK, ZeroChillDiagnostics.Event.STALE_ACTION);
            return;
        }
        ZeroChillUi.tap(nav);
        closeControls();
        action.run();
    }

    private void updateControls() {
        if (controls != null) controls.bind(notice, kind == Kind.MESSAGE ? "Message"
                : kind == Kind.UPDATE ? "Update" : kind == Kind.WHATS_NEW ? "What’s new" : "Saved",
                player, transfer, manual, indicator, appUpdate);
    }

    private String dockKind() {
        if (visible == null) return "idle";
        if (visible == player) return "player";
        if (visible == transfer) return "download";
        if (visible == manual) return "cache";
        if (visible == appUpdate) return "app_update";
        if (kind == Kind.WHATS_NEW) return "whats_new";
        return kind == Kind.MESSAGE ? "message" : kind == Kind.UPDATE ? "update" : "undo";
    }

    private void render() {
        if (!resumed) return;
        boolean allowed = transfers.canPresent();
        if (!allowed) closeControls();
        if (!allowed || (selected != null && item(selected) == null)) clearSelection();
        if (!allowed || (kind != Kind.UNDO && (player != null || transfer != null || appUpdate != null || cacheOpen || selected == Slot.CACHE))) {
            main.removeCallbacks(expire);
            notice = null;
            messageId = null;
            kind = null;
            if (selected == Slot.NOTICE) clearSelection();
        }
        DockItem next = !allowed ? null : selected != null ? item(selected) : notice != null ? notice
                : transferOpen ? transfer : cacheOpen ? manual : player != null ? player
                : appUpdate != null ? appUpdate : transfer;
        nav.setCacheIndicator(indicator && (manual == null || next != manual));
        boolean changed = visible != next;
        visible = next;
        nav.setDockKind(dockKind(), canCycle());
        updateControls();
        if (changed || !allowed) {
            boolean done = next != null && (next == transfer && complete
                    || next == appUpdate && next.readyToInstall);
            nav.showItem(next, done, allowed);
        }
        main.removeCallbacks(idle);
        if (allowed && next == null) main.post(idle);
    }

    boolean showingTransfer() { return visible != null && visible == transfer; }
}
