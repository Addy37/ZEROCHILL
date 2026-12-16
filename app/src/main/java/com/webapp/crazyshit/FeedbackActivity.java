package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.util.List;
import java.util.Locale;

public final class FeedbackActivity extends Activity {
    public static final String EXTRA_PRESELECTED_RATING = "preselected_rating";
    public static final String EXTRA_SOURCE = "feedback_source";
    private static final int MUTED = Color.rgb(172, 172, 181);
    private static final int SURFACE = Color.rgb(24, 24, 28);
    private static final int MESSAGE_LIMIT = 2000;

    private LinearLayout content;
    private MaterialButton sendTab;
    private MaterialButton historyTab;
    private EditText message;
    private MaterialButton submit;
    private LinearLayout diagnosticsOptions;
    private ZeroChillCheckBox includeDiagnostics;
    private MaterialButton previewDiagnostics;
    private boolean diagnosticsIncluded = true;
    private String diagnosticsSnapshot = "";
    private String selectedType = "feature_request";
    private int selectedRating;
    private String submissionSection = "More";
    private boolean showingHistory;
    private ScrollView scroll;
    private String draft = "";
    private boolean sending;
    private int historyRequest;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        selectedRating = Math.max(0, Math.min(5,
                getIntent().getIntExtra(EXTRA_PRESELECTED_RATING, 0)));
        String source = getIntent().getStringExtra(EXTRA_SOURCE);
        if (source != null && !source.trim().isEmpty()) {
            submissionSection = source.trim();
            selectedType = "general_feedback";
        }
        if (state != null) {
            selectedRating = state.getInt("rating", selectedRating);
            selectedType = state.getString("type", selectedType);
            draft = state.getString("draft", "");
            diagnosticsIncluded = state.getBoolean("include_diagnostics", true);
            diagnosticsSnapshot = state.getString("diagnostics_snapshot", "");
            if (state.getBoolean("history")) {
                showHistory();
                return;
            }
        }
        showComposer();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("rating", selectedRating);
        state.putString("type", selectedType);
        state.putString("draft", message == null ? draft : message.getText().toString());
        state.putBoolean("history", showingHistory);
        state.putBoolean("include_diagnostics", diagnosticsIncluded);
        state.putString("diagnostics_snapshot", diagnosticsSnapshot);
    }

    private void buildShell() {
        LinearLayout frame = BrowseUi.screen(this);
        frame.setFocusableInTouchMode(true);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = BrowseUi.action(this, "‹", "Back", v -> finish());
        SecondaryScreenChrome.back(back, false);
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(56)));
        TextView compact = text("Feedback", 21, Color.WHITE, true);
        header.addView(compact, new LinearLayout.LayoutParams(0, -2, 1f));
        SecondaryScreenChrome.header(header, compact, false);
        compact.setVisibility(View.INVISIBLE);
        frame.addView(header, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        frame.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), 0, dp(16), dp(24));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.BOTTOM);
        hero.setPadding(dp(8), dp(12), dp(8), dp(20));
        int screenHeight = getResources().getConfiguration().screenHeightDp;
        hero.setMinimumHeight(dp(screenHeight < 420 ? 100 : Math.min(190, Math.max(130, screenHeight / 4))));
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_action_feedback);
        mark.setColorFilter(AppearanceTheme.accent(this));
        mark.setBackground(rounded(AppearanceTheme.selectionSurface(this), 14));
        mark.setPadding(dp(10), dp(10), dp(10), dp(10));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        hero.addView(mark, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = text("Feedback", 32, Color.WHITE, true);
        title.setPadding(0, dp(8), 0, dp(4));
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        hero.addView(title);
        hero.addView(text("Help shape ZEROCHILL. Share an idea or report a problem.", 14, MUTED, false));
        root.addView(hero);
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) ->
                compact.setVisibility(y >= Math.max(dp(32), hero.getHeight() - dp(40))
                        ? View.VISIBLE : View.INVISIBLE));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        sendTab = button("Send feedback");
        historyTab = button("My feedback");
        sendTab.setOnClickListener(v -> showComposer());
        historyTab.setOnClickListener(v -> showHistory());
        tabs.addView(sendTab, new LinearLayout.LayoutParams(0, dp(48), 1f));
        LinearLayout.LayoutParams historyParams = new LinearLayout.LayoutParams(0, dp(48), 1f);
        historyParams.setMarginStart(dp(8));
        tabs.addView(historyTab, historyParams);
        root.addView(tabs);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(10), 0, 0);
        root.addView(content);
        setContentView(frame);
        androidx.core.view.ViewCompat.requestApplyInsets(frame);
        frame.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (content != null && showingHistory) showHistory();
    }

    private void showComposer() {
        if (sending || (content != null && !showingHistory)) return;
        showingHistory = false;
        historyRequest++;
        if (content == null) buildShell();
        content.removeAllViews();
        selectTab(sendTab, historyTab);

        label("Feedback type");
        LinearLayout types = new LinearLayout(this);
        types.setOrientation(LinearLayout.VERTICAL);
        types.setBackground(LibraryDestinationChrome.panel(this, 18, true));
        types.setPadding(dp(8), dp(6), dp(8), dp(6));
        MaterialButton feature = choice("Suggest a feature", "feature_request");
        MaterialButton bug = choice("Report a problem", "bug_report");
        MaterialButton general = choice("General feedback", "general_feedback");
        types.addView(feature, new LinearLayout.LayoutParams(-1, -2));
        types.addView(bug, new LinearLayout.LayoutParams(-1, -2));
        types.addView(general, new LinearLayout.LayoutParams(-1, -2));
        content.addView(types);
        updateTypeButtons(types);

        label("Your message");
        message = new ZeroChillEditText(this);
        message.setHint("Tell me a little about it…");
        message.setHintTextColor(Color.rgb(115, 115, 124));
        message.setTextColor(Color.WHITE);
        message.setTextSize(16);
        message.setGravity(Gravity.TOP | Gravity.START);
        message.setMinHeight(dp(112));
        message.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        message.setPadding(dp(16), dp(14), dp(16), dp(14));
        message.setBackgroundResource(R.drawable.zc_input_field);
        message.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MESSAGE_LIMIT)});
        message.setText(draft);
        content.addView(message, marginParams(-1, -2, 0, 0, 0, 4));
        TextView count = text(message.length() + " / " + MESSAGE_LIMIT, 12, MUTED, false);
        count.setGravity(Gravity.END);
        content.addView(count, marginParams(-1, -2, 4, 0, 6, 6));
        message.addTextChangedListener(BrowseUi.onText(value -> {
            draft = value;
            count.setText(value.length() + " / " + MESSAGE_LIMIT);
        }));

        TextView privacy = text(
                "No account or name is required. Feedback includes the app version, phone model, and Android version.",
                12, MUTED, false);
        privacy.setPadding(dp(6), dp(4), dp(6), dp(8));
        content.addView(privacy);
        addDiagnosticsOptions();

        label("Rating (optional)");
        LinearLayout stars = new LinearLayout(this);
        stars.setGravity(Gravity.CENTER);
        stars.setBackground(LibraryDestinationChrome.panel(this, 18, false));
        stars.setPadding(dp(4), dp(6), dp(4), dp(6));
        for (int i = 1; i <= 5; i++) {
            final int rating = i;
            ImageView star = new ImageView(this);
            star.setTag(rating);
            star.setScaleType(ImageView.ScaleType.FIT_CENTER);
            star.setPadding(dp(10), dp(10), dp(10), dp(10));
            star.setFocusable(true);
            star.setOnClickListener(v -> {
                selectedRating = selectedRating == rating ? 0 : rating;
                updateStars(stars);
            });
            stars.addView(star, new LinearLayout.LayoutParams(0, dp(56), 1f));
        }
        content.addView(stars);
        updateStars(stars);

        submit = button("Send feedback");
        submit.setTextColor(AppearanceTheme.onAccent(this));
        submit.setBackgroundTintList(android.content.res.ColorStateList.valueOf(AppearanceTheme.accent(this)));
        submit.setOnClickListener(v -> submit());
        content.addView(submit, marginParams(-1, dp(52), 0, dp(16), 0, 0));

        if (!FeedbackRepository.isConfigured()) {
            TextView setup = text("Feedback is not connected yet.", 13, Color.rgb(255, 160, 80), true);
            setup.setGravity(Gravity.CENTER);
            content.addView(setup);
            submit.setEnabled(false);
        }
    }

    private MaterialButton choice(String title, String type) {
        MaterialButton choice = button(title);
        choice.setTag(type);
        choice.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        choice.setMinHeight(dp(54));
        choice.setOnClickListener(v -> {
            if (sending) return;
            selectedType = type;
            updateTypeButtons((LinearLayout) v.getParent());
            updateDiagnosticsOptions();
        });
        return choice;
    }

    private void updateTypeButtons(LinearLayout parent) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            MaterialButton value = (MaterialButton) parent.getChildAt(i);
            boolean selected = selectedType.equals(value.getTag());
            value.setTextColor(selected ? AppearanceTheme.accent(this) : Color.WHITE);
            value.setSelected(selected);
            value.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    selected ? AppearanceTheme.selectionSurface(this) : SURFACE));
            value.setStrokeWidth(selected ? dp(1) : 0);
            value.setStrokeColor(android.content.res.ColorStateList.valueOf(AppearanceTheme.accent(this)));
        }
    }

    private void updateStars(LinearLayout stars) {
        for (int i = 0; i < stars.getChildCount(); i++) {
            ImageView star = (ImageView) stars.getChildAt(i);
            int value = (int) star.getTag();
            boolean filled = value <= selectedRating;
            star.setImageResource(filled ? R.drawable.ic_feedback_star_filled : R.drawable.ic_feedback_star_outline);
            star.setColorFilter(filled ? AppearanceTheme.accent(this) : MUTED);
            star.setSelected(filled);
            star.setContentDescription(value + (value == 1 ? " star" : " stars")
                    + (value == selectedRating ? ", current rating" : ""));
        }
    }

    private void addDiagnosticsOptions() {
        diagnosticsOptions = new LinearLayout(this);
        diagnosticsOptions.setOrientation(LinearLayout.VERTICAL);
        diagnosticsOptions.setBackground(LibraryDestinationChrome.panel(this, 18, false));
        diagnosticsOptions.setPadding(dp(12), dp(6), dp(12), dp(8));

        includeDiagnostics = new ZeroChillCheckBox(this);
        includeDiagnostics.setText("Include diagnostics");
        includeDiagnostics.setTextColor(AppearanceTheme.primaryText(this));
        includeDiagnostics.setMinHeight(dp(48));
        includeDiagnostics.setChecked(diagnosticsIncluded);
        includeDiagnostics.setOnCheckedChangeListener((view, checked) -> {
            diagnosticsIncluded = checked;
            if (!checked) diagnosticsSnapshot = "";
        });
        diagnosticsOptions.addView(includeDiagnostics, new LinearLayout.LayoutParams(-1, -2));

        previewDiagnostics = button("Preview diagnostics");
        previewDiagnostics.setTextColor(AppearanceTheme.accent(this));
        previewDiagnostics.setMinHeight(dp(48));
        previewDiagnostics.setOnClickListener(v -> showDiagnosticsPreview());
        diagnosticsOptions.addView(previewDiagnostics, new LinearLayout.LayoutParams(-1, -2));

        content.addView(diagnosticsOptions, marginParams(-1, -2, 0, dp(6), 0, 0));
        updateDiagnosticsOptions();
    }

    private void updateDiagnosticsOptions() {
        diagnosticsOptions.setVisibility("bug_report".equals(selectedType) ? View.VISIBLE : View.GONE);
    }

    private String snapshotFor(String copy) {
        int budget = MESSAGE_LIMIT - copy.length();
        if (diagnosticsSnapshot.isEmpty() || diagnosticsSnapshot.length() > budget) {
            diagnosticsSnapshot = budget <= 0 ? "" : ZeroChillDiagnostics.attachment(this, budget);
        }
        return diagnosticsSnapshot.length() <= budget ? diagnosticsSnapshot : "";
    }

    private void showDiagnosticsPreview() {
        BrowseUi.hideKeyboard(this, message);
        String snapshot = snapshotFor(message.getText().toString().trim());
        if (snapshot.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Diagnostics preview")
                    .setMessage("There isn’t room for diagnostics alongside your message.")
                    .setPositiveButton("Close", null)
                    .show();
            return;
        }
        ScrollView previewScroll = new ScrollView(this);
        TextView preview = text(snapshot.substring(2), 14, AppearanceTheme.primaryText(this), false);
        preview.setTextIsSelectable(true);
        preview.setPadding(dp(24), dp(12), dp(24), dp(16));
        previewScroll.addView(preview, new ScrollView.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle("Diagnostics preview")
                .setView(previewScroll)
                .setPositiveButton("Close", null)
                .show();
    }

    private void submit() {
        if (sending) return;
        String copy = message.getText().toString().trim();
        if (copy.length() < 5) {
            message.setError("Please add a little more detail.");
            return;
        }
        if ("bug_report".equals(selectedType) && diagnosticsIncluded) {
            boolean previewTooLong = diagnosticsSnapshot.length() > MESSAGE_LIMIT - copy.length();
            String snapshot = previewTooLong ? "" : snapshotFor(copy);
            if (snapshot.isEmpty()) {
                AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Diagnostics won’t fit")
                        .setMessage("You can send your full message without diagnostics or keep editing.")
                        .setPositiveButton("Send without diagnostics", (ignored, which) -> send(copy))
                        .setNegativeButton("Keep editing", null);
                if (previewTooLong) {
                    dialog.setNeutralButton("Refresh preview", (ignored, which) -> showDiagnosticsPreview());
                }
                dialog.show();
                return;
            }
            send(copy + snapshot);
            return;
        }
        send(copy);
    }

    private void send(String copy) {
        if (sending) return;
        sending = true;
        submit.setEnabled(false);
        historyTab.setEnabled(false);
        message.setEnabled(false);
        includeDiagnostics.setEnabled(false);
        previewDiagnostics.setEnabled(false);
        submit.setText("Sending...");
        FeedbackRepository.submit(this, selectedType, copy, selectedRating, submissionSection, (id, error) ->
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    sending = false;
                    historyTab.setEnabled(true);
                    submit.setEnabled(true);
                    message.setEnabled(true);
                    includeDiagnostics.setEnabled(true);
                    previewDiagnostics.setEnabled(true);
                    submit.setText("Send feedback");
                    if (error != null) {
                        ZeroChillToast.makeText(this, "Couldn't send feedback. Try again.", ZeroChillToast.LENGTH_LONG).show();
                        return;
                    }
                    message.setText("");
                    draft = "";
                    diagnosticsIncluded = true;
                    diagnosticsSnapshot = "";
                    selectedRating = 0;
                    RatingFeedbackPrompt.markFeedbackSubmitted(this);
                    ZeroChillToast.makeText(this, "Feedback sent. Thank you.", ZeroChillToast.LENGTH_LONG).show();
                    showHistory();
                }));
    }

    private void showHistory() {
        if (sending) return;
        if (!showingHistory && message != null) {
            draft = message.getText().toString();
            BrowseUi.hideKeyboard(this, message);
            message.clearFocus();
        }
        showingHistory = true;
        final int request = ++historyRequest;
        if (content == null) buildShell();
        content.removeAllViews();
        selectTab(historyTab, sendTab);
        TextView loading = text("Loading your feedback...", 14, MUTED, false);
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(0, dp(36), 0, 0);
        content.addView(loading);

        if (!FeedbackRepository.isConfigured()) {
            loading.setText("Feedback is not connected yet.");
            return;
        }
        FeedbackRepository.list(this, (items, error) -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || !showingHistory || request != historyRequest) return;
            content.removeAllViews();
            if (error != null) {
                TextView failed = text("Couldn't load your feedback. Tap to retry.", 14, MUTED, false);
                failed.setGravity(Gravity.CENTER);
                failed.setPadding(0, dp(36), 0, dp(36));
                failed.setOnClickListener(v -> showHistory());
                content.addView(failed);
                return;
            }
            if (items == null || items.isEmpty()) {
                TextView empty = text("You have not sent any feedback from this device.", 14, MUTED, false);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(dp(12), dp(36), dp(12), 0);
                content.addView(empty);
                return;
            }
            for (FeedbackRepository.FeedbackItem item : items) addFeedbackCard(item);
        }));
    }

    private void addFeedbackCard(FeedbackRepository.FeedbackItem item) {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(AppearanceTheme.surface(this));
        card.setRadius(dp(22));
        card.setCardElevation(0);
        card.setStrokeColor(item.unreadCount > 0 ? AppearanceTheme.accent(this) : Color.rgb(45, 45, 51));
        card.setStrokeWidth(dp(1));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(15), dp(16), dp(15));
        card.addView(box);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView type = text(typeLabel(item.type), 12, AppearanceTheme.accent(this), true);
        top.addView(type, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView status = text(statusLabel(item.status), 12, statusColor(item.status), true);
        top.addView(status);
        box.addView(top);

        if (item.unreadCount > 0) {
            TextView unread = text(
                    item.unreadCount == 1 ? "NEW REPLY" : item.unreadCount + " NEW REPLIES",
                    11,
                    AppearanceTheme.accent(this),
                    true
            );
            unread.setPadding(0, dp(9), 0, 0);
            box.addView(unread);
        }

        TextView sender = text(
                "developer".equals(item.lastSender) ? "ZEROCHILL" : "YOU",
                11,
                "developer".equals(item.lastSender) ? AppearanceTheme.accent(this) : MUTED,
                true
        );
        sender.setPadding(0, dp(10), 0, dp(3));
        box.addView(sender);

        String preview = item.lastMessage == null ? "" : item.lastMessage.trim();
        if (preview.length() > 220) preview = preview.substring(0, 217) + "…";
        TextView copy = text(preview, 15, Color.WHITE, false);
        copy.setPadding(0, 0, 0, dp(4));
        box.addView(copy);

        if (item.rating > 0) {
            TextView rating = text("★★★★★".substring(0, item.rating), 15, AppearanceTheme.accent(this), false);
            box.addView(rating);
        }

        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription("Open feedback conversation");
        card.setOnClickListener(v -> startActivity(
                new Intent(this, FeedbackThreadActivity.class)
                        .putExtra(FeedbackThreadActivity.EXTRA_FEEDBACK_ID, item.id)
        ));
        content.addView(card, marginParams(-1, -2, 0, dp(6), 0, dp(6)));
    }

    private void selectTab(MaterialButton selected, MaterialButton other) {
        selected.setTextColor(AppearanceTheme.onAccent(this));
        selected.setBackgroundTintList(android.content.res.ColorStateList.valueOf(AppearanceTheme.accent(this)));
        selected.setStrokeWidth(0);
        selected.setSelected(true);
        other.setTextColor(AppearanceTheme.secondaryText(this));
        other.setBackgroundTintList(android.content.res.ColorStateList.valueOf(AppearanceTheme.surface(this)));
        other.setStrokeWidth(0);
        other.setSelected(false);
    }

    private void label(String value) {
        TextView label = text(value, 14, AppearanceTheme.accent(this), true);
        label.setPadding(dp(6), dp(16), dp(6), dp(8));
        content.addView(label);
    }

    private MaterialButton button(String value) {
        MaterialButton button = new MaterialButton(this);
        button.setText(value);
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(SURFACE));
        button.setCornerRadius(dp(18));
        return button;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }

    private android.graphics.drawable.GradientDrawable rounded(int color, int radius) {
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1f);
        params.setMargins(dp(3), 0, dp(3), 0);
        return params;
    }

    private LinearLayout.LayoutParams marginParams(int width, int height, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private String typeLabel(String type) {
        if ("feature_request".equals(type)) return "FEATURE REQUEST";
        if ("bug_report".equals(type)) return "BUG REPORT";
        return "GENERAL FEEDBACK";
    }

    private String statusLabel(String status) {
        return status.replace('_', ' ').toUpperCase(Locale.US);
    }

    private int statusColor(String status) {
        if ("completed".equals(status)) return Color.rgb(80, 210, 130);
        if ("planned".equals(status) || "in_progress".equals(status)) return AppearanceTheme.accent(this);
        return MUTED;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
