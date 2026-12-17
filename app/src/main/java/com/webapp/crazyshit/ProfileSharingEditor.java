package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Owner-only controls for profile appearance, disclosure and account sync. */
final class ProfileSharingEditor extends LinearLayout {
    private static final ExecutorService LOCAL_READS = Executors.newSingleThreadExecutor();

    private enum Section {
        CREATORS("creators", "Favorite Creators", "Favorite creators shown in your Creators tab", ProfileGlyph.Kind.CREATORS),
        LIKED("liked", "Liked videos", "Videos you've liked that appear on your profile", ProfileGlyph.Kind.LIKED),
        SAVED("saved", "Watch Later", "Synced Watch Later bookmarks shown on your profile", ProfileGlyph.Kind.SAVED),
        COLLECTIONS("collections", "Collections", "Published Library collections shown on your profile", ProfileGlyph.Kind.COLLECTIONS),
        RELATIONSHIPS("relationships", "Followers & Following", "Follower, following and friend lists and counts", ProfileGlyph.Kind.RELATIONSHIPS);

        final String key, title, description;
        final ProfileGlyph.Kind icon;

        Section(String key, String title, String description, ProfileGlyph.Kind icon) {
            this.key = key;
            this.title = title;
            this.description = description;
            this.icon = icon;
        }
    }

    private enum Audience {
        EVERYONE("everyone", "Everyone", "Signed-in ZEROCHILL members", ProfileGlyph.Kind.PUBLIC),
        FRIENDS("friends", "Friends only", "People who follow you and whom you follow", ProfileGlyph.Kind.CREATORS),
        PRIVATE("private", "Only me", "Only you can see this on your profile", ProfileGlyph.Kind.LOCK);

        final String key, title, description;
        final ProfileGlyph.Kind icon;

        Audience(String key, String title, String description, ProfileGlyph.Kind icon) {
            this.key = key;
            this.title = title;
            this.description = description;
            this.icon = icon;
        }

        static Audience from(String key) {
            for (Audience audience : values()) if (audience.key.equals(key)) return audience;
            return PRIVATE;
        }
    }

    private final Activity host;
    private final String owner;
    private final BooleanSupplier current;
    private final Consumer<ZeroChillSocialRepository.PublicProfile> onProfile;
    private final Runnable upload;
    private Runnable bannerPicker;
    private final ArrayDeque<ProfileEditorPage> pages = new ArrayDeque<>();
    private ZeroChillSocialRepository.PublicProfile profile;
    private JSONObject visibility;
    private boolean legacyCreatorsShared, bookmarkSync;
    private Boolean requireFollowApproval;
    private Runnable onPrivacyChanged, refreshPrivacyPage;
    private Dialog dialog;
    private FrameLayout menu;
    private boolean working, editing;
    private ProfileFeaturedPicker featuredPicker;
    private Bundle featuredDraft;

    ProfileSharingEditor(Activity host, String owner, BooleanSupplier current,
            Consumer<ZeroChillSocialRepository.PublicProfile> onProfile, Runnable upload) {
        super(host);
        this.host = host;
        this.owner = owner;
        this.current = current;
        this.onProfile = onProfile;
        this.upload = upload;
        setOrientation(VERTICAL);
    }

    void setBannerPicker(Runnable picker) { bannerPicker = picker; }

    void setEditing(boolean value) {
        editing = value;
        if (value) {
            restoreFeatured();
        } else {
            featuredDraft = null;
            close();
        }
    }

    Bundle saveDraft() {
        Bundle draft = featuredPicker == null ? featuredDraft : featuredPicker.draft();
        if (draft != null) draft.putString("owner", owner);
        return draft;
    }

    void restoreDraft(Bundle draft) {
        if (draft != null && owner.equals(draft.getString("owner"))) featuredDraft = draft;
    }

    private void restoreFeatured() {
        // A draft from an older installation must not reopen the retired picker.
        featuredDraft = null;
    }

    void setMemberState(MemberProfileRepository.State state, Runnable onChanged) {
        visibility = state == null ? null : state.visibility;
        legacyCreatorsShared = state != null && state.legacyCreatorsShared;
        bookmarkSync = state != null && state.bookmarkSync;
        requireFollowApproval = state == null ? null : state.requireFollowApproval;
        onPrivacyChanged = onChanged;
        if (profile != null) render();
        if (refreshPrivacyPage != null && visibility != null) refreshPrivacyPage.run();
    }

    void close() {
        if (dialog != null) dialog.dismiss();
        clearMenu();
    }

    private void clearMenu() {
        dialog = null;
        menu = null;
        pages.clear();
        refreshPrivacyPage = null;
        featuredPicker = null;
    }

