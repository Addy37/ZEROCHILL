package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.net.ConnectivityManager;
import android.os.Looper;
import android.view.View;

import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, shadows = {CreatorAvatarArtworkTest.CoverPreview.class,
        CreatorAvatarArtworkTest.Albums.class, CreatorAvatarArtworkTest.Haven.class})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CreatorAvatarArtworkTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final Map<String, byte[]> responses = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();

    @Implements(value = FapelloRepository.class, isInAndroidSdk = false)
    public static class CoverPreview {
        static List<NativeContentItem> items = Collections.emptyList();
        static List<FapelloRepository.Model> matches;
        static CountDownLatch hold;
        static final List<String> searches = new CopyOnWriteArrayList<>();
        static final List<String> lookups = new CopyOnWriteArrayList<>();
        @Implementation protected List<FapelloRepository.Model> searchGalleryModels(
                Context context, String query, int limit) {
            searches.add(query);
            if (hold != null) try {
                if (!hold.await(6, TimeUnit.SECONDS)) throw new AssertionError("Search timed out");
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return Collections.emptyList();
            }
            return matches;
        }
        @Implementation protected List<NativeContentItem> fetchCreatorPreview(Context context,
                FapelloRepository.Model model, boolean hasAlternative) {
            lookups.add(model.name);
            return items;
        }
    }

    @Implements(value = BunkrRepository.class, isInAndroidSdk = false)
    public static class Albums {
        static List<NativeContentItem> results;
        @Implementation protected List<NativeContentItem> searchAlbums(Context context, String query, int page) {
            return results;
        }
        @Implementation protected List<NativeContentItem> fetchAlbum(Context context, String url, int page) {
            throw new AssertionError("Unexpected album fetch");
        }
    }

    @Implements(value = OnlyHavenRepository.class, isInAndroidSdk = false)
    public static class Haven {
        static String body;
        @Implementation protected String fetchConfiguredText(Context app, SourceConfig.OnlyHaven config, String url) {
            return body;
        }
    }

    @Before public void useLocalImageFixtures() {
        CoverPreview.items = Collections.emptyList();
        CoverPreview.lookups.clear();
        CoverPreview.searches.clear();
        CoverPreview.hold = null;
        CoverPreview.matches = Collections.emptyList();
        Albums.results = Collections.emptyList();
        Haven.body = "[]";
        Glide.get(context).getRegistry().replace(GlideUrl.class, InputStream.class,
                new ModelLoaderFactory<GlideUrl, InputStream>() {
            @Override public ModelLoader<GlideUrl, InputStream> build(MultiModelLoaderFactory factory) {
                return new ModelLoader<GlideUrl, InputStream>() {
                    @Override public boolean handles(GlideUrl url) { return true; }
                    @Override public LoadData<InputStream> buildLoadData(
                            GlideUrl url, int width, int height, Options options) {
                        return new LoadData<>(url, new DataFetcher<InputStream>() {
                            @Override public void loadData(Priority priority, DataCallback<? super InputStream> callback) {
                                requests.add(url.toStringUrl());
                                byte[] body = responses.get(url.toStringUrl());
                                if (body == null) callback.onLoadFailed(new FileNotFoundException(url.toStringUrl()));
                                else callback.onDataReady(new ByteArrayInputStream(body));
                            }
                            @Override public void cleanup() { }
                            @Override public void cancel() { }
                            @Override public Class<InputStream> getDataClass() { return InputStream.class; }
                            @Override public DataSource getDataSource() { return DataSource.REMOTE; }
                        });
                    }
                };
            }

            @Override public void teardown() { }
        });
    }

    @Test public void cachedMergedArtworkBeatsRemotePreferredAndCustomArtworkBeatsBoth() throws Exception {
        NativeContentItem primary = creator("Artalpha", "preferred");
        NativeContentItem member = creator("Artbeta", "alternate");
        favorites(primary, member);
        assertTrue(ManualCreatorMergeStore.merge(context, Collections.singleton("artalpha"),
                Collections.singleton("artbeta"), "artalpha", "artalpha"));
        responses.put(member.imageUrl, pixels(Color.BLUE));
        responses.put(primary.imageUrl, pixels(Color.RED));
        GlideUrl cached = CreatorAvatarFallback.model(member.imageUrl, member.url);
        com.bumptech.glide.request.FutureTarget<File> download = Glide.with(context).downloadOnly()
                .load(cached).submit();
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try { assertTrue(download.get(5, TimeUnit.SECONDS).isFile()); }
            catch (Exception error) { throw new AssertionError(error); }
        }).get(6, TimeUnit.SECONDS);
        Glide.with(context).clear(download);
        requests.clear();

        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            assertColor(Color.BLUE, avatar(holder(grid(controller.get()), 0)));
            assertTrue(requests.isEmpty());
        }

        String custom = "https://artwork-fixture.invalid/custom.png";
        responses.put(custom, pixels(Color.GREEN));
        assertTrue(CreatorAvatarOverrideStore.save(context, new LinkedHashSet<>(Arrays.asList("artalpha", "artbeta")),
                custom, primary.url, .25f, .75f, 1.5f));
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorAvatarImageView view = avatar(holder(grid(controller.get()), 0));
            assertColor(Color.GREEN, view);
            assertEquals(.25f, view.avatarFocusX(), .001f);
            assertEquals(1.5f, view.avatarZoom(), .001f);
            assertEquals(Collections.singletonList(custom), requests);
        }
    }

    @Test public void missingOfficialImageUsesPreparedFileForThatExactCreatorOnce() throws Exception {
        NativeContentItem creator = creator("Artgamma", "missing");
        favorites(creator);
        CreatorGallerySpec spec = favoriteSpec();
        NativeContentItem photo = photo("gamma");
        storeSnapshot(spec.sessionKey, photo);
        prepare(photo, Color.GREEN);

        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            assertColor(Color.GREEN, avatar(holder(grid(controller.get()), 0)));
            assertEquals(Collections.singletonList(creator.imageUrl), requests);
        }
    }

    @Test public void offlineCacheCompletionUpdatesTheBoundTileAndRejectsAnUnrelatedSession() throws Exception {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(null);
        NativeContentItem creator = creator("Artomega", "offline");
        favorites(creator);
        CreatorGallerySpec spec = favoriteSpec();
        NativeContentItem photo = photo("omega");
        NativeContentItem unrelated = photo("unrelated");
        String wrongSession = storeSnapshot("another:creator", unrelated);
        prepare(unrelated, Color.RED);
        cacheRecord(spec, wrongSession, 1);

        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            RecyclerView grid = grid(controller.get());
            RecyclerView.ViewHolder original = holder(grid, 0);
            CreatorAvatarImageView avatar = avatar(original);
            await(() -> Boolean.TRUE.equals(ReflectionHelpers.getField(original, "needsGalleryArtwork"))
                    && Boolean.FALSE.equals(ReflectionHelpers.getField(original, "galleryLoading")));
            assertFalse(avatar.getDrawable() instanceof BitmapDrawable);

            String exactSession = storeSnapshot(spec.sessionKey, photo);
            cacheRecord(spec, exactSession, 0);
            assertTrue(CreatorAvatarFallback.favoriteGalleryArtwork(context,
                    CreatorAvatarFallback.favoriteSessionKeys(spec)).isEmpty());
            prepare(photo, Color.BLUE);
            cacheRecord(spec, exactSession, 1);

            assertColor(Color.BLUE, avatar);
            assertSame(original, grid.findViewHolderForAdapterPosition(0));
            assertTrue(requests.isEmpty());

            @SuppressWarnings("unchecked") RecyclerView.Adapter<RecyclerView.ViewHolder> adapter = grid.getAdapter();
            adapter.onViewRecycled(original);
            assertFalse(avatar.getDrawable() instanceof BitmapDrawable);
            assertNull(ReflectionHelpers.getField(original, "artworkBinding"));
        }
    }

    @Test public void mergedGalleryIncludesAnExplicitMembersPreparedSession() throws Exception {
        NativeContentItem primary = creator("Artalpha", "");
        NativeContentItem member = creator("Artbeta", "");
        LinkedHashMap<String, NativeContentItem> members = new LinkedHashMap<>();
        members.put("artalpha", primary);
        members.put("artbeta", member);
        CreatorGallerySpec spec = CreatorGallerySpec.from(
                new CreatorCatalog.FavoriteGroup(primary, members, members.keySet(), true));
        NativeContentItem media = photo("artbeta");
        String memberKey = CreatorGallerySpec.from(member).sessionKey;
        storeSnapshot(memberKey, media);
        File prepared = prepare(media, Color.BLUE);
        assertEquals(Collections.singletonList(prepared), CreatorAvatarFallback.favoriteGalleryArtwork(
                context, CreatorAvatarFallback.favoriteSessionKeys(spec)));
    }

    @Test public void photoWithoutAvatarRecoversOnceAndBeatsCachedVideo() throws Exception {
        NativeContentItem creator = creator("Artcover", "");
        favorites(creator);
        CreatorGallerySpec spec = favoriteSpec();
        String picture = "https://artwork-fixture.invalid/cover-photo.png";
        NativeContentItem photo = new NativeContentItem(NativeContentItem.KIND_IMAGE, "Photo",
                "https://fapello.com/artcover/1/", picture, "", "", "");
        NativeContentItem video = new NativeContentItem(NativeContentItem.KIND_MEDIA, "Video",
                "https://fapello.com/artcover/2/", "", "", "", "");
        prepare(video, Color.RED);
        String session = BunkrGallerySessionStore.createCreator("Fixture", "", spec.sessionKey);
        BunkrGallerySessionStore.recordCreatorBatch(context, session, Arrays.asList(video, photo), true,
                new JSONObject().put("query", "fixture"));
        cacheRecord(spec, session, 1);
        responses.put(picture, pixels(Color.GREEN));
        File cover = CreatorAvatarFallback.favoriteCoverFile(context,
                CreatorAvatarFallback.favoriteSessionKeys(spec));

        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorAvatarImageView view = avatar(holder(grid(controller.get()), 0));
            await(() -> cover.isFile() && view.getDrawable() instanceof BitmapDrawable
                    && Color.green(((BitmapDrawable) view.getDrawable()).getBitmap().getPixel(0, 0)) > 200);
            assertEquals(Collections.singletonList(picture), requests);
        }
        requests.clear();
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorAvatarImageView view = avatar(holder(grid(controller.get()), 0));
            await(() -> view.getDrawable() instanceof BitmapDrawable
                    && Color.green(((BitmapDrawable) view.getDrawable()).getBitmap().getPixel(0, 0)) > 200);
            assertTrue(requests.isEmpty());
        }
    }

    @Test public void unopenedFavoriteRecoversCoverWithoutCreatingGalleryOrCacheJob() throws Exception {
        NativeContentItem creator = creator("Artunopened", "");
        favorites(creator);
        CreatorGallerySpec spec = favoriteSpec();
        String picture = "https://artwork-fixture.invalid/unopened-photo.png";
        CoverPreview.items = Collections.singletonList(new NativeContentItem(NativeContentItem.KIND_IMAGE,
                "Photo", "https://fapello.com/artunopened/1/", picture, "", "", ""));
        responses.put(picture, pixels(Color.GREEN));
        File cover = CreatorAvatarFallback.favoriteCoverFile(context,
                CreatorAvatarFallback.favoriteSessionKeys(spec));
        assertNull(BunkrGallerySessionStore.recentCreatorId(context, spec.sessionKey));
        assertNull(GalleryIndexWorker.record(context, spec.sessionKey));
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorAvatarImageView view = avatar(holder(grid(controller.get()), 0));
            await(() -> cover.isFile() && view.getDrawable() instanceof BitmapDrawable
                    && Color.green(((BitmapDrawable) view.getDrawable()).getBitmap().getPixel(0, 0)) > 200);
            assertEquals(Collections.singletonList("Artunopened"), CoverPreview.lookups);
            assertEquals(Collections.singletonList(picture), requests);
            assertNull(BunkrGallerySessionStore.recentCreatorId(context, spec.sessionKey));
            assertNull(GalleryIndexWorker.record(context, spec.sessionKey));
        }
        requests.clear();
        CoverPreview.lookups.clear();
        try (ActivityController<CreatorsActivity> controller = Robolectric.buildActivity(CreatorsActivity.class).setup()) {
            CreatorAvatarImageView view = avatar(holder(grid(controller.get()), 0));
            await(() -> view.getDrawable() instanceof BitmapDrawable
                    && Color.green(((BitmapDrawable) view.getDrawable()).getBitmap().getPixel(0, 0)) > 200);
            assertTrue(requests.isEmpty());
            assertTrue(CoverPreview.lookups.isEmpty());
        }
    }

    @Test public void sharedCreatorWithoutLocalMetadataUsesUnifiedCoverAndDoesNotFavorite() throws Exception {
        CoverPreview.matches = List.of(new FapelloRepository.Model("Artshared", "https://fapello.com/artshared/", ""));
        String picture = "https://artwork-fixture.invalid/shared-cover.png";
        CoverPreview.items = Collections.singletonList(new NativeContentItem(NativeContentItem.KIND_IMAGE,
                "Photo", "https://fapello.com/artshared/1/", picture, "", "", ""));
        responses.put(picture, pixels(Color.GREEN));
        ZeroChillSocialRepository.SharedCreator creator = new ZeroChillSocialRepository.SharedCreator(
                new JSONObject().put("creator_key", "artshared").put("creator_name", "Artshared"));
        CreatorCatalog.FavoriteGroup group = CreatorCoverArtwork.sharedGroup(creator);
        CreatorGallerySpec spec = CreatorGallerySpec.from(group);
        File cover = CreatorAvatarFallback.favoriteCoverFile(context,
                CreatorAvatarFallback.favoriteSessionKeys(spec));
        try (ActivityController<android.app.Activity> controller =
                     Robolectric.buildActivity(android.app.Activity.class).setup()) {
            android.widget.ImageView image = new android.widget.ImageView(controller.get());
            controller.get().setContentView(image);
            ProfilePresentation.creatorArtwork(image, creator, false);
            await(() -> cover.isFile() && image.getDrawable() instanceof BitmapDrawable
                    && Color.green(((BitmapDrawable) image.getDrawable()).getBitmap().getPixel(0, 0)) > 200);
            assertEquals(Collections.singletonList("Artshared"), CoverPreview.lookups);
            assertEquals(Collections.singletonList(picture), requests);
            assertFalse(CreatorFavoriteStore.names(context).contains("artshared"));
            assertNull(GalleryIndexWorker.record(context, spec.sessionKey));
            CreatorCoverArtwork.cancel(image);
        }
    }

    private Future<File> resolveShared(String key, boolean online) throws Exception {
        ZeroChillSocialRepository.SharedCreator creator = new ZeroChillSocialRepository.SharedCreator(
                new JSONObject().put("creator_key", key).put("creator_name", "Decorated display name"));
        CreatorCatalog.FavoriteGroup group = CreatorCoverArtwork.sharedGroup(creator);
        return CreatorAvatarFallback.COVER_IO.submit(() -> CreatorAvatarFallback.resolveFavoriteArtwork(
                context, CreatorAvatarFallback.favoriteSessionKeys(CreatorGallerySpec.from(group)), online, group));
    }

    @Test public void exactHomePortraitCanBeReusedWithoutBorrowingAnotherProfilesArt() throws Exception {
        NativeContentItem artist = creator("Localartist", "");
        File portrait = CreatorAvatarFallback.favoriteCoverFile(context, Collections.singleton(
                "onlyfap-portrait:" + CreatorAvatarFallback.homeProfile(artist)));
        Files.createDirectories(portrait.getParentFile().toPath());
        Files.write(portrait.toPath(), pixels(Color.GREEN));
        for (NativeContentItem item : List.of(artist, creator("Localartist2", ""))) {
            CreatorCatalog.FavoriteGroup group = CreatorCoverArtwork.singleGroup(item);
            File result = CreatorAvatarFallback.COVER_IO.submit(() -> CreatorAvatarFallback.resolveFavoriteArtwork(
                    context, CreatorAvatarFallback.favoriteSessionKeys(CreatorGallerySpec.from(group)),
                    false, group)).get(3, TimeUnit.SECONDS);
            assertEquals(item == artist ? portrait : null, result);
        }
        assertTrue(CoverPreview.searches.isEmpty());
        assertTrue(requests.isEmpty());
    }

    @Test public void simultaneousPublicTilesShareVerifiedPortraitAndReuseItOffline() throws Exception {
        String image = "https://artwork-fixture.invalid/portrait.png";
        responses.put(image, pixels(Color.GREEN));
        CoverPreview.matches = List.of(new FapelloRepository.Model(
                "Artist", "https://fapello.com/artist/", image));
        CoverPreview.hold = new CountDownLatch(1);
        Future<File> first = resolveShared("artist", true);
        await(() -> CoverPreview.searches.size() == 1);
        Future<File> second = resolveShared("artist", true);
        try {
            await(() -> CreatorAvatarFallback.COVER_IO.getActiveCount() == 2 || second.isDone());
        } finally { CoverPreview.hold.countDown(); }
        File result = first.get(8, TimeUnit.SECONDS);
        assertNotNull(result);
        assertEquals(result, second.get(8, TimeUnit.SECONDS));
        assertEquals(result, resolveShared("artist", false).get(3, TimeUnit.SECONDS));
        assertEquals(List.of("artist"), CoverPreview.searches);
        assertEquals(List.of(image), requests);
        assertTrue(CoverPreview.lookups.isEmpty());
        assertTrue(CreatorFavoriteStore.names(context).isEmpty());
    }

    @Test public void cancelledLookupCanBeRetriedAndStalePortraitUsesSameCreatorsPhoto() throws Exception {
        String stale = "https://artwork-fixture.invalid/stale.png";
        String photo = "https://artwork-fixture.invalid/recovered.jpg";
        responses.put(photo, pixels(Color.BLUE));
        CoverPreview.matches = List.of(new FapelloRepository.Model(
                "Retry", "https://fapello.com/retry/", stale));
        CoverPreview.items = List.of(new NativeContentItem(NativeContentItem.KIND_IMAGE,
                "Photo", "https://fapello.com/retry/1/", photo, "", "", ""));
        CoverPreview.hold = new CountDownLatch(1);
        Future<File> first = resolveShared("retry", true);
        await(() -> CoverPreview.searches.size() == 1);
        assertTrue(first.cancel(true));
        CoverPreview.hold.countDown();
        assertNotNull(resolveShared("retry", true).get(8, TimeUnit.SECONDS));
        assertEquals(List.of("retry", "retry"), CoverPreview.searches);
        assertEquals(List.of("Retry"), CoverPreview.lookups);
        assertEquals(List.of(stale, photo), requests);
    }

    @Test public void videoOnlyPreviewFallsThroughToExactAlbumArtworkWithoutOpeningAlbum() throws Exception {
        String image = "https://artwork-fixture.invalid/album.jpg";
        responses.put(image, pixels(Color.BLUE));
        CoverPreview.matches = List.of(new FapelloRepository.Model(
                "Albumartist", "https://fapello.com/albumartist/", ""));
        CoverPreview.items = List.of(new NativeContentItem(NativeContentItem.KIND_MEDIA, "Video",
                "https://fapello.com/albumartist/1/", "", "", "", ""));
        Albums.results = List.of(new NativeContentItem(NativeContentItem.KIND_SERIES,
                "Albumartist", "https://bunkr.cr/a/artist42", image, "", "", ""));
        assertNotNull(resolveShared("albumartist", true).get(8, TimeUnit.SECONDS));
        assertEquals(List.of("Albumartist"), CoverPreview.lookups);
        assertEquals(List.of(image), requests);
    }

    @Test public void emptyAlbumSearchCanUseOnlyHavenPortraitButRejectsTiesAndNearNames() throws Exception {
        RemoteSourceConfigManager.initialize(context);
        String image = "https://artwork-fixture.invalid/haven.webp";
        responses.put(image, pixels(Color.GREEN));
        CoverPreview.matches = List.of(new FapelloRepository.Model(
                "Other", "https://fapello.com/other/", image));
        String row = "{\"service\":\"onlyfans\",\"id\":\"123\",\"name\":\"Havenartist\","
                + "\"avatarUrl\":\"" + image + "\"}";
        Haven.body = "[" + row + "," + row.replace("123", "456") + "]";
        assertNull(resolveShared("havenartist", true).get(8, TimeUnit.SECONDS));
        assertTrue(requests.isEmpty());
        Haven.body = "[" + row.replace("Havenartist", "Exactartist") + "]";
        assertNotNull(resolveShared("exactartist", true).get(8, TimeUnit.SECONDS));
        assertEquals(List.of(image), requests);
        assertTrue(CoverPreview.lookups.isEmpty());
    }

    private void favorites(NativeContentItem... creators) {
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (NativeContentItem creator : creators) keys.add(CreatorFavoriteStore.key(creator));
        context.getSharedPreferences("creator_favorites", 0).edit().putStringSet("creators", keys).commit();
        CreatorCatalog.remember(context, Arrays.asList(creators));
    }

    private CreatorGallerySpec favoriteSpec() {
        return CreatorGallerySpec.from(CreatorCatalog.favoriteGroups(context).get(0));
    }

    private String storeSnapshot(String key, NativeContentItem photo) throws Exception {
        String id = BunkrGallerySessionStore.createCreator("Fixture", "", key);
        BunkrGallerySessionStore.recordCreatorBatch(context, id, Collections.singletonList(photo), true,
                new JSONObject().put("query", "fixture"));
        return id;
    }

    private void cacheRecord(CreatorGallerySpec spec, String session, int ready) throws Exception {
        GalleryIndexWorker.preferences(context).edit().putString(spec.sessionKey, new JSONObject()
                .put("key", spec.sessionKey).put("session", session).put("ready", ready)
                .put("total", 1).put("status", ready == 1 ? "Ready" : "Preparing thumbnails").toString()).commit();
    }

    private File prepare(NativeContentItem photo, int color) throws Exception {
        File file = PreparedGalleryThumbnails.file(context, photo);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), pixels(color));
        return file;
    }

    private static byte[] pixels(int color) {
        Bitmap bitmap = Bitmap.createBitmap(24, 32, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
        bitmap.recycle();
        return output.toByteArray();
    }

    private static NativeContentItem creator(String name, String image) {
        return new NativeContentItem(NativeContentItem.KIND_CREATOR, name, "https://fapello.com/"
                + name.toLowerCase(java.util.Locale.ROOT) + "/", image.isEmpty() ? "" :
                "https://artwork-fixture.invalid/" + image + ".png", "", "", "", "", name);
    }

    private static NativeContentItem photo(String name) {
        return new NativeContentItem(NativeContentItem.KIND_IMAGE, name,
                "https://fapello.com/" + name + "/1/", "", "", "", "");
    }

    private static RecyclerView grid(CreatorsActivity activity) {
        return ReflectionHelpers.getField(activity, "recycler");
    }

    private static RecyclerView.ViewHolder holder(RecyclerView grid, int position) {
        grid.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, 1080, 800);
        RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(position);
        assertNotNull(holder);
        return holder;
    }

    private static CreatorAvatarImageView avatar(RecyclerView.ViewHolder holder) {
        return ReflectionHelpers.getField(holder, "avatar");
    }

    private static void assertColor(int color, CreatorAvatarImageView view) throws Exception {
        await(() -> view.getDrawable() instanceof BitmapDrawable
                && ((BitmapDrawable) view.getDrawable()).getBitmap().getPixel(0, 0) == color);
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25));
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        assertTrue("Artwork state did not arrive", condition.getAsBoolean());
    }
}
