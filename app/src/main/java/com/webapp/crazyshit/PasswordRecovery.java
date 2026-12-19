package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

import static com.webapp.crazyshit.ZeroChillAccountRepository.Response;

/** A short-lived capability for one Auth user. Never install it as the app session. */
final class PasswordRecovery {
    enum Step { REQUEST, SENDING, SENT, CHECKING, RETRY, CHOOSE, SAVING, DONE, INVALID, LINK_ERROR }

    private static final String INVALID = "This link is invalid, expired or already used. Request a new link.";
    private static final String LIMIT = "Please wait a minute before trying again.";
    private static final String CONNECTION = "Couldn’t reach ZEROCHILL. Check your connection and try again.";
    private static final String NEUTRAL = "If an account exists for this email, you’ll receive a password reset link. Check your spam folder too.";
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Runnable observer;
    private String bearer = "";
    private String subject;
    private long resendAt;
    Step step = Step.REQUEST;
    String message = "";
    String email;

    PasswordRecovery(Context context, String email) {
        app = context.getApplicationContext();
        this.email = email;
    }

    static boolean handles(Map<String, String> values) {
        // Supabase also redirects expired OTPs without a type.
        return "recovery".equalsIgnoreCase(values.get("type")) || values.containsKey("error")
                || values.containsKey("error_code") || values.containsKey("error_description");
    }

    void observe(Runnable observer) {
        this.observer = observer;
        if (observer != null) observer.run();
    }

    private void show(Step next, String text) {
        step = next;
        message = text;
        if (next == Step.DONE || next == Step.INVALID || next == Step.LINK_ERROR) {
            bearer = "";
            subject = null;
        }
        if (observer != null) observer.run();
    }

    void send(String address) {
        if (step != Step.REQUEST && step != Step.SENT) return;
        email = address.trim();
        String error = ZeroChillAccountValidation.email(email);
        if (!error.isEmpty()) { show(Step.REQUEST, error); return; }
        if (SystemClock.elapsedRealtime() < resendAt) { show(step, LIMIT); return; }
        show(Step.SENDING, "");
        String destination = email;
        ZeroChillAccountRepository.runRecovery(() -> {
            try {
                Response result = ZeroChillAccountRepository.sendRecoveryEmail(destination);
                main.post(() -> {
                    // Do not expose account-specific rejections or the server's error text.
                    if (result.status == 429 || result.ok() || result.status == 404
                            || result.status == 400 || result.status == 422) {
                        resendAt = SystemClock.elapsedRealtime() + 60_000;
                        show(result.status == 429 ? Step.REQUEST : Step.SENT, result.status == 429 ? LIMIT : NEUTRAL);
                    } else show(Step.REQUEST, "Couldn’t send the link. Please try again later.");
                });
            } catch (Exception unavailable) {
                main.post(() -> show(Step.REQUEST, CONNECTION));
            }
        });
    }

    boolean alreadyHandling(Map<String, String> values) {
        return step == Step.SAVING || (!bearer.isEmpty() && bearer.equals(values.get("access_token"))
                && step != Step.RETRY);
    }

    void open(Map<String, String> values) {
        String token = values.getOrDefault("access_token", "");
        if (!"recovery".equals(values.get("type"))) {
            show(Step.LINK_ERROR, "This account link is invalid, expired or already used. Request a new email and open the latest link.");
            return;
        }
        if (values.containsKey("error")
                || values.containsKey("error_code") || values.containsKey("error_description")
                || values.getOrDefault("refresh_token", "").trim().isEmpty()
                || token.length() > 16384 || !token.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")) {
            show(Step.INVALID, INVALID);
            return;
        }
        bearer = token;
        verify();
    }

    void verify() {
        show(Step.CHECKING, "");
        String token = bearer;
        ZeroChillAccountRepository.runRecovery(() -> authenticate(token, null, null));
    }

    void save(String password, String confirmation) {
        if (step != Step.CHOOSE) return;
        String error = ZeroChillAccountValidation.passwordChange(password, confirmation);
        if (!error.isEmpty()) { show(Step.CHOOSE, error); return; }
        String token = bearer;
        String owner = subject;
        show(Step.SAVING, "");
        ZeroChillAccountRepository.runRecovery(() -> authenticate(token, owner, password));
    }

    // Serialized on the repository's network executor, including the replay check and commit.
    private void authenticate(String token, String owner, String password) {
        try {
            JSONObject claims = new JSONObject(new String(Base64.decode(token.split("\\.")[1],
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING), StandardCharsets.UTF_8));
            String id = claims.optString("sub");
            long expires = claims.optLong("exp");
            long now = System.currentTimeMillis() / 1000;
            SharedPreferences used = app.getSharedPreferences("used_password_links", Context.MODE_PRIVATE);
            String fingerprint = Base64.encodeToString(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
            if (id.isEmpty() || expires <= now || used.contains(fingerprint)
                    || !(BuildConfig.ACCOUNT_SUPABASE_URL + "/auth/v1").equals(claims.optString("iss"))
                    || (password != null && !id.equals(owner))) {
                main.post(() -> show(Step.INVALID, INVALID));
                return;
            }
            // The server authenticates the bearer. Decoding a subject alone never authorizes a reset.
            Response response = ZeroChillAccountRepository.recoveryRequest(password == null ? "GET" : "PUT",
                    "/auth/v1/user", token, password == null ? null : new JSONObject().put("password", password));
            if (response.status == 429 || response.status >= 500) {
                retry(password != null, response.status == 429 ? LIMIT : CONNECTION);
            } else if (password != null && (response.status == 422 || response.status == 400)) {
                retry(true, "Password not accepted. Choose a different password and try again.");
            } else if (!response.ok() || !id.equals(new JSONObject(response.body).optString("id"))) {
                main.post(() -> show(Step.INVALID, INVALID));
            } else if (password == null) {
                main.post(() -> {
                    subject = id;
                    show(Step.CHOOSE, "");
                });
            } else {
                // Persist only a one-way replay marker until the bearer expires, never the link or user.
                SharedPreferences.Editor edit = used.edit();
                for (String key : used.getAll().keySet()) if (used.getLong(key, 0) <= now) edit.remove(key);
                edit.putLong(fingerprint, expires).commit();
                main.post(() -> show(Step.DONE, "Your new password is ready to use."));
                // Retire just the link's Auth session. Never sign out the account on this device.
                try {
                    ZeroChillAccountRepository.recoveryRequest("POST", "/auth/v1/logout?scope=local", token, null);
                } catch (Exception ignored) {
                    // The password change already succeeded. Local duplicate protection still applies.
                }
            }
        } catch (java.io.IOException unavailable) {
            retry(password != null, CONNECTION);
        } catch (Exception invalid) {
            main.post(() -> show(Step.INVALID, INVALID));
        }
    }

    private void retry(boolean saving, String text) {
        main.post(() -> show(saving ? Step.CHOOSE : Step.RETRY, text));
    }
}
