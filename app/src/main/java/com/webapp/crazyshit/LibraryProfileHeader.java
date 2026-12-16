package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import java.util.ArrayList;
import java.util.List;

/** Library identity and local account shortcuts. Never fetches profile or inbox data. */
final class LibraryProfileHeader extends LinearLayout {
    private final Activity activity;
    private final ImageView avatar;
    private final TextView name;
    private final TextView messages;
    private final TextView notifications;
    private final LinearLayout identityCard;
    private final FrameLayout avatarFrame;
    private final ImageView profileArrow;
    private final LibraryCoverArtwork cover;
    private final View coverChoice;
    private final TextView stats;
    private final LinearLayout identity;
    private boolean motion;
    private final List<View> actionTiles = new ArrayList<>();
    private final List<ImageView> actionIcons = new ArrayList<>();
    private final List<SharedPreferences> observed = new ArrayList<>();
    private final Runnable update = this::refresh;
    private final Runnable recolor = this::applyTheme;
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = this::onPreferenceChanged;

    private void onPreferenceChanged(SharedPreferences prefs, String key) {
        if (prefs == AppearanceTheme.prefs(activity)) {
            if (!AppearanceTheme.KEY_ACCENT.equals(key) && !LibraryCoverArtwork.PREF.equals(key)
                    && !AppearanceTheme.KEY_GLASS_EDGE.equals(key)
                    && !AppearanceTheme.KEY_GLASS_PRESET.equals(key)) return;
            removeCallbacks(recolor);
            post(recolor);
            return;
        }
        removeCallbacks(update);
        post(update);
    }
    private boolean active;
    private final java.util.concurrent.ExecutorService reader;
    private int readRevision;
    private java.util.concurrent.Future<?> pendingRead;
    private boolean closed;
    private String boundOwner = "", boundPath = "";

    LibraryProfileHeader(Activity activity) { this(activity, null); }

