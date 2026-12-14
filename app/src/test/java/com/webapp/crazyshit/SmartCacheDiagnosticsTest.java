package com.webapp.crazyshit;

import com.webapp.crazyshit.SmartCacheDiagnostics.*;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class SmartCacheDiagnosticsTest {
    @Test public void terminalSummaryPreservesRootCauseAndRedactsSecrets() throws Exception {
        JSONObject job = new JSONObject().put("status", "Waiting").put("retryCount", 2)
                .put("profile","https://fapello.com/private?token=secret").put("title", "private");
        Failure error = SmartCacheDiagnostics.classify(Provider.UNKNOWN, Stage.DISCOVERY,
                new java.util.concurrent.ExecutionException(new FapelloSourceException(
                        FapelloSourceException.Reason.RATE_LIMITED, 429, "secret Cookie: private", null)));
        SmartCacheDiagnostics.checkpoint(job, error);
        assertTrue(SmartCacheDiagnostics.failed(job));
        assertFalse(job.getJSONObject(SmartCacheDiagnostics.FIELD).toString().contains("private"));
        job = new JSONObject(job.toString()).put("status", "Partial").put("items", 55)
                .put("retryCount", 3).put("detail", "source pagination incomplete");
        SmartCacheDiagnostics.checkpoint(job, null);
        String report = SmartCacheDiagnostics.report(job);
        for (String expected : new String[]{"FAPELLO","DISCOVERY","HTTP: 429","RATE_LIMITED","Retries: 3",
                java.time.Instant.ofEpochMilli(error.time()).toString()}) assertTrue(report, report.contains(expected));
        assertFalse(report.contains("private"));
        assertFalse(report.contains("secret"));
        assertTrue(SmartCacheDiagnostics.failed(job));
        assertEquals(55,job.getInt("items"));
        job.put("status","Ready");
        SmartCacheDiagnostics.checkpoint(job, null);
        assertFalse(job.has(SmartCacheDiagnostics.FIELD));
        assertFalse(SmartCacheDiagnostics.failed(job));
    }

    @Test public void nestedNetworkCauseAndForgedRecordAreSafe() throws Exception {
        Failure error = SmartCacheDiagnostics.classify(Provider.BUNKR, Stage.THUMBNAIL,
                new java.io.IOException("https://private",new java.net.UnknownHostException("private")));
        assertEquals(Reason.DNS_FAILURE, error.reason());
        JSONObject job = new JSONObject().put("status","Failed").put("detail","private");
        SmartCacheDiagnostics.checkpoint(job, error);
        job.getJSONObject(SmartCacheDiagnostics.FIELD).put("stage","private").put("reason","private")
                .put("provider","private").put("http",99999);
        String report = SmartCacheDiagnostics.report(job);
        assertFalse(report.contains("private"));
        assertTrue(report.contains("HTTP: unavailable"));
    }

    @Test public void callbackIsBoundToLiveWorkerAndGenericFailuresDoNotEraseHttp() {
        String token = "diagnostics";
        SmartCacheFeedback.begin(token);
        try {
            SmartCacheFeedback.diagnose(token,Provider.ONLYHAVEN,Stage.PAGE,
                    new java.io.IOException("OnlyHaven HTTP 503 secret"));
            SmartCacheFeedback.diagnose(token,Provider.UNKNOWN,Stage.PREPARATION,new Exception());
            assertEquals(503, SmartCacheFeedback.diagnostic(token).http());
            assertEquals(Provider.ONLYHAVEN, SmartCacheFeedback.diagnostic(token).provider());
        } finally { SmartCacheFeedback.end(token); }
        assertNull(SmartCacheFeedback.diagnostic(token));
    }

    @Test public void unsupportedAndStorageFailuresHaveSpecificStages() throws Exception {
        JSONObject job = new JSONObject().put("status","Partial").put("unsupported",true);
        SmartCacheDiagnostics.checkpoint(job, null);
        assertTrue(SmartCacheDiagnostics.report(job).contains("UNSUPPORTED_ARTWORK"));
        Failure write = SmartCacheDiagnostics.classify(Provider.BUNKR, Stage.THUMBNAIL,
                new java.io.IOException("Preview cache write failed"));
        assertEquals(Stage.STORAGE, write.stage());
        assertEquals(Reason.WRITE_FAILED, write.reason());
    }
}
