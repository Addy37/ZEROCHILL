package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;

/** Lightweight tinted controls. No extra full-frame blur or copies of the playing video. */
@UnstableApi
final class CinemaChrome {
    private CinemaChrome() {}

    static GradientDrawable glass(Context c, int radius, boolean panel) {
        int ink = AppearanceTheme.accent(c);
        boolean solid = AppearanceTheme.glassPreset(c) == AppearanceTheme.GlassPreset.OFF;
        float transmission = solid ? 0f : AppearanceTheme.glassTransparency(c);
        int base = panel ? 0xff11151c : 0xff070a0f;
        int alpha = 255 - Math.round((panel ? 20 : 110) * transmission);
        int highlight = ColorUtils.blendARGB(base, ink, panel ? .12f : .08f);
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ColorUtils.setAlphaComponent(highlight, alpha),
                        ColorUtils.setAlphaComponent(base, alpha)});
        shape.setCornerRadius(BrowseUi.dp(c, radius));
        shape.setStroke(Math.max(1, BrowseUi.dp(c, 1)), panel ?
                ColorUtils.setAlphaComponent(ink, 52) : 0x38ffffff);
        return shape;
    }

    private static void button(View v, int size) {
        Context c = v.getContext();
        int inset = BrowseUi.dp(c, size == 48 ? 5 : 1);
        v.getLayoutParams().width = v.getLayoutParams().height = BrowseUi.dp(c, size);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x4dffffff),
                new InsetDrawable(glass(c, 36, false), inset), null));
        int pad = BrowseUi.dp(c, size == 48 ? 13 : 14);
        v.setPadding(pad, pad, pad, pad);
        ZeroChillMotion.installPressFeedback(v);
    }

    static void install(View container, boolean full, Runnable minimize) {
        Context c = container.getContext();
        View dock = container.findViewById(full ? R.id.shows_minimize : R.id.player_dock);
        dock.setVisibility(View.VISIBLE);
        dock.setOnClickListener(v -> minimize.run());
        button(dock, 48);
        button(container.findViewById(R.id.player_back), 48);
        button(container.findViewById(R.id.player_menu), 48);
        button(container.findViewById(androidx.media3.ui.R.id.exo_play_pause), full ? 64 : 56);
        if (full) {
            button(container.findViewById(R.id.shows_queue), 48);
            View center = container.findViewById(androidx.media3.ui.R.id.exo_center_controls);
            ((ViewGroup) center.getParent()).removeView(center);
            FrameLayout chrome = container.findViewById(R.id.shows_fullscreen_chrome);
            chrome.addView(center, new FrameLayout.LayoutParams(BrowseUi.dp(c,64), BrowseUi.dp(c,64), Gravity.CENTER));
            View progress = container.findViewById(R.id.shows_progress_row);
            progress.setBackground(glass(c, 24, false));
            progress.setPaddingRelative(BrowseUi.dp(c, 12), 0, BrowseUi.dp(c, 12), 0);
        } else {
            button(container.findViewById(R.id.player_portrait_fullscreen), 48);
            LinearLayout header = container.findViewById(R.id.player_top_controls);
            header.setPaddingRelative(BrowseUi.dp(c, 6), 0, BrowseUi.dp(c, 6), 0);
            View bar = container.findViewById(androidx.media3.ui.R.id.exo_progress);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bar.getLayoutParams();
            lp.height = BrowseUi.dp(c, 48);
            lp.bottomMargin = BrowseUi.dp(c, 8);
            lp.setMarginEnd(BrowseUi.dp(c, 59));
            bar.setLayoutParams(lp);
            for (int id : new int[]{androidx.media3.ui.R.id.exo_position, androidx.media3.ui.R.id.exo_duration}) {
                TextView time = container.findViewById(id);
                time.setTextSize(12);
                time.setIncludeFontPadding(false);
                time.setFontFeatureSettings("tnum");
                time.setShadowLayer(BrowseUi.dp(c, 3), 0f, 1f, Color.BLACK);
            }
        }
    }
}
