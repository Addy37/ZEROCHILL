package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import com.bumptech.glide.Glide;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Shared identity and visual treatments for personal and member profiles. */
final class ProfilePresentation {
    enum Avatar {
        PHOTO("", "Profile photo", -1), SWIPE("swipe", "Swipe", WizardMascotArt.SWIPE),
        SEARCH("search", "Search", WizardMascotArt.SEARCH), GALLERY("gallery", "Gallery", WizardMascotArt.GALLERY),
        STACK("stack", "Stack", WizardMascotArt.STACK), SKATE("skate", "Skate", WizardMascotArt.SKATE),
        POPCORN("popcorn", "Popcorn", WizardMascotArt.POPCORN),
        LIGHTNING("lightning", "Lightning", WizardMascotArt.LIGHTNING);

        final String id, label;
        final int pose;
        Avatar(String id, String label, int pose) { this.id = id; this.label = label; this.pose = pose; }
        static Avatar from(String id) {
            for (Avatar avatar : values()) if (avatar.id.equals(id)) return avatar;
            return PHOTO;
        }
    }

    enum Banner {
        DEFAULT("", "Default"), AURORA("aurora", "Aurora"), GRID("grid", "Grid"),
        LIGHTNING("lightning", "Lightning"), MOONRISE("moonrise", "Moonrise"),
        ORBIT("orbit", "Orbit"), WAVES("waves", "Sound waves"), PHOTO("photo", "Custom photo");

        final String id, label;
        Banner(String id, String label) { this.id = id; this.label = label; }
        static Banner from(String id) {
            if (id != null && LibraryBanner.isPhoto(id)) return PHOTO;
            for (Banner banner : values()) if (banner != PHOTO && banner.id.equals(id)) return banner;
            return DEFAULT;
        }

        boolean sharedArtwork() {
            return this == MOONRISE || this == ORBIT || this == WAVES || this == PHOTO;
        }
    }

    /** One presentation path for the member hero, account, live editor preview and style picker. */
    static final class BannerSurface extends FrameLayout {
        private final BannerArt original;
        private LibraryCoverArtwork shared;
        private String owner = "", token = "";

        BannerSurface(Context context, boolean fullWidth, boolean hero) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            original = new BannerArt(context);
            original.fullWidth = fullWidth;
            original.setHero(hero);
            addView(original, new FrameLayout.LayoutParams(-1, -1));
        }

        void bind(Banner choice, int accent, String owner, String photoToken) {
            if (!choice.sharedArtwork()) {
                if (shared != null) {
                    LibraryBanner.clearPublic(shared);
                    shared.setVisibility(GONE);
                }
                token = "";
                original.setVisibility(VISIBLE);
                original.setStyle(choice, accent);
                return;
            }
            original.setVisibility(GONE);
            if (shared == null) {
                shared = new LibraryCoverArtwork(getContext());
                addView(shared, new FrameLayout.LayoutParams(-1, -1));
            }
            shared.profileAccent = accent;
            String next = choice == Banner.PHOTO ? photoToken : choice.id;
            if (!this.owner.equals(owner) || !token.equals(next)) LibraryBanner.clearPublic(shared);
            this.owner = owner;
            token = next;
            shared.setVisibility(VISIBLE);
            bindVisible();
        }

        private void bindVisible() {
            if (shared == null || shared.getVisibility() != VISIBLE) return;
            // A dialog grid binds before its window opens. Local presets can paint immediately.
            if (!LibraryBanner.isPhoto(token) || isShown()) LibraryBanner.bindPublic(shared, owner, token);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            bindVisible();
        }

