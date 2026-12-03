package com.webapp.crazyshit;
import org.junit.Test;
import static org.junit.Assert.*;

public class SmartCacheNotificationCadenceTest {
    @Test public void ordinaryUpdatesAreCoalescedAndMajorTransitionsImmediate(){
        assertEquals(0,SmartCacheNotificationCadence.delay(1000,-1,false));
        assertEquals(3990,SmartCacheNotificationCadence.delay(1010,1000,false));
        assertEquals(0,SmartCacheNotificationCadence.delay(5000,1000,false));
        assertEquals(0,SmartCacheNotificationCadence.delay(1010,1000,true));
    }
    @Test public void queuedRowsDoNotPretendToBeAlmostFinished(){
        assertEquals("Queued",SmartCachePresentation.label("Waiting","Waiting for preparation slot",false,false,99,100));
        assertEquals("Waiting for Wi-Fi",SmartCachePresentation.label("Waiting","Waiting for Wi-Fi",false,false,99,100));
        assertEquals(-1f,SmartCachePresentation.visibleFraction("Waiting","Preparing thumbnails",99,100,true),0f);
        assertEquals(.99f,SmartCachePresentation.visibleFraction("Preparing thumbnails","Preparing thumbnails",99,100,false),.001f);
    }
    @Test public void processedIncludesTerminalOutcomesNotJustSuccess(){
        assertEquals(43,SmartCachePresentation.processed(164,117,4));
        assertEquals(0,SmartCachePresentation.processed(164,165,4));
    }
}
