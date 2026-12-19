package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import static org.junit.Assert.*;
import static com.webapp.crazyshit.ZeroChillAccountRepository.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w320dp-h640dp",
        shadows = {PasswordRecoveryTest.Auth.class, PasswordRecoveryTest.Session.class})
public class PasswordRecoveryTest {
    private static String local, user, token;
    private static int emails, reads, writes, revoked, status;
    private static Callback<AccountState> pending;
    private static boolean holdProfile;
    private ActivityController<ZeroChillAccountActivity> controller;

    @Implements(value = ZeroChillSessionStore.class, isInAndroidSdk = false)
    public static class Session {
        @Implementation protected static String currentUserId(Context app) { return local; }
        @Implementation protected static ZeroChillSessionStore.Snapshot save(Context app, String value) {
            throw new AssertionError("Recovery must not replace the signed-in account");
        }
    }

    @Implements(value = ZeroChillAccountRepository.class, isInAndroidSdk = false)
    public static class Auth {
        @Implementation protected static boolean isConfigured() { return true; }
        @Implementation protected static boolean hasStoredSession(Context app) { return !local.isEmpty(); }
        @Implementation protected static void runRecovery(Runnable task) { task.run(); }
        @Implementation protected static void current(Context app, Callback<AccountState> callback) {
            if (holdProfile) pending = callback;
            else callback.complete(local.isEmpty() ? AccountState.signedOut() : profile(), null);
        }
        @Implementation protected static Response recoveryRequest(String method, String path,
                String bearer, JSONObject body) throws Exception {
            if (path.equals("/auth/v1/logout?scope=local")) {
                assertEquals("POST", method);
                assertTrue(token.equals(bearer));
                revoked++;
            } else if ("POST".equals(method)) {
                emails++;
                assertEquals("/auth/v1/recover?redirect_to=com.addy37.zerochill%3A%2F%2Fauth%2Fconfirmed", path);
                assertEquals("", bearer);
                assertEquals("test@example.invalid", body.getString("email"));
            } else {
                assertEquals("/auth/v1/user", path);
                assertTrue(token.equals(bearer));
                if ("GET".equals(method)) {
                    reads++;
                    assertNull(body);
                } else {
                    assertEquals("PUT", method);
                    writes++;
                    assertEquals(1, body.length());
                    assertTrue("synthetic-only".equals(body.getString("password")));
                }
            }
            if (status == 0) throw new java.io.IOException("offline");
            return new Response(status, new JSONObject().put("id", user).toString(), 0);
        }
    }

    private static AccountState profile() {
        return new AccountState(true, false, local, "local@example.invalid", "local", "Local profile", "", "", "");
    }

    @Before public void reset() throws Exception {
        local = "";
        user = "linked";
        holdProfile = false;
        pending = null;
        status = 200;
        emails = reads = writes = revoked = 0;
        token = jwt(System.currentTimeMillis() / 1000 + 3600);
    }

    private static String jwt(long expiry) throws Exception {
        String claims = new JSONObject().put("iss", BuildConfig.ACCOUNT_SUPABASE_URL + "/auth/v1")
                .put("sub", "linked").put("exp", expiry).toString();
        return "test." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(claims.getBytes(StandardCharsets.UTF_8)) + ".test";
    }

