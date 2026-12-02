package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

/** Shared layout for the profile editor and its full-screen pickers. */
final class ProfileEditorPage extends LinearLayout {
    final LinearLayout body;
    private final LinearLayout footer;
    private final java.util.ArrayList<LinearLayout> entranceGroups = new java.util.ArrayList<>();
    private final java.util.ArrayList<View> animatedControls = new java.util.ArrayList<>();
    private final boolean scrollBody;

    ProfileEditorPage(Context context, String title, Runnable back, boolean scroll) {
        super(context);
        scrollBody = scroll;
        setOrientation(VERTICAL);
        setBackgroundColor(AppearanceTheme.background(context));
        setFocusableInTouchMode(true);
        ViewCompat.setAccessibilityPaneTitle(this, title);

        LinearLayout toolbar = new LinearLayout(context);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(8), dp(5), dp(16), dp(5));
        TextView backButton = label("‹", 31, false);
        backButton.setGravity(Gravity.CENTER);
        SecondaryScreenChrome.back(backButton, false);
        backButton.setOnClickListener(v -> back.run());
        ZeroChillMotion.installPressFeedback(backButton);
        toolbar.addView(backButton, new LayoutParams(dp(48), dp(48)));
        TextView heading = label(title, 23, true);
        ViewCompat.setAccessibilityHeading(heading, true);
        toolbar.addView(heading, new LayoutParams(0, -2, 1f));
        addView(toolbar, new LayoutParams(-1, -2));

