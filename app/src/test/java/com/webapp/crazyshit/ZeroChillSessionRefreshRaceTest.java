package com.webapp.crazyshit;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Looper;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, shadows = {
        ZeroChillSessionRefreshRaceTest.SessionKeystore.class,
        ZeroChillSessionRefreshRaceTest.PushRegistration.class
})
@LooperMode(LooperMode.Mode.PAUSED)
public class ZeroChillSessionRefreshRaceTest {
    private static final String ALICE = "550e8400-e29b-41d4-a716-446655440000";
    private static final String BOB = "6ba7b810-9dad-41d1-80b4-00c04fd430c8";
    private static final String OLD_REFRESH = "shared-test-refresh-token";
    private static final String FOLLOW_TAG = "zerochill_follow:";
    private final ExecutorService worker = Executors.newCachedThreadPool();
    private Application app;

    @Implements(value = ZeroChillSessionStore.class, isInAndroidSdk = false)
    public static class SessionKeystore {
        @Implementation protected static SecretKey getOrCreateKey() {
            return new SecretKeySpec(new byte[16], "AES");
        }
    }

    @Implements(value = ZeroChillPushRegistration.class, isInAndroidSdk = false)
    public static class PushRegistration {
        static final List<String> events = new ArrayList<>();

        @Implementation protected static void onSessionAvailable(Context context) {
            events.add("available:" + ZeroChillSessionStore.currentUserId(context));
        }

