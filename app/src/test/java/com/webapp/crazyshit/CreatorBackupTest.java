package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class CreatorBackupTest {
    private final Context context = RuntimeEnvironment.getApplication();

    private NativeContentItem creator(String name) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, name,
                "https://fapello.com/" + name.toLowerCase().replace(" ", "-") + "/", "", "", "", "", "", name);
    }

    @Test public void legacyFavoritesSurviveAndAreSortedOffline() {
        context.getSharedPreferences("creator_favorites", 0).edit()
                .putStringSet("creators", new HashSet<>(Arrays.asList("zoe", "anna"))).commit();
        List<NativeContentItem> items = CreatorCatalog.matching(context, "", true, 8);
        assertEquals(2, items.size()); assertEquals("anna", items.get(0).title);
        assertTrue(CreatorFavoriteStore.contains(context, items.get(1)));
    }

    @Test public void aliasesDisplayOnceUseCachedArtworkAndRemoveTogether() throws Exception {
        context.getSharedPreferences("creator_favorites", 0).edit().putStringSet("creators",
                new HashSet<>(Arrays.asList("sasha foxx", "sasha foxxx"))).commit();
        NativeContentItem rich = new NativeContentItem(NativeContentItem.KIND_CREATOR,
                "Sasha Foxxx", "https://fapello.com/sasha-foxx/", "https://example.com/avatar.jpg",
                "", "", "", "", "Sasha Foxxx");
        CreatorCatalog.remember(context, Arrays.asList(rich));
        List<NativeContentItem> displayed = CreatorCatalog.matching(context, "", true, 8);
        assertEquals(1, displayed.size());
        assertEquals("Sasha Foxx", displayed.get(0).title);
        assertEquals(rich.imageUrl, displayed.get(0).imageUrl);
        assertTrue(CreatorFavoriteStore.contains(context, displayed.get(0)));
        assertEquals(2, CreatorFavoriteStore.names(context).size());
        assertFalse(CreatorFavoriteStore.toggle(context, displayed.get(0)));
        assertTrue(CreatorFavoriteStore.names(context).isEmpty());
    }

    @Test public void oldAliasKeysRoundTripThroughUnchangedBackupFormat() throws Exception {
        context.getSharedPreferences("creator_favorites", 0).edit().putStringSet("creators",
                new HashSet<>(Arrays.asList("sasha foxx", "sasha foxxx"))).commit();
        JSONObject backup = AppBackupStore.export(context);
        assertEquals(1, backup.getInt("version"));
        assertEquals(2, backup.getJSONArray("creators").length());
        context.getSharedPreferences("creator_favorites", 0).edit().clear().commit();
        AppBackupStore.restore(context, backup);
        assertEquals(new HashSet<>(Arrays.asList("sasha foxx", "sasha foxxx")),
                CreatorFavoriteStore.names(context));
        assertEquals(1, CreatorCatalog.matching(context, "", true, 8).size());
    }

    @Test public void exactMatchOutranksAFavoritedPartialMatch() {
        CreatorCatalog.remember(context, Arrays.asList(creator("Anna"), creator("Annabelle")));
        CreatorFavoriteStore.toggle(context, creator("Annabelle"));
        assertEquals("Anna", CreatorCatalog.matching(context, "anna", false, 8).get(0).title);
    }

    @Test public void limitedLookupKeepsLateExactAliasFavoritesAndStableNameTies() throws Exception {
        java.util.ArrayList<NativeContentItem> catalog = new java.util.ArrayList<>();
        for (int i = 150; i > 0; i--) catalog.add(creator("Anna " + i));
        for (String profile : Arrays.asList("first", "second")) {
            catalog.add(new NativeContentItem(NativeContentItem.KIND_CREATOR, "Mía",
                    "https://fapello.com/" + profile + "/", "", "", "", "", "Fapello", "Mía")
                    .withCreatorIdentity(Arrays.asList("Anna"), Arrays.asList("https://fapello.com/" + profile + "/")));
        }
        catalog.add(creator("Anna"));
        context.getSharedPreferences(CreatorCatalog.PREFS, 0).edit()
                .putString("items", ContentItemCodec.encodeList(catalog, 200).toString()).apply();
        context.getSharedPreferences("creator_favorites", 0).edit()
                .putStringSet("creators", java.util.Set.of("anna 150")).apply();
        List<NativeContentItem> top = CreatorCatalog.matching(context, "Ánna", false, 4);
        assertEquals(4, top.size());
        assertEquals("Anna", top.get(0).title);
        assertEquals("https://fapello.com/first/", top.get(1).url);
        assertEquals("https://fapello.com/second/", top.get(2).url);
        assertEquals("Anna 150", top.get(3).title);
        assertEquals("Anna 1", CreatorCatalog.matching(context, "", false, 2).get(1).title);
        assertTrue(CreatorCatalog.matching(context, "Anna", false, 0).isEmpty());
    }

    @Test public void currentOnlyFapListingCachesAppearOffline() throws Exception {
        NativeContentItem hot = creator("Hot Listing Creator");
        context.getSharedPreferences("fapzone_creator_feed_v3_2", 0).edit()
                .putString("items", ContentItemCodec.encodeList(Arrays.asList(hot), 5).toString())
                .commit();
        List<NativeContentItem> results = CreatorCatalog.matching(context, "hot listing", false, 8);
        assertEquals("Hot Listing Creator", results.get(0).title);
    }

    @Test public void similarSearchNamesDoNotHideALegacyFavorite() throws Exception {
        context.getSharedPreferences("creator_favorites", 0).edit()
                .putStringSet("creators", new HashSet<>(Arrays.asList("mia"))).commit();
        CreatorCatalog.remember(context, Arrays.asList(creator("Mía")));
        assertEquals(2, CreatorCatalog.matching(context, "mia", false, 8).size());
        List<NativeContentItem> favorites = CreatorCatalog.matching(context, "", true, 8);
        assertEquals(1, favorites.size());
        assertEquals("mia", favorites.get(0).title);
        assertEquals("mia", AppBackupStore.export(context).getJSONArray("creators")
                .getJSONObject(0).getString("name"));
    }

    @Test public void backupRestoresVerifiedProfileMetadataWithoutChangingFavoriteKey() throws Exception {
        NativeContentItem item = new NativeContentItem(NativeContentItem.KIND_CREATOR,
                "Example Creator", "https://fapello.com/example/", "", "", "", "",
                "Fapello", "Example Creator")
                .withCreatorIdentity(Arrays.asList("known-handle"),
                        Arrays.asList("https://fapello.com/example/"));
        CreatorFavoriteStore.toggle(context, item);
        JSONObject backup = AppBackupStore.export(context);
        context.getSharedPreferences(CreatorCatalog.PREFS, 0).edit().clear().commit();
        context.getSharedPreferences("creator_favorites", 0).edit().clear().commit();
        AppBackupStore.restore(context, backup);
        CreatorCatalog.FavoriteGroup restored = CreatorCatalog.favoriteGroups(context).get(0);
        assertTrue(restored.item.creatorAliases.contains("known-handle"));
        assertEquals(item.url, restored.item.url);
        assertTrue(CreatorFavoriteStore.names(context).contains("example creator"));
    }

    @Test public void legacyFavoriteWithConflictingProfilesStaysUnresolved() {
        context.getSharedPreferences("creator_favorites", 0).edit()
                .putStringSet("creators", new HashSet<>(Arrays.asList("same"))).commit();
        NativeContentItem first = new NativeContentItem(NativeContentItem.KIND_CREATOR, "Same",
                "https://fapello.com/profile-one/", "", "", "", "", "Fapello", "same");
        NativeContentItem second = new NativeContentItem(NativeContentItem.KIND_CREATOR, "Same",
                "https://fapello.com/profile-two/", "", "", "", "", "Fapello", "same");
        CreatorCatalog.remember(context, Arrays.asList(first, second));
        assertEquals(2, CreatorCatalog.matching(context, "same", false, 10).size());
        assertEquals("", CreatorCatalog.favoriteGroups(context).get(0).item.url);
        assertTrue(CreatorFavoriteStore.names(context).contains("same"));
    }

    @Test public void legacyCompositeDiscardsUnverifiedProfileButRetainsFavorite() throws Exception {
        NativeContentItem composite = new NativeContentItem(NativeContentItem.KIND_CREATOR, "Same",
                "https://fapello.com/wrong-profile/", "https://example.com/other.jpg", "", "",
                "", "Fapello + OnlyHaven", "same");
        context.getSharedPreferences(CreatorCatalog.PREFS, 0).edit()
                .putString("items", ContentItemCodec.encodeList(Arrays.asList(composite), 5).toString())
                .commit();
        context.getSharedPreferences("creator_favorites", 0).edit()
                .putStringSet("creators", new HashSet<>(Arrays.asList("same"))).commit();
        NativeContentItem favorite = CreatorCatalog.favoriteGroups(context).get(0).item;
        assertEquals("Same", favorite.title);
        assertEquals("", favorite.url);
        assertEquals("", favorite.imageUrl);
        assertTrue(CreatorFavoriteStore.contains(context, favorite));
    }

    @Test public void roundTripMergesSavedItemsAndRestoresSettings() throws Exception {
        CreatorFavoriteStore.toggle(context, creator("Anna"));
        FavoriteStore.add(context, "First", "https://crazyshit.com/video/first");
        context.getSharedPreferences("app_prefs", 0).edit().putBoolean("haptics_enabled", false)
                .putString("private_cookie", "must-not-be-exported").commit();
        JSONObject backup = AppBackupStore.export(context);
        assertFalse(backup.toString().contains("private_cookie"));
        CreatorFavoriteStore.toggle(context, creator("Zoe"));
        FavoriteStore.add(context, "Second", "https://crazyshit.com/video/second");
        context.getSharedPreferences("app_prefs", 0).edit().putBoolean("haptics_enabled", true).commit();
        AppBackupStore.restore(context, backup);
        AppBackupStore.restore(context, backup);
        assertEquals(2, CreatorFavoriteStore.names(context).size());
        assertEquals(2, FavoriteStore.load(context).size());
        assertFalse(context.getSharedPreferences("app_prefs", 0).getBoolean("haptics_enabled", true));
        assertEquals("must-not-be-exported", context.getSharedPreferences("app_prefs", 0).getString("private_cookie", ""));
    }

    @Test public void collectionsRoundTripAndLegacyBackupPreservesMembership() throws Exception {
        NativeContentItem media = OnlyFapVideoMetadata.basic(
                "Saved video", "https://bunkr.cr/f/fixture", "")
                .withSourceMedia("https://media.example.com/video.mp4", "https://bunkr.cr/a/fixture");
        FavoriteStore.add(context, media);
        String collection = MediaCollectionStore.create(context, "Saved clips");
        MediaCollectionStore.assign(context, media, "", java.util.Collections.singleton(collection));
        JSONObject backup = AppBackupStore.export(context);

        context.getSharedPreferences("watch_later", 0).edit().clear().commit();
        AppBackupStore.restore(context, backup);
        assertTrue(FavoriteStore.contains(context, media.url));
        assertEquals("Saved clips", MediaCollectionStore.find(context, collection).name);
        assertEquals(media.url, MediaCollectionStore.items(context, collection).get(0).url);

        backup.remove("collections"); // The public 7.4 format has no collection field.
        AppBackupStore.restore(context, backup);
        assertEquals(media.url, MediaCollectionStore.items(context, collection).get(0).url);

        JSONObject content = backup.getJSONArray("watchLater").getJSONObject(0).getJSONObject("content");
        content.put("sourceMediaUrl", "file:///tmp/fixture");
        try {
            AppBackupStore.restore(context, backup);
            fail("Local source links must be rejected before restore");
        } catch (java.io.IOException expected) {
            assertEquals(media.url, MediaCollectionStore.items(context, collection).get(0).url);
        }
    }

    @Test public void invalidImportLeavesAllExistingDataAlone() throws Exception {
        CreatorFavoriteStore.toggle(context, creator("Anna"));
        JSONObject backup = AppBackupStore.export(context);
        backup.getJSONObject("settings").put("private_cookie", "bad");
        try { AppBackupStore.restore(context, backup); fail("Import should fail"); } catch (java.io.IOException expected) { }
        assertEquals(1, CreatorFavoriteStore.names(context).size());
        assertFalse(context.getSharedPreferences("app_prefs", 0).contains("private_cookie"));
    }

    @Test public void interfaceStyleBackupRoundTripsAndRejectsUnknownStyle() throws Exception {
        AppearanceTheme.setInterfaceStyle(context, InterfaceStyle.CLASSIC);
        AppearanceTheme.prefs(context).edit().putBoolean(AppearanceTheme.KEY_BRANDED_TITLES, true).commit();
        JSONObject backup = AppBackupStore.export(context);
        assertEquals("CLASSIC", backup.getJSONObject("settings").getString(AppearanceTheme.KEY_INTERFACE_STYLE));
        AppearanceTheme.setInterfaceStyle(context, InterfaceStyle.MATERIAL_3);
        AppearanceTheme.prefs(context).edit().remove(AppearanceTheme.KEY_BRANDED_TITLES).commit();
        AppBackupStore.restore(context, backup);
        assertEquals(InterfaceStyle.CLASSIC, AppearanceTheme.interfaceStyle(context));
        assertTrue(AppearanceTheme.brandedTitles(context));
        backup.getJSONObject("settings").put(AppearanceTheme.KEY_INTERFACE_STYLE, "UNKNOWN");
        try { BackupDocument.validate(backup); fail("Unknown style should be rejected"); }
        catch (java.io.IOException expected) { }
    }

    @Test public void headingAndAppFontsRoundTripIndependently() throws Exception {
        android.content.SharedPreferences.Editor editor = AppearanceTheme.prefs(context).edit();
        AppearanceFont.write(editor, AppearanceFont.KEY_HEADING, AppearanceFont.ROAD_RAGE);
        AppearanceFont.write(editor, AppearanceFont.KEY_APP, AppearanceFont.GEIST);
        editor.commit();
        JSONObject backup = AppBackupStore.export(context);
        AppearanceTheme.prefs(context).edit().remove(AppearanceFont.KEY_HEADING)
                .remove(AppearanceFont.KEY_APP).commit();
        assertEquals(AppearanceFont.MATCH_LAYOUT, AppearanceFont.read(context, AppearanceFont.KEY_HEADING));
        AppBackupStore.restore(context, backup);
        assertEquals(AppearanceFont.ROAD_RAGE, AppearanceFont.read(context, AppearanceFont.KEY_HEADING));
        assertEquals(AppearanceFont.GEIST, AppearanceFont.read(context, AppearanceFont.KEY_APP));
        backup.getJSONObject("settings").put(AppearanceFont.KEY_APP, "UNKNOWN");
        try { BackupDocument.validate(backup); fail("Unknown font should be rejected"); }
        catch (java.io.IOException expected) { }
    }

    @Test public void invalidWebLinksAndFutureSchemasAreRejected() throws Exception {
        CreatorFavoriteStore.toggle(context, creator("Anna"));
        JSONObject backup = AppBackupStore.export(context);
        backup.getJSONArray("creators").getJSONObject(0).put("url", "file:///etc/passwd");
        try { BackupDocument.validate(backup); fail(); } catch (java.io.IOException expected) { }
        backup = AppBackupStore.export(context).put("version", 2);
        try { BackupDocument.validate(backup); fail(); } catch (java.io.IOException expected) { }
    }

    @Test public void oversizedFilesAreRejectedBeforeParsing() throws Exception {
        byte[] bytes = new byte[BackupDocument.MAX_BYTES + 1];
        try { BackupDocument.read(new java.io.ByteArrayInputStream(bytes)); fail(); }
        catch (java.io.IOException expected) { assertTrue(expected.getMessage().contains("large")); }
    }
}
