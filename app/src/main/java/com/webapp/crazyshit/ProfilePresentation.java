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
        LIGHTNING("lightning", "Lightning");

        final String id, label;
        Banner(String id, String label) { this.id = id; this.label = label; }
        static Banner from(String id) {
            for (Banner banner : values()) if (banner.id.equals(id)) return banner;
            return DEFAULT;
        }
    }

    static final class Hero extends LinearLayout {
        private final BannerArt banner;
        private final FrameLayout halo;
        private final LinearLayout details;
        private final TextView name, handle, bio;
        private final String userId;
        private String avatarPath;

        Hero(Context context, String userId, String avatarPath, String displayName, String username, String bioText,
                ZeroChillSocialRepository.PublicProfile profile) {
            super(context);
            this.userId = userId;
            this.avatarPath = avatarPath;
            setOrientation(VERTICAL);
            setPadding(0, 0, 0, dp(context, 2));

            banner = new BannerArt(context);
            banner.setAlpha(.55f);
            addView(banner, new LayoutParams(-1, dp(context, 28)));

            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(context, 8), 0, 0);
            addView(row, new LayoutParams(-1, -2));

            LinearLayout identity = new LinearLayout(context);
            identity.setOrientation(VERTICAL);
            row.addView(identity, new LayoutParams(0, -2, 1f));
            name = text(context, "", 26, AppearanceTheme.primaryText(context), true);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            identity.addView(name);
            handle = text(context, "", 13, AppearanceTheme.secondaryText(context), false);
            identity.addView(handle);
            details = new LinearLayout(context);
            details.setOrientation(VERTICAL);
            identity.addView(details);

            halo = new FrameLayout(context);
            halo.setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3));
            LayoutParams avatarLayout = new LayoutParams(dp(context, 76), dp(context, 76));
            avatarLayout.setMarginStart(dp(context, 10));
            row.addView(halo, avatarLayout);

            bio = text(context, "", 13, AppearanceTheme.primaryText(context), false);
            bio.setLineSpacing(dp(context, 2), 1f);
            add(this, bio, 8);
            setIdentity(displayName, username, bioText);
            setStyle(profile);
        }

        void attachCounts(View counts) {
            LayoutParams params = new LayoutParams(-1, -2);
            params.topMargin = dp(getContext(), 4);
            addView(counts, indexOfChild(bio), params);
        }

        void setIdentity(String displayName, String username, String bioText) {
            name.setText(SocialUi.name(displayName, username));
            handle.setText("@" + SocialUi.cleanName(username));
            handle.setVisibility(username.trim().isEmpty() ? GONE : VISIBLE);
            bio.setText(bioText);
            bio.setVisibility(bioText.trim().isEmpty() ? GONE : VISIBLE);
        }

        void setAvatarPath(String path) { avatarPath = path; }

        void setStyle(ZeroChillSocialRepository.PublicProfile profile) {
            Context context = getContext();
            int accent = accent(context, profile == null ? "" : profile.accentPreset);
            Avatar avatar = Avatar.from(profile == null ? "" : profile.avatarPreset);
            Banner choice = Banner.from(profile == null ? "" : profile.bannerPreset);
            banner.setStyle(choice, accent);
            banner.setVisibility(choice == Banner.DEFAULT ? GONE : VISIBLE);
            halo.setBackground(circle(0xff0b1015, accent, dp(context, 2)));
            halo.removeAllViews();
            halo.addView(avatar(context, avatar, accent, userId, avatarPath), new FrameLayout.LayoutParams(-1, -1));
            details.removeAllViews();
            if (profile == null) return;

            String joined = joinedLabel(profile.createdAt);
            if (!joined.isEmpty()) add(details, text(context, joined, 12, AppearanceTheme.mutedText(context), false), 8);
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
                params.topMargin = dp(context, 7);
                details.addView(label, params);
            }
            StringBuilder counts = new StringBuilder();
            appendCount(counts, profile.commentCount, "comment", "comments");
            appendCount(counts, profile.reactionCount, "reaction", "reactions");
            appendCount(counts, profile.favoriteCreatorCount, "favorite creator", "favorite creators");
            if (counts.length() > 0) add(details, text(context, counts.toString(), 12,
                    AppearanceTheme.secondaryText(context), true), 9);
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
        button.setBackground(primary ? pill(context, accent, .14f) : panel(context, AppearanceTheme.outline(context)));
    }

    static GradientDrawable panel(Context context, int edge) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(0xff0b1015);
        drawable.setCornerRadius(dp(context, 16));
        drawable.setStroke(dp(context, 1), edge);
        return drawable;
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
        NativeContentItem metadata = creator.metadata;
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (metadata == null || metadata.imageUrl.isEmpty()) {
            view.setImageResource(R.drawable.ic_more_account);
            view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            view.setColorFilter(AppearanceTheme.mutedText(view.getContext()));
            return;
        }
        String referer = metadata.uploader.isEmpty() ? metadata.url : metadata.uploader;
        Object model = metadata.imageUrl.startsWith("https://")
                ? CreatorAvatarFallback.model(metadata.imageUrl, referer) : metadata.imageUrl;
        com.bumptech.glide.RequestBuilder<android.graphics.drawable.Drawable> request = Glide.with(view).load(model);
        (circle ? request.circleCrop() : request.centerCrop()).placeholder(R.drawable.ic_more_account)
                .error(R.drawable.ic_more_account).transition(ThumbnailFades.avatar()).into(view);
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
        private int accent;

        BannerArt(Context context) {
            super(context);
            accent = AppearanceTheme.accent(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setStyle(Banner choice, int color) {
            banner = choice;
            accent = color;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth(), height = getHeight();
            if (width == 0 || height == 0) return;
            int base = 0xff0b1015;
            paint.setShader(new LinearGradient(0, height, width, 0, new int[]{base,
                    ColorUtils.blendARGB(base, accent, .12f),
                    ColorUtils.blendARGB(base, accent, banner == Banner.DEFAULT ? .27f : .48f)}, null,
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, width, height, paint);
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
                int layers = banner == Banner.AURORA ? 5 : 3;
                for (int i = 0; i < layers; i++) {
                    float offset = i * height * .17f;
                    canvas.drawOval(width * .35f + offset, -height * 1.65f - offset,
                            width * 1.2f + offset, height * .95f, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }
}
