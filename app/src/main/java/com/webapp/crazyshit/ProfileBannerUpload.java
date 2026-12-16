package com.webapp.crazyshit;

import android.graphics.BitmapFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Public profile banners share the avatar bucket, never the avatar filename or profile field. */
final class ProfileBannerUpload {
    private ProfileBannerUpload() {}

    private static final Pattern OWNER = Pattern.compile("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");
    private static final Pattern PHOTO = Pattern.compile("photo_[0-9a-f]{32}");
    private static final String OBJECTS = "/storage/v1/object/avatars";
    static final int MAX_BYTES = 512 * 1024;

    interface Backend {
        ZeroChillAccountRepository.Response request(String method, String path, byte[] body, String type)
                throws Exception;
    }

    static boolean isPreset(String token) {
        return "".equals(token) || "grid".equals(token) || "lightning".equals(token)
                || "aurora".equals(token) || "moonrise".equals(token) || "orbit".equals(token)
                || "waves".equals(token);
    }

    static boolean isPhoto(String token) {
        return token != null && PHOTO.matcher(token).matches();
    }

    static String path(String owner, String token) {
        if (owner == null || !OWNER.matcher(owner).matches() || !isPhoto(token)) return "";
        return owner + "/banner-" + token.substring(6) + ".jpg";
    }

    private static void checkOwner(String owner) {
        if (owner == null || !OWNER.matcher(owner).matches())
            throw new IllegalArgumentException("Sign in again to change your banner.");
    }

    private static void checkPhoto(byte[] data) {
        if (data == null || data.length < 5 || data.length > MAX_BYTES
                || data[0] != (byte) 0xff || data[1] != (byte) 0xd8 || data[2] != (byte) 0xff
                || data[data.length - 2] != (byte) 0xff || data[data.length - 1] != (byte) 0xd9)
            throw new IllegalArgumentException("Choose a JPEG banner up to 512 KB.");
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || !"image/jpeg".equals(bounds.outMimeType))
            throw new IllegalArgumentException("Unable to read this banner.");
    }

    private static ZeroChillAccountRepository.Response json(Backend backend, String method, String endpoint,
            JSONObject body) throws Exception {
        return backend.request(method, endpoint, body.toString().getBytes(StandardCharsets.UTF_8), "application/json");
    }

    private static final class Current {
        final String token, avatar;
        Current(String token, String avatar) { this.token = token; this.avatar = avatar; }
    }

    private static Current read(String owner, Backend backend) throws Exception {
        checkOwner(owner);
        ZeroChillAccountRepository.Response response = json(backend, "POST", "/rest/v1/rpc/zerochill_public_profile",
                new JSONObject().put("target", owner));
        if (!response.ok()) throw new IOException("Unable to load your public banner.");
        JSONObject profile = new JSONObject(response.body);
        Object token = profile.opt("banner_preset");
        if (!owner.equals(profile.optString("user_id")) || !(token instanceof String)
                || !(isPhoto((String) token) || isPreset((String) token)))
            throw new IOException("Your public banner is unavailable.");
        return new Current((String) token, profile.isNull("avatar_path") ? "" : profile.getString("avatar_path"));
    }

    static String fetch(String owner, Backend backend) throws Exception {
        return read(owner, backend).token;
    }

    static String save(String owner, String preset, byte[] jpeg, Backend backend) throws Exception {
        checkOwner(owner);
        if (preset == null) checkPhoto(jpeg);
        else if (jpeg != null || !isPreset(preset)) throw new IllegalArgumentException("Choose a valid banner.");
        Current previous = read(owner, backend);
        if (previous.token.equals(preset)) return preset;

        String next = jpeg == null ? preset : "photo_" + UUID.randomUUID().toString().replace("-", "");
        if (jpeg != null) {
            ZeroChillAccountRepository.Response upload = backend.request("POST", OBJECTS + "/" + path(owner, next),
                    jpeg, "image/jpeg");
            if (!upload.ok()) throw new IOException("Unable to upload the banner.");
        }

        // Write only this field. Other appearance choices and disclosure settings may have changed.
        JSONObject change = new JSONObject().put("changes", new JSONObject().put("banner_preset", next));
        ZeroChillAccountRepository.Response publish;
        try {
            publish = json(backend, "POST", "/rest/v1/rpc/save_zerochill_profile_style", change);
        } catch (Exception uncertain) {
            return reconcile(owner, backend, previous, next, false, uncertain);
        }
        if (!publish.ok()) {
            boolean rejected = publish.status == 400 || publish.status == 403
                    || publish.status == 404 || publish.status == 409 || publish.status == 422;
            IOException failure = new IOException("Unable to save the public banner. Try again.");
            if (publish.status == 401 || publish.status == 429 || (rejected && jpeg == null)) throw failure;
            return reconcile(owner, backend, previous, next, rejected, failure);
        }

        // A successful void RPC is sufficient unless there is an old image to retire.
        if (isPhoto(previous.token)) {
            Current live;
            try { live = read(owner, backend); }
            catch (Exception unavailable) { return next; } // A cleanup read cannot undo a successful write.
            if (!next.equals(live.token))
                throw new IllegalStateException("Your banner changed on another device. Reload your profile.");
            removeInactive(owner, previous.token, live, backend);
        }
        return next;
    }

    private static String reconcile(String owner, Backend backend, Current previous, String next,
            boolean rejected, Exception error) throws Exception {
        Current live;
        try { live = read(owner, backend); }
        catch (Exception unavailable) { throw error; }
        if (next.equals(live.token)) {
            removeInactive(owner, previous.token, live, backend);
            return next;
        }
        // A timeout or gateway error may still commit. Only discard staging on definitive refusal.
        if (rejected) removeInactive(owner, next, live, backend);
        throw error;
    }

    private static void removeInactive(String owner, String token, Current live, Backend backend) {
        String object = path(owner, token);
        if (object.isEmpty() || token.equals(live.token) || object.equals(live.avatar.trim())) return;
        try {
            json(backend, "DELETE", OBJECTS, new JSONObject().put("prefixes", new JSONArray().put(object)));
        } catch (Exception ignored) { /* Best effort, exactly one immutable, owner-scoped banner object. */ }
    }
}
