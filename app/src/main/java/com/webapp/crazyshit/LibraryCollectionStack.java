package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import com.bumptech.glide.Glide;

/** One collection fills a row. A pair of collections uses the same fan above the labels. */
final class LibraryCollectionStack extends ViewGroup {
    private final MediaCollectionStore.Preview preview;
    private final boolean wide;
    private final FrameLayout art;
    private final ImageView[] covers;
    private final TextView name, count;
    private final GradientDrawable surface = new GradientDrawable();
    private boolean loaded;

    LibraryCollectionStack(Context activity, MediaCollectionStore.Preview preview, boolean wide) {
        super(activity);
        this.preview = preview;
        this.wide = wide;
        setTag("library-custom-collection-" + preview.group.id);
        setFocusable(true);
        setWillNotDraw(false);
        art = new FrameLayout(activity);
        art.setTag("collection-artwork");
        addView(art);
        covers = new ImageView[3];
        for (int i = covers.length - 1; i >= 0; i--) {
            boolean front = i == 0;
            ImageView image = covers[i] = new ImageView(activity) {
                private final android.graphics.Path crop = new android.graphics.Path();

                @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
                    super.onSizeChanged(w, h, oldW, oldH);
                    crop.reset();
                    crop.addRoundRect(0, 0, w, h, dp(10), dp(10), android.graphics.Path.Direction.CW);
                }

                @Override protected void onDraw(Canvas canvas) {
                    // Software canvases ignore View outlines.
                    if (canvas.isHardwareAccelerated()) {
                        super.onDraw(canvas);
                        return;
                    }
                    int save = canvas.save();
                    canvas.clipPath(crop);
                    super.onDraw(canvas);
                    canvas.restoreToCount(save);
                }

                @Override public void setImageDrawable(Drawable artwork) {
                    super.setImageDrawable(artwork);
                    if (front && artwork instanceof android.graphics.drawable.BitmapDrawable) {
                        colorSurface(artwork);
                        LibraryCollectionStack.this.invalidate();
                    }
                }
            };
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setClipToOutline(true);
            image.setElevation(dp(i == 0 ? 5 : 2));
            image.setRotation(i == 0 ? 0 : i == 1 ? 12f : -12f);
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            art.addView(image, new FrameLayout.LayoutParams(1, 1, Gravity.CENTER));
        }
        name = new TextView(activity);
        name.setText(preview.group.name);
        name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        AppearanceFont.heading(name);
        name.setTextSize(wide ? 20 : 16);
        name.setMaxLines(2);
        if (!wide) name.setMinLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(wide ? Gravity.START : Gravity.CENTER);
        name.setLetterSpacing(-.025f);
        addView(name);
        count = new TextView(activity);
        count.setText(preview.count == 1 && preview.group.albums.size() == 1
                ? AlbumBookmarks.label(preview.group.albums.values().iterator().next())
                : preview.count + (preview.count == 1 ? " item" : " items"));
        count.setTextSize(12);
        count.setCompoundDrawablePadding(dp(4));
        count.setGravity(Gravity.CENTER_VERTICAL);
        count.setMaxLines(1);
        count.setEllipsize(TextUtils.TruncateAt.END);
        addView(count);
        setContentDescription((preview.pinned ? "Pinned, " : "") + preview.group.name + ", "
                + count.getText());
    }

    void applyTheme() {
        int accent = AppearanceTheme.accent(getContext());
        int base = AppearanceTheme.surface(getContext());
        name.setTextColor(AppearanceTheme.primaryText(getContext()));
        count.setTextColor(AppearanceTheme.secondaryText(getContext()));
        if (preview.pinned) {
            Drawable pin = getContext().getDrawable(R.drawable.ic_library_pin).mutate();
            pin.setTint(accent);
            boolean rtl = getResources().getConfiguration().getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            count.setCompoundDrawablesWithIntrinsicBounds(rtl ? null : pin, null, rtl ? pin : null, null);
        }
        surface.setOrientation(wide ? GradientDrawable.Orientation.LEFT_RIGHT : GradientDrawable.Orientation.TOP_BOTTOM);
        colorSurface(covers[0].getDrawable());
        surface.setCornerRadius(dp(18));
        surface.setStroke(dp(1), preview.pinned ? ColorUtils.setAlphaComponent(accent, 144)
                : ColorUtils.setAlphaComponent(Color.WHITE, 22));
        for (int i = 0; i < covers.length; i++) {
            ImageView image = covers[i];
            GradientDrawable plate = BrowseUi.rounded(getContext(),
                    ColorUtils.blendARGB(base, accent, i == 0 ? .12f : i == 1 ? .32f : .5f), 10);
            image.setBackground(plate);
            GradientDrawable edge = BrowseUi.rounded(getContext(), Color.TRANSPARENT, 10);
            edge.setStroke(dp(1), 0x48ffffff);
            image.setForeground(edge);
            if (i == 0 && preview.images.isEmpty()) {
                image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                image.setImageResource(R.drawable.ic_more_library);
                image.setColorFilter(accent);
            }
        }
        invalidate();
    }

    private void colorSurface(Drawable artwork) {
        int base = AppearanceTheme.surface(getContext());
        int accent = AppearanceTheme.accent(getContext());
        // Borrow the cover's hue from the existing decoded thumbnail, with no second request.
        int tint = artwork instanceof android.graphics.drawable.BitmapDrawable
                ? ColorUtils.blendARGB(accent, OnlyFapEditorial.tone(getContext(), artwork), .78f) : accent;
        surface.setColors(new int[]{ColorUtils.blendARGB(base, tint, .24f), base});
    }

    void loadArtwork() {
        if (loaded) return;
        loaded = true;
        for (int i = 0; i < Math.min(preview.images.size(), covers.length); i++) {
            ImageView image = covers[i];
            String url = preview.images.get(i);
            com.bumptech.glide.RequestBuilder<Drawable> request = Glide.with(image)
                    .load(LibraryHubView.remoteImage(url, url));
            if (i == 0) request = request.disallowHardwareConfig();
            request.centerCrop().override(Math.max(1, image.getWidth()), Math.max(1, image.getHeight()))
                    .transition(SharedArtworkReveal.artwork("custom-collection-" + preview.group.id, url, false))
                    .error(R.drawable.ic_more_library)
                    .into(image);
        }
    }

    void release() {
        if (!loaded) return;
        for (int i = 0; i < Math.min(preview.images.size(), covers.length); i++)
            Glide.with(covers[i]).clear(covers[i]);
    }

    @Override protected void onDraw(Canvas canvas) {
        surface.setBounds(0, 0, getWidth(), getHeight());
        surface.draw(canvas);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int artWidth = Math.min(dp(wide ? 210 : 220), wide ? width / 2 : width);
        int labelWidth = Math.max(1, width - (wide ? artWidth : 0) - dp(wide ? 16 : 24));
        int front = Math.max(1, Math.round(artWidth * .56f));
        int frontHeight = Math.round(front * 1.16f);
        int artHeight = frontHeight + dp(30);
        for (int i = 0; i < covers.length; i++) {
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) covers[i].getLayoutParams();
            params.width = front;
            params.height = frontHeight;
            covers[i].setTranslationX(front * (i == 0 ? 0f : i == 1 ? .21f : -.21f));
            covers[i].setTranslationY(i == 0 ? dp(3) : -dp(1));
        }
        art.measure(exact(artWidth), exact(artHeight));
        int auto = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        name.measure(exact(labelWidth), auto);
        count.measure(MeasureSpec.makeMeasureSpec(labelWidth, MeasureSpec.AT_MOST), auto);
        int labels = name.getMeasuredHeight() + dp(3) + count.getMeasuredHeight();
        int height = wide ? Math.max(artHeight, labels + dp(24)) : artHeight + labels + dp(12);
        setMeasuredDimension(width, resolveSize(height, heightSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int panelWidth = art.getMeasuredWidth();
        int artLeft = wide ? (rtl ? getWidth() - panelWidth : 0) : (getWidth() - panelWidth) / 2;
        int artTop = wide ? (getHeight() - art.getMeasuredHeight()) / 2 : 0;
        art.layout(artLeft, artTop, artLeft + panelWidth, artTop + art.getMeasuredHeight());
        int x = wide ? (rtl ? dp(16) : panelWidth) : dp(12);
        int y = wide ? (getHeight() - name.getMeasuredHeight() - dp(3) - count.getMeasuredHeight()) / 2
                : art.getBottom();
        name.layout(x, y, x + name.getMeasuredWidth(), y + name.getMeasuredHeight());
        x = wide ? (rtl ? name.getRight() - count.getMeasuredWidth() : x) : (getWidth() - count.getMeasuredWidth()) / 2;
        y = wide ? name.getBottom() + dp(3) : getHeight() - count.getMeasuredHeight() - dp(12);
        count.layout(x, y, x + count.getMeasuredWidth(), y + count.getMeasuredHeight());
    }

    private static int exact(int size) { return MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY); }
    private int dp(int value) { return BrowseUi.dp(getContext(), value); }
}