    void load(boolean useProfilePhoto) {
        if (!current.getAsBoolean()) return;
        working = true;
        if (profile == null && getChildCount() == 0) {
            showPhotoFallback("Loading appearance and sharing settings…");
        }
        ZeroChillSocialRepository.loadProfile(host, owner, (value, error) -> host.runOnUiThread(() -> {
            if (!current.getAsBoolean()) return;
            working = false;
            if (value == null || error != null) {
                if (profile == null) {
                    removeAllViews();
                    showPhotoFallback("Couldn't load appearance and sharing settings.");
                    addMenu("Retry profile settings", "Load appearance and sharing", ProfileGlyph.Kind.CREATORS,
                            () -> load(useProfilePhoto));
                } else {
                    showError(error, useProfilePhoto ? "Photo uploaded. Select Profile photo to use it."
                            : "Couldn't refresh profile settings.");
                }
                return;
            }
            profile = value;
            onProfile.accept(value);
            render();
            if (useProfilePhoto && !value.avatarPreset.isEmpty()) {
                saveStyle(Collections.singletonMap("avatar_preset", ""), "Photo uploaded. Select Profile photo to use it.", false);
            } else restoreFeatured();
        }));
    }

    private void render() {
        removeAllViews();
        if (!profile.socialUpdateAvailable) {
            showPhotoFallback("Profile appearance and sharing are unavailable.");
            return;
        }
        heading("Appearance");
        addMenu("Avatar", ProfilePresentation.Avatar.from(profile.avatarPreset).label, ProfileGlyph.Kind.IDENTITY,
                this::showAvatarChoices);
        addMenu("Banner", bannerLabel(banner()), ProfileGlyph.Kind.BANNER,
                this::showBannerChoices);
        addMenu("Accent", ProfilePresentation.accentLabel(profile.accentPreset), ProfileGlyph.Kind.PALETTE,
                this::showAccentChoices);

        heading("Sharing and privacy");
        int count = profile.sharedCollections.size();
        addMenu("Shared collections", count == 0 ? "Preview and share Library collections" : count + " published",
                ProfileGlyph.Kind.COLLECTIONS, this::loadCollectionChoices);
        if (visibility != null) {
            addMenu("Profile privacy", "Manage followers and choose audiences for your profile", ProfileGlyph.Kind.LOCK,
                    this::showPrivacy);
            addMenu("Bookmark sync", bookmarkSync ? "On · Watch Later syncs to your account" : "Off",
                    ProfileGlyph.Kind.SAVED, this::showBookmarkSync);
        }
        if (visibility == null && !legacyActivityToDisable(profile.commentCount != null,
                profile.reactionCount != null, profile.favoriteCreatorCount != null,
                profile.shareMutualCreators).isEmpty()) {
            // A legacy server or temporarily unavailable privacy state must not
            // strand an existing disclosure choice without a way to revoke it.
            addMenu("Previously shared activity", "Turn off old profile activity sharing",
                    ProfileGlyph.Kind.LOCK, this::showLegacyActivity);
        }
    }

    private void showPhotoFallback(String message) {
        addView(secondary(message));
        TextView photo = ProfilePresentation.action(host, "Upload profile photo", accent(), false);
        photo.setOnClickListener(v -> { if (canOpen()) upload.run(); });
        ProfilePresentation.add(this, photo, 8);
    }

    private void heading(String title) {
        TextView label = ProfilePresentation.text(host, title, 18, AppearanceTheme.primaryText(host), true);
        label.setLetterSpacing(-.012f);
        ViewCompat.setAccessibilityHeading(label, true);
        ProfilePresentation.add(this, label, getChildCount() == 0 ? 0 : 19);
    }

    private void addMenu(String title, String summary, ProfileGlyph.Kind icon, Runnable open) {
        View row = row(title, summary, icon, "›", false, () -> {
            if (canOpen() && !working) open.run();
        });
        ProfilePresentation.add(this, row, 7);
    }

