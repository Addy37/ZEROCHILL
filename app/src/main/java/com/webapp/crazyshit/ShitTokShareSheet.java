package com.webapp.crazyshit;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import java.util.List;

/** Shared media and account actions. The sheet never owns the player. */
final class ShitTokShareSheet extends BottomSheetDialog {
    static final class Actions {
        Runnable notInterested, autoScroll, clearView, blockCreator, report, details, download, mute;
        String muteLabel;
        boolean autoScrollOn, canBlock;
    }
    private final Activity activity;
    private final NativeContentItem item;
    private final CrazyShitRepository.StreamInfo stream;
    private final SharedContentReference reference;
    private final boolean showCollection;
    private final LinearLayout content, shareContent;
    private final TextView progressText, cancel, recipientBack, linkFallback;
    private final ImageView recipientSearch;
    private final ProgressBar progress;
    private ShitTokVideoShare.Job preparation;
    private LinearLayout autoScrollTile, blockTile;
    private final Actions actions;
    private SocialShareRecipientsView recipients;
    private boolean sendingToMembers;
    private LinearLayout originActions;
    private final int originActionPosition;

    ShitTokShareSheet(Activity activity, NativeContentItem item,
                     CrazyShitRepository.StreamInfo stream, Actions actions) {
        this(activity, item, stream, actions,
                SharedContentReference.shittok(SocialVideoReference.fromItem(item)));
    }

    static void attach(View view, java.util.function.Supplier<NativeContentItem> item) {
        view.setOnLongClickListener(anchor -> {
            Activity activity = activity(anchor);
            if (activity == null) return false;
            share(activity, item.get());
            return true;
        });
    }

