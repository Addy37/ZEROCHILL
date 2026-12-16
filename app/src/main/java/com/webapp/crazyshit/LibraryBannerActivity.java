package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;

/** The picker grants access to a single photo. Only the confirmed crop is retained. */
public final class LibraryBannerActivity extends Activity {
    private static final int PICK = 17;
    private String owner;
    private Uri uri;
    private Preview preview;
    private TextView status, save, choose;
    private SeekBar zoom;
    private CustomTarget<Bitmap> target;
    private boolean saving;
    private Publication publication;

    /** The result follows the editor across rotations without starting a second upload. */
    private static final class Publication implements ZeroChillSocialRepository.Callback<Boolean> {
        LibraryBannerActivity editor;
        Boolean result;

        @Override public void complete(Boolean success, Exception failure) {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                result = Boolean.TRUE.equals(success);
                if (editor != null) editor.onPublished(result);
            });
        }
    }
    private int dp(int value) { return BrowseUi.dp(this, value); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        owner = ZeroChillSessionStore.currentUserId(this);
        if (owner.isEmpty() || (state != null && !owner.equals(state.getString("account")))) {
            finish();
            return;
        }
        ZeroChillUi.applySystemBars(this);
        LibraryDestinationChrome.prepareWindow(this);
        LibraryPrivacy.protectDestination(this);
        LinearLayout root = BrowseUi.screen(this);
        LinearLayout heading = new LinearLayout(this);
        heading.addView(LibraryDestinationChrome.iconAction(this, R.drawable.ic_player_back, "Back",
                false, v -> onBackPressed()), new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = BrowseUi.text(this, "Profile banner", 24, AppearanceTheme.primaryText(this));
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LibraryDestinationChrome.attachHeader(root, heading, title);
        ScrollView scroll = new ScrollView(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setPadding(dp(16), dp(16), dp(16), dp(32));
        panel.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(panel);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        preview = new Preview();
        panel.addView(preview, new LinearLayout.LayoutParams(-1, -2));
        status = BrowseUi.text(this, "Choose a public profile banner.", 15, AppearanceTheme.primaryText(this));
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(16), 0, dp(8));
        panel.addView(status);
        zoom = new SeekBar(this);
        zoom.setContentDescription("Banner zoom");
        zoom.setMax(200);
        var tint = android.content.res.ColorStateList.valueOf(AppearanceTheme.accent(this));
        zoom.setProgressTintList(tint);
        zoom.setThumbTintList(tint);
        zoom.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                preview.zoom = 1 + progress / 100f;
                preview.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        panel.addView(zoom, new LinearLayout.LayoutParams(-1, dp(48)));
        TextView privacy = BrowseUi.text(this, "Your banner will appear in Library and on your public profile. Anyone with the image link can view it.",
                14, AppearanceTheme.secondaryText(this));
        privacy.setGravity(Gravity.CENTER);
        privacy.setPadding(dp(8), dp(8), dp(8), dp(26));
        panel.addView(privacy);
        save = action(panel, "Publish banner", true, v -> commit());
        choose = action(panel, "Choose another photo", false, v -> pick());
        enable(false);
        setContentView(root);
        if (state == null) pick();
        else {
            preview.x = state.getFloat("x", .5f);
            preview.y = state.getFloat("y", .5f);
            zoom.setProgress(state.getInt("zoom"));
            uri = state.containsKey("uri") ? Uri.parse(state.getString("uri")) : null;
            publication = (Publication) getLastNonConfigurationInstance();
            if (publication != null) {
                publication.editor = this;
                saving = true;
                enable(false);
                status.setText("Publishing banner…");
                if (publication.result != null) onPublished(publication.result);
            } else if (uri != null) load(uri);
        }
    }

    private TextView action(LinearLayout panel, String text, boolean primary, View.OnClickListener click) {
        TextView button = BrowseUi.text(this, text, 15, AppearanceTheme.primaryText(this));
        ZeroChillUi.styleAction(button, primary);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(52));
        button.setOnClickListener(click);
        ZeroChillMotion.installPressFeedback(button);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        panel.addView(button, lp);
        return button;
    }

    private void enable(boolean ready) {
        zoom.setEnabled(ready);
        save.setEnabled(ready);
        save.setAlpha(ready ? 1f : .48f);
        choose.setEnabled(!saving);
    }

    private void pick() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            try {
                startActivityForResult(new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
                        .setType("image/*"), PICK);
                return;
            } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                // Some devices ship without the system photo picker.
            }
        }
        try {
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK);
        } catch (android.content.ActivityNotFoundException | SecurityException failure) {
            status.setText("No image picker available. Install or enable a Photos or Files app.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || !current()) return;
        if (result != RESULT_OK || data == null || data.getData() == null) {
            if (uri == null) finish();
            return;
        }
        preview.x = preview.y = .5f;
        zoom.setProgress(0);
        load(data.getData());
    }

    private boolean current() {
        return !isFinishing() && !isDestroyed() && owner.equals(ZeroChillSessionStore.currentUserId(this));
    }

    private void load(Uri chosen) {
        if (target != null) Glide.with(this).clear(target);
        enable(false);
        status.setText("Opening photo…");
        if (!"content".equals(chosen.getScheme())) {
            status.setText("Choose an image from Photos or Files.");
            return;
        }
        uri = chosen;
        target = new CustomTarget<Bitmap>(2304, 2304) {
            @Override public void onResourceReady(Bitmap photo, Transition<? super Bitmap> transition) {
                if (!current() || target != this) return;
                preview.photo = photo;
                preview.invalidate();
                status.setText("Drag to position. Adjust the slider to zoom.");
                enable(true);
            }
            @Override public void onLoadCleared(Drawable placeholder) {
                preview.photo = null;
                preview.invalidate();
            }
            @Override public void onLoadFailed(Drawable error) {
                if (current() && target == this) status.setText("Couldn’t open this photo. Choose another image.");
            }
        };
        Glide.with(this).asBitmap().load(chosen).skipMemoryCache(true).diskCacheStrategy(DiskCacheStrategy.NONE)
                .disallowHardwareConfig().fitCenter().into(target);
    }

    private void commit() {
        if (saving || preview.photo == null || !current()) return;
        saving = true;
        enable(false);
        status.setText("Publishing banner…");
        // Snapshot before Glide can recycle the source if the editor leaves the foreground.
        Bitmap output = Bitmap.createBitmap(1440, 576, Bitmap.Config.ARGB_8888);
        preview.render(new Canvas(output), 1440, 576);
        publication = new Publication();
        publication.editor = this;
        LibraryBanner.publishPhoto(this, owner, output, publication);
    }

    private void onPublished(boolean success) {
        publication = null;
        if (!current()) return;
        if (success) {
            setResult(RESULT_OK);
            finish();
            return;
        }
        saving = false;
        if (preview.photo == null && uri != null) load(uri);
        status.setText("Couldn’t confirm your public banner. Check your connection and try again.");
        enable(preview.photo != null);
    }

    @Override public Object onRetainNonConfigurationInstance() {
        if (publication != null) publication.editor = null;
        return publication;
    }

    @Override protected void onDestroy() {
        if (publication != null && publication.editor == this) publication.editor = null;
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (!saving) { finish(); return; }
        status.setText("Publishing… Waiting for confirmation from your profile.");
    }

    @Override protected void onResume() {
        super.onResume();
        if (!current()) finish();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (preview == null) return;
        out.putString("account", owner);
        out.putFloat("x", preview.x);
        out.putFloat("y", preview.y);
        out.putInt("zoom", zoom.getProgress());
        if (uri != null) out.putString("uri", uri.toString());
    }

    private final class Preview extends View {
        Bitmap photo;
        float x = .5f, y = .5f, zoom = 1, lastX, lastY;
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        final RectF bounds = new RectF();

        Preview() {
            super(LibraryBannerActivity.this);
            setBackground(BrowseUi.rounded(getContext(), AppearanceTheme.surface(getContext()), 20));
            setClipToOutline(true);
            setContentDescription("Banner crop preview");
        }

        @Override protected void onMeasure(int width, int height) {
            int w = MeasureSpec.getSize(width);
            setMeasuredDimension(w, Math.round(w * .4f));
        }

        void render(Canvas canvas, int w, int h) {
            if (photo != null) LibraryBanner.draw(canvas, photo, w, h, x, y, zoom, bounds, paint);
        }

        @Override protected void onDraw(Canvas canvas) { render(canvas, getWidth(), getHeight()); }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (photo == null || saving) return false;
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
            else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (bounds.width() > getWidth() + 1)
                    x = Math.max(0, Math.min(1, x - (event.getX() - lastX) / (bounds.width() - getWidth())));
                if (bounds.height() > getHeight() + 1)
                    y = Math.max(0, Math.min(1, y - (event.getY() - lastY) / (bounds.height() - getHeight())));
                invalidate();
            }
            lastX = event.getX();
            lastY = event.getY();
            return true;
        }
    }
}
