package com.webapp.crazyshit;

import org.junit.Test;
import static org.junit.Assert.*;

public class SmartCacheDashboardPresentationTest {
    @Test public void usableGalleriesAreIndependentOfFullPreparation() {
        assertTrue(SmartCachePresentation.browsable("Partial",120));
        assertTrue(SmartCachePresentation.browsable("Ready",120));
        assertFalse(SmartCachePresentation.browsable("Failed",0));
        assertEquals("15 of 164 favorites fully prepared",SmartCachePresentation.favoriteSummary(15,164));
        assertEquals("No favorite creators yet",SmartCachePresentation.favoriteSummary(0,0));
    }
    @Test public void batchStatusDoesNotClaimAllSelectedCreatorsCompleted() {
        assertEquals("Scan in progress · 8 remaining",SmartCachePresentation.batchSummary(false,false,8,12,20));
        assertEquals("Paused · 8 remaining",SmartCachePresentation.batchSummary(false,true,8,12,20));
        assertEquals("Scan finished · 12 of 20 completed",SmartCachePresentation.batchSummary(false,false,0,12,20));
        assertEquals("Scan stopped · 12 of 20 completed",SmartCachePresentation.batchSummary(true,false,8,12,20));
    }
    @Test public void diagnosticsDistinguishSourceSupportFromRetry() {
        assertEquals("Not supported by Smart Cache",SmartCachePresentation.coverageLabel("Unsupported"));
        assertEquals("Source needs another try",SmartCachePresentation.coverageLabel("Temporarily unavailable"));
        assertEquals("Preparation incomplete",SmartCachePresentation.coverageLabel("Needs repair or retry"));
    }
}