    static Activity activity(View view) {
        Context context = view.getContext();
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    static void share(Activity activity, NativeContentItem item) {
        share(activity, item, null);
    }

    static void share(Activity activity, NativeContentItem item, CrazyShitRepository.StreamInfo stream,
                      VideoActionSheet.Section... sections) {
        open(activity, item, stream, SharedContentReference.fromItem(item), sections);
    }

    static void share(Activity activity, SharedContentReference reference, VideoActionSheet.Section... sections) {
        open(activity, reference == null ? null : reference.item(), null, reference, sections);
    }

    static ShitTokShareSheet open(Activity activity, NativeContentItem item, CrazyShitRepository.StreamInfo stream,
                                 SharedContentReference reference, VideoActionSheet.Section... sections) {
        if (activity.isFinishing() || activity.isDestroyed()) return null;
        ShitTokShareSheet sheet = new ShitTokShareSheet(activity, item, stream, null, reference, sections);
        sheet.show();
        return sheet;
    }

    ShitTokShareSheet(Activity activity, SharedContentReference reference) {
        this(activity, reference == null ? null : reference.item(), null, null, reference);
    }

    private ShitTokShareSheet(Activity activity, NativeContentItem item,
                              CrazyShitRepository.StreamInfo stream, Actions actions,
                              SharedContentReference reference, VideoActionSheet.Section... sections) {
        super(activity);
        this.activity = activity;
        this.reference = reference;
        showCollection = reference != null && reference.kind == SharedContentReference.Kind.SHOW;
        this.actions = actions;
        this.item = item;
        this.stream = stream;
        setDismissWithAnimation(true);
        android.content.res.Configuration configuration = activity.getResources().getConfiguration();
        boolean split = reference != null && !ZeroChillSessionStore.currentUserId(activity).isEmpty()
                && configuration.screenWidthDp >= 600
                && configuration.screenWidthDp > configuration.screenHeightDp
                && configuration.fontScale <= 1.3f;
        LinearLayout panel = new LinearLayout(activity) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int limit = (int) (activity.getResources().getDisplayMetrics().heightPixels
                        * (split && recipients != null && !recipients.isSearchMode() ? .94f : recipients == null ? .65f : .85f));
                if (View.MeasureSpec.getMode(heightSpec) != View.MeasureSpec.UNSPECIFIED)
                    limit = Math.min(limit, View.MeasureSpec.getSize(heightSpec));
                super.onMeasure(widthSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST));
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(6), dp(12), dp(8));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.BLACK);
        float r = dp(24);
        background.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        panel.setBackground(background);
        panel.setClipToOutline(true);
        View handle = new View(activity);
        handle.setBackground(round(0xFF45454D, 3));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(36), dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.bottomMargin = dp(4);
        panel.addView(handle, hp);
        LinearLayout header = row();
        recipientSearch = new ImageView(activity);
        recipientSearch.setImageResource(R.drawable.ic_nav_search);
        recipientSearch.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        recipientSearch.setPadding(dp(12), dp(12), dp(12), dp(12));
        recipientSearch.setContentDescription("Search recipients");
        recipientSearch.setFocusable(true);
        recipientSearch.setVisibility(View.GONE);
        recipientSearch.setOnClickListener(v -> setRecipientSearchMode(true));
        ZeroChillMotion.installPressFeedback(recipientSearch);
        header.addView(recipientSearch, new LinearLayout.LayoutParams(dp(48), dp(48)));
        recipientBack = text("‹", 32, Color.WHITE);
        recipientBack.setGravity(Gravity.CENTER);
        recipientBack.setContentDescription("Back to share actions");
        recipientBack.setFocusable(true);
        recipientBack.setVisibility(View.GONE);
        recipientBack.setOnClickListener(v -> setRecipientSearchMode(false));
        ZeroChillMotion.installPressFeedback(recipientBack);
        header.addView(recipientBack, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("Share & actions", 18, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = text("✕", 20, 0xFFBDBDC6);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Close share menu");
        close.setOnClickListener(v -> dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        panel.addView(header);

        NestedScrollView scroll = new NestedScrollView(activity);
        scroll.setFillViewport(false);
        LinearLayout root = column();
        content = column();
        shareContent = split ? column() : content;
        LinearLayout top = split ? row() : root;
        if (split) {
            top.setGravity(Gravity.TOP);
            root.addView(top, new LinearLayout.LayoutParams(-1, -2));
        }
        scroll.addView(root);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        boolean photo = item != null && item.isImage();
        boolean mediaReference = reference == null || reference.kind == SharedContentReference.Kind.PHOTO
                || reference.kind == SharedContentReference.Kind.VIDEO;
        boolean fileShare = actions != null || mediaReference && item != null && (photo || item.isVideo())
                && (ShitTokVideoShare.supportsUrl(item.url) || reference != null
                        || stream != null && ShitTokVideoShare.supportsUrl(stream.mediaUrl));
        if (!fileShare && reference == null && sections.length > 0) title.setText("Actions");
        if (reference == null && (actions == null && !fileShare && sections.length == 0
                || actions != null && !ZeroChillSessionStore.currentUserId(activity).isEmpty())) {
            root.addView(text(actions == null ? "This item has no shareable source link."
                            : "This source doesn’t provide a shareable video page.",
                    12, AppearanceTheme.secondaryText(activity)));
        }
        if (reference != null && !ZeroChillSessionStore.currentUserId(activity).isEmpty()) {
            recipients = new SocialShareRecipientsView(activity, reference, this::usable, this::dismiss, sending -> {
                sendingToMembers = sending;
                close.setEnabled(!sending);
                recipientBack.setEnabled(!sending);
                recipientSearch.setEnabled(!sending && preparation == null);
                setCancelable(!sending);
                getBehavior().setDraggable(!sending);
                if (sending) cancelPreparation();
            });
            top.addView(recipients, split
                    ? new LinearLayout.LayoutParams(0, -2, 1f)
                    : new LinearLayout.LayoutParams(-1, -2));
            recipientSearch.setVisibility(View.VISIBLE);
            title.setText("Send to");
            title.setGravity(Gravity.CENTER);
        }
        if (split) {
            LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -2, 1f);
            right.setMarginStart(dp(12));
            top.addView(shareContent, right);
        }
        if (showCollection && !android.text.TextUtils.isEmpty(reference.title)) {
            TextView subject = text(reference.title, 16, AppearanceTheme.accent(activity));
            subject.setMaxLines(2);
            subject.setEllipsize(android.text.TextUtils.TruncateAt.END);
            subject.setPadding(dp(4), dp(6), dp(4), dp(6));
            subject.setTypeface(null, Typeface.BOLD);
            shareContent.addView(subject, new LinearLayout.LayoutParams(-1, -2));
        }
        root.addView(content, new LinearLayout.LayoutParams(-1, -2));
        if (fileShare || reference != null) section(shareContent, "SHARE");
        LinearLayout external = split ? column() : row();
        external.setPadding(0, dp(3), 0, dp(2));
        if (fileShare || reference != null) {
            addExternal(external, R.drawable.ic_shittok_rail_share,
                    fileShare ? photo ? "Share Photo" : "Share Video" : "Share Link",
                    fileShare ? this::prepareFile : this::shareLink);
        }
        if (actions != null || reference != null) {
            addExternal(external, android.R.drawable.ic_menu_set_as, "Copy Link", this::copyLink);
        }
        HorizontalScrollView externalScroll = new HorizontalScrollView(activity);
        externalScroll.setHorizontalScrollBarEnabled(false);
        externalScroll.setFillViewport(true);
        externalScroll.addView(external);
        if (external.getChildCount() > 0) {
            if (split) {
                externalScroll.removeView(external);
                shareContent.addView(external, new LinearLayout.LayoutParams(-1, -2));
            } else {
                shareContent.addView(externalScroll);
            }
        }
        progressText = text("", 12, AppearanceTheme.accent(activity));
        progressText.setVisibility(View.GONE);
        shareContent.addView(progressText);
        progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(AppearanceTheme.accent(activity)));
        progress.setVisibility(View.GONE);
        shareContent.addView(progress, new LinearLayout.LayoutParams(-1, dp(4)));
        cancel = text("Cancel preparation", 14, AppearanceTheme.accent(activity));
        cancel.setGravity(Gravity.CENTER);
        cancel.setMinHeight(dp(36));
        cancel.setVisibility(View.GONE);
        cancel.setOnClickListener(v -> {
            cancelPreparation();
            showStatus("Preparation canceled.");
        });
        shareContent.addView(cancel);
        linkFallback = text("Share Link", 14, AppearanceTheme.accent(activity));
        linkFallback.setContentDescription("Share source link instead");
        linkFallback.setGravity(Gravity.CENTER);
        linkFallback.setMinHeight(dp(48));
        linkFallback.setVisibility(View.GONE);
        linkFallback.setOnClickListener(v -> shareLink());
        ZeroChillMotion.installPressFeedback(linkFallback);
        shareContent.addView(linkFallback);

        if (actions != null) addVideoActions();
        originActionPosition = shareContent.getChildCount();
        addContextActions(sections);

        // Re-measure after insets and font/width changes; a fixed pre-inset height clips labels.
        setContentView(panel, new ViewGroup.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));
        ViewCompat.setOnApplyWindowInsetsListener(panel, (v, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            int bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout()).bottom;
            panel.setPadding(dp(12) + safe.left, dp(6), dp(12) + safe.right, dp(8) + bottom);
            return insets;
        });
    }

    void setOriginActions(List<VideoActionSheet.Action> actions, boolean checkingOrigin) {
        if (originActions == null) {
            if (actions.isEmpty() && !checkingOrigin) return;
            originActions = column();
            shareContent.addView(originActions, originActionPosition);
        }
        originActions.removeAllViews();
        if (checkingOrigin) {
            TextView status = text("Finding original destination…", 14, AppearanceTheme.secondaryText(activity));
            status.setPadding(dp(12), dp(8), dp(12), dp(8));
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            originActions.addView(status);
        }
        for (VideoActionSheet.Action action : actions) {
            String label = action.subtitle.isEmpty() ? action.title : action.title + "\n" + action.subtitle;
            addExternal(originActions, action.iconRes, label, () -> {
                dismiss();
                action.run.run();
            });
        }
    }

    private void addVideoActions() {
        section("VIDEO ACTIONS");
        LinearLayout actionRow = row();
        if (actions.autoScroll != null) {
            autoScrollTile = tile(R.drawable.ic_shittok_auto_scroll, "", () -> {
                if (sendingToMembers) return;
                actions.autoScroll.run();
                actions.autoScrollOn = !actions.autoScrollOn;
                updateAutoScroll();
            });
            addTile(actionRow, autoScrollTile, 60);
            updateAutoScroll();
        }
        if (actions.clearView != null) {
            addAction(actionRow, R.drawable.ic_action_hide, "Clear view", actions.clearView);
        }
        if (actions.notInterested != null) {
            addAction(actionRow, R.drawable.ic_shittok_not_interested, "Not Interested", actions.notInterested);
        }
        if (actions.blockCreator != null) {
            blockTile = addAction(actionRow, R.drawable.ic_shittok_block_creator, "Block Creator", actions.blockCreator);
            updateCanBlock(actions.canBlock);
        }
        if (actions.download != null) {
            addAction(actionRow, R.drawable.ic_shittok_rail_download, "Download video", actions.download);
        }
        if (actions.mute != null) {
            addAction(actionRow, R.drawable.ic_shittok_rail_volume_on, actions.muteLabel, actions.mute);
        }
        addAction(actionRow, R.drawable.ic_shittok_report, "Report", actions.report);
        addAction(actionRow, android.R.drawable.ic_menu_info_details, "Details", actions.details);
        addActionRow(actionRow);
    }

    private void addContextActions(VideoActionSheet.Section[] sections) {
        java.util.Set<String> labels = new java.util.HashSet<>();
        LinearLayout row = row();
        for (VideoActionSheet.Section group : sections) {
            for (VideoActionSheet.Action action : group.actions) {
                if (action != null && labels.add(action.title)) {
                    View tile = addAction(row, action.iconRes, action.title, action.run);
                    if (!android.text.TextUtils.isEmpty(action.subtitle))
                        androidx.appcompat.widget.TooltipCompat.setTooltipText(tile, action.subtitle);
                }
            }
        }
        if (row.getChildCount() == 0) return;
        section(contextActionTitle());
        addActionRow(row);
    }

    private String contextActionTitle() {
        if (reference != null) {
            switch (reference.kind) {
                case VIDEO: return "VIDEO ACTIONS";
                case PHOTO: return "PHOTO ACTIONS";
                case ALBUM: return "ALBUM ACTIONS";
                case CREATOR: return "CREATOR ACTIONS";
                case SHOW: return "SHOW ACTIONS";
                case COLLECTION: return "COLLECTION ACTIONS";
                case PROFILE: return "PROFILE ACTIONS";
            }
        }
        if (item != null && item.isImage()) return "PHOTO ACTIONS";
        if (item != null && item.isVideo()) return "VIDEO ACTIONS";
        return "ACTIONS";
    }

    private void addActionRow(LinearLayout row) {
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scroll.addView(row);
        content.addView(scroll);
    }

    void prependPreview(View preview) {
        shareContent.addView(preview, 0, new LinearLayout.LayoutParams(-1, -2));
    }

    @Override public void show() {
        super.show();
        Window window = getWindow();
        if (window != null) {
            window.setNavigationBarColor(Color.BLACK);
            androidx.core.view.WindowCompat.getInsetsController(window, window.getDecorView())
                    .setAppearanceLightNavigationBars(false);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        View bottom = findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (bottom != null) bottom.setBackgroundColor(Color.TRANSPARENT);
        getBehavior().setSkipCollapsed(true);
        getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        if (recipients != null) recipients.load();
    }

    private void setRecipientSearchMode(boolean expanded) {
        if (recipients == null || sendingToMembers || preparation != null
                || recipients.isSearchMode() == expanded) return;
        recipientSearch.setVisibility(expanded ? View.GONE : View.VISIBLE);
        recipientBack.setVisibility(expanded ? View.VISIBLE : View.GONE);
        content.setVisibility(expanded ? View.GONE : View.VISIBLE);
        if (shareContent != content) shareContent.setVisibility(expanded ? View.GONE : View.VISIBLE);
        recipients.setSearchMode(expanded);
    }

    boolean hasShareDraft() {
        return recipients != null && recipients.hasDraft();
    }

    @Override public void dismiss() {
        if (!sendingToMembers) dismissFromHost();
    }

    @Override public void cancel() {
        if (sendingToMembers) return;
        cancelPreparation();
        super.cancel();
    }

    void dismissFromHost() {
        cancelPreparation();
        super.dismiss();
    }

    private boolean usable() {
        return isShowing() && !activity.isFinishing() && !activity.isDestroyed();
    }

    private void cancelPreparation() {
        if (preparation != null) preparation.cancel();
        preparation = null;
        recipientSearch.setEnabled(!sendingToMembers);
        if (progress != null) progress.setVisibility(View.GONE);
        if (cancel != null) cancel.setVisibility(View.GONE);
    }

    private void prepareFile() {
        if (preparation != null) return;
        String kind = item.isImage() ? "photo" : "video";
        recipientSearch.setEnabled(false);
        linkFallback.setVisibility(View.GONE);
        showStatus("Preparing " + kind + "…");
        progress.setIndeterminate(true);
        progress.setVisibility(View.VISIBLE);
        cancel.setVisibility(View.VISIBLE);
        preparation = ShitTokVideoShare.prepare(activity, item, stream, new ShitTokVideoShare.Callback() {
            @Override public void onProgress(long bytes, long total) {
                if (!usable()) return;
                progress.setIndeterminate(total <= 0);
                if (total > 0) progress.setProgress((int) (bytes * 100 / total));
                showStatus("Preparing " + kind + " · " + (bytes / 1024 / 1024) + " MB");
            }
            @Override public void onReady(ShitTokVideoShare.Result result) {
                preparation = null;
                recipientSearch.setEnabled(!sendingToMembers);
                progress.setVisibility(View.GONE);
                cancel.setVisibility(View.GONE);
                if (!usable()) return;
                showStatus("File ready to share.");
                if (ShitTokVideoShare.launch(activity, result, null)) dismiss();
                else if (reference != null) linkFallback.setVisibility(View.VISIBLE);
            }
            @Override public void onError(String error) {
                preparation = null;
                recipientSearch.setEnabled(!sendingToMembers);
                progress.setVisibility(View.GONE);
                cancel.setVisibility(View.GONE);
                if (usable()) {
                    showStatus(error);
                    if (reference != null) linkFallback.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    private void shareLink() {
        if (!usable() || sendingToMembers || reference == null) return;
        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_SUBJECT, reference.title)
                .putExtra(android.content.Intent.EXTRA_TEXT, reference.externalUrl());
        try {
            activity.startActivity(android.content.Intent.createChooser(send, "Share link"));
            dismiss();
        } catch (android.content.ActivityNotFoundException unavailable) {
            showStatus("No app is available to share this link.");
        }
    }

    private void copyLink() {
        showStatus(copy(activity, actions == null ? "Source link" : "Video source link",
                actions == null ? reference.externalUrl() : item.url)
                ? "Source link copied." : "Clipboard is unavailable.");
    }

    private static boolean copy(Activity activity, String label, String url) {
        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || url.isEmpty()) return false;
        clipboard.setPrimaryClip(ClipData.newPlainText(label, url));
        return true;
    }

    private void showStatus(String message) {
        progressText.setText(message);
        progressText.setVisibility(View.VISIBLE);
    }

    private void section(String title) {
        section(content, title);
    }

    private void section(LinearLayout target, String title) {
        TextView label = text(title, 14, Color.WHITE);
        label.setTypeface(null, Typeface.BOLD);
        label.setPadding(0, dp(8), 0, dp(4));
        target.addView(label);
    }
    boolean isFor(String url) { return item.url.equals(url); }

    void updateCanBlock(boolean canBlock) {
        actions.canBlock = canBlock;
        if (blockTile == null) return;
        blockTile.setEnabled(canBlock && actions.blockCreator != null);
        blockTile.setAlpha(blockTile.isEnabled() ? 1f : .4f);
    }
    private void updateAutoScroll() {
        String label = "Auto Scroll · " + (actions.autoScrollOn ? "ON" : "OFF");
        autoScrollTile.setContentDescription(label);
        ((TextView) autoScrollTile.getChildAt(1)).setText(label.replace(" · ", "\n"));
        ImageView icon = (ImageView) autoScrollTile.getChildAt(0);
        icon.setImageTintList(ColorStateList.valueOf(actions.autoScrollOn
                ? Color.BLACK : AppearanceTheme.accent(activity)));
        icon.setBackground(round(actions.autoScrollOn ? AppearanceTheme.accent(activity) : 0xFF17171B, 24));
        autoScrollTile.setSelected(actions.autoScrollOn);
    }
    private void addExternal(LinearLayout container, int icon, String label, Runnable action) {
        // The two primary sharing choices are wide buttons, not another icon-only action row.
        LinearLayout button = row();
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPadding(dp(12), dp(10), dp(12), dp(10));
        button.setMinimumHeight(dp(52));
        button.setBackground(round(0xFF1B1923, 16));

        ImageView image = new ImageView(activity);
        image.setImageResource(icon);
        image.setImageTintList(ColorStateList.valueOf(AppearanceTheme.accent(activity)));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(dp(20), dp(20));
        imageParams.rightMargin = dp(10);
        button.addView(image, imageParams);

        TextView text = text(label, 14, Color.WHITE);
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setMaxLines(2);
        button.addView(text, new LinearLayout.LayoutParams(-2, -2));
        button.setContentDescription(label);
        button.setFocusable(true);
        button.setOnClickListener(v -> { if (!sendingToMembers) action.run(); });
        ZeroChillMotion.installPressFeedback(button);

        // Fill the available width at normal text size; scroll rather than clip at large font scales.
        float scale = Math.max(1f, activity.getResources().getConfiguration().fontScale);
        boolean stacked = container.getOrientation() == LinearLayout.VERTICAL;
        LinearLayout.LayoutParams params = stacked
                ? new LinearLayout.LayoutParams(-1, -2)
                : new LinearLayout.LayoutParams(dp(Math.round(144 * scale)), -2, 1f);
        if (container.getChildCount() > 0) {
            if (stacked) params.topMargin = dp(4);
            else params.setMarginStart(dp(8));
        }
        container.addView(button, params);
    }
    private LinearLayout addAction(LinearLayout row, int icon, String label, Runnable action) {
        LinearLayout tile = tile(icon, label, action == null ? null : () -> {
            if (sendingToMembers) return;
            dismiss();
            action.run();
        });
        addTile(row, tile, showCollection ? 76 : 60);
        return tile;
    }
    private void addTile(LinearLayout row, LinearLayout tile, int width) {
        float scale = Math.max(1f, activity.getResources().getConfiguration().fontScale);
        tile.setMinimumHeight(dp(70));
        row.addView(tile, new LinearLayout.LayoutParams(dp(Math.round(width * scale)), -2, 1));
    }
    private LinearLayout tile(int icon, String label, Runnable action) {
        LinearLayout tile = column();
        tile.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tile.setPadding(dp(2), dp(2), dp(2), dp(2));
        ImageView image = new ImageView(activity);
        image.setImageResource(icon);
        image.setImageTintList(ColorStateList.valueOf(AppearanceTheme.accent(activity)));
        image.setPadding(dp(8), dp(8), dp(8), dp(8));
        image.setBackground(round(0xFF17171B, 24));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = dp(showCollection ? 42 : 36);
        tile.addView(image, new LinearLayout.LayoutParams(size, size));
        TextView text = text(label.replace(" · ", "\n"), showCollection ? 12 : 10, Color.WHITE);
        text.setGravity(Gravity.CENTER);

        text.setPadding(0, dp(3), 0, 0);
        tile.addView(text, new LinearLayout.LayoutParams(-1, -2));
        tile.setContentDescription(label);
        tile.setFocusable(action != null);
        tile.setEnabled(action != null);
        tile.setAlpha(action == null ? .4f : 1f);
        if (action != null) tile.setOnClickListener(v -> action.run());
        ZeroChillMotion.installPressFeedback(tile);
        return tile;
    }
    private LinearLayout column() {
        LinearLayout view = new LinearLayout(activity);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    private LinearLayout row() {
        LinearLayout view = new LinearLayout(activity);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }
    private TextView text(String value, int size, int color) {
        return BrowseUi.text(activity, value, size, color);
    }
    private GradientDrawable round(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }
    private int dp(int value) { return BrowseUi.dp(activity, value); }
}
