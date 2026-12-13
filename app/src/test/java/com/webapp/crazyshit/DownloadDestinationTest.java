package com.webapp.crazyshit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class DownloadDestinationTest {
    private static final String TREE = "content://com.android.externalstorage.documents/tree/primary%3AMovies";

    @Test public void defaultRoutesAreUnchanged() {
        assertFalse(DownloadDestination.usesService(28, false, ""));
        assertFalse(DownloadDestination.usesService(35, true, ""));
        assertTrue(DownloadDestination.usesService(29, false, ""));
    }

    @Test public void customFoldersRequireAWriterAcrossSupportedAndroidVersions() {
        assertTrue(DownloadDestination.usesService(26, false, TREE));
        assertTrue(DownloadDestination.usesService(35, false, TREE));
        assertTrue(DownloadDestination.usesService(35, true, TREE));
    }

    @Test public void legacyRowsRetainDefaultDestination() {
        VideoDownloadStore.Entry entry = new VideoDownloadStore.Entry(-1, "video", "", "", "",
                "video/mp4", 0, 1, 0, -1, "", 0);
        assertEquals("", entry.destinationTree);
        assertEquals("", entry.withState(4, 5, 10, "", 2).destinationTree);
    }

    @Test public void progressAndPauseRetainOriginalDestination() {
        VideoDownloadStore.Entry entry = new VideoDownloadStore.Entry(-1, "video", "", "", "",
                "video/mp4", 0, 1, 0, -1, "", 0, null, TREE);
        assertEquals(TREE, entry.withState(2, 5, 10, "", 0).destinationTree);
        assertEquals(TREE, entry.withState(4, 5, 10, "", 2).destinationTree);
    }

    @Test public void legacyMetadataDecodesWithDefaultFolder() throws Exception {
        java.lang.reflect.Method decode = VideoDownloadStore.class.getDeclaredMethod("metadata", String.class);
        decode.setAccessible(true);
        VideoDownloadStore.Entry entry = (VideoDownloadStore.Entry) decode.invoke(null, "{\"id\":-1}");
        assertNotNull(entry);
        assertEquals("", entry.destinationTree);
    }

    @Test public void resetDoesNotAlterSavedTransferDestination() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        VideoDownloadStore.Entry entry = new VideoDownloadStore.Entry(-1, "video", "", "", "",
                "video/mp4", 0, 1, 0, -1, "", 0, null, TREE);
        DownloadDestination.reset(context);
        assertEquals("", DownloadDestination.selected(context));
        assertEquals(TREE, entry.destinationTree);
        assertTrue(DownloadDestination.hasGrant(context, ""));
    }

    @Test public void ungrantedOrMalformedFoldersDoNotFallBackToDefault() {
        Context context = ApplicationProvider.getApplicationContext();
        assertFalse(DownloadDestination.hasGrant(context, TREE));
        assertFalse(DownloadDestination.hasGrant(context, "file:///sdcard/Movies"));
    }
}
