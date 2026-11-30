package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Edits only the profile data that the owner explicitly chooses to share. */
final class ProfileSharingEditor extends LinearLayout {
    private static final int MAX_FEATURED_CREATORS = 6;
    private static final ExecutorService LOCAL_READS = Executors.newSingleThreadExecutor();

    private final Activity host;
    private final String owner;
    private final BooleanSupplier current;
    private final Consumer<ZeroChillSocialRepository.PublicProfile> onProfile;
    private ZeroChillSocialRepository.PublicProfile profile;
    private boolean working;
    private MemberProfileRepository.State member;
    private Runnable onPrivacyChanged;
    private AlertDialog activeDialog;

    ProfileSharingEditor(Activity host, String owner, BooleanSupplier current,
            Consumer<ZeroChillSocialRepository.PublicProfile> onProfile) {
        super(host);
        this.host = host;
        this.owner = owner;
        this.current = current;
        this.onProfile = onProfile;
        setOrientation(VERTICAL);
        setVisibility(GONE);
    }

    void setMemberState(MemberProfileRepository.State state, Runnable onChanged) {
        member = state;
        onPrivacyChanged = onChanged;
        if (profile != null) render();
    }

    void close() {
        if (activeDialog != null) activeDialog.dismiss();
        activeDialog = null;
    }

    void load(boolean useProfilePhoto) {
        if (!current.getAsBoolean()) return;
        working = true;
        ZeroChillSocialRepository.loadProfile(host, owner, (value, error) -> host.runOnUiThread(() -> {
            if (!current.getAsBoolean()) return;
            working = false;
            setVisibility(VISIBLE);
            if (value == null || error != null) {
                if (profile == null) {
                    removeAllViews();
                    addRow("Profile appearance and sharing", "Retry loading settings", () -> load(useProfilePhoto));
                } else if (useProfilePhoto) {
                    showError(error, "Photo uploaded. Try selecting Profile photo in the editor.");
                } else {
                    showError(error, "Couldn't refresh profile settings.");
                }
                return;
            }
            profile = value;
            if (useProfilePhoto && !value.avatarPreset.isEmpty()) {
                saveStyle(Collections.singletonMap("avatar_preset", ""),
                        "Photo uploaded. Try selecting Profile photo in the editor.");
                return;
            }
            onProfile.accept(value);
            render();
        }));
    }

    private void render() {
        removeAllViews();
        if (!profile.socialUpdateAvailable) {
            ProfilePresentation.add(this, ProfilePresentation.text(host, "Profile appearance and sharing are unavailable.",
                    12, AppearanceTheme.secondaryText(host), false), 10);
            return;
        }
        TextView appearance = ProfilePresentation.text(host, "Appearance", 14, AppearanceTheme.primaryText(host), true);
        ProfilePresentation.add(this, appearance, 18);
        addRow("Mascot avatar", ProfilePresentation.Avatar.from(profile.avatarPreset).label, this::showAvatarChoices);
        addRow("Banner", ProfilePresentation.Banner.from(profile.bannerPreset).label, this::showBannerChoices);
        addRow("Profile accent", ProfilePresentation.accentLabel(profile.accentPreset), this::showAccentChoices);

        TextView sharing = ProfilePresentation.text(host, "Public profile", 14, AppearanceTheme.primaryText(host), true);
        ProfilePresentation.add(this, sharing, 18);
        addRow("Activity and mutual creators", "Choose what members can see", this::showVisibilityChoices);
        if (member != null) {
            addRow("Profile privacy", "Set an audience for each tab and relationship list", this::showPrivacy);
            addRow("Sync bookmarks", member.bookmarkSync ? "On" : "Off", this::showBookmarkSync);
        }
        addRow("Featured creators", profile.featuredCreators.size() + " of " + MAX_FEATURED_CREATORS + " selected",
                this::loadFeaturedChoices);
        int published = profile.sharedCollections.size();
        addRow("Shared collections", published == 0 ? "Choose a video collection to publish" : published + " published",
                this::loadCollectionChoices);
    }

