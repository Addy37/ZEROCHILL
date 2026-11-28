package com.webapp.crazyshit;

/** Explicitly owner-reviewed cross-account links. Names and similar usernames are not evidence. */
final class ReviewedCreatorProfiles {
    private static final String[][] LINKS = {
        // Owner confirmed these two search results represent the same creator.
        {"https://cum.st/creators/patreon/199152", "https://pawchive.pw/patreon/user/970980"}
    };
    private ReviewedCreatorProfiles() {}

    static boolean linked(String first, String second) {
        String a = OnlyFapCreatorResults.profileKey(first);
        String b = OnlyFapCreatorResults.profileKey(second);
        if (a.isEmpty() || b.isEmpty() || a.equals(b)) return false;
        for (String[] pair : LINKS) {
            String left = OnlyFapCreatorResults.profileKey(pair[0]);
            String right = OnlyFapCreatorResults.profileKey(pair[1]);
            if (a.equals(left) && b.equals(right) || a.equals(right) && b.equals(left)) return true;
        }
        return false;
    }
}