        @Implementation protected static void onSessionClearing(Context context, String sessionJson) {
            events.add("cleared:" + ZeroChillPushRegistration.sessionCredentials(sessionJson).userId);
        }
    }

    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication();
        CreatorFavoriteStore.mergeNames(app, Set.of("guest favorite"));
        ZeroChillSessionStore.save(app, session(ALICE, "initial", OLD_REFRESH, 0));
        setAccountFavorites(ALICE, "alice favorite");
        cacheAccount(ALICE, "Alice");
        cacheNotificationChoice(ALICE, false);
        shadowOf(Looper.getMainLooper()).idle();
        PushRegistration.events.clear();
    }

    @After public void tearDown() {
        worker.shutdownNow();
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void lateSuccessCannotRestoreSignedOutSessionOrOwnership() throws Exception {
        try (PendingRefresh refresh = pauseRefresh(success(ALICE))) {
            ZeroChillAccountRepository.clearLocalSession(app);
            long signedOutEpoch = ZeroChillSessionStore.videoViewEpoch();
            refresh.assertSuperseded();

            assertEquals("", ZeroChillSessionStore.read(app));
            assertEquals(signedOutEpoch, ZeroChillSessionStore.videoViewEpoch());
            assertEquals(Set.of("guest favorite"), CreatorFavoriteStore.names(app));
            assertTrue(ZeroChillNotificationPreferences.cached(app).replies);
            assertFalse(ZeroChillNotificationPreferences.cachedForAccount(app, ALICE).replies);
            assertEquals("", AccountProfileCache.preferences(app).getString("owner", ""));
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(List.of("cleared:" + ALICE), PushRegistration.events);
        }
    }

    @Test public void lateUnauthorizedAfterSignOutDoesNotRepeatClear() throws Exception {
        try (PendingRefresh refresh = pauseRefresh(new ZeroChillAccountRepository.Response(401, "", 0))) {
            ZeroChillAccountRepository.clearLocalSession(app);
            long signedOutEpoch = ZeroChillSessionStore.videoViewEpoch();
            refresh.assertSuperseded();

            assertEquals("", ZeroChillSessionStore.read(app));
            assertEquals(signedOutEpoch, ZeroChillSessionStore.videoViewEpoch());
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(List.of("cleared:" + ALICE), PushRegistration.events);
        }
    }

    @Test public void lateSuccessCannotReplaceSwitchedAccountOrNotificationOwner() throws Exception {
        try (PendingRefresh refresh = pauseRefresh(success(ALICE))) {
            String active = switchToBob();
            Future<ZeroChillAccountRepository.Session> bob = worker.submit(() ->
                    ZeroChillAccountRepository.freshSession(app, token -> {
                        throw new AssertionError("The active account already has a fresh token");
                    }));
            assertEquals(new JSONObject(active).getString("access_token"), bob.get(2, TimeUnit.SECONDS).accessToken);
            showFollowAlerts();
            refresh.assertSuperseded();

            assertBobStillOwnsAccount(active);
            NotificationManager manager = app.getSystemService(NotificationManager.class);
            Set<String> tags = java.util.Arrays.stream(manager.getActiveNotifications())
                    .map(notice -> notice.getTag()).collect(Collectors.toSet());
            assertEquals(Set.of(FOLLOW_TAG + BOB), tags);
        }
    }

    @Test public void lateUnauthorizedCannotClearSwitchedAccountOrAccountCaches() throws Exception {
        try (PendingRefresh refresh = pauseRefresh(new ZeroChillAccountRepository.Response(401, "", 0))) {
            String active = switchToBob();
            refresh.assertSuperseded();
            assertBobStillOwnsAccount(active);
        }
    }

    @Test public void staleBadRequestCannotClearNewLoginWithSameOwnerAndRefreshToken() throws Exception {
        try (PendingRefresh refresh = pauseRefresh(new ZeroChillAccountRepository.Response(400, "", 0))) {
            String replacement = session(ALICE, "new-login", OLD_REFRESH, Long.MAX_VALUE);
            ZeroChillSessionStore.save(app, replacement);
            long sameOwnerEpoch = ZeroChillSessionStore.videoViewEpoch();
            refresh.assertSuperseded();

            assertEquals(replacement, ZeroChillSessionStore.read(app));
            assertEquals(sameOwnerEpoch, ZeroChillSessionStore.videoViewEpoch());
            assertEquals(ALICE, AccountProfileCache.preferences(app).getString("owner", ""));
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(List.of("available:" + ALICE), PushRegistration.events);
        }
    }

    @Test public void currentRefreshRotatesEncryptedSessionAndPreservesOwnerEpoch() throws Exception {
        long epoch = ZeroChillSessionStore.videoViewEpoch();
        ZeroChillAccountRepository.Session refreshed = ZeroChillAccountRepository.freshSession(app,
                token -> success(ALICE));

        String stored = ZeroChillSessionStore.read(app);
        assertEquals("rotated-test-token", refreshed.refreshToken);
        assertEquals(refreshed.accessToken, new JSONObject(stored).getString("access_token"));
        String ciphertext = ZeroChillSessionStore.preferences(app).getString("session_value", "");
        assertFalse(ciphertext.isEmpty());
        assertFalse(ciphertext.contains(refreshed.refreshToken));
        assertEquals(ALICE, ZeroChillSessionStore.currentUserId(app));
        assertEquals(epoch, ZeroChillSessionStore.videoViewEpoch());
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(List.of("available:" + ALICE), PushRegistration.events);
    }

    @Test public void currentUnauthorizedClearsEncryptedSessionAndProfileCache() throws Exception {
        assertNull(ZeroChillAccountRepository.freshSession(app,
                token -> new ZeroChillAccountRepository.Response(401, "", 0)));
        assertEquals("", ZeroChillSessionStore.currentUserId(app));
        assertEquals("", AccountProfileCache.preferences(app).getString("owner", ""));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(List.of("cleared:" + ALICE), PushRegistration.events);
    }

    @Test public void encryptedStoreRejectsBothMutationsFromASupersededRevision() throws Exception {
        ZeroChillSessionStore.Snapshot old = ZeroChillSessionStore.snapshot(app);
        String active = switchToBob();

        assertNull(ZeroChillSessionStore.replaceIfCurrent(app, old, success(ALICE).body));
        assertNull(ZeroChillSessionStore.clearIfCurrent(app, old));
        assertBobStillOwnsAccount(active);
    }

    @Test public void incompatibleBackendResponseCannotReplaceCurrentSession() throws Exception {
        assumeTrue(BuildConfig.ZEROCHILL_V7_TRAFFIC);
        String active = ZeroChillSessionStore.read(app);
        String wrongBackend = session(ALICE, "old-project", "foreign-refresh", Long.MAX_VALUE,
                "https://old-project.invalid/auth/v1");

        assertThrows(IllegalStateException.class, () -> ZeroChillAccountRepository.freshSession(app,
                token -> new ZeroChillAccountRepository.Response(200, wrongBackend, 0)));
        assertEquals(active, ZeroChillSessionStore.read(app));
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(PushRegistration.events.isEmpty());
    }

    @Test public void refreshCannotInstallADifferentOwnerFromTheSameIssuer() throws Exception {
        String active = ZeroChillSessionStore.read(app);

        assertThrows(IllegalStateException.class,
                () -> ZeroChillAccountRepository.freshSession(app, token -> success(BOB)));
        assertEquals(active, ZeroChillSessionStore.read(app));
        assertEquals(ALICE, AccountProfileCache.preferences(app).getString("owner", ""));
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(PushRegistration.events.isEmpty());
    }

    @Test public void confirmedDeletionClearsOnlyItsOwnerEvenAfterTokenRotation() throws Exception {
        String active = switchToBob();
        assertFalse(ZeroChillSessionStore.clearForOwner(app, ALICE));
        assertEquals(active, ZeroChillSessionStore.read(app));

        ZeroChillSessionStore.save(app, session(BOB, "rotated", "rotated-test-token", Long.MAX_VALUE));
        assertTrue(ZeroChillSessionStore.clearForOwner(app, BOB));
        assertEquals("", ZeroChillSessionStore.read(app));
        assertEquals("", AccountProfileCache.preferences(app).getString("owner", ""));
    }

    private String switchToBob() throws Exception {
        String active = session(BOB, "second-account", OLD_REFRESH, Long.MAX_VALUE);
        ZeroChillSessionStore.save(app, active);
        setAccountFavorites(BOB, "bob favorite");
        cacheAccount(BOB, "Bob");
        cacheNotificationChoice(BOB, true);
        return active;
    }

    private void assertBobStillOwnsAccount(String active) {
        assertEquals(active, ZeroChillSessionStore.read(app));
        assertEquals(BOB, ZeroChillSessionStore.currentUserId(app));
        assertEquals(BOB, AccountProfileCache.preferences(app).getString("owner", ""));
        assertEquals(Set.of("bob favorite"), CreatorFavoriteStore.names(app));
        assertTrue(ZeroChillNotificationPreferences.cached(app).replies);
        assertFalse(ZeroChillNotificationPreferences.cachedForAccount(app, ALICE).replies);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(List.of("available:" + BOB), PushRegistration.events);
    }

    private void showFollowAlerts() {
        String channel = "test-follow-alerts";
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(channel, "Follow alerts", NotificationManager.IMPORTANCE_DEFAULT));
        Notification notice = new Notification.Builder(app, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info).build();
        manager.notify(FOLLOW_TAG + ALICE, 1, notice);
        manager.notify(FOLLOW_TAG + BOB, 1, notice);
    }

    private void cacheAccount(String owner, String name) {
        AccountProfileCache.record(app, new ZeroChillAccountRepository.AccountState(
                true, false, owner, "", name, name, "", ""));
    }

    private void cacheNotificationChoice(String owner, boolean replies) throws Exception {
        app.getSharedPreferences("zerochill_account_alert_preferences_v1", Context.MODE_PRIVATE).edit()
                .putString(owner, new JSONObject().put("replies", replies).toString()).apply();
    }

    private void setAccountFavorites(String owner, String favorite) {
        CreatorFavoriteStore.activateAccount(app, owner);
        CreatorFavoriteStore.replaceAccountNames(app, owner, Set.of(favorite));
    }

    private PendingRefresh pauseRefresh(ZeroChillAccountRepository.Response response) throws InterruptedException {
        PendingRefresh refresh = new PendingRefresh(response);
        assertTrue("Refresh did not reach its request", refresh.sent.await(5, TimeUnit.SECONDS));
        return refresh;
    }

    private final class PendingRefresh implements AutoCloseable {
        private final CountDownLatch sent = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final Future<ZeroChillAccountRepository.Session> result;

        PendingRefresh(ZeroChillAccountRepository.Response response) {
            result = worker.submit(() -> ZeroChillAccountRepository.freshSession(app, token -> {
                assertEquals(OLD_REFRESH, token);
                sent.countDown();
                assertTrue("Test did not release the refresh response", release.await(10, TimeUnit.SECONDS));
                return response;
            }));
        }

        void assertSuperseded() {
            release.countDown();
            ExecutionException error = assertThrows(ExecutionException.class, () -> result.get(5, TimeUnit.SECONDS));
            assertEquals("Account changed. Reopen this screen.", error.getCause().getMessage());
        }

        @Override public void close() {
            release.countDown();
        }
    }

    private static ZeroChillAccountRepository.Response success(String owner) throws Exception {
        return new ZeroChillAccountRepository.Response(200,
                session(owner, "refreshed", "rotated-test-token", Long.MAX_VALUE), 0);
    }

    private static String session(String owner, String label, String refreshToken, long expiresAt) throws Exception {
        return session(owner, label, refreshToken, expiresAt, BuildConfig.ACCOUNT_SUPABASE_URL + "/auth/v1");
    }

    private static String session(String owner, String label, String refreshToken, long expiresAt, String issuer)
            throws Exception {
        String payload = new JSONObject().put("sub", owner).put("test_label", label)
                .put("iss", issuer).toString();
        String accessToken = "e30." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + ".signature";
        return new JSONObject().put("access_token", accessToken).put("refresh_token", refreshToken)
                .put("expires_at", expiresAt).toString();
    }
}
