package com.webapp.crazyshit;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

/** Artwork is drawn once per header, never inside the scrolling adapter. */
final class SocialInboxHeader extends LinearLayout {
    private final int accent, light, base;
    private final float density;
    private final boolean messages, compact;
    private final WizardMascotArt mascot;
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final TextView title;
    private final LinearLayout copy;
    private final LinearLayout tools;
    private Shader sky, aura, gloss;
    private int illustration;
    private ValueAnimator greeting;
    private float progress = 1f;

    SocialInboxHeader(Context context, boolean messages, TextView back, TextView title,
                      TextView status, TextView primary, TextView clear) {
        super(context);
        this.messages = messages;
        this.title = title;
        density = getResources().getDisplayMetrics().density;
        accent = AppearanceTheme.accent(context);
        light = ColorUtils.blendARGB(accent, Color.WHITE, .55f);
        base = AppearanceTheme.background(context);
        compact = getResources().getConfiguration().screenHeightDp < 510;
        mascot = new WizardMascotArt(context, accent);
        setWillNotDraw(false);
        setOrientation(compact ? HORIZONTAL : VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(8), dp(4), dp(10), dp(compact ? 4 : 12));

        tools = new LinearLayout(context);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        back.setBackground(button(false, 5));
        back.setPadding(dp(12), 0, dp(12), 0);
        if (compact) addView(back, new LayoutParams(dp(48), dp(48)));
        else {
            tools.addView(back, new LayoutParams(dp(48), dp(48)));
            tools.addView(new View(context), new LayoutParams(0, 1, 1f));
            addView(tools, new LayoutParams(-1, -2));
        }
        action(primary, messages ? R.drawable.ic_social_compose : R.drawable.ic_secondary_read_all,
                messages ? "New" : "Read all", messages);
        tools.addView(primary, new LayoutParams(-2, -2));
        if (clear != null) {
            clear.setBackground(button(false, 5));
            clear.setPadding(dp(12), 0, dp(12), 0);
            LayoutParams size = new LayoutParams(dp(48), dp(48));
            size.setMarginStart(dp(2));
            tools.addView(clear, size);
        }

        copy = new LinearLayout(context);
        copy.setOrientation(VERTICAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setMinimumHeight(dp(compact ? 54 : 86));
        copy.setPadding(dp(compact ? 6 : 12), 0, dp(4), 0);
        title.setSingleLine(false);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(compact ? 21 : getResources().getConfiguration().screenWidthDp < 350 ? 29 : 33);
        title.setTextColor(AppearanceTheme.primaryText(context));
        title.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        title.setLetterSpacing(-.045f);
        title.setIncludeFontPadding(false);
        ViewCompat.setAccessibilityHeading(title, true);
        copy.addView(title);
        status.setSingleLine(false);
        status.setMaxLines(2);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setTextSize(compact ? 12 : 14);
        status.setTextColor(AppearanceTheme.secondaryText(context));
        status.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        status.setLetterSpacing(0);
        status.setPadding(0, dp(compact ? 1 : 4), 0, 0);
        copy.addView(status);
        if (compact) {
            addView(copy, new LayoutParams(0, -2, 1f));
            addView(tools, new LayoutParams(-2, -2));
        } else addView(copy, new LayoutParams(-1, -2));
    }

    private int dp(int amount) { return Math.round(amount * density); }

    private Drawable button(boolean bright, int inset) {
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                bright ? new int[]{ColorUtils.blendARGB(accent, Color.WHITE, .28f), accent}
                        : new int[]{0xa4262431, 0x8612111a});
        surface.setCornerRadius(dp(24));
        surface.setStroke(dp(1), bright ? light : 0x26ffffff);
        return new InsetDrawable(surface, compact ? dp(5) : dp(inset), dp(5),
                compact ? dp(5) : dp(inset), dp(5));
    }

