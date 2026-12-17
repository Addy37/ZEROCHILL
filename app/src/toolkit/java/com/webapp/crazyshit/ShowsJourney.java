package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.graphics.*;
import android.os.Bundle;
import android.os.Trace;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

/** Only in the offline debug package. Seed inputs to the real hub, browser and player. */
final class ShowsJourney implements Application.ActivityLifecycleCallbacks {
    private final Activity host;
    private final ShowsHubView hub;
    private final Map<String, byte[]> images = new LinkedHashMap<>();

    ShowsJourney(Activity host) {
        this.host = host;
        host.getApplication().registerActivityLifecycleCallbacks(this);
        List<NativeContentItem> weekly = host.getIntent().getBooleanExtra("shelves", false)
                ? weeklyFixtures() : null;
        hub = new ShowsHubView(host, this::open, ignored -> {}, ignored -> {});
        // NativeMainActivity normally supplies the tab's system-bar insets.
        android.widget.FrameLayout frame = new android.widget.FrameLayout(host);
        frame.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        frame.addView(hub);
        host.setContentView(frame);
        if (weekly != null) hub.setThisWeek(weekly);
        else hub.setRetry(this::populate);
        hub.finishLoading();
    }

    private List<NativeContentItem> weeklyFixtures() {
        // Use the normal history filter, weekly ordering and Glide artwork path.
        long now = System.currentTimeMillis();
        List<NativeContentItem> weekly = new ArrayList<>();
        String[] providers = {"efukt.com", "kaotic.com", "crazyshit.com"};
        String[] titles = {"Low tide", "Through the winding roads of the western peaks",
                "Night crossing", "Salt flats", "Cloud forest", "Coastal trail", "High pass", "Blue hour"};
        for (int i = 0; i < titles.length; i++) {
            String url = "https://" + providers[i % providers.length] + "/video/toolkit-" + i;
            images.put(url, cover((i + 2) % 6));
            weekly.add(new NativeContentItem(NativeContentItem.KIND_MEDIA, titles[i], url,
                    "", "", "", "", "", "", now - i * 3_600_000L));
        }
        String dawn = "https://kaotic.com/video/toolkit-dawn";
        images.put(dawn, cover(0));
        installArtwork();
        // The weekly rail shows watched, untouched and resumable clips together.
        PlaybackHistoryStore.record(host, weekly.get(1), 74_000L, 74_000L, true, true);
        PlaybackHistoryStore.record(host, "Dawn over the northern range", dawn, "",
                88_000L, 142_000L, false, true);
        PlaybackHistoryStore.record(host, weekly.get(2), 45_000L, 212_000L, false, true);
        return WeeklyShowsFeed.build(weekly, now);
    }

    private void installArtwork() {
        try {
            Field field = EmbeddedBrowseArtwork.class.getDeclaredField("artwork");
            field.setAccessible(true);
            field.set(null, images);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private List<NativeContentItem> shelf(String provider, String... labels) {
        List<NativeContentItem> items = new ArrayList<>();
        for (String title : labels) {
            String url = "https://" + provider + "/category/" + title.toLowerCase(Locale.US).replace(" ", "-");
            items.add(new NativeContentItem("category", title, url, "", "", "", "",
                    "Stories from the archive. A collection of short films about the people and places behind the scenes."));
            images.put(url, cover(images.size() % 6));
        }
        return items;
    }

    private void populate() {
        Trace.beginSection("ShowsToolkit.populate");
        try {
            List<NativeContentItem> wide = shelf("crazyshit.com", "Funny", "Gallery Dumps", "WTF", "Fights", "Verified User Submissions");
            List<NativeContentItem> tall = shelf("baddiehub.com", "Outdoor", "Only Fans", "Muscle");
            installArtwork();
            hub.setCategories(wide);
            hub.setBaddieHubCategories(tall);
            hub.finishLoading();
        } finally { Trace.endSection(); }
    }

    private void open(NativeContentItem collection) {
        List<NativeContentItem> episodes = new ArrayList<>();
        for (int n = 1; n <= 124; n++) episodes.add(new NativeContentItem(
                "media", "Sample episode " + n, "https://example.invalid/episode/" + n, "", "", "", ""));
        try {
            Method put = ShowsCollectionWarmCache.class.getDeclaredMethod("put", String.class, List.class);
            put.setAccessible(true);
            put.invoke(null, collection.url, episodes);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        host.startActivity(NativeFeedBrowserActivity.createShowDetails(host, collection,
                BaddieHubRepository.isBaddieHubUrl(collection.url) ? NativeFeedBrowserActivity.SOURCE_BADDIEHUB
                        : NativeFeedBrowserActivity.SOURCE_CRAZYSHIT));
    }

    @Override public void onActivityPreCreated(Activity a, Bundle state) {
        if (a instanceof ShowsWatchActivity) {
            a.getIntent().putExtra(PlayerActivity.EXTRA_MEDIA_URL, "file:///android_asset/glass-probe.mp4");
        }
    }
    @Override public void onActivityCreated(Activity a, Bundle state) {
        if (!(a instanceof ShowsWatchActivity)) return;
        // Observe Media3 itself. Entering the activity alone does not prove playback.
        a.getWindow().getDecorView().post(new Runnable() {
            int polls;
            @Override public void run() {
                if (a.isFinishing() || a.isDestroyed()) return;
                try {
                    Field field = VideoDetailActivity.class.getDeclaredField("player");
                    field.setAccessible(true);
                    androidx.media3.common.Player player = (androidx.media3.common.Player) field.get(a);
                    if (player != null && player.isPlaying() && player.getCurrentPosition() > 0) {
                        android.util.Log.i("ShowsToolkit", "Media3 playback advanced");
                        return;
                    }
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                if (++polls < 100) a.getWindow().getDecorView().postDelayed(this, 125L);
            }
        });
    }
    @Override public void onActivityStarted(Activity a) {}
    @Override public void onActivityResumed(Activity a) { if (a == host) hub.setActive(true); }
    @Override public void onActivityPaused(Activity a) { if (a == host) hub.setActive(false); }
    @Override public void onActivityStopped(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle state) {}
    @Override public void onActivityDestroyed(Activity a) {
        if (a == host) host.getApplication().unregisterActivityLifecycleCallbacks(this);
    }

    static byte[] cover(int i) {
        Bitmap bitmap = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        int[] colors = {0xffe3522f, 0xff508da9, 0xff27c1ac, 0xffdf48a0, 0xff7567cf, 0xffdaa55a};
        paint.setShader(new LinearGradient(0, 0, 0, 360, colors[i], 0xff17112b, Shader.TileMode.CLAMP));
        canvas.drawPaint(paint);
        paint.setShader(null);
        paint.setColor(0xffffe0ae);
        canvas.drawCircle(i % 2 == 0 ? 370 : 266, 106, 64, paint);
        Random random = new Random(100 + i);
        for (int layer = 0; layer < 3; layer++) {
            paint.setColor(0x55141324);
            Path ridge = new Path();
            ridge.moveTo(0,360);
            for (int x = 0; x <= 680; x += 40)
                ridge.lineTo(x, 85 + layer * 57 + random.nextInt(110));
            ridge.lineTo(680,360);
            canvas.drawPath(ridge, paint);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes);
        bitmap.recycle();
        return bytes.toByteArray();
    }
}
