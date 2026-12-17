package com.webapp.crazyshit;

import android.app.Activity;
import android.os.Parcelable;

import com.webapp.crazyshit.SearchPanel.Scope;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** One explicitly submitted All query. UI state is confined to the host thread. */
final class SpotlightSearch {
    interface Loader {
        Page load(String name, String query, Consumer<Page> partial) throws Exception;
    }

    static final class Page {
        final List<NativeContentItem> items;
        final List<MediaCollectionStore.Preview> collections = new ArrayList<>();
        AlbumSearchHits albumHits = new AlbumSearchHits();
        boolean hasNext;
        boolean incomplete;
        OnlyFapResultSnapshot creators;

        Page(List<NativeContentItem> items) {
            this.items = new ArrayList<>(items);
        }
    }

    private static final class Source {
        final Scope scope;
        Page page = new Page(Collections.emptyList());
        boolean pending = true;
        boolean failed;
        Future<?> task;

        Source(Scope scope) { this.scope = scope; }
    }

    private final Activity host;
    private final ExecutorService workers;
    private final Loader loader;
    private final SpotlightResults results;
    private final Map<String, Source> sources = new LinkedHashMap<>();
    private final long owner;
    private final boolean discreet;
    private final String eromeFilter;
    final String query;
    private int generation;
    private Parcelable scroll;
    private boolean visible;

    SpotlightSearch(Activity host, ExecutorService workers, String query, Loader loader, SpotlightResults results) {
        this.host = host;
        this.workers = workers;
        this.query = query;
        this.loader = loader;
        this.results = results;
        owner = ZeroChillSessionStore.accountEpoch();
        discreet = LibraryPrivacy.enabled(host);
        eromeFilter = EromePreference.get(host).slug;
        if (!discreet) sources.put("Library", new Source(Scope.LIBRARY));
        sources.put("Creators", new Source(Scope.ONLYFAP));
        sources.put("CrazyShit", new Source(Scope.SHOWS));
        sources.put("EFukt", new Source(Scope.SHOWS));
        sources.put("Kaotic", new Source(Scope.SHOWS));
        sources.put("Bunkr", new Source(Scope.BUNKR_ALBUMS));
        sources.put("Erome", new Source(Scope.EROME));
        sources.put("BaddieHub", new Source(Scope.BADDIEHUB));
        sources.put("XMegaDrive", new Source(Scope.XMEGADRIVE));
    }

    boolean current() {
        return owner == ZeroChillSessionStore.accountEpoch()
                && discreet == LibraryPrivacy.enabled(host)
                && eromeFilter.equals(EromePreference.get(host).slug);
    }

    void show() {
        if (visible) return;
        visible = true;
        render();
        results.restoreScroll(scroll);
        for (Map.Entry<String, Source> entry : sources.entrySet()) {
            if (entry.getValue().pending) start(entry.getKey(), entry.getValue());
        }
    }

    void pause() {
        if (!visible) return;
        visible = false;
        generation++;
        scroll = results.saveScroll();
        for (Source source : sources.values()) {
            if (source.task != null) source.task.cancel(true);
            source.task = null;
        }
    }

    void retry(String name) {
        Source source = sources.get(name);
        if (!visible || !current() || source == null || source.pending || !source.failed) return;
        source.pending = true;
        source.failed = false;
        render();
        start(name, source);
    }

    private void start(String name, Source source) {
        int token = generation;
        source.task = workers.submit(() -> {
            try {
                Page result = loader.load(name, query, page -> deliver(token, source, page, false));
                deliver(token, source, result, true);
            } catch (Exception unavailable) {
                deliver(token, source, null, true);
            }
        });
    }

    private void deliver(int token, Source source, Page page, boolean done) {
        host.runOnUiThread(() -> {
            if (token != generation || !visible || !source.pending || host.isDestroyed()
                    || host.isFinishing() || !current()) return;
            if (page != null) source.page = page;
            source.pending = !done;
            source.failed = done && (page == null || page.incomplete);
            if (done) source.task = null;
            render();
        });
    }

    Page completed(String name) {
        Source source = sources.get(name);
        return source != null && !source.pending && !source.failed ? source.page : null;
    }

    List<NativeContentItem> items(Scope scope) {
        List<NativeContentItem> items = new ArrayList<>();
        for (Source source : sources.values()) if (source.scope == scope) items.addAll(source.page.items);
        return items;
    }

    private void render() {
        List<SpotlightResults.Section> sections = new ArrayList<>();
        for (Map.Entry<String, Source> entry : sources.entrySet()) {
            Source source = entry.getValue();
            sections.add(new SpotlightResults.Section(entry.getKey(), source.scope,
                    source.page.items, source.pending, source.failed, source.page.collections));
        }
        results.render(query, sections);
    }
}
