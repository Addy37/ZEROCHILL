package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Trace;
import android.widget.ImageView;

import com.bumptech.glide.Glide;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Local Series/Categories artwork captured once at build time and shipped inside the APK.
 * No thumbnail request is made to CrazyShit when these cards are displayed.
 */
final class EmbeddedBrowseArtwork {
    private static final String ASSET = "browse_artwork.json";
    private static final ArrayList<Runnable> waiting = new ArrayList<>();
    private static volatile Map<String, byte[]> artwork;
    private static boolean loading;

    private EmbeddedBrowseArtwork() {
    }

    static byte[] get(String collectionUrl) {
        Map<String, byte[]> local = artwork;
        if (local == null || collectionUrl == null || collectionUrl.isEmpty()) return null;
        return local.get(normalize(collectionUrl));
    }

    static boolean has(String collectionUrl) {
        return get(collectionUrl) != null;
    }

    static void prewarm(Context context) {
        deferUntilLoaded(context, null);
    }

    /** Returns true when the UI must wait for the bundled index rather than fall back to a URL. */
    static boolean deferUntilLoaded(Context context, Runnable ready) {
        if (artwork != null) return false;
        synchronized (waiting) {
            if (artwork != null) return false;
            if (ready != null) waiting.add(ready);
            if (!loading) {
                loading = true;
                Context app = context.getApplicationContext();
                Thread worker = new Thread(() -> load(app), "EmbeddedBrowseArtwork");
                worker.setDaemon(true);
                worker.start();
            }
            return true;
        }
    }

    static boolean deferUntilLoaded(ImageView image, Drawable placeholder, Runnable bind) {
        if (artwork != null) {
            cancel(image);
            return false;
        }
        Object request = new Object();
        image.setTag(R.id.embedded_browse_artwork_request, request);
        if (!deferUntilLoaded(image.getContext(), () -> {
            if (image.getTag(R.id.embedded_browse_artwork_request) != request) return;
            cancel(image);
            Context context = image.getContext();
            while (context instanceof ContextWrapper) {
                if (context instanceof Activity) {
                    Activity activity = (Activity) context;
                    if (activity.isDestroyed() || activity.isFinishing()) return;
                    break;
                }
                context = ((ContextWrapper) context).getBaseContext();
            }
            bind.run();
        })) {
            cancel(image);
            return false;
        }
        Glide.with(image).clear(image);
        image.setImageDrawable(placeholder);
        return true;
    }

    static void cancel(ImageView image) {
        if (image.getTag(R.id.embedded_browse_artwork_request) != null) {
            image.setTag(R.id.embedded_browse_artwork_request, null);
        }
    }

    private static void load(Context context) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
        long start = SystemClock.elapsedRealtime();
        Trace.beginSection("zc.artwork.bundledIndex");
        Map<String, byte[]> result;
        try {
            result = readArtwork(context);
        } finally {
            Trace.endSection();
            AppPerformance.record("Bundled artwork index", SystemClock.elapsedRealtime() - start);
        }
        ArrayList<Runnable> callbacks;
        synchronized (waiting) {
            artwork = result;
            callbacks = new ArrayList<>(waiting);
            waiting.clear();
        }
        if (!callbacks.isEmpty()) {
            new Handler(Looper.getMainLooper()).post(() -> callbacks.forEach(Runnable::run));
        }
    }

    private static Map<String, byte[]> readArtwork(Context context) {
        HashMap<String, byte[]> loaded = new HashMap<>();
        try (InputStream input = context.getAssets().open(ASSET);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) output.write(buffer, 0, read);
            }
            String json = new String(output.toByteArray(), StandardCharsets.UTF_8);
            JSONObject object = new JSONObject(json);
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                String encoded = object.optString(key, "");
                if (encoded.isEmpty()) continue;
                try {
                    byte[] bytes = Base64.decode(encoded, Base64.DEFAULT);
                    if (bytes != null && bytes.length > 512) loaded.put(normalize(key), bytes);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return loaded.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(loaded);
    }

    private static String normalize(String value) {
        String url = value == null ? "" : value.trim();
        int hash = url.indexOf('#');
        if (hash >= 0) url = url.substring(0, hash);
        int query = url.indexOf('?');
        if (query >= 0) url = url.substring(0, query);
        while (url.endsWith("/") && url.length() > "https://a.b/".length()) {
            url = url.substring(0, url.length() - 1);
        }
        url = url.toLowerCase(Locale.US);
        // Match the directory's www alias only for this provider's bundled category keys.
        if (url.startsWith("https://www.crazyshit.com/category/")) {
            return "https://" + url.substring("https://www.".length());
        }
        return url;
    }
}
