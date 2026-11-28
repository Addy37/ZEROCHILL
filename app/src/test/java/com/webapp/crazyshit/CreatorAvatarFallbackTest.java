package com.webapp.crazyshit;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class CreatorAvatarFallbackTest {
    private NativeContentItem creator(String url) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, "Sample", url, "", "", "", "", "", "sample");
    }

    @Test public void explicitProfilesOnlyNotDisplayNameOrBunkrAlbums() {
        NativeContentItem item = creator("https://cum.st/creators/patreon/123").withCreatorIdentity(
                Collections.singletonList("sample"), Arrays.asList("https://pawchive.pw/patreon/user/123",
                        "https://example.org/creator/sample"));
        assertEquals(Arrays.asList(item.url, "https://pawchive.pw/patreon/user/123"),
                CreatorAvatarFallback.profiles(item, null));
        assertTrue(CreatorAvatarFallback.profiles(creator(""), null).isEmpty());
    }

    @Test public void staticThumbnailOnly() {
        assertTrue(CreatorAvatarFallback.eligibleThumbnail(new NativeContentItem(
                NativeContentItem.KIND_IMAGE, "Photo", "https://example.org/photo.jpg",
                "https://example.org/thumb.jpg", "", "", "")));
        assertTrue(CreatorAvatarFallback.eligibleThumbnail(new NativeContentItem(
                NativeContentItem.KIND_MEDIA, "Video", "https://example.org/clip.mp4",
                "https://example.org/thumb.jpg", "", "", "")));
        assertFalse(CreatorAvatarFallback.eligibleThumbnail(new NativeContentItem(
                NativeContentItem.KIND_MEDIA, "Video", "https://example.org/clip.mp4",
                "https://example.org/clip.mp4", "", "", "")));
        assertFalse(CreatorAvatarFallback.eligibleThumbnail(new NativeContentItem(
                NativeContentItem.KIND_IMAGE, "Photo", "https://example.org/photo.jpg",
                "", "", "", "")));
    }

    @Test public void holderKeyChangesWhenProfileChangesEvenWithMissingArtwork() {
        assertNotEquals(CreatorAvatarFallback.bindingKey(creator("https://cum.st/creators/patreon/123")),
                CreatorAvatarFallback.bindingKey(creator("https://cum.st/creators/patreon/456")));
    }
}
