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

/** ShitTok's on-demand central menu. Does not own, resize, pause or recreate a player. */
final class ShitTokShareSheet extends BottomSheetDialog {
    static final class Actions {
        Runnable notInterested, autoScroll, blockCreator, report, details, download, mute;
        String muteLabel;
        boolean autoScrollOn, canBlock;
    }
    private final Activity activity;
    private final NativeContentItem item;
    private final CrazyShitRepository.StreamInfo stream;
    private final SharedContentReference reference;
    private final LinearLayout content;
    private final TextView progressText, cancel, recipientBack;
    private final ImageView recipientSearch;
    private final ProgressBar progress;
    private ShitTokVideoShare.Job preparation;
    private LinearLayout autoScrollTile, blockTile;
    private final Actions actions;
    private SocialShareRecipientsView recipients;
    private boolean sendingToMembers;

    ShitTokShareSheet(Activity activity, NativeContentItem item,
                     CrazyShitRepository.StreamInfo stream, Actions actions) {
        this(activity, item, stream, actions,
                SharedContentReference.shittok(SocialVideoReference.fromItem(item)));
    }

    static void attach(View view, java.util.function.Supplier<SharedContentReference> reference) {
        view.setOnLongClickListener(anchor -> {
            Activity activity = activity(anchor);
            if (activity == null) return false;
            share(activity, reference.get());
            return true;
        });
    }

    private static Activity activity(View view) {
        Context context = view.getContext();
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    static void share(Activity activity, NativeContentItem item) {
        share(activity, SharedContentReference.fromItem(item));
    }

    static void share(Activity activity, SharedContentReference reference) {
        new ShitTokShareSheet(activity, reference).show();
    }

    ShitTokShareSheet(Activity activity, SharedContentReference reference) {
        this(activity, null, null, null, reference);
    }

    private ShitTokShareSheet(Activity activity, NativeContentItem item,
                              CrazyShitRepository.StreamInfo stream, Actions actions,
                              SharedContentReference reference) {
        super(activity);
        this.activity = activity;
        this.reference = reference;
        this.actions = actions;
        this.item = item;
        this.stream = stream;
        setDismissWithAnimation(true);
        LinearLayout panel = new LinearLayout(activity) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int limit = (int) (activity.getResources().getDisplayMetrics().heightPixels
                        * (recipients == null ? .65f : .85f));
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
        scroll.addView(root);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        if (reference == null && (actions == null || !ZeroChillSessionStore.currentUserId(activity).isEmpty())) {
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
            root.addView(recipients, new LinearLayout.LayoutParams(-1, -2));
            recipientSearch.setVisibility(View.VISIBLE);
            title.setText("Send to");
            title.setGravity(Gravity.CENTER);
        }
        root.addView(content, new LinearLayout.LayoutParams(-1, -2));
        if (actions != null || reference != null) section("SHARE");
        LinearLayout external = row();
        external.setPadding(0, dp(3), 0, dp(2));
        if (actions != null || reference != null) {
            addExternal(external, R.drawable.ic_shittok_rail_share, actions == null ? "Share Link" : "Share Video",
                    actions == null ? this::shareLink : () -> prepareVideo(null));
            addExternal(external, android.R.drawable.ic_menu_set_as, "Copy Link", this::copyLink);
        }
        HorizontalScrollView externalScroll = new HorizontalScrollView(activity);
        externalScroll.setHorizontalScrollBarEnabled(false);
        externalScroll.setFillViewport(true);
        externalScroll.addView(external);
        content.addView(externalScroll);
        progressText = text("", 12, AppearanceTheme.accent(activity));
        progressText.setVisibility(View.GONE);
        content.addView(progressText);
        progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(AppearanceTheme.accent(activity)));
        progress.setVisibility(View.GONE);
        content.addView(progress, new LinearLayout.LayoutParams(-1, dp(4)));
        cancel = text("Cancel preparation", 14, AppearanceTheme.accent(activity));
        cancel.setGravity(Gravity.CENTER);
        cancel.setMinHeight(dp(36));
        cancel.setVisibility(View.GONE);
        cancel.setOnClickListener(v -> {
            cancelPreparation();
            showStatus("Preparation canceled.");
        });
        content.addView(cancel);

        if (actions != null) addVideoActions();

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
        HorizontalScrollView actionScroll = new HorizontalScrollView(activity);
        actionScroll.setHorizontalScrollBarEnabled(false);
        actionScroll.setFillViewport(true);
        actionScroll.addView(actionRow);
        content.addView(actionScroll);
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

    private void prepareVideo(String target) {
        if (preparation != null) return;
        recipientSearch.setEnabled(false);
        showStatus("Preparing video…");
        progress.setIndeterminate(true);
        progress.setVisibility(View.VISIBLE);
        cancel.setVisibility(View.VISIBLE);
        preparation = ShitTokVideoShare.prepare(activity, item, stream, new ShitTokVideoShare.Callback() {
            @Override public void onProgress(long bytes, long total) {
                if (!usable()) return;
                progress.setIndeterminate(total <= 0);
                if (total > 0) progress.setProgress((int) (bytes * 100 / total));
                showStatus("Preparing video · " + (bytes / 1024 / 1024) + " MB");
            }
            @Override public void onReady(ShitTokVideoShare.Result result) {
                preparation = null;
                recipientSearch.setEnabled(!sendingToMembers);
                progress.setVisibility(View.GONE);
                cancel.setVisibility(View.GONE);
                if (!usable()) return;
                showStatus("Video ready to share.");
                if (ShitTokVideoShare.launch(activity, result, target)) dismiss();
            }
            @Override public void onError(String error) {
                preparation = null;
                recipientSearch.setEnabled(!sendingToMembers);
                progress.setVisibility(View.GONE);
                cancel.setVisibility(View.GONE);
                if (usable()) showStatus(error);
            }
        });
    }

    private void shareLink() {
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

    static void copyLink(Activity activity, NativeContentItem item) {
        SharedContentReference reference = SharedContentReference.fromItem(item);
        boolean copied = reference != null && copy(activity, "Source link", reference.externalUrl());
        if (!copied || android.os.Build.VERSION.SDK_INT < 33) {
            ZeroChillToast.makeText(activity, copied ? "Source link copied."
                    : "This item has no shareable source link.", ZeroChillToast.LENGTH_SHORT).show();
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
        TextView label = text(title, 14, Color.WHITE);
        label.setTypeface(null, Typeface.BOLD);
        label.setPadding(0, dp(8), 0, dp(4));
        content.addView(label);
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
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(Math.round(144 * scale)), -2, 1f);
        if (container.getChildCount() > 0) params.leftMargin = dp(8);
        container.addView(button, params);
    }
    private LinearLayout addAction(LinearLayout row, int icon, String label, Runnable action) {
        LinearLayout tile = tile(icon, label, action == null ? null : () -> {
            if (sendingToMembers) return;
            dismiss();
            action.run();
        });
        addTile(row, tile, 60);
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
        tile.addView(image, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView text = text(label.replace(" · ", "\n"), 10, Color.WHITE);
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
