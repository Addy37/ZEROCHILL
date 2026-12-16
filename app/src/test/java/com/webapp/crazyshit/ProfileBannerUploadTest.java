package com.webapp.crazyshit;

import android.app.Application;
import android.graphics.Bitmap;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ProfileBannerUploadTest {
    private static final String OWNER = "11111111-2222-3333-4444-555555555555";
    private static final String OTHER = "77777777-2222-3333-4444-555555555555";
    private static final String OLD = "photo_0123456789abcdef0123456789abcdef";
    private static final String OLD_PATH = OWNER + "/banner-0123456789abcdef0123456789abcdef.jpg";

    private static byte[] photo() {
        Bitmap image = Bitmap.createBitmap(24, 10, Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(image.compress(Bitmap.CompressFormat.JPEG, 90, bytes));
        image.recycle();
        return bytes.toByteArray();
    }

    private static final class Api implements ProfileBannerUpload.Backend {
        int reads, uploads, writes, status = 204;
        boolean failUpload, loseReply, loseRead, concurrentChange, failDelete;
        String live = "", avatar = OWNER + "/avatar.jpg", target = OWNER, staged, requested;
        final List<String> deleted = new ArrayList<>();

        @Override public ZeroChillAccountRepository.Response request(String method, String path, byte[] body,
                String type) throws Exception {
            if (type.equals("image/jpeg")) {
                assertEquals("POST", method);
                uploads++;
                assertTrue(path.startsWith("/storage/v1/object/avatars/" + OWNER + "/banner-"));
                assertTrue(path.endsWith(".jpg"));
                staged = path.substring("/storage/v1/object/avatars/".length());
                if (failUpload) throw new IOException("upload failed");
                return response(200, "{}");
            }
            assertEquals("application/json", type);
            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            assertEquals(1, json.length());
            if (path.equals("/rest/v1/rpc/zerochill_public_profile")) {
                assertEquals("POST", method);
                assertEquals(OWNER, json.getString("target"));
                if (++reads > 1 && loseRead) throw new IOException("offline");
                return response(200, new JSONObject().put("user_id", target).put("banner_preset", live)
                        .put("avatar_path", avatar).toString());
            }
            if (path.equals("/rest/v1/rpc/save_zerochill_profile_style")) {
                assertEquals("POST", method);
                writes++;
                JSONObject changes = json.getJSONObject("changes");
                assertEquals(1, changes.length());
                requested = changes.getString("banner_preset");
                if (status == 204) live = requested;
                if (concurrentChange) live = OLD;
                if (loseReply) throw new IOException("unknown");
                return response(status, "");
            }
            assertEquals("DELETE", method);
            assertEquals("/storage/v1/object/avatars", path);
            assertEquals(1, json.getJSONArray("prefixes").length());
            String item = json.getJSONArray("prefixes").getString(0);
            assertNotEquals(ProfileBannerUpload.path(OWNER, live), item);
            assertNotEquals(avatar, item);
            deleted.add(item);
            if (failDelete) throw new IOException("delete failed");
            return response(200, "{}");
        }

        private ZeroChillAccountRepository.Response response(int status, String body) {
            return new ZeroChillAccountRepository.Response(status, body, 0);
        }
    }

    @Test public void pathAllowsOnlyOwnedImmutablePhotoNames() {
        assertEquals(OLD_PATH, ProfileBannerUpload.path(OWNER, OLD));
        for (String invalid : new String[]{null, "../" + OWNER, OWNER + "/", "", OWNER + "?x"})
            assertEquals("", ProfileBannerUpload.path(invalid, OLD));
        for (String invalid : new String[]{null, "grid", OLD + "1", OLD.toUpperCase(), OLD + "/avatar.jpg"})
            assertEquals("", ProfileBannerUpload.path(OWNER, invalid));
    }

    @Test public void invalidSelectionNeverStartsARequest() {
        Api api = new Api();
        for (byte[] bytes : new byte[][]{null, {}, new byte[]{-1,-40,-1,-1,-39},
                new byte[ProfileBannerUpload.MAX_BYTES + 1]})
            assertThrows(IllegalArgumentException.class, () -> ProfileBannerUpload.save(OWNER, null, bytes, api));
        assertThrows(IllegalArgumentException.class, () -> ProfileBannerUpload.save(OWNER, OLD, null, api));
        assertThrows(IllegalArgumentException.class, () -> ProfileBannerUpload.save(OWNER, "grid", photo(), api));
        assertThrows(IllegalArgumentException.class, () -> ProfileBannerUpload.fetch("../", api));
        assertEquals(0, api.reads + api.uploads + api.writes);
    }

    @Test public void presetsAndHydrationAvoidStorageAndSkipNoOpWrites() throws Exception {
        Api api = new Api();
        for (String preset : new String[]{"grid","lightning","aurora","moonrise","orbit","waves",""})
            assertEquals(preset, ProfileBannerUpload.save(OWNER, preset, null, api));
        assertEquals("", ProfileBannerUpload.save(OWNER, "", null, api));
        assertEquals("", ProfileBannerUpload.fetch(OWNER, api));
        assertEquals(9, api.reads);
        assertEquals(7, api.writes);
        assertEquals(0, api.uploads);
        assertTrue(api.deleted.isEmpty());
    }

    @Test public void newPhotoUsesRandomTokenAndRetiresOnlyVerifiedOldBanner() throws Exception {
        Api api = new Api();
        String first = ProfileBannerUpload.save(OWNER, null, photo(), api);
        assertTrue(ProfileBannerUpload.isPhoto(first));
        assertEquals(ProfileBannerUpload.path(OWNER, first), api.staged);
        assertEquals(first, api.requested);
        assertEquals(1, api.reads);
        String firstPath = api.staged;
        String second = ProfileBannerUpload.save(OWNER, null, photo(), api);
        assertNotEquals(first, second);
        assertEquals(List.of(firstPath), api.deleted);
        assertEquals("orbit", ProfileBannerUpload.save(OWNER, "orbit", null, api));
        assertEquals(List.of(firstPath, ProfileBannerUpload.path(OWNER, second)), api.deleted);
    }

    @Test public void wrongProfileAndTransportFailuresDoNotChangeStorage() {
        Api api = new Api();
        api.target = OTHER;
        assertThrows(IOException.class, () -> ProfileBannerUpload.save(OWNER, null, photo(), api));
        assertEquals(0, api.uploads);
        api.target = OWNER;
        api.live = OLD;
        api.failUpload = true;
        assertThrows(IOException.class, () -> ProfileBannerUpload.save(OWNER, null, photo(), api));
        assertEquals(0, api.writes);
        assertEquals(OLD, api.live);
        assertTrue(api.deleted.isEmpty());
    }

    @Test public void confirmedRejectionOnlyRemovesOurInactiveStaging() {
        Api api = new Api();
        api.live = OLD;
        api.status = 400;
        assertThrows(IOException.class, () -> ProfileBannerUpload.save(OWNER, null, photo(), api));
        assertEquals(OLD, api.live);
        assertEquals(List.of(api.staged), api.deleted);
        assertEquals(2, api.reads);
        api.status = 502;
        assertThrows(IOException.class, () -> ProfileBannerUpload.save(OWNER, null, photo(), api));
        assertEquals(1, api.deleted.size());
    }

    @Test public void ambiguousWritesAreReconciledAndNeverDeletePossibleLiveFiles() throws Exception {
        Api api = new Api();
        api.loseReply = true;
        String confirmed = ProfileBannerUpload.save(OWNER, null, photo(), api);
        assertEquals(confirmed, api.live);
        assertEquals(2, api.reads);
        api.reads = 0;
        api.loseRead = true;
        assertThrows(IOException.class, () -> ProfileBannerUpload.save(OWNER, null, photo(), api));
        assertEquals(2, api.uploads);
        assertTrue(api.deleted.isEmpty());
    }

    @Test public void competingChangeAvatarAliasAndCleanupFailurePreserveLiveState() throws Exception {
        Api api = new Api();
        api.live = OLD;
        api.concurrentChange = true;
        assertThrows(IllegalStateException.class, () -> ProfileBannerUpload.save(OWNER, null, photo(), api));
        assertEquals(OLD, api.live);
        assertTrue(api.deleted.isEmpty());
        api.concurrentChange = false;
        api.avatar = OLD_PATH;
        ProfileBannerUpload.save(OWNER, "", null, api);
        assertTrue(api.deleted.isEmpty());
        api.avatar = OWNER + "/avatar.jpg";
        api.live = OLD;
        api.failDelete = true;
        assertEquals("moonrise", ProfileBannerUpload.save(OWNER, "moonrise", null, api));
        assertEquals(List.of(OLD_PATH), api.deleted);
    }

    @Test public void rejectedPresetAuthOrRateLimitNeverTriggerRedundantReads() {
        Api api = new Api();
        for (int status : new int[]{400, 401, 429}) {
            api.status = status;
            assertThrows(IOException.class, () -> ProfileBannerUpload.save(OWNER, "grid", null, api));
        }
        assertEquals(3, api.reads);
        assertEquals(3, api.writes);
        assertTrue(api.deleted.isEmpty());
    }

    @Test public void signedOutRepositoryRejectsBothOperations() throws Exception {
        CountDownLatch done = new CountDownLatch(2);
        AtomicReference<String> unexpected = new AtomicReference<>();
        ZeroChillSocialRepository.Callback<String> callback = (value, error) -> {
            if (value != null || !(error instanceof IllegalStateException)) unexpected.set("Unexpected response");
            done.countDown();
        };
        ZeroChillAccountRepository.fetchBanner(RuntimeEnvironment.getApplication(), OWNER, callback);
        ZeroChillAccountRepository.saveBanner(RuntimeEnvironment.getApplication(), OWNER, "waves", null, callback);
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertNull(unexpected.get());
    }
}
