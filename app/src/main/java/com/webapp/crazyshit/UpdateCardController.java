package com.webapp.crazyshit;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.util.Locale;

/** Expanded update details and the matching Live Dock transfer belong to the same host. */
@SuppressLint("SetTextI18n")
final class UpdateCardController {
    interface Action {
        void run();
    }

    private final Activity activity;
    private final MaterialCardView card;
    private final AlertDialog sheet;
    private final ImageView icon;
    private final int accent;
    private final LinearLayout content;
    private final TextView eyebrow;
    private final TextView title;
    private final TextView body;
    private final TextView percent;
    private final ProgressBar progress;
    private final LinearLayout actions;
    private final MaterialButton primary;
    private final MaterialButton secondary;

    private DockItem transfer;
    private boolean downloading;
    private boolean hidden;
    private boolean closed;

    UpdateCardController(Activity activity) {
        this.activity = activity;
        DockTheme theme = DockTheme.read(activity);
        accent = theme.getAccent();
        int base = theme.getStyle() == DockStyle.OLED ? Color.BLACK : AppearanceTheme.surface(activity);
        int radius = dp(12 + Math.round(15 * theme.getCorner()));
        card = new MaterialCardView(activity);
        ZeroChillUi.styleMaterialCard(card, R.dimen.zc_radius_medium);
        card.setRadius(radius);
        card.setCardBackgroundColor(Color.TRANSPARENT);
        card.setStrokeColor(ColorUtils.setAlphaComponent(accent, 42 + Math.round(theme.getGlow() * 78)));
        card.setStrokeWidth(dp(1));
        card.setCardElevation(0f);
        card.setTag("zerochill_update_card");

        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(18), dp(20), dp(10));

        LinearLayout branding = new LinearLayout(activity);
        branding.setGravity(Gravity.CENTER_VERTICAL);
        icon = new ImageView(activity);
        icon.setColorFilter(accent);
        icon.setBackground(BrowseUi.rounded(activity, ColorUtils.setAlphaComponent(accent, 36), 15));
        icon.setPadding(dp(10), dp(10), dp(10), dp(10));
        branding.addView(icon, dp(46), dp(46));
        LinearLayout brand = new LinearLayout(activity);
        brand.setPaddingRelative(dp(12), 0, 0, 0);
        TextView zero = text("ZERO", 18, Color.WHITE);
        zero.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        brand.addView(zero);
        brand.addView(text("CHILL", 18, accent));
        branding.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView close = new ImageView(activity);
        close.setImageResource(R.drawable.ic_more_close);
        close.setContentDescription("Close update details");
        close.setColorFilter(AppearanceTheme.secondaryText(activity));
        close.setPadding(dp(13), dp(13), dp(13), dp(13));
        close.setOnClickListener(v -> collapse());
        ZeroChillMotion.installPressFeedback(close);
        branding.addView(close, dp(48), dp(48));
        content.addView(branding, -1, -2);

        title = text("", 24, Color.WHITE);
        ZeroChillTypography.apply(title, ZeroChillTypography.Role.TITLE);
        ViewCompat.setAccessibilityHeading(title, true);
        title.setPadding(0, dp(16), 0, 0);
        content.addView(title, -1, -2);

        eyebrow = text("", 13, ColorUtils.blendARGB(accent, Color.WHITE, .25f));
        eyebrow.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        eyebrow.setPadding(0, dp(4), 0, 0);
        content.addView(eyebrow, -1, -2);

        body = text("", 15, AppearanceTheme.secondaryText(activity));
        body.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyParams.topMargin = dp(18);
        content.addView(body, bodyParams);

        percent = text("", 15, accent);
        percent.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        percent.setGravity(Gravity.END);
        percent.setVisibility(View.GONE);
        LinearLayout.LayoutParams percentParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        percentParams.topMargin = dp(12);
        content.addView(percent, percentParams);

