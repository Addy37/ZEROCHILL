package com.webapp.crazyshit;

import org.junit.Test;
import static org.junit.Assert.*;

public class ShitTokInteractionPolicyTest {
    @Test public void shortAndLongClipsExposeProgressAfterDurationArrives() {
        assertFalse(ShitTokInteractionPolicy.persistentProgress(-9223372036854775807L));
        assertFalse(ShitTokInteractionPolicy.persistentProgress(0));
        assertTrue(ShitTokInteractionPolicy.persistentProgress(5_000));
        assertTrue(ShitTokInteractionPolicy.persistentProgress(60_000));
        assertTrue(ShitTokInteractionPolicy.persistentProgress(3_600_000));
    }
    @Test public void seekMappingClampsAndDoesNotOverflowLongDurations() {
        assertEquals(47_040, ShitTokInteractionPolicy.targetTime(140_000, 336, 1000));
        assertEquals(0, ShitTokInteractionPolicy.targetTime(140_000, -4, 1000));
        assertEquals(140_000, ShitTokInteractionPolicy.targetTime(140_000, 2000, 1000));
        assertEquals(0, ShitTokInteractionPolicy.targetTime(-1, 500, 1000));
        assertEquals(0, ShitTokInteractionPolicy.targetTime(100, 500, 0));
        assertEquals(Long.MAX_VALUE / 2, ShitTokInteractionPolicy.targetTime(Long.MAX_VALUE, 500, 1000));
    }
    @Test public void relativeTravelClampsAndImmediateReversalsWorkInBothDirections() {
        assertEquals(1, ShitTokInteractionPolicy.scrubFraction(.9, 200, 400, false), .001);
        assertEquals(.95, ShitTokInteractionPolicy.scrubFraction(1, -20, 400, false), .001);
        assertEquals(0, ShitTokInteractionPolicy.scrubFraction(.1, 200, 400, true), .001);
        assertEquals(.2, ShitTokInteractionPolicy.scrubFraction(.1, -40, 400, true), .001);
        assertEquals(.7, ShitTokInteractionPolicy.scrubFraction(.7, 100, 0, false), .001);
    }
}
