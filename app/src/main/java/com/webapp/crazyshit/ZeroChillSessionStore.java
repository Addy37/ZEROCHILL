package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Stores the ZeroChill account session encrypted by Android Keystore. */
final class ZeroChillSessionStore {
    private static final String KEY_ALIAS = "zerochill_account_session_key";
    private static final String PREFS = "zerochill_account_secure_state";
    private static final String VALUE = "session_value";
    private static final String IV = "session_iv";
    private static final Object SESSION_LOCK = new Object();
    private static volatile long revision;
    private static final java.util.concurrent.atomic.AtomicLong ACCOUNT_EPOCH =
            new java.util.concurrent.atomic.AtomicLong();

    static final class Snapshot {
        final long revision;
        final String value;

        private Snapshot(long revision, String value) {
            this.revision = revision;
            this.value = value;
        }
    }

    static long accountEpoch() { return ACCOUNT_EPOCH.get(); }

    static long videoViewEpoch() { return accountEpoch(); }

    private static void videoViewAccountChanged() {
        ACCOUNT_EPOCH.incrementAndGet();
        ZeroChillVideoViewQueue.sessionChanged();
    }

    private ZeroChillSessionStore() {}

    static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static Snapshot save(Context context, String value) throws Exception {
        synchronized (SESSION_LOCK) {
            return saveLocked(context, readLocked(context), value);
        }
    }

    static Snapshot replaceIfCurrent(Context context, Snapshot expected, String value) throws Exception {
        synchronized (SESSION_LOCK) {
            if (!isCurrent(expected)) return null;
            String owner = subject(expected.value);
            if (owner.isEmpty() || !owner.equals(subject(value))) {
                throw new IllegalStateException("The refreshed session belongs to a different account.");
            }
            return saveLocked(context, expected.value, value);
        }
    }

    private static Snapshot saveLocked(Context context, String previous, String value) throws Exception {
        if (!isForCurrentBackend(value)) {
            throw new IllegalStateException("The sign-in session was issued by a different server.");
        }
        String previousOwner = subject(previous);
        SecretKey key = getOrCreateKey();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        String owner = subject(value);
        boolean accountChanged = !previousOwner.equals(owner);
        Snapshot saved = new Snapshot(++revision, value);
        if (accountChanged) ACCOUNT_EPOCH.incrementAndGet();
        postPushEffects(context, "", accountChanged, saved);
        preferences(context).edit()
                .putString(VALUE, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(IV, Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .apply();
        if (accountChanged) videoViewAccountChanged();
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.BACKEND, ZeroChillDiagnostics.Event.AUTH_STATE, accountChanged ? 1 : 2);
        return saved;
    }

    static String read(Context context) {
        synchronized (SESSION_LOCK) {
            return readLocked(context);
        }
    }

    static Snapshot snapshot(Context context) {
        synchronized (SESSION_LOCK) {
            String value = readLocked(context);
            return new Snapshot(revision, value);
        }
    }

    static boolean isCurrent(Snapshot expected) {
        return expected.revision == revision;
    }

    private static String readLocked(Context context) {
        try {
            SharedPreferences prefs = preferences(context);
            String value = prefs.getString(VALUE, "");
            String iv = prefs.getString(IV, "");
            if (value == null || value.isEmpty() || iv == null || iv.isEmpty()) return "";
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    getOrCreateKey(),
                    new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))
            );
            String session = new String(
                    cipher.doFinal(Base64.decode(value, Base64.NO_WRAP)),
                    StandardCharsets.UTF_8
            );
            if (!isForCurrentBackend(session)) {
                // An in-place 6.x -> 7.x upgrade cannot reuse an old-project JWT.
                // Clear account identity only; leave local media/history/preferences intact.
                clearLocked(context, "", prefs.edit().remove(VALUE).remove(IV));
                return "";
            }
            return session;
        } catch (Exception ignored) {
            return "";
        }
    }

    /** Reject saved Auth sessions issued by another Supabase project in 7.0. */
    static boolean isForCurrentBackend(String session) {
        if (!BuildConfig.ZEROCHILL_V7_TRAFFIC) return true;
        try {
            String token = new JSONObject(session).optString("access_token", "");
            String[] parts = token.split("\\.");
            if (parts.length != 3) return false;
            String payload = new String(
                    Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING),
                    StandardCharsets.UTF_8
            );
            String issuer = new JSONObject(payload).optString("iss", "");
            return (BuildConfig.ACCOUNT_SUPABASE_URL + "/auth/v1").equals(issuer);
        } catch (Exception ignored) {
            return false;
        }
    }

    static Snapshot clear(Context context) {
        synchronized (SESSION_LOCK) {
            String value = readLocked(context);
            Snapshot exiting = new Snapshot(revision, value);
            clearLocked(context, value, preferences(context).edit().clear());
            return exiting;
        }
    }

    static Snapshot clearIfCurrent(Context context, Snapshot expected) {
        synchronized (SESSION_LOCK) {
            if (!isCurrent(expected)) return null;
            return clearLocked(context, expected.value, preferences(context).edit().clear());
        }
    }

    static boolean clearForOwner(Context context, String owner) {
        if (owner.isEmpty()) return false;
        synchronized (SESSION_LOCK) {
            String value = readLocked(context);
            if (!owner.equals(subject(value))) return false;
            clearLocked(context, value, preferences(context).edit().clear());
            return true;
        }
    }

    private static Snapshot clearLocked(Context context, String value, SharedPreferences.Editor editor) {
        Snapshot cleared = new Snapshot(++revision, "");
        ACCOUNT_EPOCH.incrementAndGet();
        postPushEffects(context, value, true, null);
        editor.apply();
        AccountProfileCache.clear(context);
        videoViewAccountChanged();
        ZeroChillDiagnostics.metric(ZeroChillDiagnostics.Area.BACKEND, ZeroChillDiagnostics.Event.AUTH_STATE, 0);
        return cleared;
    }

    private static void postPushEffects(Context context, String exiting, boolean clearAlerts, Snapshot saved) {
        Context app = context.getApplicationContext();
        // Post in mutation order, and read the committed owner before touching push state.
        new Handler(Looper.getMainLooper()).post(() -> {
            String owner = currentUserId(app);
            if (!exiting.isEmpty()) ZeroChillPushRegistration.onSessionClearing(app, exiting);
            if (clearAlerts) {
                LiveDock.clearMessage();
                if (!ZeroChillNotificationPreferences.cachedForAccount(app, owner).appUpdates) {
                    LiveDock.clearUpdate();
                }
                ZeroChillPushNotificationPresenter.clearFollowAlerts(app, owner);
            }
            if (saved != null && isCurrent(saved)) ZeroChillPushRegistration.onSessionAvailable(app);
        });
    }

    static String currentUserId(Context context) {
        return subject(read(context));
    }

    private static String subject(String session) {
        try {
            if (session.isEmpty()) return "";
            String token = new JSONObject(session).optString("access_token", "");
            String[] parts = token.split("\\.");
            if (parts.length < 2) return "";
            byte[] decoded = Base64.decode(
                    parts[1],
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING
            );
            return new JSONObject(new String(decoded, StandardCharsets.UTF_8))
                    .optString("sub", "");
        } catch (Exception ignored) {
            return "";
        }
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        KeyStore.Entry existing = store.getEntry(KEY_ALIAS, null);
        if (existing instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) existing).getSecretKey();
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
        );
        generator.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }
}
