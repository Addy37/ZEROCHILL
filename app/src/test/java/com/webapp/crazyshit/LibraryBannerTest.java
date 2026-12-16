package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.widget.SeekBar;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h780dp-mdpi",
        shadows = {LibraryHeaderArtworkTest.Session.class, LibraryBannerTest.Server.class})
public class LibraryBannerTest {
    private static final String PHOTO = "photo_123456789abcdef0123456789abcdef0";
    private static volatile byte[] sent;
    private static boolean reject;
    private static volatile ZeroChillSocialRepository.Callback<String> pending;

    @Implements(value = ZeroChillAccountRepository.class, isInAndroidSdk = false)
    public static class Server {
        @Implementation protected static void saveBanner(Context app, String owner, String preset,
                byte[] jpeg, ZeroChillSocialRepository.Callback<String> callback) {
            if (jpeg != null) {
                sent = jpeg;
                pending = callback;
                return;
            }
            if (reject) callback.complete(null, new IOException("Unavailable"));
            else callback.complete(preset == null ? PHOTO : preset, null);
        }
    }

    @org.junit.Before public void reset() { sent = null; pending = null; reject = false; }

    @Test public void serverChoiceSurvivesReopeningAndStaleResponsesNeverReplaceANewBanner() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        int before = LibraryBanner.revision();
        LibraryBanner.publishPreset(app, "owner", "orbit", (ok, error) -> assertTrue(ok));
        LibraryBanner.cacheRead(app, "owner", "waves", before);
        LibraryBanner.cache(app, "other", PHOTO);
        assertEquals("orbit", LibraryBanner.selected(app, "owner"));
        assertTrue(LibraryBanner.selected(app, "other").isEmpty());
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            LibraryProfileHeader header = new LibraryProfileHeader(host);
            host.setContentView(header);
            LibraryCoverArtwork cover = ReflectionHelpers.getField(header, "cover");
            assertEquals(LibraryCoverArtwork.Style.ORBIT, cover.style());
            ZeroChillPublicProfileUiTest.capture(header, "library-banner25-home.png", 360, 210);
            reject = true;
            LibraryBanner.publishPreset(app, "owner", "", (ok, error) -> assertFalse(ok));
            assertEquals("orbit", LibraryBanner.selected(app, "owner"));
            AccountProfileCache.clear(app);
            assertTrue(LibraryBanner.selected(app, "owner").isEmpty());
            header.close();
        }
    }

    @Test public void pickPreviewZoomAndSaveOnlyCroppedPixels() throws Exception {
        try (var controller = Robolectric.buildActivity(LibraryBannerActivity.class).setup()) {
            LibraryBannerActivity host = controller.get();
            var pick = shadowOf(host).getNextStartedActivityForResult();
            assertEquals(android.provider.MediaStore.ACTION_PICK_IMAGES, pick.intent.getAction());
            assertEquals("image/*", pick.intent.getType());
            Uri uri = Uri.parse("content://fixture.invalid/new-cover");
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ShowsPosterGalleryTest.artwork(3, false).compress(Bitmap.CompressFormat.PNG, 100, png);
            shadowOf(host.getContentResolver()).registerInputStreamSupplier(uri,
                    () -> new ByteArrayInputStream(png.toByteArray()));
            host.onActivityResult(pick.requestCode, Activity.RESULT_OK, new Intent().setData(uri));
            View root = host.findViewById(android.R.id.content);
            View button = LibraryProfileTest.text(root, "Publish banner");
            for (int i=0; i<300 && !button.isEnabled(); ++i) {
                Thread.sleep(10);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertTrue(button.isEnabled());
            assertTrue(LibraryBanner.selected(host, "owner").isEmpty());
            SeekBar zoom = ReflectionHelpers.getField(host, "zoom");
            zoom.setProgress(30);
            ZeroChillPublicProfileUiTest.capture(root, "library-banner25-picker.png", 360, 700);
            button.performClick();
            for (int i=0; i<300 && pending == null; ++i) {
                Thread.sleep(10);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertNotNull(pending);
            host.onBackPressed();
            assertFalse(host.isFinishing());
            controller.recreate();
            LibraryBannerActivity after = controller.get();
            assertNotSame(host, after);
            assertFalse(LibraryProfileTest.text(after.findViewById(android.R.id.content), "Publish banner").isEnabled());
            pending.complete(PHOTO, null);
            shadowOf(Looper.getMainLooper()).idle();
            assertNotNull(sent);
            assertTrue(sent.length <= ProfileBannerUpload.MAX_BYTES);
            assertEquals(PHOTO, LibraryBanner.selected(after, "owner"));
            assertEquals(Activity.RESULT_OK, shadowOf(after).getResultCode());
            Bitmap crop = BitmapFactory.decodeByteArray(sent, 0, sent.length);
            assertEquals(1440, crop.getWidth());
            assertEquals(576, crop.getHeight());
            assertNotEquals(Color.BLACK, crop.getPixel(700, 120));
            assertTrue(after.isFinishing());
        }
    }

    @Test public void discreetModeAlsoConcealsTheBannerEditor() {
        Context app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("app_prefs", 0).edit().putBoolean(LibraryPrivacy.SETTING, true).commit();
        try (var controller = Robolectric.buildActivity(LibraryBannerActivity.class).setup()) {
            View root = controller.get().getWindow().getDecorView();
            root.getViewTreeObserver().dispatchOnPreDraw();
            View curtain = root.findViewWithTag("library-curtain");
            assertNotNull(curtain);
            assertEquals(View.VISIBLE, curtain.getVisibility());
        }
    }

    @Test public void cancellationKeepsPreviousPhotoAndDoesNotPersistUri() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        LibraryBanner.cache(app, "owner", PHOTO);
        String first = LibraryBanner.selected(app, "owner");
        try (var controller = Robolectric.buildActivity(LibraryBannerActivity.class).setup()) {
            var editor = controller.get();
            var pick = shadowOf(editor).getNextStartedActivityForResult();
            editor.onActivityResult(pick.requestCode, Activity.RESULT_CANCELED, null);
            assertTrue(editor.isFinishing());
            assertEquals(first, LibraryBanner.selected(editor, "owner"));
            assertNull(sent);
        }
    }
}
