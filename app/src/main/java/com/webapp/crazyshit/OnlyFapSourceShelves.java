package com.webapp.crazyshit;

import android.content.Context;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One home refresh. Keep provider identities intact and leave gallery and search routing alone. */
final class OnlyFapSourceShelves implements OnlyFapCategoryLoader.Source {
    interface Listing { List<NativeContentItem> load(String listing) throws IOException; }
    interface Ranking { void load(FapzoneCreatorRepository.ProgressListener progress) throws IOException; }

    private static final String[] LISTINGS = {FapelloRepository.LIST_NEW,
            FapelloRepository.LIST_POPULAR, FapelloRepository.LIST_HOT};
    private final Listing fapello;
    private final Ranking onlyHaven;
    private final Set<String> used = new HashSet<>();
    private List<NativeContentItem> ranked;
    private IOException rankingFailure;
    private int rank;

    OnlyFapSourceShelves(Context context, FapzoneCreatorRepository repository) {
        this(listing -> {
            List<NativeContentItem> items = new ArrayList<>();
            for (FapelloRepository.Model model : new FapelloRepository().fetchModelListing(context, listing, 1)) {
                if (model != null && FapelloRepository.isModelUrl(model.url))
                    items.add(CreatorCatalog.fromModel(model));
                if (items.size() >= 50) break;
            }
            return items;
        }, progress -> repository.loadHaven(context, progress));
    }

    OnlyFapSourceShelves(Listing fapello, Ranking onlyHaven) {
        this.fapello = fapello;
        this.onlyHaven = onlyHaven;
    }

    static boolean accepts(ContentPreference source, NativeContentItem creator) {
        if (!source.onlyFapSource() || !OnlyFapDiscovery.eligible(creator)) return false;
        return FapelloRepository.isModelUrl(creator.url)
                ? source != ContentPreference.ONLYHAVEN : source != ContentPreference.FAPELLO;
    }

    @Override public OnlyFapCategoryLoader.Batch fetch(ContentPreference source, int limit, int offset)
            throws IOException {
        if (!source.onlyFapSource() || limit <= 0 || offset < 0 || offset / limit >= LISTINGS.length)
            throw new IllegalArgumentException("Expected a home source and shelf");
        checkCancelled();
        if (ranked == null) {
            ranked = Collections.emptyList();
            if (source != ContentPreference.FAPELLO) try {
                // The existing ranking can publish cached rows before an unsuccessful live refresh.
                onlyHaven.load(items -> { if (!items.isEmpty()) ranked = items; });
            } catch (IOException error) {
                failed(SmartCacheDiagnostics.Provider.ONLYHAVEN, error);
                if (ranked.isEmpty()) rankingFailure = error;
            }
        }
        checkCancelled();
        // One ranking backs every mixed row. An empty listing alone cannot replace a
        // previously committed row while that ranking is unavailable.
        IOException failure = rankingFailure;
        List<NativeContentItem> listing = Collections.emptyList();
        if (source != ContentPreference.ONLYHAVEN) try {
            listing = fapello.load(LISTINGS[offset / limit]);
        } catch (IOException error) {
            failed(SmartCacheDiagnostics.Provider.FAPELLO, error);
            failure = error;
        }
        checkCancelled();
        List<NativeContentItem> row = new ArrayList<>();
        int index = 0;
        while (row.size() < limit && (rank < ranked.size() || index < listing.size())) {
            boolean haven = index >= listing.size() || rank < ranked.size() && row.size() % 2 == 1;
            NativeContentItem item = haven ? ranked.get(rank++) : listing.get(index++);
            if (!accepts(haven ? ContentPreference.ONLYHAVEN : ContentPreference.FAPELLO, item)) continue;
            if (used.add(OnlyFapCategoryLoader.identity(item))) row.add(item);
        }
        if (row.isEmpty() && failure != null) throw failure;
        return new OnlyFapCategoryLoader.Batch(row, source != ContentPreference.ONLYHAVEN || rank < ranked.size());
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private static void failed(SmartCacheDiagnostics.Provider provider, IOException error) {
        ZeroChillDiagnostics.failure(ZeroChillDiagnostics.Area.ONLYFAP, provider,
                SmartCacheDiagnostics.Stage.DISCOVERY, error);
    }
}
