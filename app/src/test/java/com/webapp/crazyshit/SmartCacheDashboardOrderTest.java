package com.webapp.crazyshit;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.Collections;
public class SmartCacheDashboardOrderTest {
    @Test public void newCompletionsAppendWithoutReorderingExistingCards(){
        assertEquals(Arrays.asList("a","b","c","new"),SmartCacheDashboardOrder.retain(Arrays.asList("a","b","c"),Arrays.asList("new","c","a","b")));
    }
    @Test public void removalPreservesSurvivorsAndDeduplicates(){
        assertEquals(Arrays.asList("b","c","d"),SmartCacheDashboardOrder.retain(Arrays.asList("a","b","c"),Arrays.asList("d","c","b","d")));
        assertEquals(Collections.emptyList(),SmartCacheDashboardOrder.retain(Arrays.asList("a"),Collections.emptyList()));
    }
    @Test public void waitingForAndroidIsQueued(){
        assertEquals("Queued",SmartCachePresentation.label("Waiting","Waiting for Android to start preparation",false,false,0,0));
    }
}