    private void action(TextView action, int icon, String label, boolean bright) {
        int ink = bright ? AppearanceTheme.onAccent(getContext()) : AppearanceTheme.primaryText(getContext());
        action.setBackground(button(bright, 2));
        action.setGravity(Gravity.CENTER);
        action.setMinHeight(dp(48));
        action.setMinWidth(dp(48));
        boolean iconOnly = compact || getResources().getConfiguration().fontScale > 1.45f;
        action.setPadding(dp(iconOnly ? 14 : 15), dp(6), dp(iconOnly ? 14 : 17), dp(6));
        action.setText(iconOnly ? "" : label);
        action.setTextColor(ink);
        action.setTextSize(14);
        action.setTypeface(null, Typeface.BOLD);
        Drawable glyph = getContext().getDrawable(icon).mutate();
        glyph.setTint(ink);
        glyph.setBounds(0, 0, dp(20), dp(20));
        action.setCompoundDrawablePadding(dp(iconOnly ? 0 : 6));
        boolean rtl = getResources().getConfiguration().getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        action.setCompoundDrawables(rtl ? null : glyph, null, rtl ? glyph : null, null);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (!compact) {
            int remaining = MeasureSpec.getSize(widthSpec) - dp(38) -
                    (int) Math.ceil(title.getPaint().measureText(title.getText().toString()));
            illustration = remaining >= dp(85) ? Math.min(remaining, dp(135)) : 0;
            LayoutParams margins = (LayoutParams) copy.getLayoutParams();
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            margins.leftMargin = rtl ? illustration : 0;
            margins.rightMargin = rtl ? 0 : illustration;
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        if (w < 1 || h < 1) return;
        sky = new LinearGradient(0, 0, 0, h, new int[]{ColorUtils.blendARGB(base, accent, .15f),
                ColorUtils.blendARGB(base, accent, .075f), base}, new float[]{0,.65f,1}, Shader.TileMode.CLAMP);
        aura = new RadialGradient(w - dp(74), h * .5f, dp(172),
                ColorUtils.setAlphaComponent(accent, 105), Color.TRANSPARENT, Shader.TileMode.CLAMP);
        gloss = new LinearGradient(0, -15, 0, 14, light, accent, Shader.TileMode.CLAMP);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (compact || !ZeroChillMotion.animationsEnabled(getContext())) return;
        greeting = ValueAnimator.ofFloat(0f, 1f);
        greeting.setDuration(ZeroChillMotion.STAGGER_ROW_MS);
        greeting.addUpdateListener(frame -> {
            progress = frame.getAnimatedFraction();
            invalidate();
        });
        greeting.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (greeting != null) greeting.cancel();
        greeting = null;
        progress = 1f;
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (sky == null) return;
        int save = canvas.save();
        if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) canvas.scale(-1, 1, getWidth()/2f, 0);
        brush.setStyle(Paint.Style.FILL);
        brush.setShader(sky);
        canvas.drawRect(0, 0, getWidth(), getHeight(), brush);
        brush.setShader(aura);
        canvas.drawRect(0, 0, getWidth(), getHeight(), brush);
        brush.setShader(null);
        canvas.translate(getWidth(), getHeight());
        canvas.scale(density, density);
        // Slanted halftone and speed lines echo the streaks on ZEROCHILL's title artwork.
        brush.setColor(ColorUtils.setAlphaComponent(light, 45));
        for (int i = 0; i < 21; i++) for (int j = 0; j < 9; j++)
            canvas.drawCircle(-i * 7 - j * 2f, -18 - j * 8 - i * 2, .4f + (20-i)*.042f, brush);
        brush.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 7; i++) {
            float y = -30 - i * 9;
            brush.setColor(ColorUtils.setAlphaComponent(accent, i == 3 ? 105 : 48));
            brush.setStrokeWidth(i % 3 == 0 ? 2 : 1);
            canvas.drawLine(i % 2 == 0 ? -145 : -100, y, 0, y - 45, brush);
        }
        if (illustration != 0) {
            float scale = illustration / (135f * density);
            canvas.translate(-illustration / density - 9, -dp(12)/density - copy.getHeight() / (2f * density));
            canvas.scale(scale, scale);
            mascot.draw(canvas, 25, -51, 106, messages ? WizardMascotArt.SWIPE : WizardMascotArt.LIGHTNING, .12f + (1 - progress) * .36f);
            spark(canvas, 30, 22, 6, light);
            spark(canvas, 121, -22, 5, Color.WHITE);
            spark(canvas, 117, 21, 3, light);
            canvas.translate(28, -21);
            float lift = (float)Math.sin(Math.PI * progress);
            canvas.translate(0, -4 * lift);
            canvas.rotate(messages ? -13 - 8 * lift : 17 + 19 * (float)Math.sin(2 * Math.PI * progress));
            if (messages) bubble(canvas);
            else bell(canvas);
        }
        canvas.restoreToCount(save);
    }

    private void spark(Canvas c, float x, float y, float r, int color) {
        shape.rewind();
        shape.moveTo(x, y-r);
        shape.quadTo(x+1, y-1, x+r, y);
        shape.quadTo(x+1, y+1, x, y+r);
        shape.quadTo(x-1, y+1, x-r, y);
        shape.quadTo(x-1, y-1, x, y-r);
        brush.setColor(color);
        c.drawPath(shape, brush);
    }

    private void bubble(Canvas c) {
        shape.rewind();
        shape.moveTo(3, 11);
        shape.lineTo(14, 19);
        shape.lineTo(13, 8);
        shape.close();
        brush.setShader(gloss);
        c.drawRoundRect(-20, -14, 20, 14, 12, 12, brush);
        c.drawPath(shape, brush);
        brush.setShader(null);
        brush.setColor(0xff101019);
        for (int i = -1; i <= 1; i++) c.drawCircle(8*i, 0, 2.4f, brush);
    }

    private void bell(Canvas c) {
        brush.setColor(light);
        c.drawCircle(0, 13, 4, brush);
        c.drawCircle(0, -14, 3, brush);
        shape.rewind();
        shape.moveTo(-13, 10);
        shape.quadTo(-17, 10, -14, 6);
        shape.cubicTo(-9, 2, -15, -14, 0, -14);
        shape.cubicTo(15, -14, 9, 2, 14, 6);
        shape.quadTo(17, 10, 13, 10);
        shape.close();
        brush.setShader(gloss);
        c.drawPath(shape, brush);
        brush.setShader(null);
        brush.setStrokeWidth(2.4f);
        brush.setStyle(Paint.Style.STROKE);
        c.drawArc(-18,-19,18,18,192,35,false,brush);
        c.drawArc(-18,-19,18,18,313,35,false,brush);
        brush.setStyle(Paint.Style.FILL);
    }
}
