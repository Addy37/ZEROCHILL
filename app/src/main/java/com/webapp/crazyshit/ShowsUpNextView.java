package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.ArcShape;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/** A short end screen inside the existing player bounds. The activity owns the timer and queue. */
final class ShowsUpNextView extends FrameLayout {
    final ImageView artwork;
    final TextView title, play, cancel;
    private final TextView label, countdown;
    static final long COUNTDOWN_MS = 5_000L;
    private final LayerDrawable symbol;
    private int timeLeft;
    private boolean fullscreen;
    private Insets safe = Insets.NONE;
    private long lastSecond;

    ShowsUpNextView(Context c, Runnable advance, Runnable dismiss) {
        super(c);
        setVisibility(GONE);
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int accent = AppearanceTheme.accent(c);
        setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xDB020306, ColorUtils.blendARGB(0xED070A10, accent, .09f), 0xF8020306}));
        artwork = new ImageView(c);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artwork.setBackground(BrowseUi.rounded(c, AppearanceTheme.raised(c), 12));
        artwork.setClipToOutline(true);
        artwork.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(artwork);
        label = text(R.string.shows_watch_up_next, 12, accent);
        label.setAllCaps(true);
        label.setLetterSpacing(.09f);
        label.setCompoundDrawablePadding(dp(5));
        label.setCompoundDrawablesRelative(icon(R.drawable.ic_watch_queue, accent, 18), null, null, null);
        countdown = text(0, 13, 0xFFE2E6EF);
        countdown.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        countdown.setFontFeatureSettings("tnum");
        countdown.setTypeface(Typeface.DEFAULT);
        title = text(0, 22, Color.WHITE);
        title.setEllipsize(TextUtils.TruncateAt.END);
        ViewCompat.setAccessibilityHeading(title, true);
        int ink = AppearanceTheme.onAccent(c);
        play = button(R.string.shows_play_now, accent, ink, advance);
        ShapeDrawable timer = new ShapeDrawable(new ArcShape(-90, 360) {
            @Override public void draw(Canvas canvas, Paint paint) {
                float inset = paint.getStrokeWidth();
                canvas.drawArc(inset, inset, getWidth() - inset, getHeight() - inset,
                        -90, 360f * timeLeft / COUNTDOWN_MS, false, paint);
            }
        });
        timer.getPaint().setStyle(Paint.Style.STROKE);
        timer.getPaint().setStrokeWidth(dp(1) * 1.6f);
        timer.getPaint().setStrokeCap(Paint.Cap.ROUND);
        timer.getPaint().setColor(ink);
        symbol = new LayerDrawable(new Drawable[]{timer, icon(R.drawable.ic_player_play, ink, 18)});
        symbol.setLayerInset(1, dp(3), dp(3), dp(3), dp(3));
        symbol.setBounds(0, 0, dp(24), dp(24));
        play.setCompoundDrawablePadding(dp(7));
        play.setCompoundDrawablesRelative(symbol, null, null, null);
        cancel = button(android.R.string.cancel, 0x15FFFFFF, Color.WHITE, dismiss);
        // Keep the previous preview shortcut, without making the surrounding shade a play target.
        artwork.setOnClickListener(v -> play.performClick());
        title.setOnClickListener(v -> play.performClick());
        ViewCompat.setOnApplyWindowInsetsListener(this, (v, insets) -> {
            Insets edges = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.mandatorySystemGestures());
            if (!safe.equals(edges)) { safe = edges; requestLayout(); }
            return insets;
        });
    }

    private int dp(int n) { return BrowseUi.dp(getContext(), n); }

    private Drawable icon(int id, int color, int size) {
        Drawable icon = getContext().getDrawable(id).mutate();
        icon.setTint(color);
        icon.setBounds(0, 0, dp(size), dp(size));
        return icon;
    }

    private TextView text(int id, int size, int color) {
        TextView v = BrowseUi.text(getContext(), id == 0 ? "" : getContext().getString(id), size, color);
        v.setIncludeFontPadding(false);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setMaxLines(1);
        v.setGravity(Gravity.CENTER_VERTICAL);
        addView(v);
        return v;
    }

    private TextView button(int id, int fill, int ink, Runnable action) {
        TextView v = text(id, 15, ink);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(48));
        v.setEllipsize(TextUtils.TruncateAt.END);
        GradientDrawable bg = BrowseUi.rounded(getContext(), fill, 14);
        if (id == android.R.string.cancel) bg.setStroke(dp(1), 0x40FFFFFF);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), bg, null));
        v.setOnClickListener(ignored -> action.run());
        ZeroChillMotion.installPressFeedback(v);
        return v;
    }

    void fullscreen(boolean enabled) {
        if (fullscreen == enabled) return;
        fullscreen = enabled;
        requestLayout();
        ViewCompat.requestApplyInsets(this);
    }

    void present(String name, long remaining) {
        title.setText(name);
        ViewCompat.setAccessibilityPaneTitle(this, label.getText() + " · " + name);
        lastSecond = 0;
        tick(remaining);
        setVisibility(VISIBLE);
        ViewCompat.requestApplyInsets(this);
        animate().cancel();
        setAlpha(0f);
        animate().alpha(1f).setDuration(ZeroChillMotion.duration(getContext(), 160L)).start();
    }

    void tick(long remaining) {
        long seconds = Math.max(1L, (remaining + 999L) / 1000L);
        if (seconds != lastSecond) {
            countdown.setText(getResources().getString(R.string.shows_watch_countdown, seconds));
            lastSecond = seconds;
        }
        timeLeft = (int) Math.max(0L, Math.min(COUNTDOWN_MS, remaining));
        symbol.invalidateSelf();
    }

    void dismiss() {
        animate().cancel();
        setVisibility(GONE);
    }

    private void place(View child, int x, int y, int width, int height) {
        child.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, height), MeasureSpec.EXACTLY));
        child.layout(x, y, x + width, y + height);
    }

    // The same player can rotate while counting down. Lay out from its measured frame,
    // never from the display width at the time the activity was created.
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        Insets edge = fullscreen ? safe : Insets.NONE;
        int w = r - l - edge.left - edge.right, h = b - t - edge.top - edge.bottom;
        boolean wide = w >= dp(540) && h >= dp(215);
        int width = Math.max(0, Math.min(dp(680), w - dp(wide ? 56 : 24)));
        int left = edge.left + (w - width) / 2;
        int gap = dp(wide ? 24 : 12);
        int image = Math.min(Math.round(width * (wide ? .45f : .35f)),
                Math.max(0, h - dp(wide ? 48 : 78)) * 16 / 9);
        int heading = Math.max(dp(20), countdown.getLineHeight() + dp(2));
        int button = Math.max(dp(48), play.getLineHeight() + dp(10));
        int space = dp(wide ? 16 : 9);
        int maxText = Math.max(0, h - heading - button - space - dp(22));
        title.setTextSize(wide ? 22 : maxText < dp(22) ? 14 : 16);
        int lines = Math.max(1, Math.min(wide ? 3 : 2, maxText / title.getLineHeight()));
        if (title.getMaxLines() != lines) title.setMaxLines(lines);
        int labelTarget = Math.round(label.getPaint().measureText(
                label.getText().toString().toUpperCase(java.util.Locale.ROOT))) + dp(35);
        int needed = labelTarget + Math.round(countdown.getPaint().measureText(countdown.getText().toString())) + dp(4);
        if (width - image - gap < needed) image = Math.max(0, width - needed - gap);
        if (image < dp(78)) image = 0;
        int column = left + (image == 0 ? 0 : image + gap);
        int copy = left + width - column;
        title.measure(MeasureSpec.makeMeasureSpec(copy, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(maxText, MeasureSpec.AT_MOST));
        int textHeight = heading + dp(5) + title.getMeasuredHeight();
        int artHeight = image * 9 / 16;
        int block = Math.max(artHeight, textHeight + (wide ? space + button : 0));
        int top = edge.top + (h - block - (wide ? 0 : space + button)) / 2;
        int y = top + (block - textHeight - (wide ? space + button : 0)) / 2;
        int artTop = top + (block - artHeight) / 2;
        place(artwork, left, artTop, image, artHeight);
        int labelWidth = Math.min(copy, labelTarget);
        place(label, column, y, labelWidth, heading);
        place(countdown, column + labelWidth, y, copy - labelWidth, heading);
        place(title, column, y + heading + dp(5), copy, title.getMeasuredHeight());
        int buttons = wide ? column : left;
        int buttonsWidth = left + width - buttons;
        int buttonsTop = (wide ? y + textHeight : top + block) + space;
        int primary = Math.max(0, (buttonsWidth - dp(10)) * 54 / 100);
        int inset = Math.max(0, (primary - Math.round(play.getPaint().measureText(play.getText().toString())) - dp(31)) / 2 - dp(2));
        play.setPaddingRelative(inset, 0, inset, 0);
        place(play, buttons, buttonsTop, primary, button);
        place(cancel, buttons + primary + dp(10), buttonsTop, buttonsWidth - primary - dp(10), button);
    }
}
