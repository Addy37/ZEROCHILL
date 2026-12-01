package com.webapp.crazyshit;

import org.junit.Test;
import static org.junit.Assert.*;

public class SmartCacheFeedbackTest {
    @Test public void estimatesRequireKnownTotalAndObservedProgress() {
        SmartCacheFeedback.Sample s = new SmartCacheFeedback.Sample();
        s.observe(false,100,0,0);
        assertEquals(-1,s.seconds(1000));
        s.observe(true,100,20,1000);
        s.observe(true,100,22,4000);
        assertEquals(-1,s.seconds(4000));
        s.observe(true,100,30,11000);
        assertEquals(70,s.seconds(11000));
        assertEquals(-1,s.seconds(42000));
    }
    @Test public void resetForChangedTotalRetryAndPause() {
        SmartCacheFeedback.Sample s = new SmartCacheFeedback.Sample();
        s.observe(true,100,0,0);
        s.observe(true,100,20,10000);
        assertEquals(40,s.seconds(10000));
        s.observe(true,120,21,11000);
        assertEquals(-1,s.seconds(11000));
        s.observe(true,120,41,21000);
        s.observe(true,120,0,22000);
        assertEquals(-1,s.seconds(22000));
        s.resetEstimate();
        assertEquals(-1,s.seconds(23000));
    }
    @Test public void repeatedConnectionErrorsNotOneSlowRequestAndRateLimitSeparate() {
        SmartCacheFeedback.Sample s = new SmartCacheFeedback.Sample();
        s.failed(false,0);
        assertEquals("",s.connection(1000));
        s.failed(false,2000);
        assertEquals("Slow or unstable source connection",s.connection(2000));
        s.failed(true,3000);
        assertEquals("Source rate limited",s.connection(3000));
        s.succeeded();s.succeeded();s.succeeded();
        assertEquals("Source rate limited",s.connection(4000));
        assertEquals("",s.connection(33001));
        assertTrue(SmartCacheFeedback.networkFailure(new java.net.SocketTimeoutException(),0));
        assertFalse(SmartCacheFeedback.networkFailure(new java.util.concurrent.TimeoutException(),0));
        assertFalse(SmartCacheFeedback.networkFailure(new java.io.IOException("disk"),0));
    }
    @Test public void roundedTimesAvoidFalsePrecision() {
        assertEquals("Less than a minute",SmartCacheFeedback.duration(1));
        assertEquals("About 3 min",SmartCacheFeedback.duration(121));
        assertEquals("About 2 hr",SmartCacheFeedback.duration(3601));
    }
}