        body = new LinearLayout(context);
        body.setOrientation(VERTICAL);
        body.setPadding(dp(16), dp(10), dp(16), dp(20));
        body.setClipToPadding(false);
        if (scroll) {
            ScrollView viewport = new ScrollView(context);
            viewport.setFillViewport(true);
            viewport.setClipToPadding(false);
            viewport.addView(body, new ScrollView.LayoutParams(-1, -2));
            addView(viewport, new LayoutParams(-1, 0, 1f));
        } else {
            addView(body, new LayoutParams(-1, 0, 1f));
        }
        footer = new LinearLayout(context);
        footer.setOrientation(VERTICAL);
        footer.setPadding(dp(16), dp(8), dp(16), dp(12));
        footer.setVisibility(GONE);
        addView(footer, new LayoutParams(-1, -2));
    }

    // Standalone profile screens own their system-bar and cutout padding.
    // The embedded profile editor continues to receive insets from its host.
    static void fitStandalone(android.view.Window window, View page) {
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false);
        ViewCompat.setOnApplyWindowInsetsListener(page, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(page);
    }

    void entranceGroup(LinearLayout group) { entranceGroups.add(group); }

    void clearEntrance() {
        for (View view : animatedControls) view.clearAnimation();
        animatedControls.clear();
    }

    void playEntrance(boolean returning) {
        clearEntrance();
        if (!ZeroChillMotion.animationsEnabled(getContext())) return;
        for (int i = 0; i < body.getChildCount(); i++) {
            View child = body.getChildAt(i);
            // The non-scroll featured picker ends with a live, recycled grid.
            // Animate its controls, not the grid itself.
            if (!scrollBody && i == body.getChildCount() - 1) break;
            if (child.getVisibility() != VISIBLE) continue;
            if (entranceGroups.contains(child)) {
                LinearLayout group = (LinearLayout) child;
                for (int j = 0; j < group.getChildCount(); j++) {
                    View row = group.getChildAt(j);
                    if (row.getVisibility() == VISIBLE) animatedControls.add(row);
                }
            } else animatedControls.add(child);
        }
        if (footer.getVisibility() == VISIBLE) {
            // Reserve one slot for the action area without extending the cascade indefinitely.
            while (animatedControls.size() >= ZeroChillMotion.STAGGER_MAX)
                animatedControls.remove(animatedControls.size() - 1);
            animatedControls.add(footer);
        }
        while (animatedControls.size() > ZeroChillMotion.STAGGER_MAX)
            animatedControls.remove(animatedControls.size() - 1);
        ZeroChillMotion.staggerEntrance(returning, animatedControls.toArray(new View[0]));
    }

    @Override protected void onDetachedFromWindow() {
        clearEntrance();
        super.onDetachedFromWindow();
    }

    TextView action(String label, int accent, boolean primary, Runnable click) {
        TextView action = ProfilePresentation.action(getContext(), label, accent, primary);
        action.setOnClickListener(v -> click.run());
        ProfilePresentation.add(footer, action, footer.getChildCount() == 0 ? 0 : 6);
        footer.setVisibility(VISIBLE);
        return action;
    }

    void describe(String value) {
        ProfilePresentation.add(body, secondary(value), body.getChildCount() == 0 ? 0 : 8);
    }

    TextView label(String value, int size, boolean bold) {
        return ProfilePresentation.text(getContext(), value, size, AppearanceTheme.primaryText(getContext()), bold);
    }

    TextView secondary(String value) {
        return ProfilePresentation.text(getContext(), value, 13, AppearanceTheme.secondaryText(getContext()), false);
    }

    int dp(int value) { return ProfilePresentation.dp(getContext(), value); }

    static FrameLayout artwork(Context context, View artwork, int width, int height) {
        FrameLayout frame = new FrameLayout(context);
        frame.setBackground(ProfilePresentation.panel(context, AppearanceTheme.outline(context)));
        frame.setClipToOutline(true);
        artwork.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        frame.addView(artwork, new FrameLayout.LayoutParams(
                width < 0 ? -1 : ProfilePresentation.dp(context, width), ProfilePresentation.dp(context, height),
                Gravity.CENTER));
        return frame;
    }

    static final class Preview extends FrameLayout {
        private final ProfilePresentation.BannerArt banner;
        private final FrameLayout avatar;
        private final LinearLayout identityRow;
        private final TextView identity;

        Preview(Context context, String name, String username) {
            super(context);
            setBackground(ProfilePresentation.panel(context, AppearanceTheme.outline(context)));
            setClipToOutline(true);
            banner = new ProfilePresentation.BannerArt(context);
            addView(banner, new FrameLayout.LayoutParams(-1, dp(104)));

            identityRow = new LinearLayout(context);
            identityRow.setGravity(Gravity.CENTER_VERTICAL);
            identityRow.setPadding(dp(12), dp(6), dp(12), dp(10));
            addView(identityRow, new FrameLayout.LayoutParams(-1, -2));
            avatar = new FrameLayout(context);
            avatar.setPadding(dp(3), dp(3), dp(3), dp(3));
            identityRow.addView(avatar, new LinearLayout.LayoutParams(dp(74), dp(74)));
            LinearLayout labels = new LinearLayout(context);
            labels.setOrientation(VERTICAL);
            LinearLayout.LayoutParams identityParams = new LinearLayout.LayoutParams(0, -2, 1f);
            identityParams.setMarginStart(dp(10));
            identityRow.addView(labels, identityParams);
            identity = ProfilePresentation.text(context, name, 17, Color.WHITE, true);
            labels.addView(identity);
            if (!username.isEmpty()) {
                labels.addView(ProfilePresentation.text(context, "@" + SocialUi.cleanName(username), 13,
                        AppearanceTheme.secondaryText(context), false));
            }
        }

        void setName(String name) { identity.setText(name); }

        void style(ProfilePresentation.Avatar preset, ProfilePresentation.Banner art, int accent,
                   String owner, String photo) {
            Context context = getContext();
            banner.setStyle(art, accent);
            boolean hasBanner = art != ProfilePresentation.Banner.DEFAULT;
            banner.setVisibility(hasBanner ? VISIBLE : GONE);
            FrameLayout.LayoutParams placement = (FrameLayout.LayoutParams) identityRow.getLayoutParams();
            int top = dp(hasBanner ? 66 : 8);
            if (placement.topMargin != top) {
                placement.topMargin = top;
                identityRow.setLayoutParams(placement);
            }
            android.graphics.drawable.GradientDrawable outline = ProfilePresentation.panel(context, accent);
            outline.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            outline.setColor(ColorUtils.blendARGB(AppearanceTheme.surface(context), accent, .10f));
            avatar.setBackground(outline);
            avatar.removeAllViews();
            View image = ProfilePresentation.avatar(context, preset, accent, owner, photo);
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            avatar.addView(image, new FrameLayout.LayoutParams(-1, -1));
            identity.setTextColor(ProfilePresentation.highlight(accent));
        }

        private int dp(int value) { return ProfilePresentation.dp(getContext(), value); }
    }
}
