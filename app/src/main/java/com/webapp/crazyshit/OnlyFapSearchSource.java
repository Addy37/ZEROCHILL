package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.List;

/** A search projection, never a gallery routing restriction. */
enum OnlyFapSearchSource {
    ALL("All"), FAPELLO("Fapello"), ONLYHAVEN("OnlyHaven"), PAWCHIVE("Pawchive"), WIKIFEET_X("WikiFeet X");
    final String label;
    OnlyFapSearchSource(String label) { this.label = label; }

    static OnlyFapSearchSource fromId(String value) {
        try { return valueOf(value); } catch (RuntimeException ignored) { return ALL; }
    }

    boolean includes(NativeContentItem item) {
        if (item == null) return false;
        if (this == ALL) return true;
        if (matches(item.url)) return true;
        for (String url : item.creatorProfileUrls) if (matches(url)) return true;
        return false;
    }

    private boolean matches(String url) {
        switch (this) {
            case FAPELLO: return FapelloRepository.isModelUrl(url);
            case ONLYHAVEN: return OnlyHavenRepository.isOnlyHavenUrl(url);
            case PAWCHIVE: return PawchiveRepository.isProfile(url);
            case WIKIFEET_X: return WikiFeetRepository.isXProfileUrl(url);
            default: return true;
        }
    }

    List<NativeContentItem> filter(List<NativeContentItem> items) {
        List<NativeContentItem> result = new ArrayList<>();
        if (items != null) for (NativeContentItem item : items) if (includes(item)) result.add(item);
        return result;
    }

    static List<String> labels(NativeContentItem item) {
        List<String> result = new ArrayList<>();
        for (OnlyFapSearchSource source : values())
            if (source != ALL && source.includes(item)) result.add(source.label);
        return result;
    }
}
