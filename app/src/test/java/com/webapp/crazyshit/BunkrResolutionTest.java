package com.webapp.crazyshit;

import static org.junit.Assert.*;

import android.app.Application;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.HttpDataSource;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.HttpStatusException;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowSystemClock;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, shadows = BunkrResolutionTest.Wire.class)
public class BunkrResolutionTest {
    static final String PAGE = "https://bunkr.cr/f/sample";
    static final String CDN = "https://c3mb-b.cdn.cr/storage/media/movie%20name.mp4?quality=original";
    private static final String MAINTENANCE_NOTICE =
            "<p>The server hosting this file is <strong>temporarily unavailable</strong> for maintenance. "
            + "Playback and downloads are disabled while maintenance is in progress. "
            + "Please check back again later.</p>";
    static final String MAINTENANCE_FILE_PAGE =
            "<title>Example.mp4</title><h1>Example.mp4</h1><button disabled>Download unavailable</button>"
            + "<section><h2>Server under maintenance</h2>" + MAINTENANCE_NOTICE + "</section>";

    @Implements(value = Jsoup.class, isInAndroidSdk = false)
    public static class Wire {
        static String html;
        static boolean signFails, legacyWorks;
        static int signStatus;
        static int legacyRequests;
        static boolean signerChallenge;
        static boolean legacyChallenge;
        static boolean truncated;
        static String legacyBody;
        static String redirectedPage;
        static int signRequests;
        static String signRequest;
        static Map<String, String> signHeaders;
        static int pageRequests;
        static int pageStatus;
        static boolean transportFails;
        static String indexBody;
        static int indexStatus;
        static int indexRequests;
        @Implementation protected static Connection connect(String url) {
            Map<String, String> headers = new LinkedHashMap<>();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                        if ("get".equals(method.getName())) {
                            pageRequests++;
                            if (pageStatus != 0) throw new HttpStatusException("upstream", pageStatus, url);
                            if (transportFails) throw new IOException("connection timed out");
                            return Jsoup.parse(html, redirectedPage == null ? url : redirectedPage);
                        }
                        if ("header".equals(method.getName()) && args.length == 2)
                            headers.put((String) args[0], (String) args[1]);
                        if ("execute".equals(method.getName())) {
                            final String response;
                            if (url.startsWith("https://bunkrsearch.link/api/search?")) {
                                indexRequests++;
                                if (indexStatus != 0 && indexStatus != 200)
                                    throw new HttpStatusException("index denied", indexStatus, url);
                                if (transportFails) throw new IOException("connection timed out");
                                response = indexBody;
                            } else if (url.contains("/sign?")) {
                                signRequests++;
                                signRequest = url;
                                signHeaders = headers;
                                if (signStatus != 0) throw new HttpStatusException("denied", signStatus, url);
                                if (signFails) throw new IOException("sign unavailable");
                                response = signerChallenge ? "<title>Checkpoint Sentinel</title>Verify you are human"
                                        : "{\"token\":\"a+b/=\",\"ex\":\"2000000000\"}";
                            } else if (url.contains("/api/_001_v2")) {
                                legacyRequests++;
                                if (!legacyWorks && !legacyChallenge) throw new IOException("legacy unavailable");
                                response = legacyChallenge ? "<title>Checkpoint Sentinel</title>Verify you are human"
                                        : legacyBody;
                            } else throw new AssertionError("Unexpected request: " + url);
                            return Proxy.newProxyInstance(Connection.Response.class.getClassLoader(),
                                    new Class<?>[]{Connection.Response.class}, (r, m, a) -> {
                                        if ("body".equals(m.getName()) || "readBody".equals(m.getName())) {
                                            if (truncated) {
                                                assertEquals("readBody", m.getName());
                                                throw new java.io.EOFException("response interrupted");
                                            }
                                            return response;
                                        }
                                        return "statusCode".equals(m.getName()) ? 200 : null;
                                    });
                        }
                        if (method.getReturnType().isInstance(proxy)) return proxy;
                        return null;
                    });
        }
    }

    @Before public void reset() {
        BunkrMaintenance.retry(PAGE);
        Wire.signFails = false;
        Wire.signStatus = 0;
        Wire.legacyRequests = 0;
        Wire.signRequests = 0;
        Wire.signerChallenge = false;
        Wire.legacyChallenge = false;
        Wire.truncated = false;
        Wire.legacyBody = "{\"url\":\"https://legacy.cdn.cr/old.mp4\"}";
        Wire.redirectedPage = null;
        Wire.pageRequests = 0;
        Wire.pageStatus = 0;
        Wire.transportFails = false;
        Wire.indexBody = "{\"page\":1,\"pages\":0,\"results\":[]}";
        Wire.indexStatus = 0;
        Wire.indexRequests = 0;
        Wire.legacyWorks = false;
        Wire.signHeaders = new LinkedHashMap<>();
        Wire.html = "<h1>Example.mp4</h1><div data-file-id='123'></div><script>"
                + "var videoCoverUrl='https://static.scdn.st/thumbs/movie.mp4_grid.png';"
                + "var jsCDN='" + CDN + "';var signUrl='https://glb-apisign.cdn.cr/sign';</script>";
    }

    @Test public void creatorFileClocksAndPublicationDatesUseOnlyTheAlbumListing() throws Exception {
        Wire.html = """
                <script>window.albumFiles = [
                    {id: 1, slug:'movie-a', original:'Example.mp4', duration:123, createdAt:'2025-09-03T02:03:04Z', size: 500},
                    {id: 2, slug:'movie-b', original:'Other.mp4', size: 600}
                ];</script>
                """;
        java.util.List<NativeContentItem> items = new BunkrRepository().fetchAlbum(null,
                "https://bunkr.cr/a/fixture", 1);
        assertEquals(2, items.size());
        assertEquals("2:03", GalleryDuration.label(items.get(0)));
        assertEquals(java.time.Instant.parse("2025-09-03T02:03:04Z").toEpochMilli(), items.get(0).publishedAtMillis);
        assertEquals("", GalleryDuration.label(items.get(1)));
        assertEquals(0, items.get(1).publishedAtMillis);
        assertEquals(1, Wire.pageRequests);
        assertEquals(0, Wire.signRequests + Wire.legacyRequests);
    }

    @Test public void albumLinkWithSeparateClockStillClassifiesTheFilename() throws Exception {
        Wire.html = "<a href='/f/shortslug'>Summer.mp4 <span class='duration'>0:25</span></a>";
        java.util.List<NativeContentItem> items = new BunkrRepository().fetchAlbum(null,
                "https://bunkr.cr/a/fixture", 1);
        assertEquals(1, items.size());
        assertEquals("Summer.mp4", items.get(0).title);
        assertEquals("0:25", GalleryDuration.label(items.get(0)));
        assertEquals(1, Wire.pageRequests);
    }

    @Test public void recoveryOnlyDiscardsTheBaddieHubStreamThatActuallyFailed() throws Exception {
        String page = "https://baddiehub.com/fixture-expired/";
        String expired = "https://cdn.baddiehub.com/old.mp4?token=old";
        String fresh = "https://cdn.baddiehub.com/new.mp4?token=new";
        try {
            Wire.html = "<video src='" + expired + "'></video>";
            assertEquals(expired, new BaddieHubRepository().resolvePlayable(null, page).mediaUrl);
            Wire.html = "<video src='" + fresh + "'></video>";
            assertEquals(expired, new BaddieHubRepository().resolvePlayable(null, page).mediaUrl);
            assertEquals(1, Wire.pageRequests);
            assertEquals(fresh, PlaybackRecovery.refresh(null, page, expired, null).mediaUrl);
            assertEquals(2, Wire.pageRequests);
            assertEquals(fresh, PlaybackRecovery.refresh(null, page, expired, null).mediaUrl);
            assertEquals(2, Wire.pageRequests);
            assertEquals(0, Wire.signRequests + Wire.legacyRequests);
        } finally {
            BaddieHubRepository.discardFailedStream(page, expired);
            BaddieHubRepository.discardFailedStream(page, fresh);
        }
    }

    @Test public void resolvesModernPageWithEncodedSigningPathAndRetainedCdnQuery() throws Exception {
        CrazyShitRepository.StreamInfo stream = PlayableSourceRouter.resolve(null, PAGE);
        assertEquals(CDN + "&token=a%2Bb%2F%3D&ex=2000000000", stream.mediaUrl);
        assertEquals("/storage/media/movie name.mp4",
                android.net.Uri.parse(Wire.signRequest).getQueryParameter("path"));
        assertEquals(PAGE, stream.requestReferer);
        assertEquals("https://bunkr.cr", Wire.signHeaders.get("Origin"));
        assertFalse(Wire.signHeaders.containsKey("Cookie"));
    }

    @Test public void legacyDownloadApiSurvivesSignerFailure() throws Exception {
        Wire.signFails = true;
        Wire.legacyWorks = true;
        CrazyShitRepository.StreamInfo stream = new BunkrRepository().resolvePlayable(null, PAGE);
        assertEquals("https://legacy.cdn.cr/old.mp4", stream.mediaUrl);
        assertEquals("https://dl.bunkr.cr/file/123", stream.requestReferer);
    }

    @Test public void interruptedSigningAndDownloadResponsesRemainCheckedFailures() {
        Wire.legacyWorks = true;
        Wire.truncated = true;
        assertThrows(java.io.EOFException.class, () -> new BunkrRepository().resolvePlayable(null, PAGE));
        assertTrue(Wire.signRequests > 0);
        assertTrue(Wire.legacyRequests > 0);
    }

    private static PlaybackException packetFailure() {
        return new PlaybackException("Source error", new IOException("transport",
                new javax.net.ssl.SSLException("Unable to parse TLS packet header")),
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED);
    }

    @Test public void malformedTlsPacketUsesANewSignedHostWhenTheProviderRotatesIt() throws Exception {
        String other = CDN.replace("c3mb-b", "other");
        Wire.html = Wire.html.replace(CDN, other);
        CrazyShitRepository.StreamInfo recovered = PlaybackRecovery.refresh(null, PAGE, CDN, packetFailure());
        assertEquals(other + "&token=a%2Bb%2F%3D&ex=2000000000", recovered.mediaUrl);
        assertEquals(PAGE, recovered.requestReferer);
        assertEquals(1, Wire.pageRequests);
        assertEquals(1, Wire.signRequests);
        assertEquals(0, Wire.legacyRequests);
    }

    @Test public void tlsRefreshSkipsFailedHostAndUsesTheSameFilesOfficialDownloadResponse() throws Exception {
        Wire.legacyWorks = true;
        Wire.legacyBody = "{\"mediafiles\":\"https://another.scdn.st\",\"path\":\"/storage/movie.mp4\"}";
        String failed = CDN + "&token=secret&ex=2000000000";
        ZeroChillDiagnostics.initialize(org.robolectric.RuntimeEnvironment.getApplication());
        CrazyShitRepository.StreamInfo recovered = PlaybackRecovery.refresh(null, PAGE, failed, packetFailure());
        assertEquals("https://another.scdn.st/storage/movie.mp4?token=a%2Bb%2F%3D&ex=2000000000",
                recovered.mediaUrl);
        assertEquals("https://dl.bunkr.cr/file/123", recovered.requestReferer);
        assertEquals(1, Wire.pageRequests);
        assertEquals(1, Wire.legacyRequests);
        assertEquals(1, Wire.signRequests);
        assertEquals("https://dl.bunkr.cr", Wire.signHeaders.get("Origin"));
        String report = ZeroChillDiagnostics.report();
        assertTrue(report.contains("BUNKR_TLS_REFRESH BUNKR value=1"));
        assertTrue(report.contains("BUNKR_TLS_ALTERNATE BUNKR value=1"));
        for (String forbidden : new String[]{"secret", "https://", "sample", "scdn.st", "movie.mp4"})
            assertFalse(report.contains(forbidden));
        String copied = BunkrPlaybackDiagnostics.report("refresh", PAGE, failed, packetFailure(),
                null, Player.STATE_IDLE, 0);
        assertTrue(copied.contains("secure connection"));
        assertFalse(copied.contains("secret"));
    }

    @Test public void tlsRefreshRejectsSameOrUnsafeCdnAndNeverFallsBackToScriptUrls() {
        Wire.legacyWorks = true;
        Wire.html += "<video src='https://other.cdn.cr/wrong.mp4'></video>";
        ZeroChillDiagnostics.initialize(org.robolectric.RuntimeEnvironment.getApplication());
        for (String url : new String[]{"https://C3MB-B.cdn.cr/file.mp4?token=other",
                "http://other.cdn.cr/file.mp4", "https://other.cdn.cr.invalid/file.mp4",
                "https://wrong@other.cdn.cr/file.mp4", "https://other.cdn.cr:444/file.mp4",
                "https://other.cdn.cr/maint.mp4", "https://other.cdn.cr/poster.jpg"}) {
            Wire.legacyBody = "{\"url\":\"" + url + "\"}";
            Wire.legacyRequests = 0;
            assertThrows(IOException.class, () -> PlaybackRecovery.refresh(null, PAGE, CDN, packetFailure()));
            assertEquals(1, Wire.legacyRequests);
            assertEquals(0, Wire.signRequests);
        }
        assertTrue(ZeroChillDiagnostics.report().contains("BUNKR_TLS_ALTERNATE BUNKR value=0"));
    }

    @Test public void tlsRefreshStopsOnDenialsAndRejectsMisdirectedFilePages() {
        Wire.legacyWorks = true;
        Wire.redirectedPage = "https://bunkr.cr/f/different";
        assertThrows(IOException.class, () -> PlaybackRecovery.refresh(null, PAGE, CDN, packetFailure()));
        Wire.redirectedPage = null;
        Wire.html = Wire.html.replace("c3mb-b", "different");
        Wire.signStatus = 403;
        PlaybackException tls = packetFailure();
        HttpStatusException denied = assertThrows(HttpStatusException.class,
                () -> PlaybackRecovery.refresh(null, PAGE, CDN, tls));
        assertEquals(1, Wire.signRequests);
        assertEquals(0, Wire.legacyRequests);
        String report = BunkrPlaybackDiagnostics.report("refresh", PAGE + "?id=page-secret",
                CDN + "&token=media-secret", tls, new IOException("token=wrapper-secret", denied),
                Player.STATE_IDLE, 0);
        assertTrue(report.contains("Bunkr denied this playback request (HTTP 403)"));
        assertTrue(report.contains("open the Bunkr page"));
        assertFalse(report.contains("secure connection"));
        assertTrue(report.contains("javax.net.ssl.SSLException"));
        assertFalse(report.contains("secret"));
        assertFalse(report.contains("quality=original"));
        assertFalse(report.contains("path="));
    }

    @Test public void normalNetworkFailureStillRefreshesTheOriginalSignedHost() throws Exception {
        PlaybackException error = new PlaybackException("Source error", new java.net.SocketTimeoutException(),
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT);
        assertTrue(PlaybackRecovery.refresh(null, PAGE, CDN, error).mediaUrl.startsWith(CDN));
        assertEquals(1, Wire.signRequests);
        assertEquals(0, Wire.legacyRequests);
    }

    @Test public void signerFailureCannotTurnGridArtworkOrUnsignedCdnIntoPlayable() {
        Wire.signFails = true;
        assertThrows(IOException.class, () -> new BunkrRepository().resolvePlayable(null, PAGE));
    }

    @Test public void signerFailureCannotReturnUnsignedVideoElement() {
        Wire.signFails = true;
        Wire.html += "<video><source src='" + CDN + "'></video>";
        assertThrows(IOException.class, () -> new BunkrRepository().resolvePlayable(null, PAGE));
    }

    @Test public void deniedSearchIsNotAutomaticallyRetried() {
        for (int status : new int[]{401, 403, 429}) {
            Wire.indexRequests = 0;
            Wire.indexStatus = status;
            assertThrows(HttpStatusException.class, () ->
                    new BunkrRepository().searchAlbums(null, "example", 1));
            assertEquals(1, Wire.indexRequests);
            assertEquals(0, Wire.pageRequests);
        }
    }

    @Test public void deniedFileDoesNotCycleThroughMirrorOrigins() {
        Wire.pageStatus = 403;
        HttpStatusException error = assertThrows(HttpStatusException.class, () ->
                new BunkrRepository().resolvePlayable(null, PAGE));
        assertFalse(BunkrMaintenance.isConfirmed(error));
        assertFalse(BunkrMaintenance.isKnown(PAGE));
        assertEquals(1, Wire.pageRequests);
    }

    @Test public void signingDenialDoesNotFallBackToLegacyOrUnsignedVideo() {
        Wire.signStatus = 403;
        Wire.legacyWorks = true;
        Wire.html += "<video src='" + CDN + "'></video>";
        HttpStatusException denied = assertThrows(HttpStatusException.class, () ->
                new BunkrRepository().resolvePlayable(null, PAGE));
        assertEquals(1, Wire.signRequests);
        assertEquals(0, Wire.legacyRequests);
        String report = BunkrPlaybackDiagnostics.report("resolve", PAGE, "", null, denied,
                Player.STATE_IDLE, 0);
        assertTrue(report.contains("Bunkr denied this playback request (HTTP 403)"));
        assertTrue(report.contains("open the Bunkr page"));
        assertFalse(report.contains(Wire.signRequest));
    }

    @Test public void forbiddenGuidanceRequiresATypedCurrentDenialAndASecurePageToOpen() {
        HttpStatusException denied = new HttpStatusException("token=raw-secret", 403, PAGE + "?id=secret");
        String report = BunkrPlaybackDiagnostics.report("resolve", "http://bunkr.cr/f/sample", "",
                null, denied, Player.STATE_IDLE, 0);
        assertTrue(report.contains("HTTP 403"));
        assertTrue(report.contains("Try again later."));
        assertFalse(report.contains("open the Bunkr page"));
        assertFalse(report.contains("secret"));

        IOException deep = denied;
        for (int i = 0; i < 8; i++) deep = new IOException("outer", deep);
        for (IOException cause : new IOException[]{deep, new IOException("403"),
                new HttpStatusException("403", 429, PAGE)}) {
            String tls = BunkrPlaybackDiagnostics.report("refresh", PAGE, CDN, packetFailure(),
                    cause, Player.STATE_IDLE, 0);
            assertTrue(tls.contains("A secure connection to the video server failed."));
            assertFalse(tls.contains("Bunkr denied"));
        }
    }

    @Test public void playerDenialDoesNotObscureALaterRefreshFailureOrExposeRequestDetails() {
        HttpDataSource.InvalidResponseCodeException denied = new HttpDataSource.InvalidResponseCodeException(
                403, "Denied", null, java.util.Collections.emptyMap(),
                new DataSpec(android.net.Uri.parse(CDN)), new byte[0]);
        PlaybackException player = new PlaybackException("token=player-secret", denied,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS);
        String initial = BunkrPlaybackDiagnostics.report("player-denied", PAGE, CDN, player,
                null, Player.STATE_IDLE, 0);
        assertTrue(initial.contains("HTTP 403"));
        assertFalse(initial.contains("player-secret"));
        String current = BunkrPlaybackDiagnostics.report("refresh", PAGE, CDN, player,
                new java.net.SocketTimeoutException(), Player.STATE_IDLE, 0);
        assertTrue(current.contains("SocketTimeoutException"));
        assertFalse(current.contains("Bunkr denied"));
        assertFalse(current.contains("player-secret"));
    }

    @Test public void verificationHtmlDoesNotCycleThroughMirrorOrigins() {
        Wire.html = "<title>Checkpoint Sentinel</title><p>Verify you are human</p>"
                + MAINTENANCE_NOTICE;
        IOException error = assertThrows(IOException.class, () ->
                new BunkrRepository().resolvePlayable(null, PAGE));
        assertFalse(BunkrMaintenance.isConfirmed(error));
        assertFalse(BunkrMaintenance.isKnown(PAGE));
        assertEquals(1, Wire.pageRequests);
    }

    @Test public void fileMaintenanceShortCircuitsRepeatPlaybackAcrossMirrors() {
        Wire.html += MAINTENANCE_NOTICE;
        BunkrRepository repository = new BunkrRepository();
        IOException error = assertThrows(BunkrMaintenance.UnavailableException.class,
                () -> repository.resolvePlayable(null, PAGE));
        assertTrue(BunkrMaintenance.isConfirmed(new IllegalStateException(error)));
        String mirror = "https://bunkr.fi/f/sample?from=album#bunkr-page";
        assertTrue(BunkrMaintenance.isKnown(mirror));
        assertFalse(BunkrMaintenance.isKnown("https://bunkr.cr/f/Sample"));
        assertFalse(BunkrMaintenance.isKnown("https://other.example/f/sample"));
        assertThrows(BunkrMaintenance.UnavailableException.class,
                () -> PlayableSourceRouter.resolve(null, mirror));
        assertEquals(1, Wire.pageRequests);
        assertEquals(0, Wire.signRequests);
        assertEquals(0, Wire.legacyRequests);
    }

    @Test public void fileNoticeTakesPrecedenceOverMaintenanceHeading() {
        Wire.html = MAINTENANCE_FILE_PAGE;
        assertThrows(BunkrMaintenance.UnavailableException.class, () ->
                PlayableSourceRouter.resolve(null, PAGE));
        assertTrue(BunkrMaintenance.isKnown(PAGE));
        assertEquals(1, Wire.pageRequests);
        assertEquals(0, Wire.signRequests);
        assertEquals(0, Wire.legacyRequests);
    }

    @Test public void maintenanceExpiresAndPlaybackRecoversNormally() throws Exception {
        String healthy = Wire.html;
        Wire.html += MAINTENANCE_NOTICE;
        BunkrRepository repository = new BunkrRepository();
        assertThrows(BunkrMaintenance.UnavailableException.class,
                () -> repository.resolvePlayable(null, PAGE));
        Wire.html = healthy;
        ShadowSystemClock.advanceBy(Duration.ofMinutes(4));
        assertEquals(60_000, BunkrMaintenance.remainingMillis(PAGE));
        assertThrows(BunkrMaintenance.UnavailableException.class,
                () -> repository.resolvePlayable(null, PAGE));
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
        assertFalse(BunkrMaintenance.isKnown(PAGE));
        assertTrue(repository.resolvePlayable(null, PAGE).mediaUrl.startsWith(CDN));
        assertEquals(2, Wire.pageRequests);
        assertEquals(1, Wire.signRequests);
    }

    @Test public void artworkRepairRecordsMaintenanceAndExplicitRetryCanRecover() throws Exception {
        String healthy = Wire.html;
        String artwork = "https://static.scdn.st/thumbs/movie.jpg";
        Wire.html = "<meta property='og:image' content='" + artwork + "'>" + MAINTENANCE_NOTICE;
        BunkrRepository repository = new BunkrRepository();
        assertEquals(artwork, repository.fetchFileArtwork(null, PAGE, ""));
        assertTrue(BunkrMaintenance.isKnown(PAGE));
        assertThrows(BunkrMaintenance.UnavailableException.class,
                () -> repository.resolvePlayable(null, PAGE));
        assertEquals(1, Wire.pageRequests);

        Wire.html = healthy;
        BunkrMaintenance.retry(PAGE);
        assertFalse(BunkrMaintenance.isKnown(PAGE));
        assertTrue(repository.resolvePlayable(null, PAGE).mediaUrl.startsWith(CDN));
        assertEquals(2, Wire.pageRequests);
    }

    @Test public void maintenancePlaceholderRequiresActualPlayerSource() throws Exception {
        String placeholder = "https://static.scdn.st/maintenance-vid.mp4?fallback=1";
        String healthy = Wire.html;
        Wire.html = healthy + "<script>const fallback = '" + placeholder + "';</script>"
                + "<div hidden>" + MAINTENANCE_NOTICE + "</div>"
                + "<video hidden src='" + placeholder + "'></video>";
        BunkrRepository repository = new BunkrRepository();
        assertTrue(repository.resolvePlayable(null, PAGE).mediaUrl.startsWith(CDN));
        assertFalse(BunkrMaintenance.isKnown(PAGE));

        Wire.html = "<video><source src='" + placeholder + "'></video>";
        assertThrows(BunkrMaintenance.UnavailableException.class,
                () -> repository.resolvePlayable(null, PAGE));
        assertTrue(BunkrMaintenance.isKnown(PAGE));
    }

    @Test public void realPlayerSourceTakesPrecedenceOverPlaceholderAlternative() throws Exception {
        String video = "https://legacy.cdn.cr/movie.mp4";
        Wire.html = "<video><source src='https://static.bunkr.ru/maint.mp4'>"
                + "<source src='" + video + "'></video>";
        assertEquals(video, new BunkrRepository().resolvePlayable(null, PAGE).mediaUrl);
        assertFalse(BunkrMaintenance.isKnown(PAGE));
    }

    @Test public void onlyPositiveFileEvidenceMarksMaintenance() {
        BunkrRepository repository = new BunkrRepository();
        for (String page : new String[]{
                "<p>File not found</p><video src='https://static.bunkr.ru/maint.mp4'></video>",
                "<title>503 Service unavailable</title><p>Servers are currently under heavy load</p>",
                "<h2>Server under maintenance</h2>",
                "<p>The server is temporarily unavailable</p>",
                "<video src='https://external.example/maint.mp4'></video>",
                "<h1>Unsupported.avi</h1><video src='https://legacy.cdn.cr/movie.avi'></video>"}) {
            Wire.html = page;
            IOException error = assertThrows(IOException.class,
                    () -> repository.resolvePlayable(null, PAGE));
            assertFalse(BunkrMaintenance.isConfirmed(error));
            assertFalse(BunkrMaintenance.isKnown(PAGE));
        }
        Wire.transportFails = true;
        IOException error = assertThrows(IOException.class, () -> repository.resolvePlayable(null, PAGE));
        assertFalse(BunkrMaintenance.isConfirmed(error));
        assertFalse(BunkrMaintenance.isKnown(PAGE));
    }

    @Test public void filePageWithMediaExtensionAlsoChecksForMaintenance() {
        String slugWithExtension = PAGE + "-file.mp4";
        Wire.html = MAINTENANCE_NOTICE;
        assertThrows(BunkrMaintenance.UnavailableException.class,
                () -> new BunkrRepository().resolvePlayable(null, slugWithExtension));
        assertEquals(1, Wire.pageRequests);
    }

    @Test public void signerVerificationHtmlDoesNotRetryOrUseLegacyApi() {
        Wire.signerChallenge = true;
        Wire.legacyWorks = true;
        assertThrows(IOException.class, () -> new BunkrRepository().resolvePlayable(null, PAGE));
        assertEquals(1, Wire.signRequests);
        assertEquals(0, Wire.legacyRequests);
    }

    @Test public void legacyVerificationHtmlDoesNotSwitchApiEndpoints() {
        Wire.html = "<h1>Legacy.mp4</h1><div data-file-id='123'></div>";
        Wire.legacyChallenge = true;
        assertThrows(IOException.class, () -> new BunkrRepository().resolvePlayable(null, PAGE));
        assertEquals(1, Wire.legacyRequests);
    }

    @Test public void indexTransportFailureDoesNotFallBackToRetiredBalbumsSearch() {
        Wire.transportFails = true;
        assertThrows(IOException.class, () ->
                new BunkrRepository().searchAlbums(null, "example", 1));
        assertEquals(1, Wire.indexRequests);
        assertEquals(0, Wire.pageRequests);
    }

    @Test public void legacyEmbeddedVideoStillWorks() throws Exception {
        Wire.html = "<h1>Old movie</h1><video src='https://legacy.cdn.cr/movie.mp4'></video>";
        assertEquals("https://legacy.cdn.cr/movie.mp4",
                new BunkrRepository().resolvePlayable(null, PAGE).mediaUrl);
    }

    @Test public void browserChallengeIsNotReportedAsNoSearchResults() {
        Wire.indexBody = "<html><head><title>Checkpoint Sentinel</title></head><body>"
                + "Verify you are human before continuing.</body></html>";
        assertThrows(IOException.class, () ->
                new BunkrRepository().searchAlbums(null, "example", 1));
        assertEquals(1, Wire.indexRequests);
        assertEquals(0, Wire.pageRequests);
    }

    @Test public void currentSentinelTitleWithSeparatorIsNotAnEmptySearch() {
        Wire.indexBody = "<html><title>Checkpoint | Sentinel</title><body>Security checkpoint</body></html>";
        assertThrows(IOException.class, () ->
                new BunkrRepository().searchAlbums(null, "sample", 1));
        assertEquals(1, Wire.indexRequests);
        assertEquals(0, Wire.pageRequests);
    }

    @Test public void maintenance503PageIsNotReportedAsNoSearchResults() {
        Wire.indexBody = "<html><head><title>503 Service unavailable | BUNKR</title></head><body>"
                + "Our servers are currently under heavy load.</body></html>";
        assertThrows(IOException.class, () ->
                new BunkrRepository().searchAlbums(null, "example", 1));
    }

    @Test public void ordinaryEmptySearchCanStillReturnZeroResults() throws Exception {
        Wire.indexBody = "{\"page\":1,\"pages\":0,\"total\":0,\"results\":[]}";
        assertTrue(new BunkrRepository().searchAlbums(null, "example", 1).isEmpty());
        assertEquals(1, Wire.indexRequests);
        assertEquals(0, Wire.pageRequests);
    }

    @Test public void constrainedBunkrCdnIsNotPrewarmed() {
        assertTrue(BunkrRepository.shouldSkipMediaWarm(PAGE,
                "https://s1.scdn.st/storage/video.mp4?token=abc"));
        assertTrue(BunkrRepository.shouldSkipMediaWarm(PAGE,
                "https://scdn.st/file.mp4"));
        assertFalse(BunkrRepository.shouldSkipMediaWarm(PAGE,
                "https://c1.cdn.cr/storage/video.mp4?token=abc"));
        assertFalse(BunkrRepository.shouldSkipMediaWarm(
                "https://fapello.com/creator/123", "https://s1.scdn.st/storage/video.mp4"));
        assertFalse(BunkrRepository.shouldSkipMediaWarm(PAGE,
                "https://malicious-scdn.st/media.mp4"));
    }

    @Test public void cachedSignedStreamsExpireBeforeReuseButLegacyAndOtherSourcesRemain() {
        String signed = "https://media.cdn.cr/movie.mp4?token=abc&ex=2000000000";
        assertTrue(BunkrRepository.usableCachedPlayable(PAGE, signed, 1999999900L));
        assertFalse(BunkrRepository.usableCachedPlayable(PAGE, signed, 1999999990L));
        assertFalse(BunkrRepository.usableCachedPlayable(PAGE, signed, 2000000001L));
        assertFalse(BunkrRepository.usableCachedPlayable(PAGE, signed.replace("2000000000", "bad"), 1));
        assertTrue(BunkrRepository.usableCachedPlayable(PAGE, "https://legacy.cdn.cr/movie.mp4", 2000000001L));
        assertTrue(BunkrRepository.usableCachedPlayable("https://example.com/file", signed, 2000000001L));
    }
}