    private LinearLayout row(String title, String detail, ProfileGlyph.Kind icon, String end,
                             boolean selected, Runnable tap) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(60));
        row.setPadding(dp(12), dp(9), dp(12), dp(9));
        row.setBackground(ProfilePresentation.settingSurface(host, accent(), selected));
        row.addView(ProfilePresentation.settingIcon(host, icon, accent()), new LayoutParams(dp(36), dp(36)));
        LinearLayout copy = new LinearLayout(host);
        copy.setOrientation(VERTICAL);
        LayoutParams labels = new LayoutParams(0, -2, 1f);
        labels.setMarginStart(dp(12));
        labels.setMarginEnd(dp(8));
        row.addView(copy, labels);
        copy.addView(ProfilePresentation.text(host, title, 15, AppearanceTheme.primaryText(host), true));
        copy.addView(secondary(detail));
        TextView marker = ProfilePresentation.text(host, end, 21, ProfilePresentation.highlight(accent()), true);
        marker.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(marker);
        row.setSelected(selected);
        row.setFocusable(true);
        row.setContentDescription(title + ", " + detail + (selected ? ", selected" : ""));
        row.setOnClickListener(v -> tap.run());
        ZeroChillMotion.installPressFeedback(row);
        return row;
    }

    private void showAvatarChoices() {
        ProfileEditorPage page = page("Avatar");
        ProfileEditorPage.Preview live = preview(page);
        ProfilePresentation.Avatar[] choice = {ProfilePresentation.Avatar.from(profile.avatarPreset)};
        updatePreview(live, choice[0], banner(), accent());

        LinearLayout line = null;
        List<LinearLayout> tiles = new ArrayList<>();
        ProfilePresentation.Avatar[] presets = ProfilePresentation.Avatar.values();
        for (int i = 0; i < presets.length; i++) {
            if (i % 2 == 0) {
                line = new LinearLayout(host);
                ProfilePresentation.add(page.body, line, 8);
            }
            ProfilePresentation.Avatar preset = presets[i];
            LinearLayout tile = visualChoice(preset.label,
                    ProfilePresentation.avatar(host, preset, accent(), owner, profile.avatarPath), 88, 88);
            LayoutParams params = new LayoutParams(0, -2, 1f);
            if (i % 2 == 1) params.setMarginStart(dp(8));
            line.addView(tile, params);
            tiles.add(tile);
            tile.setOnClickListener(v -> {
                choice[0] = preset;
                selectVisual(tiles, presets, preset);
                updatePreview(live, preset, banner(), accent());
            });
        }
        selectVisual(tiles, presets, choice[0]);
        TextView uploadPhoto = ProfilePresentation.action(host, "Upload profile photo", accent(), false);
        ProfilePresentation.add(page.body, uploadPhoto, 12);
        uploadPhoto.setOnClickListener(v -> {
            if (!canOpen() || working) return;
            close();
            upload.run();
        });
        page.action("Apply avatar", accent(), true, () -> applyStyle("avatar_preset", choice[0].id, profile.avatarPreset));
        push(page);
    }

    private void showBannerChoices() {
        ProfileEditorPage page = page("Banner");
        ProfileEditorPage.Preview live = preview(page);
        ProfilePresentation.Banner[] choice = {banner()};
        updatePreview(live, avatar(), choice[0], accent());
        page.describe("Your banner appears on your public profile and in your Library.");
        if (bannerPicker != null) {
            TextView uploadBanner = ProfilePresentation.action(host, "Upload banner photo", accent(), false);
            ProfilePresentation.add(page.body, uploadBanner, 10);
            uploadBanner.setOnClickListener(v -> {
                if (working || !canOpen()) return;
                close();
                bannerPicker.run();
            });
        }
        TextView apply = page.action("Apply banner", accent(), true, () -> {
            if (working || !canOpen()) return;
            if (choice[0] == ProfilePresentation.Banner.PHOTO) return;
            close();
            if (choice[0] == banner() || !beginWork()) return;
            LibraryBanner.publishPreset(host, owner, choice[0].id,
                    result("Couldn't update the profile banner.", () -> {}, false));
        });
        if (choice[0] == ProfilePresentation.Banner.PHOTO) {
            apply.setEnabled(false);
            apply.setAlpha(.52f);
        }
        List<LinearLayout> tiles = new ArrayList<>();
        java.util.EnumSet<ProfilePresentation.Banner> artwork = java.util.EnumSet.allOf(ProfilePresentation.Banner.class);
        artwork.remove(ProfilePresentation.Banner.PHOTO);
        ProfilePresentation.Banner[] presets = artwork.toArray(new ProfilePresentation.Banner[0]);
        LinearLayout line = null;
        for (ProfilePresentation.Banner preset : presets) {
            ProfilePresentation.BannerSurface art = new ProfilePresentation.BannerSurface(host, false, false);
            art.bind(preset, accent(), owner, "");
            boolean plain = preset == ProfilePresentation.Banner.DEFAULT;
            LinearLayout tile = visualChoice(bannerLabel(preset), art, -1, plain ? 0 : 65);
            tiles.add(tile);
            if (plain) {
                tile.getChildAt(0).setVisibility(GONE);
                tile.setMinimumHeight(dp(48));
                tile.setGravity(Gravity.CENTER);
                ProfilePresentation.add(page.body, tile, 10);
            } else {
                if (line == null || line.getChildCount() == 2) {
                    line = new LinearLayout(host);
                    ProfilePresentation.add(page.body, line, 8);
                }
                LayoutParams params = new LayoutParams(0, -1, 1f);
                if (line.getChildCount() > 0) params.setMarginStart(dp(8));
                line.addView(tile, params);
            }
            tile.setOnClickListener(v -> {
                choice[0] = preset;
                apply.setEnabled(true);
                apply.setAlpha(1f);
                selectVisual(tiles, presets, preset);
                updatePreview(live, avatar(), preset, accent());
            });
        }
        selectVisual(tiles, presets, choice[0]);
        push(page);
    }

    private void showAccentChoices() {
        ProfileEditorPage page = page("Accent");
        ProfileEditorPage.Preview live = preview(page);
        String[] choice = {profile.accentPreset};
        updatePreview(live, avatar(), banner(), accent());
        Map<String, TextView> swatches = new LinkedHashMap<>();
        TextView apply = page.action("Apply accent", accent(), true,
                () -> applyStyle("accent_preset", choice[0], profile.accentPreset));
        LinearLayout line = null;
        AppearanceTheme.Accent[] accents = AppearanceTheme.Accent.values();
        for (int index = 0; index <= accents.length; index++) {
            if (index % 2 == 0) {
                line = new LinearLayout(host);
                ProfilePresentation.add(page.body, line, 8);
            }
            AppearanceTheme.Accent option = index == 0 ? null : accents[index - 1];
            String id = option == null ? "" : option.name().toLowerCase(Locale.ROOT);
            String label = option == null ? "Use Appearance" : option.label;
            int color = option == null ? AppearanceTheme.accent(host) : option.color;
            TextView swatch = ProfilePresentation.action(host, label, color, false);
            GradientDrawable dot = new GradientDrawable();
            dot.setColor(color);
            dot.setShape(GradientDrawable.OVAL);
            dot.setBounds(0, 0, dp(21), dp(21));
            swatch.setCompoundDrawablesRelative(dot, null, null, null);
            swatch.setCompoundDrawablePadding(dp(6));
            swatch.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            LayoutParams params = new LayoutParams(0, -1, 1f);
            if (index % 2 == 1) params.setMarginStart(dp(8));
            line.addView(swatch, params);
            swatches.put(id, swatch);
            swatch.setOnClickListener(v -> {
                choice[0] = id;
                styleSwatches(swatches, id, color);
                updatePreview(live, avatar(), banner(), color);
                ProfilePresentation.styleAction(host, apply, color, true);
            });
        }
        if (line.getChildCount() == 1) line.addView(new View(host), new LayoutParams(0, 1, 1f));
        styleSwatches(swatches, choice[0], accent());
        push(page);
    }

    private void styleSwatches(Map<String, TextView> swatches, String selected, int color) {
        for (Map.Entry<String, TextView> entry : swatches.entrySet()) {
            TextView swatch = entry.getValue();
            boolean checked = entry.getKey().equalsIgnoreCase(selected);
            ProfilePresentation.styleAction(host, swatch, color, checked);
            swatch.setSelected(checked);
            swatch.setContentDescription(swatch.getText() + (checked ? ", selected" : ""));
        }
    }

    private LinearLayout visualChoice(String label, View art, int width, int height) {
        LinearLayout tile = new LinearLayout(host);
        tile.setOrientation(VERTICAL);
        tile.setPadding(dp(5), dp(5), dp(5), dp(6));
        tile.setFocusable(true);
        tile.addView(ProfileEditorPage.artwork(host, art, width, height), new LayoutParams(-1, -2));
        TextView caption = ProfilePresentation.text(host, label, 14, AppearanceTheme.primaryText(host), true);
        caption.setGravity(Gravity.CENTER);
        ProfilePresentation.add(tile, caption, 4);
        ZeroChillMotion.installPressFeedback(tile);
        return tile;
    }

    private <T extends Enum<T>> void selectVisual(List<LinearLayout> tiles, T[] options, T selected) {
        for (int i = 0; i < options.length; i++) {
            LinearLayout tile = tiles.get(i);
            boolean checked = options[i] == selected;
            TextView caption = (TextView) tile.getChildAt(1);
            tile.setSelected(checked);
            tile.setBackground(ProfilePresentation.settingSurface(host, accent(), checked));
            caption.setTextColor(checked ? ProfilePresentation.highlight(accent()) : AppearanceTheme.primaryText(host));
            tile.setContentDescription(caption.getText() + (checked ? ", selected" : ""));
        }
    }

    private ProfileEditorPage.Preview preview(ProfileEditorPage page) {
        page.describe("Profile preview");
        ProfileEditorPage.Preview preview = new ProfileEditorPage.Preview(host,
                SocialUi.name(profile.displayName, profile.username), profile.username);
        ProfilePresentation.add(page.body, preview, 7);
        return preview;
    }

    private void updatePreview(ProfileEditorPage.Preview view, ProfilePresentation.Avatar avatar,
                               ProfilePresentation.Banner banner, int accent) {
        view.style(avatar, banner, accent, owner, profile.avatarPath, profile.bannerPreset);
    }

    private void applyStyle(String field, String choice, String currentValue) {
        if (working || !canOpen()) return;
        close();
        if (!choice.equalsIgnoreCase(currentValue)) {
            saveStyle(Collections.singletonMap(field, choice), "Couldn't update the profile " + field.replace("_preset", "") + ".", false);
        }
    }

    static Map<String, Object> legacyActivityToDisable(boolean comments, boolean reactions,
            boolean creators, boolean mutual) {
        Map<String, Object> changes = new LinkedHashMap<>();
        if (comments) changes.put("show_comments", false);
        if (reactions) changes.put("show_reactions", false);
        if (creators) changes.put("show_favorite_creators", false);
        if (mutual) changes.put("share_mutual_creators", false);
        return changes;
    }

    private void showLegacyActivity() {
        Map<String, Object> changes = legacyActivityToDisable(profile.commentCount != null,
                profile.reactionCount != null, profile.favoriteCreatorCount != null,
                profile.shareMutualCreators);
        ProfileEditorPage page = page("Previously shared activity");
        page.describe("Older ZEROCHILL versions may still show activity counts or mutual favorite creators you previously shared. Turn off those disclosures without changing your new profile audiences.");
        page.action("Stop sharing old activity", accent(), true, () -> {
            close();
            saveStyle(changes, "Couldn't turn off old activity sharing.", true);
        });
        push(page);
    }

    private void showPrivacy() {
        ProfileEditorPage page = page("Profile privacy");
        refreshPrivacyPage = () -> {
            page.body.removeAllViews();
            if (requireFollowApproval != null) {
                ProfilePresentation.add(page.body, row("Require follow approval", requireFollowApproval
                                ? "On · New followers need your approval" : "Off · Members can follow you directly",
                        ProfileGlyph.Kind.LOCK, "›", false, () -> {
                            if (!working && canOpen()) showFollowApproval();
                        }), 8);
            }
            for (Section section : Section.values()) {
                String audience = section == Section.CREATORS && legacyCreatorsShared
                        ? "Previously shared highlights" : audience(section).title;
                ProfilePresentation.add(page.body, row(section.title, audience + " · " + section.description,
                        section.icon, "›", false, () -> {
                            if (!working && canOpen() && visibility != null) showAudience(section);
                        }), 8);
            }
            if (!legacyActivityToDisable(profile.commentCount != null, profile.reactionCount != null,
                    profile.favoriteCreatorCount != null, profile.shareMutualCreators).isEmpty()) {
                ProfilePresentation.add(page.body, row("Previously shared activity",
                        "Turn off old profile activity sharing", ProfileGlyph.Kind.LOCK,
                        "›", false, () -> { if (!working && canOpen()) showLegacyActivity(); }), 8);
            }
        };
        refreshPrivacyPage.run();
        push(page);
    }

    private void showFollowApproval() {
        if (requireFollowApproval == null) return;
        boolean enabled = requireFollowApproval;
        ProfileEditorPage page = page("Require follow approval");
        page.describe("Review new follow requests before members can follow you. Existing followers keep access based on your profile audiences.");
        page.action(enabled ? "Turn off follow approval" : "Require approval", accent(), true,
                () -> savePrivacy("require_follow_approval", !enabled, this::back));
        push(page);
    }

    private Audience audience(Section section) {
        return Audience.from(visibility.optString(section.key, "private"));
    }

    private void showAudience(Section section) {
        ProfileEditorPage page = page(section.title + " audience");
        page.describe(section.description + ".");
        if (section == Section.CREATORS && legacyCreatorsShared) {
            page.describe("Your previously shared highlights keep their current visibility until you choose an audience.");
        }
        Audience original = section == Section.CREATORS && legacyCreatorsShared ? null : audience(section);
        Audience[] selected = {original};
        LinearLayout options = new LinearLayout(host);
        options.setOrientation(VERTICAL);
        page.body.addView(options);
        page.entranceGroup(options);
        TextView save = page.action("Save audience", accent(), true, () -> {
            if (selected[0] == null || selected[0] == original) back();
            else savePrivacy(section.key, selected[0].key, this::back);
        });
        renderAudiences(options, selected, save);
        push(page);
    }

    private void renderAudiences(LinearLayout options, Audience[] selected, TextView save) {
        options.removeAllViews();
        save.setEnabled(selected[0] != null);
        save.setAlpha(save.isEnabled() ? 1f : .55f);
        for (Audience value : Audience.values()) {
            boolean checked = value == selected[0];
            ProfilePresentation.add(options, row(value.title, value.description, value.icon, checked ? "✓" : "○",
                    checked, () -> {
                        if (working) return;
                        selected[0] = value;
                        renderAudiences(options, selected, save);
                        options.getChildAt(value.ordinal()).requestFocus();
                    }), 8);
        }
    }

    private void showBookmarkSync() {
        boolean enabled = bookmarkSync;
        ProfileEditorPage page = page("Bookmark sync");
        page.describe("Keep Watch Later in sync across devices signed in to your ZEROCHILL account.");
        addSyncDetail(page, "Synced to your account",
                "Supported video saves and removals sync while this setting is on. Your account stores bookmark titles, links and available thumbnails.",
                ProfileGlyph.Kind.SAVED);
        addSyncDetail(page, "On this device",
                "Existing device-only bookmarks, unsupported saves, downloads and watch history stay on this device.",
                ProfileGlyph.Kind.LOCK);
        page.describe("The Watch Later audience controls who can see synced bookmarks on your profile. Your local Watch Later list stays in Library when sync is off.");
        page.action(enabled ? "Turn off bookmark sync" : "Turn on bookmark sync", accent(), true,
                () -> savePrivacy("bookmark_sync", !enabled, this::back));
        push(page);
    }

    private void addSyncDetail(ProfileEditorPage page, String title, String text, ProfileGlyph.Kind icon) {
        LinearLayout detail = new LinearLayout(host);
        detail.setOrientation(VERTICAL);
        detail.setPadding(dp(14), dp(12), dp(14), dp(12));
        detail.setBackground(ProfilePresentation.settingSurface(host, accent(), false));
        TextView heading = page.label(title, 14, true);
        ProfileGlyph glyph = new ProfileGlyph(icon, accent());
        glyph.setBounds(0, 0, dp(19), dp(19));
        heading.setCompoundDrawablesRelative(glyph, null, null, null);
        heading.setCompoundDrawablePadding(dp(7));
        detail.addView(heading);
        ProfilePresentation.add(detail, page.secondary(text), 5);
        ProfilePresentation.add(page.body, detail, 10);
    }

    private void savePrivacy(String field, Object value, Runnable done) {
        if (!beginWork()) return;
        JSONObject changes = new JSONObject(Collections.singletonMap(field, value));
        MemberProfileRepository.savePrivacy(host, changes, (ok, error) -> host.runOnUiThread(() -> {
            if (!current.getAsBoolean()) return;
            working = false;
            if (error == null && Boolean.TRUE.equals(ok)) {
                if ("bookmark_sync".equals(field)) {
                    bookmarkSync = Boolean.TRUE.equals(value);
                } else if ("require_follow_approval".equals(field)) {
                    requireFollowApproval = Boolean.TRUE.equals(value);
                } else if (visibility != null) {
                    Map<String, Object> updated = new LinkedHashMap<>();
                    for (Section section : Section.values()) updated.put(section.key, visibility.optString(section.key, "private"));
                    updated.put(field, value);
                    visibility = new JSONObject(updated);
                    if ("creators".equals(field)) legacyCreatorsShared = false;
                }
                if (profile != null) render();
                if (refreshPrivacyPage != null && visibility != null) refreshPrivacyPage.run();
                done.run();
                if (onPrivacyChanged != null) onPrivacyChanged.run();
            } else showError(error, "Couldn't update profile privacy.");
        }));
    }

    private void loadFeaturedChoices() {
        if (!beginWork()) return;
        Context app = host.getApplicationContext();
        LOCAL_READS.execute(() -> {
            List<NativeContentItem> favorites = CreatorCatalog.rawFavorites(app);
            host.runOnUiThread(() -> {
                if (!current.getAsBoolean()) return;
                working = false;
                if (editing) showFeaturedChoices(favorites);
            });
        });
    }

    private void showFeaturedChoices(List<NativeContentItem> favorites) {
        ProfileFeaturedPicker picker = new ProfileFeaturedPicker(host, profile.featuredCreators, favorites,
                accent(), this::back, featuredDraft);
        featuredDraft = null;
        featuredPicker = picker;
        picker.page.action("Save featured creators", accent(), true, () -> {
            if (!beginWork()) return;
            List<ZeroChillSocialRepository.SharedCreator> selection = picker.selection();
            ZeroChillSocialRepository.saveFeaturedCreators(host, selection, result("Couldn't update featured creators.", this::close, true));
        });
        push(picker.page);
    }

    private void loadCollectionChoices() {
        if (!beginWork()) return;
        Context app = host.getApplicationContext();
        LOCAL_READS.execute(() -> {
            List<MediaCollectionStore.Preview> local = MediaCollectionStore.previews(app, false);
            host.runOnUiThread(() -> {
                if (!current.getAsBoolean()) return;
                working = false;
                if (editing) showCollectionChoices(local);
            });
        });
    }

    private void showCollectionChoices(List<MediaCollectionStore.Preview> local) {
        ProfileEditorPage page = page("Shared collections");
        page.describe("Preview a collection before publishing it. New collections default to Only me unless you've set an audience in Profile privacy.");
        Map<String, ZeroChillSocialRepository.SharedCollection> shared = new LinkedHashMap<>();
        for (ZeroChillSocialRepository.SharedCollection collection : profile.sharedCollections) shared.put(collection.id, collection);
        for (MediaCollectionStore.Preview preview : local) {
            ZeroChillSocialRepository.SharedCollection published = shared.remove(preview.group.id);
            collectionCard(page, preview.group.name, preview.images, published,
                    () -> loadCollectionPreview(preview.group, published));
        }
        for (ZeroChillSocialRepository.SharedCollection published : shared.values()) {
            List<String> thumbnails = new ArrayList<>();
            for (SocialVideoReference video : published.videos) {
                if (thumbnails.size() == 3) break;
                thumbnails.add(video.thumbnailUrl);
            }
            collectionCard(page, published.name, thumbnails, published,
                    () -> showCollectionPreview(published.name, null, published, published.videos));
        }
        if (local.isEmpty() && shared.isEmpty()) page.describe("Create a video collection in Library to share it here.");
        push(page);
    }

    private void collectionCard(ProfileEditorPage page, String name, List<String> photos,
                                ZeroChillSocialRepository.SharedCollection published, Runnable open) {
        LinearLayout card = new LinearLayout(host);
        card.setOrientation(VERTICAL);
        card.setPadding(dp(8), dp(8), dp(8), dp(7));
        card.setBackground(ProfilePresentation.settingSurface(host, accent(), false));
        LinearLayout covers = new LinearLayout(host);
        for (int i = 0; i < 3; i++) {
            LayoutParams slot = new LayoutParams(0, dp(67), 1f);
            if (i > 0) slot.setMarginStart(dp(3));
            covers.addView(thumbnail(i < photos.size() ? photos.get(i) : "", ""), slot);
        }
        card.addView(covers);
        String status = published == null ? "Private · On this device"
                : "Published" + (visibility == null ? "" : " · " + audience(Section.COLLECTIONS).title);
        LinearLayout summary = new LinearLayout(host);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout labels = new LinearLayout(host);
        labels.setOrientation(VERTICAL);
        labels.addView(page.label(name, 16, true));
        labels.addView(secondary(status));
        summary.addView(labels, new LayoutParams(0, -2, 1f));
        TextView preview = page.label("Preview ›", 13, true);
        preview.setTextColor(ProfilePresentation.highlight(accent()));
        preview.setPadding(dp(6), 0, dp(3), 0);
        summary.addView(preview);
        ProfilePresentation.add(card, summary, 8);
        card.setContentDescription("Preview " + name + ", " + status);
        card.setFocusable(true);
        card.setOnClickListener(v -> { if (!working && canOpen()) open.run(); });
        ZeroChillMotion.installPressFeedback(card);
        ProfilePresentation.add(page.body, card, 10);
    }

    private ImageView thumbnail(String url, String pageUrl) {
        ImageView image = new ImageView(host);
        image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        image.setBackground(ProfilePresentation.panel(host, AppearanceTheme.outline(host)));
        image.setClipToOutline(true);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImageResource(android.R.drawable.ic_media_play);
        if (url.isEmpty()) {
            image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        } else {
            Object model = url.startsWith("http") ? LibraryHubView.remoteImage(url, pageUrl) : url;
            Glide.with(host).load(model).centerCrop().placeholder(android.R.drawable.ic_media_play)
                    .error(android.R.drawable.ic_media_play).into(image);
        }
        return image;
    }

    private void loadCollectionPreview(MediaCollectionStore.Group group, ZeroChillSocialRepository.SharedCollection published) {
        if (!beginWork()) return;
        Dialog openedFrom = dialog;
        Context app = host.getApplicationContext();
        LOCAL_READS.execute(() -> {
            List<SocialVideoReference> videos = new ArrayList<>();
            try {
                JSONArray rows = ZeroChillSocialRepository.collectionReferences(app, group.id, 21);
                for (int i = 0; i < rows.length(); i++) {
                    SocialVideoReference video = SocialVideoReference.fromJson(rows.optJSONObject(i));
                    if (video != null) videos.add(video);
                }
            } catch (org.json.JSONException ignored) { }
            host.runOnUiThread(() -> {
                if (!current.getAsBoolean()) return;
                working = false;
                if (editing && dialog == openedFrom) showCollectionPreview(group.name, group, published, videos);
            });
        });
    }

    private void showCollectionPreview(String name, MediaCollectionStore.Group local,
            ZeroChillSocialRepository.SharedCollection published, List<SocialVideoReference> videos) {
        ProfileEditorPage page = page("Collection preview");
        ProfilePresentation.add(page.body, page.label(name, 20, true), 0);
        if (local != null && (videos.isEmpty() || videos.size() > 20)) {
            page.describe("A shared collection needs 1 to 20 supported videos.");
        } else if (local != null) {
            String count = videos.size() + (videos.size() == 1 ? " video" : " videos");
            page.describe(visibility == null ? count : count + " · " + audience(Section.COLLECTIONS).title + " on your profile");
            if (published == null && requireFollowApproval == null) {
                page.describe("Publishing new collections is temporarily unavailable.");
            }
        } else {
            page.describe("Published copy · " + videos.size() + (videos.size() == 1 ? " video" : " videos"));
        }
        for (SocialVideoReference video : videos.subList(0, Math.min(videos.size(), 20))) {
            LinearLayout row = new LinearLayout(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(6), dp(12), dp(6));
            row.setBackground(ProfilePresentation.panel(host, AppearanceTheme.outline(host)));
            row.addView(thumbnail(video.thumbnailUrl, video.pageUrl), new LayoutParams(dp(92), dp(56)));
            LayoutParams titles = new LayoutParams(0, -2, 1f);
            titles.setMarginStart(dp(12));
            row.addView(page.label(video.title, 14, true), titles);
            ProfilePresentation.add(page.body, row, 6);
        }
        if (local != null && !videos.isEmpty() && videos.size() <= 20
                && (published != null || requireFollowApproval != null)) {
            page.action(published == null ? "Publish collection" : "Update published copy", accent(), true, () -> {
                if (published == null && requireFollowApproval == null) return;
                if (beginWork()) ZeroChillSocialRepository.publishCollection(host, local,
                        result("Couldn't publish this collection.", this::close, true));
            });
        }
        if (published != null) {
            page.action("Remove from profile", accent(), false, () -> {
                if (beginWork()) ZeroChillSocialRepository.unpublishCollection(host, published.id,
                        result("Couldn't remove this collection.", this::close, true));
            });
        }
        push(page);
    }

    private ProfileEditorPage page(String title) { return new ProfileEditorPage(host, title, this::back, true); }

    private void push(ProfileEditorPage page) {
        if (!canOpen()) return;
        pages.push(page);
        if (dialog == null) {
            Dialog windowDialog = new Dialog(host, android.R.style.Theme_Material_NoActionBar) {
                @Override public void onBackPressed() { back(); }
            };
            dialog = windowDialog;
            windowDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            menu = new FrameLayout(host);
            Window window = windowDialog.getWindow();
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setWindowAnimations(ZeroChillMotion.animationsEnabled(host) ? R.style.Animation_ZeroChill_ProfilePage : 0);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            menu.setBackgroundColor(AppearanceTheme.background(host));
            ViewCompat.setOnApplyWindowInsetsListener(menu, (view, insets) -> {
                Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                        | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return WindowInsetsCompat.CONSUMED;
            });
            windowDialog.setContentView(menu);
            WindowCompat.setDecorFitsSystemWindows(window, false);
            androidx.core.view.WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(window, menu);
            bars.setAppearanceLightStatusBars(AppearanceTheme.isLight(host));
            bars.setAppearanceLightNavigationBars(AppearanceTheme.isLight(host));
            windowDialog.setOnDismissListener(ignored -> {
                if (dialog == windowDialog) clearMenu();
            });
            showTop(false);
            windowDialog.show();
            window.setLayout(-1, -1);
            ViewCompat.requestApplyInsets(menu);
        } else showTop(false);
    }

    private void back() {
        if (pages.size() <= 1) {
            close();
        } else {
            pages.pop();
            showTop(true);
        }
    }

    private void showTop(boolean returning) {
        menu.removeAllViews();
        ProfileEditorPage page = pages.peek();
        menu.addView(page, new FrameLayout.LayoutParams(-1, -1));
        page.requestFocus();
        page.playEntrance(returning);
    }

    private void saveStyle(Map<String, Object> changes, String message, boolean refreshDisclosure) {
        if (changes.isEmpty() || !beginWork()) return;
        ZeroChillSocialRepository.saveProfileStyle(host, changes, result(message, () -> {}, refreshDisclosure));
    }

    private boolean canOpen() { return editing && current.getAsBoolean(); }

    private boolean beginWork() {
        if (working || !current.getAsBoolean()) return false;
        working = true;
        return true;
    }

    private ZeroChillSocialRepository.Callback<Boolean> result(String message, Runnable onSuccess, boolean refreshDisclosure) {
        return (ok, error) -> host.runOnUiThread(() -> {
            if (!current.getAsBoolean()) return;
            working = false;
            if (error != null || !Boolean.TRUE.equals(ok)) showError(error, message);
            else {
                onSuccess.run();
                load(false);
                if (refreshDisclosure && onPrivacyChanged != null) onPrivacyChanged.run();
            }
        });
    }

    private void showError(Exception error, String fallback) {
        String message = error == null || error.getMessage() == null ? fallback : error.getMessage();
        ZeroChillToast.makeText(host, message, ZeroChillToast.LENGTH_LONG).show();
    }

    private TextView secondary(String text) {
        return ProfilePresentation.text(host, text, 13, AppearanceTheme.secondaryText(host), false);
    }

    private String bannerLabel(ProfilePresentation.Banner banner) {
        return banner == ProfilePresentation.Banner.DEFAULT ? "No banner" : banner.label;
    }

    private ProfilePresentation.Avatar avatar() { return ProfilePresentation.Avatar.from(profile.avatarPreset); }
    private ProfilePresentation.Banner banner() { return ProfilePresentation.Banner.from(profile.bannerPreset); }
    private int accent() { return profile == null ? AppearanceTheme.accent(host) : ProfilePresentation.accent(host, profile.accentPreset); }
    private int dp(int value) { return ProfilePresentation.dp(host, value); }
}
