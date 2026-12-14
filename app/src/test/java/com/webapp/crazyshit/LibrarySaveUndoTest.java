package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class LibrarySaveUndoTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final NativeContentItem video = new NativeContentItem(NativeContentItem.KIND_MEDIA,
            "Gallery video", "https://fapello.com/creator/1/", "", "",
            "https://fapello.com/creator/", "", "OnlyFap", "Creator");

    @Test public void watchLaterRemovalRestoresBookmarkMetadataAndIndependentFavorite() {
        FavoriteStore.add(context, video);
        FavoriteStore.setMediaFavorite(context, video, true, "gallery");
        FavoriteStore.Item before = FavoriteStore.watchLater(context).get(0);

        FavoriteStore.Change removal = FavoriteStore.changeWatchLater(context, video, null);
        assertFalse(removal.saved);
        assertFalse(FavoriteStore.contains(context, video.url));
        assertTrue(removal.undo());
        assertFalse(removal.undo());

        FavoriteStore.Item restored = FavoriteStore.watchLater(context).get(0);
        assertTrue(restored.mediaFavorite);
        assertEquals(before.savedAt, restored.savedAt);
        assertEquals(before.content.uploader, restored.content.uploader);
        assertEquals("gallery", restored.galleryKey);
    }

    @Test public void watchLaterUndoKeepsLaterMediaFavoriteAndRejectsSupersededChange() {
        FavoriteStore.Change addition = FavoriteStore.changeWatchLater(context, video, null);
        assertTrue(addition.saved);
        FavoriteStore.setMediaFavorite(context, video, true, "gallery");
        assertTrue(addition.undo());
        assertFalse(FavoriteStore.contains(context, video.url));
        assertEquals("gallery", FavoriteStore.mediaFavorites(context).get(0).galleryKey);

        FavoriteStore.Change superseded = FavoriteStore.changeWatchLater(context, video, null);
        FavoriteStore.remove(context, video.url);
        FavoriteStore.add(context, video);
        assertFalse(superseded.undo());
        assertTrue(FavoriteStore.contains(context, video.url));
    }

    @Test public void mediaUndoRestoresExistingCollectionMembershipWithoutRevivingDeletedCollection() throws Exception {
        String keep = MediaCollectionStore.create(context, "Keep");
        String delete = MediaCollectionStore.create(context, "Delete");
        MediaCollectionStore.assign(context, video, "gallery", new HashSet<>(Arrays.asList(keep, delete)));

        FavoriteStore.Change removal = FavoriteStore.changeMediaFavorite(context, video, false, "");
        assertTrue(MediaCollectionStore.items(context, keep).isEmpty());
        FavoriteStore.add(context, video);
        MediaCollectionStore.delete(context, delete);
        assertTrue(removal.undo());

        assertTrue(FavoriteStore.contains(context, video.url));
        assertEquals("gallery", MediaCollectionStore.items(context, keep).get(0).galleryKey);
        assertNull(MediaCollectionStore.find(context, delete));
    }

    @Test public void creatorUndoRestoresExactReviewedAliasesAndRejectsAccountSwitch() {
        Set<String> original = new HashSet<>(Arrays.asList("sasha foxxx", "unrelated"));
        CreatorFavoriteStore.mergeNames(context, original);
        NativeContentItem creator = new NativeContentItem(NativeContentItem.KIND_CREATOR,
                "Sasha Foxx", "https://fapello.com/sasha-foxx/", "", "", "", "");

        FavoriteStore.Change removal = CreatorFavoriteStore.change(context, creator);
        assertFalse(removal.saved);
        assertEquals(Collections.singleton("unrelated"), CreatorFavoriteStore.names(context));
        assertTrue(removal.undo());
        assertEquals(original, CreatorFavoriteStore.names(context));

        FavoriteStore.Change beforeSwitch = CreatorFavoriteStore.change(context, creator);
        CreatorFavoriteStore.activateAccount(context, "another-account");
        assertFalse(beforeSwitch.undo());
        assertTrue(CreatorFavoriteStore.names(context).isEmpty());
    }
}
