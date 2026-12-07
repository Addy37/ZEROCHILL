package com.webapp.crazyshit;

import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Orders stable releases after their prereleases; shared by both update paths. */
final class ReleaseVersionOrder {
    private static final Pattern VERSION = Pattern.compile(
            "^[vV]?(\\d+(?:\\.\\d+)*)(?:-([^+]+))?(?:\\+.+)?$");
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private ReleaseVersionOrder() {}

    static int compare(String left, String right) {
        Matcher a = VERSION.matcher(left == null ? "" : left.trim());
        Matcher b = VERSION.matcher(right == null ? "" : right.trim());
        if (!a.matches() || !b.matches()) return compareNumbers(left, right);
        int core = compareNumbers(a.group(1), b.group(1));
        if (core != 0) return core;
        String aPre = a.group(2), bPre = b.group(2);
        if (aPre == null || bPre == null)
            return aPre == null ? (bPre == null ? 0 : 1) : -1;
        // Existing beta/test tags use numbered iterations; retain their numeric ordering.
        return compareNumbers(aPre, bPre);
    }

    private static int compareNumbers(String left, String right) {
        Matcher a = NUMBER.matcher(left == null ? "" : left);
        Matcher b = NUMBER.matcher(right == null ? "" : right);
        while (true) {
            boolean hasA = a.find(), hasB = b.find();
            if (!hasA && !hasB) return 0;
            BigInteger av = hasA ? new BigInteger(a.group()) : BigInteger.ZERO;
            BigInteger bv = hasB ? new BigInteger(b.group()) : BigInteger.ZERO;
            int result = av.compareTo(bv);
            if (result != 0) return result;
        }
    }
}
