package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Looper;
import android.view.View;

import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GalleryLandscapeArtworkTest {
    private Context context;
    private long usableSpace = 2 * SmartCacheStorage.RESERVE;

    @Before public void setup() {
        context = new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public Context getApplicationContext() { return this; }

            @Override public File getNoBackupFilesDir() {
                return new File(super.getNoBackupFilesDir().getPath()) {
                    @Override public long getUsableSpace() { return usableSpace; }
                };
            }
        };
    }

    @Test public void acceptsOnlyMoreNativeLandscapePixels() {
        assertFalse(GalleryLandscapeArtwork.hasMoreDetail(384, 216));
        assertFalse(GalleryLandscapeArtwork.hasMoreDetail(768, 768));
        assertFalse(GalleryLandscapeArtwork.hasMoreDetail(432, 768));
        assertTrue(GalleryLandscapeArtwork.hasMoreDetail(600, 338));
        assertTrue(GalleryLandscapeArtwork.hasMoreDetail(768, 432));
    }

    @Test public void existingPreviewSurvivesPreparationAndUpgradedArtworkWorksOffline() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        PosterServer server = posterServer(1200, 600, requests);
        try {
            connectWifi();
            NativeContentItem item = photo(1, server.url(), 2f);
            File base = PreparedGalleryThumbnails.file(context, item);
            storeBitmap(base, 384, 192);
            byte[] original = Files.readAllBytes(base.toPath());

            assertTrue(offMain(() -> GalleryLandscapeArtwork.prepare(context, item, () -> true)));
            File quality = PreparedGalleryThumbnails.landscapeFile(base);
            assertTrue(quality.isFile());
            assertEquals(1, requests.get());
            assertFalse(offMain(() -> GalleryLandscapeArtwork.prepare(context, item, () -> true)));
            assertArrayEquals(original, Files.readAllBytes(PreparedGalleryThumbnails.cached(context, item).toPath()));

            SmartCachePolicy.set(context, SmartCachePolicy.PAUSED, true);
            usableSpace = 0; // Reading the existing tier needs neither network nor new storage.
            AtomicReference<Bitmap> result = new AtomicReference<>();
            assertNotNull(GalleryLandscapeArtwork.request(context, item, result::set));
            waitFor(() -> result.get() != null);
            assertEquals(768, result.get().getWidth());
            assertEquals(384, result.get().getHeight());
            result.get().recycle();
            assertEquals(1, requests.get());
        } finally {
            server.close();
        }
    }

    @Test public void smallPosterIsNeverUpscaledAndTheSameSourceIsNotRequestedAgain() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        PosterServer server = posterServer(320, 160, requests);
        try {
            connectWifi();
            NativeContentItem item = photo(2, server.url(), 2f);
            File base = PreparedGalleryThumbnails.file(context, item);
            storeBitmap(base, 320, 160);
            assertTrue(offMain(() -> GalleryLandscapeArtwork.prepare(context, item, () -> true)));
            assertFalse(PreparedGalleryThumbnails.landscapeFile(base).exists());
            assertFalse(offMain(() -> GalleryLandscapeArtwork.prepare(context, item, () -> true)));
            assertEquals(1, requests.get());
            assertEquals(base, PreparedGalleryThumbnails.cached(context, item));
        } finally {
            server.close();
        }
    }

    @Test public void missingQualityWithNoStorageLeavesTheBaseAndSkipsTheProvider() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        PosterServer server = posterServer(768, 384, requests);
        try {
            connectWifi();
            NativeContentItem item = photo(3, server.url(), 2f);
            File base = PreparedGalleryThumbnails.file(context, item);
            storeBitmap(base, 384, 192);
            usableSpace = SmartCacheStorage.RESERVE - 1;
            AtomicInteger completed = new AtomicInteger();
            assertNotNull(GalleryLandscapeArtwork.request(context, item, result -> {
                assertNull(result);
                completed.incrementAndGet();
            }));
            waitFor(() -> completed.get() == 1);
            assertEquals(0, requests.get());
            assertFalse(PreparedGalleryThumbnails.landscapeFile(base).exists());
            assertEquals(base, PreparedGalleryThumbnails.cached(context, item));

            usableSpace = 2 * SmartCacheStorage.RESERVE;
            long limit = SmartCacheStorage.limit(context);
            synchronized (SmartCacheStorage.LOCK) {
                SmartCacheStorage.used(context);
                SmartCacheStorage.record(0, limit);
            }
            try {
                assertNotNull(GalleryLandscapeArtwork.request(context, item, result -> {
                    assertNull(result);
                    completed.incrementAndGet();
                }));
                waitFor(() -> completed.get() == 2);
                assertEquals(0, requests.get());
            } finally {
                synchronized (SmartCacheStorage.LOCK) { SmartCacheStorage.record(limit, 0); }
            }
        } finally {
            server.close();
        }
    }

    @Test public void foregroundAndPreparationShareTwoSlotsAndCancellationSuppressesDelivery() throws Exception {
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch finish = new CountDownLatch(1);
        PosterServer server = new PosterServer(new byte[0], () -> {
            started.countDown();
            finish.await(3, TimeUnit.SECONDS);
        });
        try {
            connectWifi();
            NativeContentItem first = photo(4, server.url(), 2f);
            NativeContentItem second = photo(5, server.url(), 2f);
            NativeContentItem third = photo(6, server.url(), 2f);
            File base = PreparedGalleryThumbnails.file(context, third);
            storeBitmap(base, 384, 192);
            AtomicInteger completed = new AtomicInteger();
            GalleryLandscapeArtwork.Request cancelled = GalleryLandscapeArtwork.request(context, first,
                    bitmap -> fail("A cancelled request delivered to its previous holder"));
            assertNotNull(cancelled);
            assertNotNull(GalleryLandscapeArtwork.request(context, second, bitmap -> completed.incrementAndGet()));
            waitFor(() -> started.getCount() == 0);
            assertNull(GalleryLandscapeArtwork.request(context, third, bitmap -> fail("Third slot was admitted")));
            assertFalse(offMain(() -> GalleryLandscapeArtwork.prepare(context, third, () -> true)));
            cancelled.cancel();
            finish.countDown();
            waitFor(() -> completed.get() == 1);
            AtomicReference<GalleryLandscapeArtwork.Request> retry = new AtomicReference<>();
            waitFor(() -> {
                if (retry.get() == null)
                    retry.set(GalleryLandscapeArtwork.request(context, first, bitmap -> completed.incrementAndGet()));
                return retry.get() != null;
            });
            waitFor(() -> completed.get() == 2);
        } finally {
            finish.countDown();
            server.close();
        }
    }

    @Test public void holderWaitsForIdleThenKeepsItsGeometryAndRestoresPreviewForThreeColumns() throws Exception {
        NativeContentItem landscape = photo(7, "", 2f);
        NativeContentItem portrait = photo(8, "", .75f);
        File base = PreparedGalleryThumbnails.file(context, landscape);
        storeBitmap(base, 384, 192);
        storeBitmap(PreparedGalleryThumbnails.landscapeFile(base), 768, 384);
        File portraitBase = PreparedGalleryThumbnails.file(context, portrait);
        storeBitmap(portraitBase, 192, 256);
        storeBitmap(PreparedGalleryThumbnails.landscapeFile(portraitBase), 768, 384);

        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity = controller.get();
            RecyclerView list = new RecyclerView(activity);
            StaggeredGridLayoutManager grid = new StaggeredGridLayoutManager(2, RecyclerView.VERTICAL);
            list.setLayoutManager(grid);
            list.setItemAnimator(null);
            BunkrGalleryAdapter adapter = new BunkrGalleryAdapter(activity, new BunkrGalleryAdapter.Listener() {
                @Override public void onOpen(int position, NativeContentItem item, View anchor) {}
                @Override public void onLongPress(NativeContentItem item, View anchor) {}
            }, true);
            adapter.setWideLandscapeRows(true);
            list.setAdapter(adapter);
            activity.setContentView(list);
            controller.visible();
            View decor = activity.getWindow().getDecorView();
            ReflectionHelpers.setField(ReflectionHelpers.getField(decor, "mAttachInfo"),
                    "mWindowVisibility", View.VISIBLE);
            decor.dispatchWindowVisibilityChanged(View.VISIBLE);

            scrollState(list, RecyclerView.SCROLL_STATE_SETTLING);
            adapter.replace(Arrays.asList(landscape, portrait), false);
            layout(list);
            BunkrGalleryAdapter.Holder wide = (BunkrGalleryAdapter.Holder) list.findViewHolderForAdapterPosition(0);
            BunkrGalleryAdapter.Holder narrow = (BunkrGalleryAdapter.Holder) list.findViewHolderForAdapterPosition(1);
            assertNotNull(wide);
            assertNotNull(narrow);
            waitFor(() -> wide.artworkReady && narrow.artworkReady);
            BitmapDrawable original = (BitmapDrawable) wide.image.getDrawable();
            int intrinsicWidth = original.getIntrinsicWidth();
            assertNull(wide.qualityRequest);
            int height = wide.itemView.getHeight();
            int top = wide.itemView.getTop();
            int binding = wide.bindGeneration;

            scrollState(list, RecyclerView.SCROLL_STATE_IDLE);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(219));
            assertNull(wide.qualityRequest);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
            waitFor(() -> wide.baseArtwork != null);
            assertEquals(768, ((BitmapDrawable) wide.image.getDrawable()).getBitmap().getWidth());
            assertEquals(intrinsicWidth, wide.image.getDrawable().getIntrinsicWidth());
            assertEquals(binding, wide.bindGeneration);
            assertEquals(top, wide.itemView.getTop());
            assertEquals(height, wide.itemView.getHeight());
            assertNull(narrow.baseArtwork);
            assertNull(narrow.qualityRequest);

            adapter.setGridColumns(3);
            assertSame(original, wide.image.getDrawable());
            grid.setSpanCount(3);
            layout(list);
            assertNull(wide.baseArtwork);
            list.setAdapter(null);
            assertNull(wide.qualityRequest);
            assertNull(wide.baseArtwork);
        }
    }

    private void connectWifi() {
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities capabilities = ShadowNetworkCapabilities.newInstance();
        shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(capabilities).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        shadowOf(connectivity).setNetworkCapabilities(connectivity.getActiveNetwork(), capabilities);
        SmartCachePolicy.set(context, SmartCachePolicy.PROTECT_BATTERY, false);
        assertEquals("", GalleryIndexWorker.deviceBlocker(context));
    }

    private static void scrollState(RecyclerView list, int state) {
        ReflectionHelpers.callInstanceMethod(list, "setScrollState",
                ReflectionHelpers.ClassParameter.from(int.class, state));
    }

    private static void layout(RecyclerView list) {
        list.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 400, 800);
        list.getViewTreeObserver().dispatchOnPreDraw();
    }

    private static NativeContentItem photo(int id, String poster, float ratio) {
        return new NativeContentItem(NativeContentItem.KIND_IMAGE, "Fixture " + id,
                "https://fixture.invalid/" + id, poster, "", "", "", "", "", 0, ratio);
    }

    private static byte[] jpeg(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.RED);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 82, bytes));
        bitmap.recycle();
        return bytes.toByteArray();
    }

    private static void storeBitmap(File file, int width, int height) throws Exception {
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), jpeg(width, height));
    }

    private static PosterServer posterServer(int width, int height, AtomicInteger requests) throws IOException {
        return new PosterServer(jpeg(width, height), requests::incrementAndGet);
    }

    private static final class PosterServer implements AutoCloseable {
        interface Received { void run() throws InterruptedException; }
        private final ServerSocket server;
        private final Thread[] workers = new Thread[2];

        PosterServer(byte[] jpeg, Received received) throws IOException {
            server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"));
            for (int i = 0; i < workers.length; i++) {
                workers[i] = new Thread(() -> {
                    while (!server.isClosed()) {
                        try (Socket socket = server.accept()) {
                            socket.setSoTimeout(3000);
                            BufferedReader input = new BufferedReader(new InputStreamReader(
                                    socket.getInputStream(), StandardCharsets.US_ASCII));
                            if (input.readLine() == null) continue;
                            String line;
                            while ((line = input.readLine()) != null && !line.isEmpty()) { }
                            received.run();
                            OutputStream output = socket.getOutputStream();
                            String status = jpeg.length == 0 ? "404 Not Found" : "200 OK";
                            String headers = "HTTP/1.1 " + status + "\r\nContent-Type: image/jpeg\r\n"
                                    + "Content-Length: " + jpeg.length + "\r\nConnection: close\r\n\r\n";
                            output.write(headers.getBytes(StandardCharsets.US_ASCII));
                            output.write(jpeg);
                        } catch (IOException ignored) {
                            // A cancelled client may disconnect before receiving the response.
                        } catch (InterruptedException stopped) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }, "landscape-poster-fixture");
                workers[i].setDaemon(true);
                workers[i].start();
            }
        }

        String url() { return "http://127.0.0.1:" + server.getLocalPort() + "/poster.jpg"; }

        @Override public void close() throws Exception {
            server.close();
            for (Thread worker : workers) {
                worker.join(4000);
                assertFalse(worker.isAlive());
            }
        }
    }

    private static <T> T offMain(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        new Thread(task, "landscape-test").start();
        waitFor(task::isDone);
        return task.get();
    }

    private static void waitFor(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(5);
        }
        assertTrue("Timed out waiting for the gallery fixture", condition.getAsBoolean());
    }
}
