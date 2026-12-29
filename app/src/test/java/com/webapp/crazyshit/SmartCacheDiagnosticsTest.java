package com.webapp.crazyshit;

import com.webapp.crazyshit.SmartCacheDiagnostics.*;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class SmartCacheDiagnosticsTest {
    @Test public void anotherFailedCatalogCannotHideARateLimitFromTheQueue() {
        java.io.IOException timeout = new java.net.SocketTimeoutException();
        java.io.IOException limited = new FapelloSourceException(
                FapelloSourceException.Reason.RATE_LIMITED, 429, "limited", null);
        java.io.IOException failure = BunkrCreatorGalleryRepository.catalogFailure(
                java.util.List.of(timeout, limited, new java.io.IOException()));
        assertEquals(120_000L, BunkrCreatorGalleryRepository.rateLimitDelay(failure));
        assertSame(limited, failure.getCause());
        assertEquals(2, failure.getSuppressed().length);
        assertEquals(0L, BunkrCreatorGalleryRepository.rateLimitDelay(
                BunkrCreatorGalleryRepository.catalogFailure(java.util.List.of(timeout))));
    }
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

    @Test public void missingPageEvidenceSurvivesCheckpointAndRejectsAmbiguousFailures() throws Exception {
        JSONObject cursor = new JSONObject().put("indexIncomplete", true)
                .put("missingProfileAt", 123456L).put("models", new org.json.JSONArray().put("fixture"));
        String saved = new JSONObject(cursor.toString()).toString();
        FapelloSourceException missing = BunkrCreatorGalleryRepository.missingProfileFailure(saved);
        assertNotNull(missing);
        assertEquals(FapelloSourceException.Reason.NOT_FOUND, missing.reason);
        assertEquals(404, missing.statusCode);
        assertEquals(123456L, BunkrCreatorGalleryRepository.missingProfileTime(saved));
        assertTrue(BunkrCreatorGalleryRepository.cursorIncomplete(saved));
        assertTrue(BunkrCreatorGalleryRepository.onlyPermanentFailure(saved));
        assertFalse(BunkrCreatorGalleryRepository.onlyPermanentFailure(
                cursor.put("otherFailure", true).toString()));
        assertFalse(BunkrCreatorGalleryRepository.onlyPermanentFailure(
                cursor.put("otherFailure", false).put("sourceUnavailable", true).toString()));
        assertFalse(BunkrCreatorGalleryRepository.onlyPermanentFailure(
                cursor.put("sourceUnavailable", false).put("coverageLimited", true).toString()));
        assertFalse(BunkrCreatorGalleryRepository.onlyPermanentFailure(
                cursor.put("coverageLimited", false).put("models", new org.json.JSONArray().put("a").put("b")).toString()));
        assertNull(BunkrCreatorGalleryRepository.missingProfileFailure("{\"indexIncomplete\":true}"));
        assertNull(BunkrCreatorGalleryRepository.missingProfileFailure("invalid"));
    }

    @Test public void confirmedOlderHttpEvidenceSupersedesGenericFallback() throws Exception {
        JSONObject job = new JSONObject().put("status", "Partial").put("detail", "Source pagination incomplete");
        SmartCacheDiagnostics.checkpoint(job, null);
        SmartCacheDiagnostics.checkpoint(job, new Failure(Provider.FAPELLO, Stage.PAGE,
                Reason.NOT_FOUND, 404, 123456L));
        Failure persisted = SmartCacheDiagnostics.persisted(job);
        assertEquals(404, persisted.http());
        assertEquals(Reason.NOT_FOUND, persisted.reason());
        assertEquals(123456L, persisted.time());
        assertTrue(SmartCacheDiagnostics.report(job).contains("HTTP: 404"));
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