    private void addRow(String title, String value, Runnable action) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(11), dp(6), dp(11), dp(6));
        row.setBackground(ProfilePresentation.panel(host, AppearanceTheme.outline(host)));
        LinearLayout labels = new LinearLayout(host);
        labels.setOrientation(VERTICAL);
        labels.addView(ProfilePresentation.text(host, title, 13, AppearanceTheme.primaryText(host), true));
        labels.addView(ProfilePresentation.text(host, value, 12, AppearanceTheme.secondaryText(host), false));
        row.addView(labels, new LayoutParams(0, -2, 1f));
        row.addView(ProfilePresentation.text(host, "›", 22, AppearanceTheme.mutedText(host), false));
        row.setOnClickListener(v -> { if (!working && current.getAsBoolean()) action.run(); });
        ZeroChillMotion.installPressFeedback(row);
        ProfilePresentation.add(this, row, 6);
    }

    private void showAvatarChoices() {
        ScrollView scroll = new ScrollView(host);
        LinearLayout choices = choicesPanel(scroll);
        int accent = ProfilePresentation.accent(host, profile.accentPreset);
        for (ProfilePresentation.Avatar preset : ProfilePresentation.Avatar.values()) {
            View art = ProfilePresentation.avatar(host, preset, accent, "", profile.avatarPath);
            addChoice(choices, art, preset.label, 48, 48, preset.id.equals(profile.avatarPreset), () ->
                    saveStyle(Collections.singletonMap("avatar_preset", preset.id), "Couldn't update the profile avatar."));
        }
        showChoices("Mascot avatar", scroll);
    }

    private void showBannerChoices() {
        ScrollView scroll = new ScrollView(host);
        LinearLayout choices = choicesPanel(scroll);
        for (ProfilePresentation.Banner preset : ProfilePresentation.Banner.values()) {
            ProfilePresentation.BannerArt art = new ProfilePresentation.BannerArt(host);
            art.setStyle(preset, ProfilePresentation.accent(host, profile.accentPreset));
            addChoice(choices, art, preset.label, 76, 40, preset.id.equals(profile.bannerPreset), () ->
                    saveStyle(Collections.singletonMap("banner_preset", preset.id), "Couldn't update the profile banner."));
        }
        showChoices("Profile banner", scroll);
    }

    private void showAccentChoices() {
        ScrollView scroll = new ScrollView(host);
        LinearLayout choices = choicesPanel(scroll);
        addAccentChoice(choices, "", "Use Appearance", AppearanceTheme.accent(host));
        for (AppearanceTheme.Accent accent : AppearanceTheme.Accent.values()) {
            addAccentChoice(choices, accent.name().toLowerCase(Locale.ROOT), accent.label, accent.color);
        }
        showChoices("Profile accent", scroll);
    }

    private void addAccentChoice(LinearLayout choices, String id, String label, int color) {
        View swatch = new View(host);
        GradientDrawable fill = new GradientDrawable();
        fill.setShape(GradientDrawable.OVAL);
        fill.setColor(color);
        swatch.setBackground(fill);
        addChoice(choices, swatch, label, 26, 26, id.equals(profile.accentPreset), () ->
                saveStyle(Collections.singletonMap("accent_preset", id), "Couldn't update the profile accent."));
    }

    private LinearLayout choicesPanel(ScrollView scroll) {
        LinearLayout choices = new LinearLayout(host);
        choices.setOrientation(VERTICAL);
        choices.setPadding(dp(16), 0, dp(16), dp(8));
        scroll.addView(choices);
        return choices;
    }

    private void addChoice(LinearLayout choices, View art, String label, int width, int height,
            boolean selected, Runnable choose) {
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(7), dp(3), dp(7), dp(3));
        if (selected) row.setBackground(ProfilePresentation.panel(host, AppearanceTheme.accent(host)));
        art.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout artwork = new FrameLayout(host);
        artwork.addView(art, new FrameLayout.LayoutParams(dp(width), dp(height), Gravity.CENTER));
        row.addView(artwork, new LayoutParams(dp(80), dp(Math.max(42, height))));
        TextView name = ProfilePresentation.text(host, label, 14, AppearanceTheme.primaryText(host), true);
        name.setPadding(dp(10), 0, 0, 0);
        row.addView(name, new LayoutParams(0, -2, 1f));
        row.setSelected(selected);
        row.setOnClickListener(v -> {
            close();
            if (!selected && current.getAsBoolean()) choose.run();
        });
        ZeroChillMotion.installPressFeedback(row);
        ProfilePresentation.add(choices, row, 3);
    }

    private void showChoices(String title, ScrollView scroll) {
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle(title);
        builder.setView(scroll);
        builder.setNegativeButton("Close", null);
        activeDialog = builder.show();
    }

    private void showVisibilityChoices() {
        boolean[] original = {profile.commentCount != null, profile.reactionCount != null,
                profile.favoriteCreatorCount != null, profile.shareMutualCreators};
        boolean[] checked = original.clone();
        String[] fields = {"show_comments", "show_reactions", "show_favorite_creators", "share_mutual_creators"};
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle("Public profile visibility");
        builder.setMultiChoiceItems(new String[]{"Show comment count", "Show reaction count", "Show favorite creator count",
                "Show mutual favorite creators"}, checked, (dialog, which, value) -> checked[which] = value);
        builder.setNegativeButton("Cancel", null);
        builder.setPositiveButton("Save", (dialog, which) -> {
            Map<String, Object> changes = new LinkedHashMap<>();
            for (int i = 0; i < fields.length; i++) {
                if (original[i] != checked[i]) changes.put(fields[i], checked[i]);
            }
            saveStyle(changes, "Couldn't update profile visibility.");
        });
        activeDialog = builder.show();
    }

    private void showPrivacy() {
        String[] sections = {"creators", "liked", "saved", "collections", "relationships"};
        String[] names = {"Creators", "Liked videos", "Saved videos", "Collections", "Relationships"};
        String[] items = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            String choice = member.visibility.optString(sections[i], "private");
            items[i] = names[i] + "  ·  " + ("creators".equals(sections[i]) && member.legacyCreatorsShared
                    ? "Previously shared highlights" : audienceLabel(choice));
        }
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle("Profile privacy");
        builder.setItems(items, (dialog, which) -> showAudience(names[which], sections[which]));
        builder.setNegativeButton("Close", null);
        activeDialog = builder.show();
    }

    private String audienceLabel(String choice) {
        if ("everyone".equals(choice)) return "Everyone";
        if ("friends".equals(choice)) return "Friends only";
        return "Private";
    }

    private void showAudience(String name, String section) {
        if (!current.getAsBoolean()) return;
        String[] choices = {"everyone", "friends", "private"};
        String old = member.visibility.optString(section, "private");
        int selected = "creators".equals(section) && member.legacyCreatorsShared ? -1
                : "everyone".equals(old) ? 0 : "friends".equals(old) ? 1 : 2;
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle(name);
        builder.setSingleChoiceItems(new String[]{"Everyone on ZEROCHILL", "Friends only", "Private"}, selected, (dialog, index) -> {
            dialog.dismiss();
            if (index != selected) savePrivacy(section, choices[index]);
        });
        builder.setNegativeButton("Cancel", null);
        activeDialog = builder.show();
    }

    private void showBookmarkSync() {
        boolean enable = !member.bookmarkSync;
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle(enable ? "Turn on bookmark sync?" : "Turn off bookmark sync?");
        builder.setMessage(enable
                ? "Sync supported videos you save to Watch Later from now on. Existing device-only bookmarks stay local. Use Saved privacy to choose who can see synced bookmarks."
                : "Your device's Watch Later list remains available in Library.");
        builder.setNegativeButton("Cancel", null);
        builder.setPositiveButton(enable ? "Turn on" : "Turn off", (dialog, which) -> savePrivacy("bookmark_sync", enable));
        activeDialog = builder.show();
    }

    private void savePrivacy(String field, Object value) {
        if (!beginWork()) return;
        JSONObject changes = new JSONObject();
        try {
            changes.put(field, value);
        } catch (org.json.JSONException error) {
            working = false;
            return;
        }
        MemberProfileRepository.savePrivacy(host, changes, (ok, error) -> host.runOnUiThread(() -> {
            if (!current.getAsBoolean()) return;
            working = false;
            if (error == null && Boolean.TRUE.equals(ok)) {
                if (onPrivacyChanged != null) onPrivacyChanged.run();
            } else showError(error, "Couldn't update profile privacy.");
        }));
    }

    private void loadFeaturedChoices() {
        working = true;
        Context app = host.getApplicationContext();
        LOCAL_READS.execute(() -> {
            List<NativeContentItem> favorites = CreatorCatalog.rawFavorites(app);
            host.runOnUiThread(() -> {
                if (!current.getAsBoolean()) return;
                working = false;
                showFeaturedChoices(favorites);
            });
        });
    }

    private void showFeaturedChoices(List<NativeContentItem> favorites) {
        LinkedHashMap<String, ZeroChillSocialRepository.SharedCreator> choices = new LinkedHashMap<>();
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        for (ZeroChillSocialRepository.SharedCreator creator : profile.featuredCreators) {
            choices.put(creator.key, creator);
            selected.add(creator.key);
        }
        favorites.sort(java.util.Comparator.comparing(item -> item.title, String.CASE_INSENSITIVE_ORDER));
        for (NativeContentItem favorite : favorites) {
            String key = CreatorFavoriteStore.key(favorite);
            if (key.isEmpty()) continue;
            JSONObject value = new JSONObject();
            try { value.put("creator_key", key).put("creator_name", favorite.title); }
            catch (org.json.JSONException ignored) { continue; }
            choices.putIfAbsent(key, new ZeroChillSocialRepository.SharedCreator(value, favorite));
        }
        ArrayList<ZeroChillSocialRepository.SharedCreator> rows = new ArrayList<>(choices.values());
        if (rows.isEmpty()) {
            ZeroChillToast.makeText(host, "Favorite a creator to feature their profile.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[rows.size()];
        boolean[] checked = new boolean[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            ZeroChillSocialRepository.SharedCreator creator = rows.get(i);
            labels[i] = creator.name.isEmpty() ? creator.key : creator.name;
            checked[i] = selected.contains(creator.key);
        }
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle("Feature up to " + MAX_FEATURED_CREATORS + " creators");
        builder.setMultiChoiceItems(labels, checked, (dialog, i, value) -> {
            String key = rows.get(i).key;
            if (!value) selected.remove(key);
            else if (selected.size() < MAX_FEATURED_CREATORS) selected.add(key);
            else {
                checked[i] = false;
                ((AlertDialog) dialog).getListView().setItemChecked(i, false);
            }
        });
        builder.setNegativeButton("Cancel", null);
        builder.setPositiveButton("Save", (dialog, which) -> {
            if (!beginWork()) return;
            ArrayList<ZeroChillSocialRepository.SharedCreator> featured = new ArrayList<>();
            for (String key : selected) featured.add(choices.get(key));
            ZeroChillSocialRepository.saveFeaturedCreators(host, featured, result("Couldn't update featured creators."));
        });
        activeDialog = builder.show();
    }

    private void loadCollectionChoices() {
        working = true;
        Context app = host.getApplicationContext();
        LOCAL_READS.execute(() -> {
            List<MediaCollectionStore.Group> local = MediaCollectionStore.load(app);
            host.runOnUiThread(() -> {
                if (!current.getAsBoolean()) return;
                working = false;
                showCollectionChoices(local);
            });
        });
    }

    private void showCollectionChoices(List<MediaCollectionStore.Group> local) {
        LinkedHashMap<String, MediaCollectionStore.Group> localById = new LinkedHashMap<>();
        LinkedHashMap<String, String> names = new LinkedHashMap<>();
        LinkedHashSet<String> published = new LinkedHashSet<>();
        for (ZeroChillSocialRepository.SharedCollection collection : profile.sharedCollections) {
            names.put(collection.id, collection.name);
            published.add(collection.id);
        }
        for (MediaCollectionStore.Group group : local) {
            localById.put(group.id, group);
            names.putIfAbsent(group.id, group.name);
        }
        if (names.isEmpty()) {
            ZeroChillToast.makeText(host, "Create a video collection in Library first.", ZeroChillToast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<String> ids = new ArrayList<>(names.keySet());
        String[] labels = new String[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            labels[i] = names.get(id) + (published.contains(id) ? "  ·  Published" : "  ·  Private");
        }
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle("Share a video collection");
        builder.setItems(labels, (dialog, i) -> {
            String id = ids.get(i);
            confirmCollection(id, names.get(id), localById.get(id), published.contains(id));
        });
        builder.setNegativeButton("Close", null);
        activeDialog = builder.show();
    }

    private void confirmCollection(String id, String name, MediaCollectionStore.Group local, boolean published) {
        if (!current.getAsBoolean()) return;
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle(name);
        builder.setMessage(local == null
                ? "This collection is published on your profile. You can remove it here."
                : "Publishing shares a copy of this collection with up to 20 supported videos. You can update or remove the copy anytime.");
        builder.setNegativeButton("Cancel", null);
        if (local != null) builder.setPositiveButton(published ? "Update copy" : "Publish", (dialog, which) -> {
            if (beginWork()) ZeroChillSocialRepository.publishCollection(host, local, result("Couldn't publish this collection."));
        });
        if (published) builder.setNeutralButton("Remove from profile", (dialog, which) -> {
            if (beginWork()) ZeroChillSocialRepository.unpublishCollection(host, id, result("Couldn't remove this collection."));
        });
        activeDialog = builder.show();
    }

    private void saveStyle(Map<String, Object> changes, String errorMessage) {
        if (changes.isEmpty() || !beginWork()) return;
        ZeroChillSocialRepository.saveProfileStyle(host, changes, result(errorMessage));
    }

    private boolean beginWork() {
        if (working || !current.getAsBoolean()) return false;
        working = true;
        return true;
    }

    private ZeroChillSocialRepository.Callback<Boolean> result(String message) {
        return (ok, error) -> host.runOnUiThread(() -> {
            if (!current.getAsBoolean()) return;
            working = false;
            if (error != null || !Boolean.TRUE.equals(ok)) {
                if (getChildCount() == 0 && profile != null) {
                    render();
                    onProfile.accept(profile);
                }
                showError(error, message);
            } else load(false);
        });
    }

    private void showError(Exception error, String fallback) {
        String message = error == null || error.getMessage() == null ? fallback : error.getMessage();
        ZeroChillToast.makeText(host, message, ZeroChillToast.LENGTH_LONG).show();
    }

    private int dp(int value) { return ProfilePresentation.dp(host, value); }

}
