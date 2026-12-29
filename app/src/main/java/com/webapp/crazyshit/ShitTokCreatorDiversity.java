package com.webapp.crazyshit;

import java.util.*;

/** Bounded sequencing, after SmartRanker ordering. Never drops an eligible candidate. */
final class ShitTokCreatorDiversity {
    static final int WINDOW = 5;
    private final ArrayDeque<String> recent = new ArrayDeque<>();

    void remember(NativeContentItem item) {
        String key = key(item);
        if (key.isEmpty()) return;
        recent.addLast(key);
        while (recent.size() > WINDOW) recent.removeFirst();
    }
    static String key(NativeContentItem item) {
        return CreatorIdentity.key(ShitTokCreatorMetadata.creatorName(item));
    }
    private static final class RankedClip {
        final NativeContentItem item;
        final String creator;
        final float score;

        RankedClip(NativeContentItem item) {
            this.item = item;
            creator = key(item);
            score = ShitTokSmartRanker.score(item);
        }
    }
    List<NativeContentItem> order(List<NativeContentItem> ranked) {
        // This also runs when publishing a batch on the UI thread. Parse each creator
        // and read each score once, independent of the number of placement passes.
        ArrayList<RankedClip> remaining = new ArrayList<>(ranked.size());
        for (NativeContentItem item : ranked) remaining.add(new RankedClip(item));
        ArrayList<NativeContentItem> result = new ArrayList<>(ranked.size());
        ArrayDeque<String> history = new ArrayDeque<>(recent);
        while (!remaining.isEmpty()) {
            int best = 0;
            double bestValue = -Double.MAX_VALUE;
            boolean alternative = false;
            String last = history.peekLast();
            for (RankedClip clip : remaining)
                if (!clip.creator.isEmpty() && !clip.creator.equals(last)) { alternative = true; break; }
            for (int i = 0; i < remaining.size(); i++) {
                RankedClip clip = remaining.get(i);
                String key = clip.creator;
                if (alternative && !key.isEmpty() && key.equals(last)) continue;
                // Personalization survives; short-term repeats lose a bounded four points.
                double value = clip.score - (history.contains(key) ? 4 : 0);
                if (value > bestValue) { best = i; bestValue = value; }
            }
            RankedClip next = remaining.remove(best);
            result.add(next.item);
            String key = next.creator;
            if (!key.isEmpty()) { history.addLast(key); while (history.size() > WINDOW) history.removeFirst(); }
        }
        return result;
    }
}