    private Intent link() {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(AUTH_REDIRECT_URI
                + "#type=recovery&access_token=" + token + "&refresh_token=synthetic"));
    }

    private void launch(Intent intent) {
        controller = Robolectric.buildActivity(ZeroChillAccountActivity.class, intent).setup();
        idle();
    }

    private static void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }

    private View find(View view, String label) {
        if (view instanceof EditText field && label.contentEquals(field.getHint())) return field;
        if (view instanceof TextView text && text.getText().toString().startsWith(label)) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            View match = find(group.getChildAt(i), label);
            if (match != null) return match;
        }
        return null;
    }

    private View find(String label) { return find(controller.get().getWindow().getDecorView(), label); }
    private void click(String label) {
        assertNotNull(label, find(label));
        assertTrue(find(label).performClick());
        idle();
    }
    private void fill(String label, String value) { ((EditText) find(label)).setText(value); }

    private void submit() {
        fill("New password", "synthetic-only");
        fill("Confirm new password", "synthetic-only");
        click("UPDATE PASSWORD");
    }

    @Test public void requestIsNeutralAndLocallyRateLimited() {
        launch(new Intent());
        fill("Email", "test@example.invalid");
        click("Forgot password?");
        status = 404;
        click("SEND RESET LINK");
        assertNotNull(find("If an account exists"));
        click("RESEND LINK");
        assertNotNull(find("Please wait"));
        assertEquals(1, emails);
    }

    @Test public void requestSurvivesNetworkFailureAndRespectsServerLimit() {
        launch(new Intent());
        click("Forgot password?");
        fill("Email", "test@example.invalid");
        status = 0;
        click("SEND RESET LINK");
        assertNotNull(find("Couldn’t reach"));
        status = 429;
        click("SEND RESET LINK");
        assertNotNull(find("Please wait"));
        assertEquals(2, emails);
    }

    @Test public void coldSignedOutDuplicateRotationValidationAndSingleUse() {
        launch(link());
        assertNull(controller.get().getIntent().getData());
        assertNotNull(find("Choose a new password"));
        controller.newIntent(link());
        controller.recreate();
        idle();
        assertEquals(1, reads);
        assertNotNull(find("Choose a new password"));
        fill("New password", "synthetic-only");
        fill("Confirm new password", "mismatch");
        click("UPDATE PASSWORD");
        assertEquals(0, writes);
        status = 422;
        submit();
        assertNull(find("Password updated"));
        assertNotNull(find("Password not accepted"));
        status = 200;
        submit();
        assertNotNull(find("Password updated"));
        assertEquals(2, writes);
        assertEquals(1, revoked);
        controller.newIntent(link());
        idle();
        assertNotNull(find("Link unavailable"));
        assertEquals(1, reads);
        assertEquals("", local);
    }

    @Test public void existingProfileClosesBeforeLinkedPasswordForm() {
        local = "original";
        launch(new Intent());
        assertNotNull(find("Local profile"));
        controller.newIntent(link());
        idle();
        assertNull(find("Local profile"));
        assertNotNull(find("Choose a new password"));
        controller.newIntent(new Intent(Intent.ACTION_VIEW, Uri.parse(AUTH_REDIRECT_URI + "#type=signup")));
        idle();
        assertNotNull(find("Choose a new password"));
        submit();
        assertNotNull(find("Password updated"));
        assertEquals("original", local);
    }

    @Test public void signedInWarmCallbackBeatsLateProfileAndUsesOnlyLinkedBearer() {
        local = "original";
        holdProfile = true;
        launch(new Intent());
        controller.newIntent(link());
        idle();
        pending.complete(profile(), null);
        idle();
        assertNull(find("Local profile"));
        assertNotNull(find("Choose a new password"));
        submit();
        assertEquals(1, writes);
        assertEquals("original", local);
        assertNotNull(find("Password updated"));
    }

    @Test public void coldSignedInDoesNotLoadProfileAndRejectsWrongSubject() {
        local = user = "original";
        launch(link());
        assertNotNull(find("Link unavailable"));
        assertNull(find("UPDATE PASSWORD"));
        assertEquals(0, writes);
        assertEquals("original", local);
    }

    @Test public void signedInColdAndSignedOutWarmRecoverWithoutProfile() {
        local = "original";
        launch(link());
        assertNotNull(find("Choose a new password"));
        controller.pause().stop().destroy();
        local = "";
        launch(new Intent());
        controller.newIntent(link());
        idle();
        assertNotNull(find("Choose a new password"));
        assertTrue(PasswordRecovery.handles(redirectValues(link().getData())));
        assertFalse(PasswordRecovery.handles(redirectValues(Uri.parse(AUTH_REDIRECT_URI + "#type=signup"))));
    }

    @Test public void verificationAndAmbiguousOtpErrorsDoNotMasqueradeAsResets() {
        launch(new Intent(Intent.ACTION_VIEW, Uri.parse(AUTH_REDIRECT_URI + "#type=signup&error_code=otp_expired")));
        assertNotNull(find("BACK TO ACCOUNT"));
        assertNull(find("REQUEST A NEW LINK"));
        controller.newIntent(new Intent(Intent.ACTION_VIEW, Uri.parse(AUTH_REDIRECT_URI + "#error_description=expired")));
        idle();
        assertNotNull(find("BACK TO ACCOUNT"));
        assertEquals(0, reads);
    }

    @Test public void expiredMalformedAndServerRejectedLinksCannotChangePassword() throws Exception {
        token = jwt(1);
        launch(link());
        assertNotNull(find("Link unavailable"));
        controller.newIntent(new Intent(Intent.ACTION_VIEW, Uri.parse(AUTH_REDIRECT_URI + "#error_code=otp_expired")));
        controller.newIntent(new Intent(Intent.ACTION_VIEW, Uri.parse(AUTH_REDIRECT_URI + "?type=recovery#type=signup")));
        idle();
        assertEquals(0, reads);
        assertNotNull(find("Link unavailable"));
        token = jwt(System.currentTimeMillis() / 1000 + 3600);
        status = 401;
        controller.newIntent(link());
        idle();
        assertEquals(1, reads);
        assertNotNull(find("Link unavailable"));
        assertEquals(0, writes);
    }
}
