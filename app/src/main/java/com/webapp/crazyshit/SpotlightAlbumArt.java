package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Outline;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.webapp.crazyshit.SearchPanel.Scope;

/** Share the same album framing in All, provider results and saved results. */
final class SpotlightAlbumArt {
    private SpotlightAlbumArt() {}

    static boolean isAlbum(Scope scope, NativeContentItem item) {
        return item.isSeries() && (scope == Scope.BUNKR_ALBUMS || scope == Scope.EROME
                || LibraryPlayback.isBunkrAlbum(item) || LibraryPlayback.isEromeAlbum(item));
    }

    static String description(NativeContentItem item) {
        String description = BunkrRepository.albumDisplayDescription(item);
        // The index and older search snapshots both use the plural for a single file.
        return item.isSeries() && "1 files".equals(description) ? "1 file" : description;
    }

    // Most Bunkr previews are video frames. Erome serves square thumbnails. Prefer real
    // dimensions when present, but keep the text column fixed throughout the image load.
    static float ratio(Scope scope, NativeContentItem item) {
        if (item.aspectRatioHint > 0f) return Math.max(.72f, Math.min(1.8f, item.aspectRatioHint));
        return scope == Scope.BUNKR_ALBUMS || BunkrRepository.isAlbumUrl(item.url) ? 16f / 9f : 1f;
    }

    static android.util.Size rowSize(Context context, Scope scope, NativeContentItem item, boolean hero) {
        Configuration config = context.getResources().getConfiguration();
        boolean small = config.screenWidthDp < 360 || config.fontScale > 1.25f;
        float ratio = ratio(scope, item);
        int wide = small ? (hero ? 114 : 104) : (hero ? 156 : 136);
        int square = small ? (hero ? 94 : 84) : (hero ? 116 : 98);
        int width = Math.min(wide, Math.round(square * Math.min(ratio, 1.4f)));
        int height = Math.round(width / ratio);
        return new android.util.Size(width, height);
    }

    static FrameLayout tile(Context context, float ratio) {
        return new FrameLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                if (MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY) {
                    int height = Math.min(BrowseUi.dp(context, 212), Math.round(MeasureSpec.getSize(widthSpec) / ratio));
                    heightSpec = MeasureSpec.makeMeasureSpec(resolveSize(height, heightSpec), MeasureSpec.EXACTLY);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
    }

    /** Round the bounds of the fitted artwork itself. Leave unused space the same color
     * as the surrounding card, even when an unexpected portrait arrives in a wide slot. */
    static final class Cover extends ImageView {
        Cover(Context context) {
            super(context);
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                private final RectF bounds = new RectF();
                @Override public void getOutline(View view, Outline outline) {
                    Drawable image = getDrawable();
                    if (getScaleType() == ScaleType.FIT_CENTER && image != null && !image.getBounds().isEmpty()) {
                        bounds.set(image.getBounds());
                        getImageMatrix().mapRect(bounds);
                        outline.setRoundRect(Math.round(bounds.left), Math.round(bounds.top),
                                Math.round(bounds.right), Math.round(bounds.bottom), BrowseUi.dp(context, 10));
                    } else {
                        outline.setRoundRect(0, 0, getWidth(), getHeight(), BrowseUi.dp(context, 10));
                    }
                }
            });
        }

        @Override public void setImageDrawable(Drawable drawable) {
            super.setImageDrawable(drawable);
            invalidateOutline();
        }
    }
}
