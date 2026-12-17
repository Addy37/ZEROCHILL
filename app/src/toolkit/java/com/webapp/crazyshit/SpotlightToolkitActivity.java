package com.webapp.crazyshit;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Only the provider responses are simulated. The real panel owns input, results and history. */
public final class SpotlightToolkitActivity extends ComponentActivity {
    private final AtomicBoolean failCreators = new AtomicBoolean(true);
    private final File[] covers = new File[6];
    private final File[] albumCovers = new File[covers.length];
    private SearchPanel panel;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ZeroChillUi.applySystemBars(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        new Thread(() -> {
            RemoteSourceConfigManager.initialize(this);
            try {
                for (int i = 0; i < covers.length; i++) {
                    File file = new File(getCacheDir(), "spotlight-" + i + ".png");
                    if (!file.isFile()) Files.write(file.toPath(), ShowsJourney.cover(i));
                    covers[i] = file;
                    albumCovers[i] = file;
                }
                // Bunkr starts at index 3, Erome at 5. Supply real wide, square and portrait PNGs.
                albumCovers[4] = cropCover(covers[4], 270);
                albumCovers[5] = cropCover(covers[5], 360);
                albumCovers[0] = cropCover(covers[0], 270);
            } catch (IOException failure) {
                throw new IllegalStateException("Could not prepare Spotlight artwork", failure);
            }
            runOnUiThread(() -> attach(state));
        }, "SpotlightFixtures").start();
    }

    private File cropCover(File wide, int width) throws IOException {
        File file = new File(getCacheDir(), width + "-" + wide.getName());
        if (file.isFile()) return file;
        Bitmap source = BitmapFactory.decodeFile(wide.getPath());
        Bitmap crop = Bitmap.createBitmap(source, (source.getWidth() - width) / 2, 0, width, source.getHeight());
        try (FileOutputStream out = new FileOutputStream(file)) {
            if (!crop.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Album cover");
        } finally {
            crop.recycle();
            source.recycle();
        }
        return file;
    }

    private void attach(Bundle state) {
        if (isFinishing() || isDestroyed()) return;
        panel = new SearchPanel(this, new Intent().putExtra("scope", "all"), false, this::finish);
        panel.setProviderForTests(this::search);
        panel.create(state);
        setContentView(panel.view);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { panel.back(); }
        });
        if (state == null) panel.focus();
    }

    private List<NativeContentItem> search(String source, String query) throws IOException {
        if ("dusk".equalsIgnoreCase(query) && "CrazyShit".equals(source))
            return items(NativeContentItem.KIND_MEDIA, source, 4, "Dusk trails");
        if (!"ridge".equalsIgnoreCase(query)) return Collections.emptyList();
        switch (source) {
            case "Creators":
                if (failCreators.getAndSet(false)) throw new IOException("Simulated first lookup failure");
                return items(NativeContentItem.KIND_CREATOR, source, 1,
                        "Blue Ridge", "Nova Ridge", "Sky Ridge", "Juniper Ridge Studio", "Oak Ridge", "Silver Ridge");
            case "CrazyShit":
                return items(NativeContentItem.KIND_MEDIA, source, 0,
                        "Ridge after rain", "Ridge crossing", "Ridge at sunrise", "Ridge lines");
            case "EFukt":
                return items(NativeContentItem.KIND_MEDIA, source, 4,
                        "Ridge storm", "Ridge reflections", "Ridge hike", "Ridge at midnight");
            case "Kaotic":
                return items(NativeContentItem.KIND_MEDIA, source, 2,
                        "Ridge rescue", "Ridge lookout", "Ridge from the air", "Ridge in winter");
            case "Bunkr":
                return items(NativeContentItem.KIND_SERIES, source, 3,
                        "Ridge archives", "Ridge dawn", "Ridge expedition across the northern pass",
                        "Ridge stargazing", "Ridge panoramas");
            case "Erome":
                return items(NativeContentItem.KIND_SERIES, source, 5,
                        "Ridge photo journal", "Ridge album", "Ridge in spring", "Ridge sky in the blue hour");
            case "XMegaDrive":
            case "BaddieHub": {
                boolean drive = "XMegaDrive".equals(source);
                List<NativeContentItem> results = drive
                        ? items(NativeContentItem.KIND_MEDIA, source, 2,
                                "Ridge descent", "Ridge pass", "Ridge waterfall")
                        : items(NativeContentItem.KIND_MEDIA, source, 1,
                                "Ridge road", "Ridge walk through the clouds", "Ridge at sunset");
                results.addAll(items(NativeContentItem.KIND_CATEGORY, source, drive ? 0 : 4,
                        drive ? "Ridge adventures" : "Ridge escapes", drive ? "Ridge trails" : "Ridge scenery"));
                return results;
            }
            case "Library": {
                // A word match must leave the prefix match from CrazyShit in the top slot.
                List<NativeContentItem> saved = items(NativeContentItem.KIND_CREATOR, source, 4, "Cedar Ridge");
                saved.addAll(items(NativeContentItem.KIND_MEDIA, source, 0, "North Ridge", "High Ridge route"));
                saved.addAll(items(NativeContentItem.KIND_IMAGE, source, 2,
                        "West Ridge lookout", "Last light on the ridge"));
                return saved;
            }
            default:
                return Collections.emptyList();
        }
    }

    private List<NativeContentItem> items(String kind, String source, int offset, String... titles) throws IOException {
        List<NativeContentItem> items = new ArrayList<>();
        boolean album = NativeContentItem.KIND_SERIES.equals(kind);
        for (int i = 0; i < titles.length; i++) {
            String url = "https://example.invalid/" + source + "/" + titles[i].replace(' ', '-');
            int index = (offset + i) % covers.length;
            File image = album ? albumCovers[index] : covers[index];
            // Only the first portrait supplies dimensions. Other covers exercise provider defaults.
            float ratio = album && index == 4 ? 270f / 360 : 0f;
            String detail = "";
            if (album) detail = "Bunkr".equals(source) && i == 0 ? "1 files" : (8 + i * 7) + " files";
            if (NativeContentItem.KIND_MEDIA.equals(kind) && i != 1) detail = (i + 1) + ":24";
            NativeContentItem item = new NativeContentItem(kind, titles[i], url,
                    NativeContentItem.KIND_CREATOR.equals(kind) && !"Library".equals(source) ? "" : Uri.fromFile(image).toString(),
                    "", source, "", detail, "", 0L, ratio);
            if (item.isCreator()) {
                File cover = CreatorAvatarFallback.favoriteCoverFile(this,
                        CreatorAvatarFallback.favoriteSessionKeys(CreatorGallerySpec.from(item)));
                Files.createDirectories(cover.getParentFile().toPath());
                if (!cover.isFile()) Files.copy(image.toPath(), cover.toPath());
            }
            items.add(item);
        }
        return items;
    }

    @Override protected void onResume() {
        super.onResume();
        if (panel != null) panel.resume();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (panel != null) panel.save(state);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (panel != null) panel.close();
        super.onDestroy();
    }
}
