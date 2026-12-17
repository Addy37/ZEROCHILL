package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;

/** Public ZeroChill identity shown from comments and other social surfaces. */
public final class ZeroChillPublicProfileActivity extends Activity {
    static final String EXTRA_USER_ID = "zerochill_profile_user_id";
    static final String EXTRA_SHARED_COLLECTION = "zerochill_shared_collection";
    static final String EXTRA_FROM_ACCOUNT = "zerochill_profile_from_account";

    private LinearLayout content;
    private ScrollView scroll;
    private MemberProfilePanel memberPanel;
    private Bundle memberState;
    private boolean resumed;
    private ProgressBar progress;
    private String userId = "";
    private String requestedCollection = "";
    private ZeroChillSocialRepository.PublicProfile currentProfile;
    private boolean blockedByMe;
    private boolean relationshipBlocked;
    private TextView profileMenu;
    private ImageView ownProfileShare;
    private TextView messageAction;
    private LinearLayout publishedSections;
    private LinearLayout sharedSection;
    private String loadedForAccount = "";
    private int requestEpoch;
    private boolean openedEdit;
    private int blockEpoch;
    private int profileAccent;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ZeroChillUi.applySystemBars(this);
        userId = clean(getIntent().getStringExtra(EXTRA_USER_ID));
        requestedCollection = state == null ? clean(getIntent().getStringExtra(EXTRA_SHARED_COLLECTION))
                : state.getString(EXTRA_SHARED_COLLECTION, "");
        if (state != null) memberState = state.getBundle("member_profile_panel");
        buildShell();
        ResponsiveFitmentController.applySoon(this);
        loadProfile();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (memberPanel != null) memberPanel.setActive(true);
        String account = ZeroChillSessionStore.currentUserId(this);
        if (openedEdit || (currentProfile != null && !loadedForAccount.equals(account))) {
            openedEdit = false;
            loadProfile();
        } else if (currentProfile != null && !currentProfile.currentUser) {
            loadBlockState();
        }
    }

    @Override protected void onPause() {
        resumed = false;
        if (memberPanel != null) memberPanel.setActive(false);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (memberPanel != null) memberState = memberPanel.saveState();
        if (memberState != null) state.putBundle("member_profile_panel", memberState);
        state.putString(EXTRA_SHARED_COLLECTION, requestedCollection);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        if (memberPanel != null) memberPanel.close();
        ResponsiveFitmentController.release(this);
        super.onDestroy();
    }

    private void buildShell() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(AppearanceTheme.background(this));

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(10), dp(3), dp(14), dp(3));
        top.setBackgroundColor(Color.TRANSPARENT);
        top.setMinimumHeight(dp(58));
        shell.addView(top, new LinearLayout.LayoutParams(-1, -2));

        TextView back = text("‹", 31, AppearanceTheme.primaryText(this), false);
        back.setGravity(Gravity.CENTER);
        SecondaryScreenChrome.back(back, false);
        back.setOnClickListener(v -> finish());
        ZeroChillMotion.installPressFeedback(back);
        top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(6), 0, 0, 0);
        top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView title = text("Profile", 24, AppearanceTheme.primaryText(this), true);
        titles.addView(title);
        SecondaryScreenChrome.header(top, title, false);
        profileMenu = text("⋮", 25, AppearanceTheme.primaryText(this), true);
        profileMenu.setGravity(Gravity.CENTER);
        profileMenu.setContentDescription("Profile options");
        profileMenu.setVisibility(View.GONE);
        profileMenu.setOnClickListener(this::showProfileMenu);
        ZeroChillMotion.installPressFeedback(profileMenu);
        top.addView(profileMenu, new LinearLayout.LayoutParams(dp(48), dp(48)));
        ownProfileShare = new ImageView(this);
        ownProfileShare.setImageResource(R.drawable.ic_action_share);
        ownProfileShare.setColorFilter(AppearanceTheme.primaryText(this));
        ownProfileShare.setContentDescription("Share profile");
        ownProfileShare.setPadding(dp(12), dp(12), dp(12), dp(12));
        ownProfileShare.setFocusable(true);
        ownProfileShare.setVisibility(View.GONE);
        ownProfileShare.setOnClickListener(v -> shareProfile());
        ZeroChillMotion.installPressFeedback(ownProfileShare);
        top.addView(ownProfileShare, new LinearLayout.LayoutParams(dp(48), dp(48)));

        scroll = new ProfileScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), 0, dp(16), dp(32));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));

        progress = new ZeroChillProgressBar(this);
        ZeroChillUi.styleProgress(progress);
        FrameLayout.LayoutParams loadingParams = new FrameLayout.LayoutParams(dp(42), dp(42));
        loadingParams.gravity = Gravity.CENTER;
        root.addView(progress, loadingParams);

        setContentView(root);
    }

    private void loadProfile() {
        int epoch = ++requestEpoch;
        blockEpoch++;
        profileMenu.setVisibility(View.GONE);
        ownProfileShare.setVisibility(View.GONE);
        if (memberPanel != null) {
            memberState = memberPanel.saveState();
            memberPanel.close();
            memberPanel = null;
        }
        String account = ZeroChillSessionStore.currentUserId(this);
        showBusy(true);
        ZeroChillSocialRepository.loadProfile(this, userId, (profile, error) -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || epoch != requestEpoch) return;
            if (!account.equals(ZeroChillSessionStore.currentUserId(this))) {
                loadProfile();
                return;
            }
            showBusy(false);
            if (error != null || profile == null) {
                showError(error == null ? "This profile is unavailable." : error.getMessage());
                return;
            }
            loadedForAccount = account;
            render(profile);
            if (!requestedCollection.isEmpty()) openRequestedCollection(account, profile);
        }));
    }

    private void openRequestedCollection(String account, ZeroChillSocialRepository.PublicProfile profile) {
        String requested = requestedCollection;
        requestedCollection = "";
        MemberProfileRepository.loadState(this, profile.userId, (state, error) -> runOnUiThread(() -> {
            if (!sameRequest(account, profile.userId) || !resumed) return;
            ZeroChillSocialRepository.SharedCollection collection = availableSharedCollection(profile, state, requested);
            if (collection != null && memberPanel != null && !blockedByMe && !relationshipBlocked) {
                memberPanel.openSharedCollection(collection);
                return;
            }
            ZeroChillToast.makeText(this, "This collection is unavailable or private.",
                    ZeroChillToast.LENGTH_LONG).show();
        }));
    }

    static ZeroChillSocialRepository.SharedCollection availableSharedCollection(
            ZeroChillSocialRepository.PublicProfile profile, MemberProfileRepository.State state, String id) {
        if (state == null || state.blocked || !Boolean.TRUE.equals(state.sectionAccess("collections"))) return null;
        for (ZeroChillSocialRepository.SharedCollection collection : profile.sharedCollections) {
            if (id.equals(collection.id) && !collection.videos.isEmpty()) return collection;
        }
        return null;
    }

    private void render(ZeroChillSocialRepository.PublicProfile profile) {
        boolean firstOpen = currentProfile == null || !profile.userId.equals(currentProfile.userId);
        currentProfile = profile;
        if (memberPanel != null) {
            memberState = memberPanel.saveState();
            memberPanel.close();
            memberPanel = null;
        }
        blockedByMe = false;
        relationshipBlocked = false;
        blockEpoch++;
        profileAccent = ProfilePresentation.accent(this, profile.accentPreset);
        profileMenu.setVisibility(profile.currentUser ? View.GONE : View.VISIBLE);
        ownProfileShare.setVisibility(profile.currentUser ? View.VISIBLE : View.GONE);
        content.removeAllViews();

        ProfilePresentation.Hero hero = new ProfilePresentation.Hero(this, profile.userId, profile.avatarPath,
                profile.displayName, profile.username, profile.bio, profile);
        ProfilePresentation.addFullWidth(content, hero, 0);

        String viewer = ZeroChillSessionStore.currentUserId(this);
        if (!viewer.isEmpty()) {
            memberPanel = new MemberProfilePanel(this, scroll, profile.userId, profile.currentUser, profileAccent,
                    memberState, () -> sameRequest(viewer, profile.userId), state -> {
                        if (publishedSections != null) publishedSections.setVisibility(
                                state == null && !blockedByMe ? View.VISIBLE : View.GONE);
                        relationshipBlocked = state != null && state.blocked;
                        if (messageAction != null) ProfilePresentation.styleAction(this, messageAction, profileAccent,
                                state == null || state.followState == null);
                        if (relationshipBlocked && sharedSection != null) sharedSection.removeAllViews();
                        updateMessageVisibility();
                    });
            hero.attachCounts(memberPanel.counts());
            memberPanel.setActive(resumed);
        }
        TextView action = ProfilePresentation.action(this, profile.currentUser ? "Edit profile" : "Send message",
                profileAccent, memberPanel == null || profile.currentUser);
        messageAction = profile.currentUser ? null : action;
        if (messageAction != null && (memberPanel == null || getResources().getConfiguration().screenWidthDp >= 380)) {
            android.graphics.drawable.Drawable icon = getDrawable(R.drawable.ic_action_message).mutate();
            icon.setTint(ProfilePresentation.highlight(profileAccent));
            icon.setBounds(0, 0, dp(18), dp(18));
            action.setCompoundDrawablesRelative(icon, null, null, null);
            action.setCompoundDrawablePadding(dp(6));
        }
        if (profile.currentUser) {
            ProfilePresentation.add(content, action, 10);
            action.setOnClickListener(v -> {
                if (getIntent().getBooleanExtra(EXTRA_FROM_ACCOUNT, false)) {
                    setResult(RESULT_OK);
                    finish();
                    return;
                }
                openedEdit = true;
                Intent intent = new Intent(this, ZeroChillAccountActivity.class);
                intent.putExtra(ZeroChillAccountActivity.EXTRA_EDIT_PROFILE, true);
                startActivity(intent);
            });
        } else {
            LinearLayout actions = new LinearLayout(this);
            actions.setBaselineAligned(false);
            if (memberPanel != null) {
                TextView follow = ProfilePresentation.action(this, "Follow", profileAccent, true);
                LinearLayout.LayoutParams followParams = new LinearLayout.LayoutParams(0, -1, 1f);
                followParams.setMarginEnd(dp(8));
                actions.addView(follow, followParams);
                memberPanel.attachFollow(follow);
            }
            actions.addView(action, new LinearLayout.LayoutParams(0, -1, 1f));
            ProfilePresentation.add(content, actions, 10);
            action.setOnClickListener(v -> openMessage(profile));
        }

        hero.addBioTo(content);
        if (memberPanel != null) ProfilePresentation.addFullWidth(content, memberPanel, 12);
        sharedSection = new LinearLayout(this);
        sharedSection.setOrientation(LinearLayout.VERTICAL);
        content.addView(sharedSection);
        publishedSections = new LinearLayout(this);
        publishedSections.setOrientation(LinearLayout.VERTICAL);
        content.addView(publishedSections);
        if (!profile.sharedCollections.isEmpty()) addCollectionSection(profile.sharedCollections);
        if (memberPanel != null) {
            publishedSections.setVisibility(View.GONE);
            memberPanel.load();
        }
        if (firstOpen) ZeroChillMotion.staggerEntrance(hero, content.getChildAt(1));
        if (!profile.currentUser) loadBlockState();
    }

    private void showProfileMenu(View anchor) {
        ZeroChillSocialRepository.PublicProfile profile = currentProfile;
        if (profile == null || profile.currentUser || !sameRequest(loadedForAccount, profile.userId)) return;
        SharedContentReference reference = blockedByMe || relationshipBlocked
                ? null : SharedContentReference.member(profile.userId, "");
        ShitTokShareSheet.share(this, reference, VideoActionSheet.section("PROFILE",
                VideoActionSheet.action(R.drawable.ic_action_block, blockedByMe ? "Unblock" : "Block", "", () -> {
                    if (requireSignedIn()) confirmBlock(!blockedByMe);
                }),
                VideoActionSheet.action(R.drawable.ic_action_report, "Report", "", () -> {
                    if (requireSignedIn()) showReportDialog();
                })));
    }

    private void shareProfile() {
        if (currentProfile != null && sameRequest(loadedForAccount, currentProfile.userId)
                && !blockedByMe && !relationshipBlocked) {
            ShitTokShareSheet.share(this, SharedContentReference.member(currentProfile.userId, ""));
        }
    }

    private void addCreatorSection(LinearLayout target, String title, String subtitle,
            ArrayList<ZeroChillSocialRepository.SharedCreator> creators) {
        LinearLayout panel = sectionPanel();
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text(title, 16, AppearanceTheme.primaryText(this), true);
        heading.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView viewAll = text("View all", 13, ProfilePresentation.highlight(profileAccent), true);
        viewAll.setGravity(Gravity.CENTER);
        viewAll.setPadding(dp(8), 0, dp(4), 0);
        viewAll.setMinHeight(dp(48));
        viewAll.setContentDescription("View all " + title.toLowerCase(java.util.Locale.ROOT));
        viewAll.setOnClickListener(v -> showCreatorSheet(title, subtitle, creators));
        ZeroChillMotion.installPressFeedback(viewAll);
        heading.addView(viewAll, new LinearLayout.LayoutParams(-2, -2));
        panel.addView(heading);
        if (!subtitle.isEmpty()) panel.addView(text(subtitle, 12, AppearanceTheme.secondaryText(this), false));

        LinearLayout artwork = new LinearLayout(this);
        int shown = Math.min(creators.size(), 3);
        for (int i = 0; i < shown; i++) {
            ZeroChillSocialRepository.SharedCreator creator = creators.get(i);
            String name = creator.name.isEmpty() ? creator.key : creator.name;
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setContentDescription("Open creator " + name);
            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) tileParams.setMarginStart(dp(8));
            artwork.addView(tile, tileParams);

            ImageView image = new ImageView(this);
            image.setBackground(ProfilePresentation.panel(this, AppearanceTheme.outline(this)));
            image.setClipToOutline(true);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            ProfilePresentation.creatorArtwork(image, creator, false);
            tile.addView(image, new LinearLayout.LayoutParams(-1, dp(86)));
            TextView nameView = text(name, 12, AppearanceTheme.primaryText(this), true);
            nameView.setMaxLines(2);
            nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            ProfilePresentation.add(tile, nameView, 5);
            tile.setOnClickListener(v -> openSharedCreator(creator));
            ZeroChillMotion.installPressFeedback(tile);
        }
        ProfilePresentation.add(panel, artwork, 8);
        ProfilePresentation.add(target, panel, 12);
    }

    private LinearLayout sectionPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(5), dp(12), dp(12));
        panel.setBackground(ProfilePresentation.panel(this, AppearanceTheme.outline(this)));
        return panel;
    }

    private void addCollectionSection(ArrayList<ZeroChillSocialRepository.SharedCollection> collections) {
        LinearLayout panel = sectionPanel();
        TextView heading = text("Shared collections", 18, AppearanceTheme.primaryText(this), true);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        ProfilePresentation.add(panel, heading, 9);
        for (ZeroChillSocialRepository.SharedCollection collection : collections) {
            if (collection.videos.isEmpty()) continue;
            TextView row = ProfilePresentation.action(this, collection.name + "  ·  " + collection.videos.size()
                    + (collection.videos.size() == 1 ? " video" : " videos"), profileAccent, false);
            row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            ProfileGlyph glyph = new ProfileGlyph(ProfileGlyph.Kind.COLLECTIONS, ProfilePresentation.highlight(profileAccent));
            glyph.setBounds(0, 0, dp(20), dp(20));
            row.setCompoundDrawablesRelative(glyph, null, null, null);
            row.setCompoundDrawablePadding(dp(10));
            row.setOnClickListener(v -> showCollection(collection));
            ProfilePresentation.add(panel, row, 8);
        }
        if (panel.getChildCount() > 1) ProfilePresentation.add(publishedSections, panel, 12);
    }

    private void showCollection(ZeroChillSocialRepository.SharedCollection collection) {
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(14), dp(8), dp(14), dp(8));
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(this).bottom();
        builder.setTitle(collection.name);
        builder.setNegativeButton("Close", null);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(rows);
        builder.setView(scroll);
        android.app.AlertDialog dialog = builder.create();
        for (SocialVideoReference video : collection.videos) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(ProfilePresentation.panel(this, AppearanceTheme.outline(this)));
            row.setMinimumHeight(dp(58));
            row.setPadding(dp(7), dp(7), dp(7), dp(7));
            ImageView thumbnail = new ImageView(this);
            thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Glide.with(thumbnail).load(video.thumbnailUrl.isEmpty() ? null : video.thumbnailUrl)
                    .fallback(android.R.drawable.ic_media_play).error(android.R.drawable.ic_media_play).into(thumbnail);
            row.addView(thumbnail, new LinearLayout.LayoutParams(dp(70), dp(42)));
            TextView name = text(video.title, 13, AppearanceTheme.primaryText(this), true);
            name.setPadding(dp(10), 0, 0, 0);
            name.setMaxLines(2);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            row.setOnClickListener(v -> {
                dialog.dismiss();
                java.util.List<ProfileContent.Tile> queue = new java.util.ArrayList<>();
                ProfileContent.Tile selected = null;
                for (SocialVideoReference reference : collection.videos) {
                    ProfileContent.Tile entry = new ProfileContent.Tile(reference.pageUrl, reference.title);
                    entry.video = reference;
                    queue.add(entry);
                    if (reference == video) selected = entry;
                }
                if (currentProfile == null || !sameRequest(loadedForAccount, currentProfile.userId)
                        || blockedByMe || relationshipBlocked) return;
                if (!ProfileMediaViewer.open(this, queue, selected, collection.name))
                    SocialContentNavigator.openSharedVideo(this, video);
            });
            ZeroChillMotion.installPressFeedback(row);
            ProfilePresentation.add(rows, row, 7);
        }
        ZeroChillDialog.anchorBottom(dialog, this);
        dialog.show();
        ZeroChillDialog.anchorBottom(dialog, this);
    }

    private void openMessage(ZeroChillSocialRepository.PublicProfile profile) {
        if (!requireSignedIn()) return;
        Intent intent = new Intent(this, ZeroChillMessageActivity.class);
        intent.putExtra(ZeroChillMessageActivity.EXTRA_USER_ID, profile.userId);
        startActivity(intent);
    }

    private boolean requireSignedIn() {
        if (ZeroChillAccountRepository.hasStoredSession(this)) return true;
        startActivity(new Intent(this, ZeroChillAccountActivity.class));
        return false;
    }

    private void loadBlockState() {
        if (currentProfile == null || currentProfile.currentUser) return;
        String account = ZeroChillSessionStore.currentUserId(this);
        if (account.isEmpty()) return;
        String target = currentProfile.userId;
        int epoch = ++blockEpoch;
        ZeroChillSocialRepository.blockState(this, target, (blocked, error) -> runOnUiThread(() -> {
            if (!sameRequest(account, target) || epoch != blockEpoch || error != null) return;
            updateBlockState(Boolean.TRUE.equals(blocked));
        }));
    }

    private void updateBlockState(boolean blocked) {
        blockedByMe = blocked;
        if (memberPanel != null) memberPanel.setBlocked(blocked);
        updateMessageVisibility();
        if (blocked && publishedSections != null) publishedSections.setVisibility(View.GONE);
        if (blocked && sharedSection != null) sharedSection.removeAllViews();
    }

    private void updateMessageVisibility() {
        if (messageAction != null) messageAction.setVisibility(
                blockedByMe || relationshipBlocked ? View.GONE : View.VISIBLE);
    }

    private void loadSharedCreators(String account, String target, int epoch) {
        ZeroChillSocialRepository.loadSharedCreators(this, target, (shared, error) -> runOnUiThread(() -> {
            if (!sameRequest(account, target) || epoch != blockEpoch || blockedByMe || relationshipBlocked
                    || sharedSection == null) return;
            if (error != null || shared == null) return;
            sharedSection.removeAllViews();
            if (!shared.isEmpty()) addCreatorSection(sharedSection, "Shared creators", shared.size()
                    + (shared.size() == 1 ? " creator in common" : " creators in common"), shared);
        }));
    }

    private void showCreatorSheet(String heading, String detail,
            ArrayList<ZeroChillSocialRepository.SharedCreator> shared) {
        if (shared == null || shared.isEmpty() || isFinishing() || isDestroyed()) return;

        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout host = new FrameLayout(this);
        host.setPadding(dp(12), 0, dp(12), dp(12));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(20), dp(10), dp(20), dp(20));
        sheet.setBackground(sharedSheetBackground());
        host.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        View handle = new View(this);
        GradientDrawable handleBackground = new GradientDrawable();
        handleBackground.setColor(Color.rgb(74, 85, 94));
        handleBackground.setCornerRadius(dp(99));
        handle.setBackground(handleBackground);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(dp(38), dp(4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.bottomMargin = dp(14);
        sheet.addView(handle, handleParams);

        TextView title = text(heading, 20, AppearanceTheme.primaryText(this), true);
        sheet.addView(title);

        if (!detail.isEmpty()) ProfilePresentation.add(sheet,
                text(detail, 12, AppearanceTheme.secondaryText(this), false), 3);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                -1,
                shared.size() > 4 ? dp(320) : -2
        );
        scrollParams.topMargin = dp(14);
        sheet.addView(scroll, scrollParams);

        for (ZeroChillSocialRepository.SharedCreator creator : shared) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(9), dp(10), dp(9));
            row.setBackground(sharedCreatorRowBackground());
            String creatorName = creator.name.isEmpty() ? creator.key : creator.name;
            row.setContentDescription("Open creator " + creatorName);

            ImageView avatar = new ImageView(this);
            ProfilePresentation.creatorArtwork(avatar, creator, true);
            row.addView(avatar, new LinearLayout.LayoutParams(dp(48), dp(48)));

            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams labelsParams = new LinearLayout.LayoutParams(0, -2, 1f);
            labelsParams.setMarginStart(dp(12));
            row.addView(labels, labelsParams);

            TextView name = text(creatorName, 14, AppearanceTheme.primaryText(this), true);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            labels.addView(name);

            TextView chevron = text("›", 28, AppearanceTheme.mutedText(ZeroChillPublicProfileActivity.this), false);
            chevron.setGravity(Gravity.CENTER);
            row.addView(chevron, new LinearLayout.LayoutParams(dp(32), dp(44)));

            row.setOnClickListener(v -> {
                dialog.dismiss();
                openSharedCreator(creator);
            });
            ZeroChillMotion.installPressFeedback(row);

            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.bottomMargin = dp(8);
            rows.addView(row, rowParams);
        }

        TextView close = secondaryButton("CLOSE");
        close.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(-1, dp(48));
        closeParams.topMargin = dp(6);
        sheet.addView(close, closeParams);

        dialog.setContentView(host);
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0.68f;
            window.setAttributes(attributes);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
    }

    private void openSharedCreator(ZeroChillSocialRepository.SharedCreator creator) {
        if (creator == null) return;
        NativeContentItem item = creator.galleryItem();
        if (item != null) startActivity(NativeFeedBrowserActivity.createCreatorGallery(this, item));
    }

    private GradientDrawable sharedSheetBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(AppearanceTheme.floating(ZeroChillPublicProfileActivity.this));
        background.setCornerRadius(dp(24));
        background.setStroke(dp(1), AppearanceTheme.outline(ZeroChillPublicProfileActivity.this));
        return background;
    }

    private GradientDrawable sharedCreatorRowBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(AppearanceTheme.surface(ZeroChillPublicProfileActivity.this));
        background.setCornerRadius(dp(16));
        background.setStroke(dp(1), AppearanceTheme.outline(ZeroChillPublicProfileActivity.this));
        return background;
    }

    private boolean sameRequest(String account, String target) {
        return !isFinishing() && !isDestroyed() && currentProfile != null
                && target.equals(currentProfile.userId)
                && account.equals(ZeroChillSessionStore.currentUserId(this));
    }

    private void confirmBlock(boolean block) {
        if (currentProfile == null) return;
        String account = ZeroChillSessionStore.currentUserId(this);
        String target = currentProfile.userId;
        String username = SocialUi.name(currentProfile.displayName, currentProfile.username);
        new ZeroChillDialog.Builder(this).destructive()
                .setTitle(block ? "Block " + username + "?" : "Unblock " + username + "?")
                .setMessage(block
                        ? "You won't be able to message each other while blocked."
                        : "You and this user will be able to message each other again.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(block ? "Block" : "Unblock", (dialog, which) ->
                        ZeroChillSocialRepository.setBlocked(
                                this,
                                target,
                                block,
                                (value, error) -> runOnUiThread(() -> {
                                    if (!sameRequest(account, target)) return;
                                    if (error != null) {
                                        ZeroChillToast.makeText(this, error.getMessage(), ZeroChillToast.LENGTH_LONG).show();
                                        return;
                                    }
                                    blockEpoch++;
                                    updateBlockState(Boolean.TRUE.equals(value));
                                    if (!blockedByMe) loadProfile();
                                    ZeroChillToast.makeText(
                                            this,
                                            blockedByMe ? "User blocked." : "User unblocked.",
                                            ZeroChillToast.LENGTH_SHORT
                                    ).show();
                                })
                        ))
                .show();
    }

    private void showReportDialog() {
        if (currentProfile == null) return;
        String[] reasons = {"Spam", "Harassment", "Other"};
        new ZeroChillDialog.Builder(this)
                .setTitle("Report " + SocialUi.name(currentProfile.displayName, currentProfile.username))
                .setItems(reasons, (dialog, which) -> {
                    String reason = which == 0 ? "spam" : which == 1 ? "harassment" : "other";
                    ZeroChillSocialRepository.reportUser(
                            this,
                            currentProfile.userId,
                            reason,
                            (ok, error) -> runOnUiThread(() -> ZeroChillToast.makeText(
                                    this,
                                    error == null ? "Report submitted." : error.getMessage(),
                                    error == null ? ZeroChillToast.LENGTH_SHORT : ZeroChillToast.LENGTH_LONG
                            ).show())
                    );
                })
                .show();
    }

    private TextView secondaryButton(String label) {
        TextView view = text(label, 14, AppearanceTheme.primaryText(ZeroChillPublicProfileActivity.this), true);
        SecondaryScreenChrome.quietAction(view);
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }

    private void showError(String message) {
        currentProfile = null;
        content.removeAllViews();
        TextView error = text(
                message == null || message.trim().isEmpty() ? "This profile is unavailable." : message,
                14,
                ZeroChillUi.color(this, R.color.zc_text_secondary),
                false
        );
        content.addView(error);
    }

    private void showBusy(boolean busy) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        content.setVisibility(busy ? View.INVISIBLE : View.VISIBLE);
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, android.graphics.Typeface.BOLD);
        return view;
    }

    private String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