        @Override protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (visibility == VISIBLE) bindVisible();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == VISIBLE) bindVisible();
        }

        @Override protected void onDetachedFromWindow() {
            if (shared != null) LibraryBanner.clearPublic(shared);
            super.onDetachedFromWindow();
        }
    }

    static final class Hero extends LinearLayout {
        private final BannerSurface banner;
        private final TextView joined;
        private final HorizontalScrollView honors;
        private final FrameLayout halo;
        private final LinearLayout details, identityRow;
        private final TextView name, handle, bio;
        private final String userId;
        private String avatarPath;

        Hero(Context context, String userId, String avatarPath, String displayName, String username, String bioText,
                ZeroChillSocialRepository.PublicProfile profile) {
            super(context);
            this.userId = userId;
            this.avatarPath = avatarPath;
            setOrientation(VERTICAL);
            int gutter = dp(context, 16);
            setPadding(gutter, 0, gutter, dp(context, 2));
            setClipToPadding(false);

            FrameLayout cover = new FrameLayout(context);
            LayoutParams edgeToEdge = new LayoutParams(-1, -2);
            edgeToEdge.leftMargin = edgeToEdge.rightMargin = -gutter;
            addView(cover, edgeToEdge);
            banner = new BannerSurface(context, true, true);
            cover.addView(banner, new FrameLayout.LayoutParams(-1, -1));

            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            identityRow = row;
            cover.addView(row, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

            halo = new FrameLayout(context);
            halo.setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3));
            LayoutParams avatarLayout = new LayoutParams(dp(context, 76), dp(context, 76));
            avatarLayout.setMarginStart(dp(context, 12));
            LinearLayout identity = new LinearLayout(context);
            identity.setOrientation(VERTICAL);
            row.addView(identity, new LayoutParams(0, -2, 1f));
            row.addView(halo, avatarLayout);
            name = text(context, "", 27, AppearanceTheme.primaryText(context), true);
            name.setLetterSpacing(-.022f);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setShadowLayer(dp(context, 4), 0, dp(context, 1), Color.BLACK);
            androidx.core.view.ViewCompat.setAccessibilityHeading(name, true);
            identity.addView(name);
            handle = text(context, "", 14, AppearanceTheme.secondaryText(context), false);
            handle.setShadowLayer(dp(context, 3), 0, dp(context, 1), Color.BLACK);
            identity.addView(handle);
            joined = text(context, "", 12, AppearanceTheme.secondaryText(context), false);
            joined.setVisibility(GONE);
            add(identity, joined, 3);

            honors = new HorizontalScrollView(context);
            honors.setHorizontalScrollBarEnabled(false);
            honors.setVisibility(GONE);
            details = new LinearLayout(context);
            details.setGravity(Gravity.CENTER_VERTICAL);
            honors.addView(details);
            add(this, honors, 9);
            bio = text(context, "", 14, AppearanceTheme.primaryText(context), false);
            bio.setLineSpacing(dp(context, 2), 1f);
            setIdentity(displayName, username, bioText);
            setStyle(profile);
        }

        void addBioTo(LinearLayout parent) { add(parent, bio, 10); }

        void attachCounts(View counts) {
            LayoutParams params = new LayoutParams(-1, -2);
            params.topMargin = dp(getContext(), 4);
            addView(counts, 1, params);
        }

        void setIdentity(String displayName, String username, String bioText) {
            name.setText(SocialUi.name(displayName, username));
            handle.setText("@" + SocialUi.cleanName(username));
            handle.setVisibility(username.trim().isEmpty() ? GONE : VISIBLE);
            bio.setText(bioText);
            bio.setVisibility(bioText.trim().isEmpty() ? GONE : VISIBLE);
        }

        void setAvatarPath(String path) { avatarPath = path; }

        private void fitIdentity(boolean hasArt) {
            Context context = getContext();
            boolean wide = context.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            int inset = dp(context, 16);
            int artHeight = wide ? 32 : Math.max(56, Math.min(140,
                    Math.round(context.getResources().getConfiguration().screenWidthDp / 2.3f) - 84));
            identityRow.setPadding(inset, hasArt ? dp(context, artHeight) : inset, inset, dp(context, 8));
        }

        void setStyle(ZeroChillSocialRepository.PublicProfile profile) {
            Context context = getContext();
            int accent = accent(context, profile == null ? "" : profile.accentPreset);
            Avatar avatar = Avatar.from(profile == null ? "" : profile.avatarPreset);
            Banner choice = Banner.from(profile == null ? "" : profile.bannerPreset);
            banner.bind(choice, accent, userId, profile == null ? "" : profile.bannerPreset);
            fitIdentity(choice != Banner.DEFAULT);
            handle.setTextColor(ColorUtils.blendARGB(accent, Color.WHITE, .56f));
            GradientDrawable ring = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{ColorUtils.blendARGB(accent, Color.WHITE, .74f), accent, ColorUtils.blendARGB(accent, Color.BLACK, .45f)});
            ring.setShape(GradientDrawable.OVAL);
            halo.setBackground(ring);
            halo.removeAllViews();
            halo.addView(avatar(context, avatar, accent, userId, avatarPath), new FrameLayout.LayoutParams(-1, -1));
            details.removeAllViews();
            joined.setText(profile == null ? "" : joinedLabel(profile.createdAt));
            joined.setVisibility(joined.length() == 0 ? GONE : VISIBLE);
            honors.setVisibility(GONE);
            if (profile == null) return;
            for (String badge : profile.badges) {
                String badgeName = badgeLabel(badge);
                if (badgeName.isEmpty()) continue;
                int badgeAccent = badgeColor(badge);
                TextView label = text(context, badgeName, 11, highlight(badgeAccent), true);
                ProfileGlyph icon = new ProfileGlyph(badgeIcon(badge), badgeAccent);
                icon.setBounds(0, 0, dp(context, 13), dp(context, 13));
                label.setCompoundDrawablesRelative(icon, null, null, null);
                label.setCompoundDrawablePadding(dp(context, 5));
                label.setPadding(dp(context, 8), dp(context, 3), dp(context, 8), dp(context, 3));
                label.setBackground(pill(context, badgeAccent, .14f));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                if (details.getChildCount() > 0) params.setMarginStart(dp(context, 7));
                details.addView(label, params);
                honors.setVisibility(VISIBLE);
            }
            // The relationship counters and Creators tab replace legacy activity totals.
        }
    }

    static View avatar(Context context, Avatar choice, int accent, String userId, String avatarPath) {
        if (choice != Avatar.PHOTO) {
            View mascot = new View(context) {
                private final WizardMascotArt art = new WizardMascotArt(context, accent);
                @Override protected void onDraw(Canvas canvas) {
                    float size = Math.min(getWidth(), getHeight()) * .93f;
                    art.draw(canvas, (getWidth() - size) / 2f, (getHeight() - size) / 2f,
                            size, choice.pose, .7f);
                }
            };
            mascot.setBackground(circle(0xff0b1015, Color.TRANSPARENT, 0));
            mascot.setContentDescription(choice.label + " mascot avatar");
            return mascot;
        }
        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(circle(0xff0b1015, Color.TRANSPARENT, 0));
        image.setClipToOutline(true);
        image.setContentDescription("Profile avatar");
        AccountAvatarImages.bind(image, userId, avatarPath, accent);
        return image;
    }

    static int accent(Context context, String id) {
        for (AppearanceTheme.Accent accent : AppearanceTheme.Accent.values()) {
            if (accent.name().equalsIgnoreCase(id)) return accent.color;
        }
        return AppearanceTheme.accent(context);
    }

    static String accentLabel(String id) {
        for (AppearanceTheme.Accent accent : AppearanceTheme.Accent.values()) {
            if (accent.name().equalsIgnoreCase(id)) return accent.label;
        }
        return "Use Appearance";
    }

    static TextView action(Context context, String label, int accent, boolean primary) {
        TextView button = text(context, label, 14, AppearanceTheme.primaryText(context), true);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8));
        button.setMinimumHeight(dp(context, 48));
        styleAction(context, button, accent, primary);
        ZeroChillMotion.installPressFeedback(button);
        return button;
    }

    static void styleAction(Context context, TextView button, int accent, boolean primary) {
        button.setTextColor(primary ? highlight(accent) : AppearanceTheme.primaryText(context));
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                ColorUtils.blendARGB(0xff11151e, accent, primary ? .24f : .045f),
                ColorUtils.blendARGB(0xff0b0e14, accent, primary ? .095f : .015f)});
        fill.setCornerRadius(dp(context, 15));
        fill.setStroke(dp(context, 1), primary ? ColorUtils.setAlphaComponent(accent, 135) : AppearanceTheme.outline(context));
        button.setBackground(fill);
    }

    static GradientDrawable panel(Context context, int edge) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(0xff0b1015);
        drawable.setCornerRadius(dp(context, 16));
        drawable.setStroke(dp(context, 1), edge);
        return drawable;
    }

    static GradientDrawable settingSurface(Context context, int accent, boolean selected) {
        GradientDrawable card = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                ColorUtils.blendARGB(0xff141923, accent, selected ? .19f : .045f),
                ColorUtils.blendARGB(0xff0b0e14, accent, selected ? .09f : .018f)});
        card.setCornerRadius(dp(context, 16));
        card.setStroke(dp(context, 1), selected ? accent : ColorUtils.setAlphaComponent(accent,
                Math.round(14 + 26 * AppearanceTheme.glassEdge(context))));
        return card;
    }

    static ImageView settingIcon(Context context, ProfileGlyph.Kind kind, int accent) {
        ImageView glyph = new ImageView(context);
        glyph.setImageDrawable(new ProfileGlyph(kind, highlight(accent)));
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        glyph.setBackground(BrowseUi.rounded(context, ColorUtils.setAlphaComponent(accent, 30), 12));
        int pad = dp(context, 8);
        glyph.setPadding(pad, pad, pad, pad);
        return glyph;
    }

    static LinearLayout settingRow(Context context, ProfileGlyph.Kind kind, String title, String detail,
                                   int accent, boolean actionable) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(context, 11), dp(context, 9), dp(context, 11), dp(context, 9));
        row.setMinimumHeight(dp(context, 56));
        row.setBackground(settingSurface(context, accent, false));
        row.addView(settingIcon(context, kind, accent), new LinearLayout.LayoutParams(dp(context, 36), dp(context, 36)));
        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(context, 11), 0, dp(context, 6), 0);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1f));
        copy.addView(text(context, title, 15, AppearanceTheme.primaryText(context), true));
        if (!detail.isEmpty()) add(copy, text(context, detail, 13, AppearanceTheme.secondaryText(context), false), 3);
        if (actionable) {
            ImageView arrow = new ImageView(context);
            arrow.setImageResource(R.drawable.ic_more_chevron);
            arrow.setColorFilter(AppearanceTheme.secondaryText(context));
            arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(arrow, new LinearLayout.LayoutParams(dp(context, 18), dp(context, 18)));
            row.setFocusable(true);
            ZeroChillMotion.installPressFeedback(row);
        }
        return row;
    }

    private static GradientDrawable pill(Context context, int accent, float blend) {
        GradientDrawable drawable = panel(context, ColorUtils.blendARGB(0xff0b1015, accent, .54f));
        drawable.setColor(ColorUtils.blendARGB(0xff0b1015, accent, blend));
        drawable.setCornerRadius(dp(context, 12));
        return drawable;
    }

    private static GradientDrawable circle(int background, int edge, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(background);
        if (stroke > 0) drawable.setStroke(stroke, edge);
        return drawable;
    }

    static void creatorArtwork(ImageView view, ZeroChillSocialRepository.SharedCreator creator, boolean circle) {
        CreatorCoverArtwork.bind(view, CreatorCoverArtwork.sharedGroup(creator), null, circle,
                true, "shared-creator", () -> true, null);
    }

    static TextView text(Context context, String value, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }

    static void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(parent.getContext(), margin);
        parent.addView(child, params);
    }

    static void addFullWidth(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(parent.getContext(), margin);
        params.leftMargin = -parent.getPaddingLeft();
        params.rightMargin = -parent.getPaddingRight();
        parent.setClipToPadding(false);
        parent.addView(child, params);
    }

    static int highlight(int accent) { return ColorUtils.blendARGB(accent, Color.WHITE, .25f); }

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static int badgeColor(String badge) {
        switch (badge) {
            case "founder": return 0xffffcd5c;
            case "early_supporter": return 0xff66d8ff;
            case "og_member": return 0xffb69dff;
            case "bug_hunter": return 0xff72d6a8;
            default: return 0xfffc99b8;
        }
    }

    private static ProfileGlyph.Kind badgeIcon(String badge) {
        switch (badge) {
            case "founder": return ProfileGlyph.Kind.FOUNDER;
            case "early_supporter": return ProfileGlyph.Kind.EARLY;
            case "og_member": return ProfileGlyph.Kind.OG;
            case "bug_hunter": return ProfileGlyph.Kind.BUG;
            default: return ProfileGlyph.Kind.CONTRIBUTOR;
        }
    }

    private static String badgeLabel(String badge) {
        switch (badge) {
            case "founder": return "Founder";
            case "early_supporter": return "Early Supporter";
            case "og_member": return "OG Member";
            case "bug_hunter": return "Bug Hunter";
            case "contributor": return "Contributor";
            default: return "";
        }
    }

    private static String joinedLabel(String raw) {
        try {
            return "Joined " + OffsetDateTime.parse(raw).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault()));
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private static void appendCount(StringBuilder output, Integer count, String singular, String plural) {
        if (count == null) return;
        if (output.length() > 0) output.append("  ·  ");
        output.append(count).append(' ').append(count == 1 ? singular : plural);
    }

    static final class BannerArt extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path bolt = new android.graphics.Path();
        private Banner banner = Banner.DEFAULT;
        private boolean hero, fullWidth;
        private final android.graphics.Path clip = new android.graphics.Path();
        private final android.graphics.Path wave = new android.graphics.Path();
        private Shader sky, light, shade;
        void setHero(boolean enabled) { hero = enabled; }

        @Override protected void onMeasure(int width, int height) {
            // In a wrap_content hero the identity row supplies the height, including enlarged type.
            if (hero) setMeasuredDimension(MeasureSpec.getSize(width), resolveSize(0, height));
            else super.onMeasure(width, height);
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            prepare(w, h);
        }

        private void prepare(int w, int h) {
            if (w <= 0 || h <= 0) return;
            int radius = fullWidth ? 0 : dp(getContext(), hero ? 20 : 15);
            clip.rewind();
            clip.addRoundRect(0, 0, w, h, radius, radius, android.graphics.Path.Direction.CW);
            int base = 0xff0b1015;
            sky = new LinearGradient(0, h, w, 0, new int[]{base,
                    ColorUtils.blendARGB(base, accent, .17f),
                    ColorUtils.blendARGB(base, accent, .48f)}, null, Shader.TileMode.CLAMP);
            light = new android.graphics.RadialGradient(w * .68f, h * .17f, Math.max(w * .31f, h * .6f),
                    new int[]{ColorUtils.setAlphaComponent(highlight(accent), 175),
                            ColorUtils.setAlphaComponent(accent, 0)}, null, Shader.TileMode.CLAMP);
            shade = new LinearGradient(0, 0, 0, h, new int[]{0x00000000, 0x12000000, 0xb8000000,
                    fullWidth ? AppearanceTheme.background(getContext()) : 0xff0b0f16},
                    new float[]{0, .28f, .66f, 1f}, Shader.TileMode.CLAMP);
            wave.rewind();
            for (int i = 0; i < 16; i++) {
                float t = i / 15f;
                wave.moveTo(0, h * (.18f + .4f * t));
                wave.cubicTo(w * .32f, h * (-.45f + .42f * t), w * .48f, h * (.96f - .17f * t), w * .7f, h * (.27f + .06f * t));
                wave.cubicTo(w * .81f, h * (.22f - .31f * t), w * .87f, h * (.82f - .53f * t), w, h * (.64f - .34f * t));
            }
        }
        private int accent;

        BannerArt(Context context) {
            super(context);
            accent = AppearanceTheme.accent(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setStyle(Banner choice, int color) {
            banner = choice;
            if (accent != color) {
                accent = color;
                prepare(getWidth(), getHeight());
            }
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth(), height = getHeight();
            if (width == 0 || height == 0) return;
            int save = canvas.save();
            canvas.clipPath(clip);
            paint.setColor(Color.WHITE);
            if (banner == Banner.DEFAULT) {
                // Respect "No banner" on public profiles. The title still needs a solid readable surface.
                canvas.drawColor(fullWidth ? AppearanceTheme.background(getContext()) : 0xff10151d);
                canvas.restoreToCount(save);
                return;
            }
            paint.setShader(sky);
            canvas.drawPaint(paint);
            paint.setShader(light);
            canvas.drawPaint(paint);
            paint.setShader(null);
            paint.setStrokeWidth(dp(getContext(), 1));
            paint.setColor(ColorUtils.setAlphaComponent(highlight(accent), 74));
            if (banner == Banner.GRID) {
                float spacing = dp(getContext(), 19);
                for (float x = width % spacing; x < width; x += spacing) canvas.drawLine(x, 0, x, height, paint);
                for (float y = spacing; y < height; y += spacing) canvas.drawLine(0, y, width, y, paint);
            } else if (banner == Banner.LIGHTNING) {
                float center = width * .78f;
                bolt.reset();
                bolt.moveTo(center, -height * .12f);
                bolt.lineTo(center - height * .52f, height * .53f);
                bolt.lineTo(center - height * .14f, height * .53f);
                bolt.lineTo(center - height * .34f, height * 1.14f);
                bolt.lineTo(center + height * .32f, height * .36f);
                bolt.lineTo(center, height * .36f);
                bolt.lineTo(center + height * .2f, -height * .12f);
                bolt.close();
                canvas.drawPath(bolt, paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawPath(wave, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            if (hero) {
                paint.setColor(Color.WHITE);
                paint.setShader(shade);
                canvas.drawPaint(paint);
            }
            canvas.restoreToCount(save);
        }
    }
}
