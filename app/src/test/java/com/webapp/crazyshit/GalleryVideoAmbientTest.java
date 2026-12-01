package com.webapp.crazyshit;

import androidx.media3.common.VideoSize;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GalleryVideoAmbientTest {
    @Test public void detectsLetterboxingInEitherOrientation() {
        VideoSize landscape = new VideoSize(1920, 1080);
        VideoSize portrait = new VideoSize(1080, 1920);

        assertTrue(GalleryVideoAmbient.hasUnusedSpace(landscape, 1080, 1920));
        assertTrue(GalleryVideoAmbient.hasUnusedSpace(portrait, 1920, 1080));
        assertTrue(GalleryVideoAmbient.hasUnusedSpace(landscape, 2400, 1080));
        assertFalse(GalleryVideoAmbient.hasUnusedSpace(landscape, 1920, 1080));
        assertFalse(GalleryVideoAmbient.hasUnusedSpace(portrait, 1080, 1920));
    }

    @Test public void honorsDisplayAspectAndIgnoresUnmeasuredOrNearMatchingViewports() {
        VideoSize anamorphic = new VideoSize(720, 480, 32f / 27f);

        assertFalse(GalleryVideoAmbient.hasUnusedSpace(anamorphic, 1920, 1080));
        assertFalse(GalleryVideoAmbient.hasUnusedSpace(anamorphic, 1928, 1080));
        assertTrue(GalleryVideoAmbient.hasUnusedSpace(anamorphic, 1440, 1080));
        assertFalse(GalleryVideoAmbient.hasUnusedSpace(anamorphic, 0, 1080));
        assertFalse(GalleryVideoAmbient.hasUnusedSpace(VideoSize.UNKNOWN, 1920, 1080));
    }
}