        progress = new ZeroChillProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgress(0);
        progress.setIndeterminate(false);
        progress.setProgressTintList(ColorStateList.valueOf(AppearanceTheme.accent(activity)));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(Color.rgb(47, 53, 61)));
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressParams =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(7));
        progressParams.topMargin = dp(6);
        content.addView(progress, progressParams);

        actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, dp(20), 0, 0);

        primary = button(true);
        secondary = button(false);
        actions.addView(primary, new LinearLayout.LayoutParams(-1, -2));
        actions.addView(secondary, new LinearLayout.LayoutParams(-1, -2));
        content.addView(actions);

        // Keep compact states compact, but allow longer descriptions and buttons to
        // scroll rather than expanding the modal beyond the visible phone screen.
        ScrollView scroll = new ScrollView(activity) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int maxHeight = Math.max(1,
                        Math.round(getResources().getDisplayMetrics().heightPixels * 0.80f));
                int parentMode = MeasureSpec.getMode(heightMeasureSpec);
                int parentMax = MeasureSpec.getSize(heightMeasureSpec);
                if (parentMode != MeasureSpec.UNSPECIFIED) {
                    maxHeight = Math.min(maxHeight, parentMax);
                }
                super.onMeasure(widthMeasureSpec,
                        MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
            }
        };
        GradientDrawable tint = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                ColorUtils.blendARGB(base, accent, .08f + theme.getGlow() * .22f), base, base});
        tint.setCornerRadius(radius);
        scroll.setBackground(tint);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // Preserve natural content height on ordinary screens and scroll when
        // even a short update exceeds the viewport on a very small display.
        card.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        sheet = new ZeroChillDialog.Builder(activity).setView(card).create();
        sheet.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        sheet.setOnCancelListener(d -> collapse());
        sheet.setCanceledOnTouchOutside(true);
    }

    void showAvailable(String version, String summary, Action download, Action later) {
        reset();
        heading(version, "Update available", R.drawable.ic_more_update);
        body.setText(displaySummary(summary));
        configureButton(primary, "Download update", download, true);
        configureButton(secondary, "Later", later, false);
        showCard();
    }

    void showDownloading(String version, int progressPercent, long downloadedBytes, long totalBytes,
                         Action cancel) {
        if (closed) return;
        int safe = totalBytes > 0L ? Math.max(0, Math.min(100, progressPercent)) : -1;
        if (!downloading) {
            reset();
            downloading = true;
            heading(version, "Downloading update", R.drawable.ic_action_download);
            configureButton(primary, "Keep browsing", this::collapse, true);
            configureButton(secondary, "Cancel", cancel, false);
            hidden = publishProgress(safe);
            if (hidden) sheet.dismiss();
            else showCard();
        } else if (transfer != null && transfer.percent != safe) {
            publishProgress(safe);
        }
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(safe < 0);
        if (safe >= 0) progress.setProgress(safe * 10);
        percent.setVisibility(safe < 0 ? View.GONE : View.VISIBLE);
        percent.setText(safe < 0 ? "" : safe + "%");
        body.setText(downloadDetail(downloadedBytes, totalBytes));
    }

    private boolean publishProgress(int value) {
        String label = value < 0 ? "Downloading update" : "Downloading update · " + value + "%";
        transfer = new DockItem(label, value, "View", this::expandTransfer, null, null, null,
                this::expandTransfer);
        return LiveDock.updateTransfer(activity, transfer);
    }

    void showPreparing(String version, Action cancel) {
        reset();
        downloading = true;
        heading(version, "Preparing update", R.drawable.ic_more_update);
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(true);
        body.setText("Verifying the update before Android installs it.");
        configureButton(primary, "Keep browsing", this::collapse, true);
        configureButton(secondary, "Cancel", cancel, false);
        showCard();
    }

    void showReady(String version, Action install, Action openDownloads) {
        if (closed) return;
        downloading = false;
        heading(version, "Ready to install", R.drawable.ic_save_sheet_check);
        body.setText("Android will ask you to confirm the installation.");
        percent.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        Runnable installNow = new Runnable() {
            @Override public void run() {
                if (closed || transfer == null || transfer.click != this) return;
                dismiss();
                install.run();
            }
        };
        configureButton(primary, "Install now", installNow::run, true);
        configureButton(secondary, "Open Downloads", openDownloads, false);
        transfer = DockItem.installReady(installNow, this::expandTransfer);
        LiveDock.updateTransfer(activity, transfer);
        if (!hidden) showCard();
    }

    void showInstallFallback(String version, Action openDownloads, Action retry) {
        reset();
        heading(version, "Install from Downloads", R.drawable.ic_action_download);
        body.setText("Android couldn't start the installer. Your APK is still in Downloads.");
        configureButton(primary, "Open Downloads", openDownloads, true);
        configureButton(secondary, "Try again", retry, false);
        showCard();
    }

    void showPreviewReady(String version, Action done) {
        reset();
        heading(version, "Preview complete", R.drawable.ic_save_sheet_check);
        body.setText("No APK was downloaded or installed.");
        configureButton(primary, "Done", done, true);
        secondary.setVisibility(View.GONE);
        showCard();
    }

    void showError(String version, Action retry, Action dismiss) {
        reset();
        heading(version, "Download failed", R.drawable.ic_more_update);
        body.setText("Your current version is unchanged. Check your connection and try again.");
        ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOWNLOAD, ZeroChillDiagnostics.Event.TRANSFER_FAILED);
        configureButton(primary, "Try again", retry, true);
        configureButton(secondary, "Dismiss", dismiss, false);
        showCard();
    }

    private void heading(String version, String label, int drawable) {
        icon.setImageResource(drawable);
        title.setText(label);
        eyebrow.setText("Version " + cleanVersion(version));
        card.getChildAt(0).scrollTo(0, 0);
    }

    private void reset() {
        downloading = hidden = false;
        clearTransfer();
        percent.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
    }

    boolean resumeTransfer() {
        if (closed || transfer == null) return false;
        LiveDock.updateTransfer(activity, transfer);
        return true;
    }

    boolean expandTransfer() {
        if (closed || transfer == null) return false;
        hidden = false;
        showCard();
        return true;
    }

    private void clearTransfer() {
        if (transfer == null) return;
        transfer = null;
        LiveDock.updateTransfer(activity, null);
    }

    private void collapse() {
        if (downloading) hidden = true;
        else clearTransfer();
        sheet.dismiss();
    }

    void dismiss() {
        clearTransfer();
        sheet.dismiss();
    }

    void detachImmediately() {
        closed = true;
        dismiss();
    }

    private void showCard() {
        if (closed || sheet.isShowing() || activity.isFinishing() || activity.isDestroyed()) return;
        ZeroChillDialog.anchorBottom(sheet, activity);
        sheet.show();
        ZeroChillDialog.anchorBottom(sheet, activity);
        card.animate().cancel();
        card.setTranslationY(0);
        if (ZeroChillMotion.animationsEnabled(activity)) {
            card.setTranslationY(dp(18));
            card.animate().translationY(0).setDuration(ZeroChillMotion.QUICK_MS)
                    .setInterpolator(ZeroChillMotion.EASE_OUT).start();
        }
    }

    private void configureButton(MaterialButton button, String label, Action action, boolean emphasized) {
        button.setVisibility(View.VISIBLE);
        button.setText(label);
        button.setOnClickListener(v -> {
            if (action != null) action.run();
        });
        button.setTextColor(emphasized ? AppearanceTheme.onAccent(activity) : AppearanceTheme.accent(activity));
        button.setBackgroundTintList(ColorStateList.valueOf(
                emphasized ? AppearanceTheme.accent(activity) : Color.TRANSPARENT
        ));
        button.setStrokeWidth(0);
        button.setStrokeColor(ColorStateList.valueOf(Color.rgb(65, 73, 84)));
        ZeroChillMotion.installPressFeedback(button);
    }

    private MaterialButton button(boolean emphasized) {
        MaterialButton button = new MaterialButton(activity);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setLetterSpacing(0f);
        button.setTypeface(Typeface.DEFAULT, emphasized ? Typeface.BOLD : Typeface.NORMAL);
        button.setMinWidth(0);
        button.setMinHeight(dp(48));
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setCornerRadius(dp(26));
        button.setPadding(dp(10), dp(12), dp(10), dp(12));
        if (emphasized) primaryStyle(button);
        return button;
    }

    private void primaryStyle(MaterialButton button) {
        button.setTextColor(AppearanceTheme.onAccent(activity));
        button.setBackgroundTintList(ColorStateList.valueOf(AppearanceTheme.accent(activity)));
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        return view;
    }

    static String displaySummary(String raw) {
        String summary = raw == null ? "" : raw.trim();
        if (summary.isEmpty()) return "A new ZEROCHILL update is available.";
        return summary.contains(" • ")
                ? "•  " + summary.replace(" • ", "\n\n•  ")
                : summary;
    }

    static String downloadDetail(long downloadedBytes, long totalBytes) {
        if (downloadedBytes < 0L) downloadedBytes = 0L;
        if (totalBytes <= 0L) {
            return formatBytes(downloadedBytes) + " downloaded";
        }
        return formatBytes(downloadedBytes) + " of " + formatBytes(totalBytes);
    }

    static String formatBytes(long bytes) {
        double safe = Math.max(0L, bytes);
        if (safe < 1024d * 1024d) {
            return String.format(Locale.US, "%.0f KB", safe / 1024d);
        }
        return String.format(Locale.US, "%.1f MB", safe / (1024d * 1024d));
    }

    private String cleanVersion(String version) {
        String clean = version == null ? "" : version.trim();
        return clean.isEmpty() ? "update" : clean;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