    LibraryProfileHeader(Activity activity, java.util.concurrent.ExecutorService reader) {
        super(activity);
        this.activity = activity;
        this.reader = reader;
        setOrientation(VERTICAL);
        setPadding(0, 0, 0, dp(12));

        FrameLayout hero = new FrameLayout(activity);
        cover = new LibraryCoverArtwork(activity);
        hero.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        identityCard = new LinearLayout(activity);
        identityCard.setOrientation(VERTICAL);
        identityCard.setGravity(Gravity.BOTTOM);
        boolean landscape = activity.getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        identityCard.setMinimumHeight(dp(landscape ? 106 : 140));
        identityCard.setPadding(dp(14), dp(46), dp(12), dp(15));
        identityCard.setClickable(true);
        identityCard.setFocusable(true);
        identityCard.setContentDescription("Your profile and account");
        identityCard.setOnClickListener(v -> activity.startActivity(new Intent(activity, ZeroChillAccountActivity.class)));
        ZeroChillMotion.installPressFeedback(identityCard);
        hero.addView(identityCard, new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM));
        identity = new LinearLayout(activity);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identityCard.addView(identity, new LayoutParams(-1, -2));
        ImageView edit = new ImageView(activity);
        edit.setImageResource(R.drawable.ic_library_cover);
        edit.setColorFilter(Color.WHITE);
        edit.setFocusable(true);
        edit.setTag("library-edit-cover");
        edit.setOnClickListener(this::chooseCover);
        ZeroChillMotion.installPressFeedback(edit);
        GradientDrawable button = new GradientDrawable();
        button.setShape(GradientDrawable.OVAL);
        button.setColor(0xa0080a10);
        button.setStroke(dp(1), 0x35ffffff);
        edit.setBackground(new android.graphics.drawable.InsetDrawable(button, dp(8)));
        edit.setPadding(dp(14), dp(14), dp(14), dp(14));
        hero.addView(edit, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END | Gravity.TOP));
        coverChoice = edit;
        addView(hero, new LayoutParams(-1, -2));

        avatarFrame = new FrameLayout(activity);
        avatar = new ImageView(activity);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(BrowseUi.rounded(activity, AppearanceTheme.raised(activity), 30));
        avatar.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        avatar.setClipToOutline(true);
        avatarFrame.addView(avatar, new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER));
        identity.addView(avatarFrame, new LayoutParams(dp(60), dp(60)));
        avatar.setImageResource(R.drawable.ic_more_account);
        avatar.setColorFilter(AppearanceTheme.accent(activity));
        avatar.setPadding(dp(9), dp(9), dp(9), dp(9));

        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(VERTICAL);
        copy.setPadding(dp(12), 0, dp(6), 0);
        name = label("Your Library", 23, AppearanceTheme.primaryText(activity));
        ZeroChillTypography.apply(name, ZeroChillTypography.Role.TITLE);
        name.setTextSize(22);
        name.setMaxLines(2);
        name.setIncludeFontPadding(false);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        copy.addView(name, new LayoutParams(-1, -2));
        stats = label("", 12, AppearanceTheme.secondaryText(activity));
        stats.setTag("library-profile-stats");
        stats.setVisibility(GONE);
        stats.setIncludeFontPadding(false);
        LayoutParams statsParams = new LayoutParams(-1, -2);
        statsParams.topMargin = dp(4);
        copy.addView(stats, statsParams);
        identity.addView(copy, new LayoutParams(0, -2, 1));
        profileArrow = new ImageView(activity);
        profileArrow.setImageResource(R.drawable.ic_more_chevron);
        profileArrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        identity.addView(profileArrow, new LayoutParams(dp(20), dp(20)));

        // Independent, lightweight shortcuts; no backdrop capture during Library scrolling.
        LinearLayout actions = new LinearLayout(activity);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, dp(8), 0, 0);
        messages = action(actions, "Messages", R.drawable.ic_action_message, ZeroChillInboxActivity.class);
        notifications = action(actions, "Notifications", R.drawable.ic_more_update, UpdateInboxActivity.class);
        ((View) messages.getParent()).setContentDescription("Messages. Open your inbox");
        ((View) notifications.getParent()).setContentDescription("Notifications. Open notifications");
        action(actions, "Settings", R.drawable.ic_more_settings, SettingsActivity.class);
        addView(actions, new LayoutParams(-1, -2));
        applyTheme();
        if (reader == null) { observe(); refresh(); }
    }

    private void observe() {
        if (!observed.isEmpty()) return;
        observed.add(AppearanceTheme.prefs(activity));
        observed.add(AccountProfileCache.preferences(activity));
        observed.add(ZeroChillSessionStore.preferences(activity));
        observed.add(activity.getSharedPreferences(ZeroChillMessageBadgeStore.PREFS, 0));
        observed.add(activity.getSharedPreferences("zerochill_update_inbox_v1", 0));
    }

    private TextView action(LinearLayout row, String title, int drawable, Class<?> destination) {
        LinearLayout tile = new LinearLayout(activity);
        tile.setOrientation(VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(4), dp(6), dp(4), dp(6));
        tile.setMinimumHeight(dp(56));
        tile.setClickable(true);
        tile.setFocusable(true);
        tile.setContentDescription(title);
        tile.setOnClickListener(v -> activity.startActivity(new Intent(activity, destination)));
        ZeroChillMotion.installPressFeedback(tile);
        ImageView icon = new ImageView(activity);
        icon.setImageResource(drawable);
        icon.setColorFilter(AppearanceTheme.accent(activity));
        tile.addView(icon, new LayoutParams(dp(20), dp(20)));
        TextView caption = label(title, 11, AppearanceTheme.secondaryText(activity));
        caption.setGravity(Gravity.CENTER);
        caption.setMaxLines(2);
        LayoutParams captionParams = new LayoutParams(-1, -2);
        captionParams.topMargin = dp(4);
        tile.addView(caption, captionParams);
        LayoutParams tileParams = new LayoutParams(0, -1, 1);
        if (row.getChildCount() > 0) tileParams.setMarginStart(dp(8));
        row.addView(tile, tileParams);
        actionTiles.add(tile);
        actionIcons.add(icon);
        return caption;
    }

    private void applyTheme() {
        int accent = AppearanceTheme.accent(activity);
        motion = ZeroChillMotion.animationsEnabled(activity);
        cover.refresh();
        coverChoice.setContentDescription("Change Library cover, " + cover.style().label);
        GradientDrawable ring = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{tinted(accent, Color.WHITE, .76f), accent, tinted(accent, Color.BLACK, .62f)});
        ring.setShape(GradientDrawable.OVAL);
        avatarFrame.setBackground(ring);
        avatar.setBackground(BrowseUi.rounded(activity, AppearanceTheme.raised(activity), 30));
        if (boundPath.isEmpty()) avatar.setColorFilter(accent);
        name.setTextColor(AppearanceTheme.primaryText(activity));
        stats.setTextColor(tinted(AppearanceTheme.secondaryText(activity), Color.WHITE, .28f));
        profileArrow.setColorFilter(Color.WHITE);
        float edge = AppearanceTheme.glassEdge(activity);
        for (View tile : actionTiles) {
            GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] {
                            tinted(Color.rgb(20, 22, 31), accent, .08f),
                            Color.rgb(12, 17, 23)
                    });
            surface.setCornerRadius(dp(15));
            surface.setStroke(dp(1), translucent(accent, Math.round(22 + edge * 44)));
            tile.setBackground(surface);
        }
        for (ImageView icon : actionIcons) icon.setColorFilter(accent);
        messages.setTextColor(AppearanceTheme.secondaryText(activity));
        notifications.setTextColor(AppearanceTheme.secondaryText(activity));
        if (!motion) setScrollOffset(0);
    }

    private void chooseCover(View anchor) {
        ZeroChillMenu chooser = new ZeroChillMenu(activity, anchor);
        for (LibraryCoverArtwork.Style style : LibraryCoverArtwork.Style.values()) {
            chooser.getMenu().add(0, style.ordinal() + 1, 0,
                    (style == cover.style() ? "✓  " : "") + style.label);
        }
        chooser.setOnMenuItemClickListener(item -> {
            if (closed) return false;
            int style = item.getItemId() - 1;
            AppearanceTheme.prefs(activity).edit().putInt(LibraryCoverArtwork.PREF, style).apply();
            applyTheme();
            ZeroChillDiagnostics.trace(ZeroChillDiagnostics.Area.LIBRARY,
                    ZeroChillDiagnostics.Event.MODE_CHANGED, SmartCacheDiagnostics.Provider.UNKNOWN, style);
            return true;
        });
        chooser.show();
    }

    void setStats(int collections, int favorites, int creators) {
        List<String> metrics = new ArrayList<>(3);
        if (collections > 0) metrics.add(quantity(collections, "collection"));
        if (favorites > 0) metrics.add(quantity(favorites, "favorite"));
        if (creators > 0) metrics.add(quantity(creators, "creator"));
        if (metrics.isEmpty()) {
            clearStats();
            return;
        }
        String summary = android.text.TextUtils.join("  ·  ", metrics);
        if (!summary.contentEquals(stats.getText())) stats.setText(summary);
        stats.setVisibility(VISIBLE);
        describeProfile();
    }

    private String quantity(int count, String singular) {
        return count + " " + singular + (count == 1 ? "" : "s");
    }

    private void describeProfile() {
        identityCard.setContentDescription("Your profile and account. " + name.getText()
                + (stats.getVisibility() == VISIBLE ? ". " + stats.getText() : ""));
    }

    void clearStats() {
        stats.setText("");
        stats.setVisibility(GONE);
        describeProfile();
    }

    void setScrollOffset(int scrollY) {
        if (!motion && scrollY != 0) return;
        float collapse = Math.min(1f, Math.max(0, scrollY) / (float) Math.max(dp(56), cover.getHeight() * .66f));
        cover.setAlpha(1f - collapse * .64f);
        identity.setPivotX(0);
        identity.setPivotY(identity.getHeight());
        identity.setScaleX(1f - collapse * .09f);
        identity.setScaleY(1f - collapse * .09f);
    }

    private static int tinted(int base, int accent, float amount) {
        return Color.rgb(
                Math.round(Color.red(base) * (1 - amount) + Color.red(accent) * amount),
                Math.round(Color.green(base) * (1 - amount) + Color.green(accent) * amount),
                Math.round(Color.blue(base) * (1 - amount) + Color.blue(accent) * amount));
    }

    private static int translucent(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    void refresh() {
        if (closed || (reader != null && !active)) return;
        applyTheme();
        if (reader == null) { apply(new Identity(activity)); return; }
        String owner = ZeroChillSessionStore.currentUserId(activity);
        if (!owner.equals(boundOwner)) {
            name.setText("Your Library");
            clearStats();
            badge(messages, "Messages", 0);
            badge(notifications, "Notifications", 0);
            boundOwner = owner; boundPath = "";
            Glide.with(avatar).clear(avatar);
            AccountAvatarImages.track(avatar, owner);
            avatar.setImageResource(R.drawable.ic_more_account);
            avatar.setColorFilter(AppearanceTheme.accent(activity));
            avatar.setPadding(dp(9), dp(9), dp(9), dp(9));
        }
        final int token = ++readRevision;
        if (pendingRead != null) pendingRead.cancel(false);
        pendingRead = reader.submit(() -> {
            Identity identity = new Identity(activity);
            post(() -> {
                if (!closed && active && token == readRevision
                        && identity.owner.equals(ZeroChillSessionStore.currentUserId(activity))) apply(identity);
            });
        });
    }

    private static final class Identity {
        final String owner, display, path;
        final int messages, notifications;
        Identity(Activity activity) {
            owner = ZeroChillSessionStore.currentUserId(activity);
            SharedPreferences cache = AccountProfileCache.preferences(activity);
            boolean known = !owner.isEmpty() && owner.equals(cache.getString("owner", ""));
            display = known ? cache.getString("name", "") : "";
            path = known ? cache.getString("avatar", "") : "";
            messages = ZeroChillMessageBadgeStore.unreadCount(activity);
            notifications = UpdateInboxStore.unreadCount(activity);
        }
    }

    private void apply(Identity identity) {
        String owner = identity.owner, path = identity.path, display = identity.display;
        if (!owner.equals(boundOwner)) clearStats();
        name.setText(display == null || display.trim().isEmpty()
                ? owner.isEmpty() ? "Your Library" : "Your ZEROCHILL" : display);
        if (!owner.equals(boundOwner) || !path.equals(boundPath) || avatar.getDrawable() == null) {
            boundOwner = owner;
            boundPath = path;
            Glide.with(avatar).clear(avatar);
            AccountAvatarImages.track(avatar, owner);
            avatar.setImageResource(R.drawable.ic_more_account);
            avatar.setColorFilter(AppearanceTheme.accent(activity));
            avatar.setPadding(dp(9), dp(9), dp(9), dp(9));
            if (!owner.isEmpty() && !path.isEmpty()) {
                avatar.clearColorFilter();
                avatar.setPadding(0, 0, 0, 0);
                AccountAvatarImages.bind(avatar, owner, path);
            }
        }
        describeProfile();
        badge(messages, "Messages", identity.messages);
        badge(notifications, "Notifications", identity.notifications);
    }

    private void badge(TextView view, String title, int count) {
        view.setText(title + (count > 0 ? " (" + (count > 99 ? "99+" : count) + ")" : ""));
        ((View) view.getParent()).setContentDescription(title + ". "
                + (count > 0 ? count + " unread" : "No unread " + title.toLowerCase(java.util.Locale.US)));
    }

    void setActive(boolean value) {
        if (active == value) return;
        active = value;
        readRevision++;
        if (value) observe();
        for (SharedPreferences prefs : observed) {
            if (value) prefs.registerOnSharedPreferenceChangeListener(changed);
            else prefs.unregisterOnSharedPreferenceChangeListener(changed);
        }
        if (value) refresh();
        else {
            removeCallbacks(update);
            if (pendingRead != null) pendingRead.cancel(false);
        }
    }

    void close() {
        setActive(false);
        closed = true;
        readRevision++;
        AccountAvatarImages.track(avatar, "");
        Glide.with(avatar).clear(avatar);
    }

    private TextView label(String value, float size, int color) {
        TextView view = new TextView(activity);
        view.setText(value); view.setTextSize(size); view.setTextColor(color);
        return view;
    }
    private int dp(int value) { return BrowseUi.dp(activity, value); }
}
