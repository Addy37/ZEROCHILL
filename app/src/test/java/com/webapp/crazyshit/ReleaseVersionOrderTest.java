package com.webapp.crazyshit;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReleaseVersionOrderTest {
    @Test public void overdriveUpgradesStableAndApprovedBeta() {
        assertTrue(ReleaseVersionOrder.compare("v9.0.0", "8.0.0") > 0);
        assertTrue(ReleaseVersionOrder.compare("v9.0.0", "8.4.0-beta.44") > 0);
        assertTrue(ReleaseVersionOrder.compare("8.4.0-beta.44", "9.0.0") < 0);
    }

    @Test public void stableFollowsEveryBetaOfTheSameRelease() {
        assertTrue(ReleaseVersionOrder.compare("8.0.0", "8.0.0-beta.9") > 0);
        assertTrue(ReleaseVersionOrder.compare("8.0.0-beta.10", "8.0.0") < 0);
        assertTrue(ReleaseVersionOrder.compare("8.0.0", "7.7.2") > 0);
        assertTrue(ReleaseVersionOrder.compare("8.0.0-beta.9", "7.7.2") > 0);
    }

    @Test public void preservesNumberedCandidateAndPatchOrder() {
        assertTrue(ReleaseVersionOrder.compare("8.0.0-beta.9", "8.0.0-beta.8") > 0);
        assertTrue(ReleaseVersionOrder.compare("8.0.0-beta.10", "8.0.0-beta.9") > 0);
        assertTrue(ReleaseVersionOrder.compare("8.0.1-beta.1", "8.0.0") > 0);
        assertTrue(ReleaseVersionOrder.compare("8.0.1", "8.0.0") > 0);
        assertTrue(ReleaseVersionOrder.compare("7.1.1-test.2-polish", "7.1.1-test.1") > 0);
        assertTrue(ReleaseVersionOrder.compare("7.1.1", "7.1.1-test.2-polish") > 0);
        assertEquals(0, ReleaseVersionOrder.compare("v8.0.0+build.123", "8.0.0"));
    }
}
