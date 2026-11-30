package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Recipient picker embedded in the same sheet as external share actions. */
final class SocialShareRecipientsView extends LinearLayout {
    private static final int MAX_RECIPIENTS = 10;
    private final Activity activity;
    private final String owner;
    private final SocialVideoReference video;
    private final BooleanSupplier isSheetShowing;
    private final Runnable finishShare;
    private final Consumer<Boolean> onSendingChanged;
    private final EditText search, note;
    private final TextView searchButton, status, send;
    private final LinearLayout people, selectedPeople;
    private final View selectedScroll;
    private final Map<String, LinearLayout> tiles = new LinkedHashMap<>();
    private final Map<String, ZeroChillSocialRepository.PublicProfile> selected = new LinkedHashMap<>();
    private final Map<String, String> messageIds = new LinkedHashMap<>();
    private List<ZeroChillSocialRepository.PublicProfile> recents = new ArrayList<>();
    private String retryNote = "";
    private boolean started, searching, sending, showingResults;

    SocialShareRecipientsView(Activity activity, SocialVideoReference video,
                              BooleanSupplier isSheetShowing, Runnable finishShare,
                              Consumer<Boolean> onSendingChanged) {
        super(activity);
        this.activity = activity;
        this.video = video;
        this.isSheetShowing = isSheetShowing;
        this.finishShare = finishShare;
        this.onSendingChanged = onSendingChanged;
        owner = ZeroChillSessionStore.currentUserId(activity);
        setOrientation(VERTICAL);

        LinearLayout searchRow = new LinearLayout(activity);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        search = input("Find member by username", 21);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchRow.addView(search, new LayoutParams(0, -2, 1f));
        searchButton = button("Search", false);
        LayoutParams searchParams = new LayoutParams(-2, -2);
        searchParams.setMarginStart(dp(6));
        searchRow.addView(searchButton, searchParams);
        searchButton.setOnClickListener(v -> {
            if (showingResults) showRecents();
            else searchMembers();
        });
        search.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
            searchMembers();
            return true;
        });
        addView(searchRow);

        status = text("Loading recent conversations…", 12, AppearanceTheme.secondaryText(activity));
        status.setPadding(dp(2), dp(6), dp(2), dp(4));
        ViewCompat.setAccessibilityLiveRegion(status, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(status);

        people = new LinearLayout(activity);
        addView(horizontal(people), new LayoutParams(-1, -2));
        selectedPeople = new LinearLayout(activity);
        selectedScroll = horizontal(selectedPeople);
        addView(selectedScroll, new LayoutParams(-1, -2));

        note = input("Add a message (optional)", 1500);
        note.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        note.setMaxLines(3);
        LayoutParams noteParams = new LayoutParams(-1, -2);
        noteParams.topMargin = dp(6);
        addView(note, noteParams);
        send = button("Send", true);
        LayoutParams sendParams = new LayoutParams(-1, -2);
        sendParams.topMargin = dp(6);
        addView(send, sendParams);
        send.setOnClickListener(v -> send());
        render();
    }

    void load() {
        if (started) return;
        started = true;
        ZeroChillSocialRepository.loadShareRecipients(activity, (profiles, error) -> activity.runOnUiThread(() -> {
            if (!active()) return;
            if (profiles != null) recents = profiles;
            if (showingResults || searching || sending) return;
            showRecents();
            if (error != null) status.setText(error instanceof IllegalStateException
                    ? error.getMessage() : "Recent conversations unavailable. Search by username.");
        }));
    }

    boolean hasDraft() {
        return sending || searching || showingResults || !selected.isEmpty()
                || search.length() > 0 || note.length() > 0;
    }

    private void showRecents() {
        showingResults = false;
        searchButton.setText("Search");
        status.setText(recents.isEmpty() ? "No recent conversations. Search by username." : "Recent conversations");
        showPeople(recents);
    }

    private void searchMembers() {
        if (!active() || searching || sending) return;
        String query = searchTerm();
        if (!query.matches("[a-z0-9_]{2,20}")) {
            status.setText("Enter at least 2 username characters.");
            return;
        }
        searching = true;
        searchButton.setEnabled(false);
        status.setText("Searching…");
        hideKeyboard(search);
        ZeroChillSocialRepository.searchProfiles(activity, query, (profiles, error) -> activity.runOnUiThread(() -> {
            if (!active()) return;
            searching = false;
            searchButton.setEnabled(!sending);
            if (!query.equals(searchTerm())) {
                status.setText("Search again for the new username.");
                return;
            }
            if (error != null || profiles == null) {
                status.setText("Couldn't search for members. Try again.");
                return;
            }
            showingResults = true;
            searchButton.setText("Recents");
            status.setText(profiles.isEmpty() ? "No matching members." : "Search results for @" + query);
            showPeople(profiles);
        }));
    }

    private String searchTerm() {
        return search.getText().toString().trim().replaceFirst("^@", "").toLowerCase(Locale.ROOT);
    }

    private void showPeople(List<ZeroChillSocialRepository.PublicProfile> profiles) {
        people.removeAllViews();
        tiles.clear();
        for (ZeroChillSocialRepository.PublicProfile profile : profiles) {
            LinearLayout tile = new LinearLayout(activity);
            tile.setOrientation(VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);
            tile.setPadding(dp(4), dp(5), dp(4), dp(5));
            tile.setMinimumHeight(dp(72));
            ImageView image = new ImageView(activity);
            AccountAvatarImages.bind(image, profile.userId, profile.avatarPath);
            tile.addView(image, new LayoutParams(dp(42), dp(42)));
            TextView label = text("@" + profile.username, 12, AppearanceTheme.primaryText(activity));
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            tile.addView(label, new LayoutParams(-1, -2));
            tile.setContentDescription("@" + profile.username + " recipient");
            tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.setFocusable(true);
            tile.setOnClickListener(v -> toggle(profile));
            ZeroChillMotion.installPressFeedback(tile);
            LayoutParams tileParams = new LayoutParams(dp(88), -2);
            tileParams.setMarginEnd(dp(4));
            people.addView(tile, tileParams);
            tiles.put(profile.userId, tile);
        }
        render();
    }

    private void render() {
        for (Map.Entry<String, LinearLayout> entry : tiles.entrySet()) {
            LinearLayout tile = entry.getValue();
            boolean checked = selected.containsKey(entry.getKey());
            if (tile.isSelected() != checked) {
                tile.setSelected(checked);
                tile.setBackground(checked ? ZeroChillUi.rounded(activity, AppearanceTheme.selectionSurface(activity),
                        AppearanceTheme.accent(activity), R.dimen.zc_radius_medium) : null);
            }
            ViewCompat.setStateDescription(tile, checked ? "Selected" : "Available");
            tile.setEnabled(!sending);
        }
        selectedPeople.removeAllViews();
        for (ZeroChillSocialRepository.PublicProfile profile : selected.values()) {
            TextView remove = button("@" + profile.username + "  ×", false);
            remove.setContentDescription("Remove @" + profile.username + " from recipients");
            remove.setEnabled(!sending);
            remove.setOnClickListener(v -> toggle(profile));
            LayoutParams chip = new LayoutParams(-2, -2);
            chip.setMarginEnd(dp(5));
            selectedPeople.addView(remove, chip);
        }
        boolean hasRecipients = !selected.isEmpty();
        selectedScroll.setVisibility(hasRecipients ? VISIBLE : GONE);
        note.setVisibility(hasRecipients ? VISIBLE : GONE);
        send.setVisibility(hasRecipients ? VISIBLE : GONE);
        search.setEnabled(!sending);
        searchButton.setEnabled(!sending && !searching);
        note.setEnabled(!sending);
        send.setEnabled(hasRecipients && !sending);
        send.setText(sending ? "Sending…" : "Send to " + selected.size()
                + (selected.size() == 1 ? " recipient" : " recipients"));
    }

    private void toggle(ZeroChillSocialRepository.PublicProfile profile) {
        if (sending) return;
        if (selected.remove(profile.userId) == null) {
            if (selected.size() >= MAX_RECIPIENTS) {
                status.setText("Select up to 10 recipients.");
                return;
            }
            selected.put(profile.userId, profile);
        }
        render();
    }

    private void send() {
        if (!active() || selected.isEmpty() || sending) return;
        String message = note.getText().toString().trim();
        if (!message.equals(retryNote)) messageIds.clear();
        retryNote = message;
        Map<String, String> request = new LinkedHashMap<>();
        for (String recipient : selected.keySet()) {
            request.put(recipient, messageIds.computeIfAbsent(recipient, key -> UUID.randomUUID().toString()));
        }
        sending = true;
        onSendingChanged.accept(true);
        hideKeyboard(note);
        render();
        ZeroChillSocialRepository.sendVideoShare(activity, request, video, message, (delivered, error) ->
                activity.runOnUiThread(() -> {
                    sending = false;
                    onSendingChanged.accept(false);
                    if (!active()) return;
                    if (error != null || delivered == null) {
                        status.setText(error == null ? "Couldn't share this video. Try again." : error.getMessage());
                        render();
                        return;
                    }
                    for (String id : delivered) {
                        selected.remove(id);
                        messageIds.remove(id);
                    }
                    if (selected.isEmpty()) {
                        ZeroChillToast.makeText(activity, "Video shared.", ZeroChillToast.LENGTH_SHORT).show();
                        finishShare.run();
                    } else {
                        String result = delivered.isEmpty() ? "Couldn't send to the selected recipients."
                                : "Sent to " + delivered.size() + ". The remaining recipients could not be reached.";
                        status.setText(result);
                        ZeroChillToast.makeText(activity, result, ZeroChillToast.LENGTH_LONG).show();
                        render();
                    }
                }));
    }

    private boolean active() {
        return isSheetShowing.getAsBoolean() && owner.equals(ZeroChillSessionStore.currentUserId(activity));
    }

    private void hideKeyboard(View anchor) {
        InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(anchor.getWindowToken(), 0);
        anchor.clearFocus();
    }

    private HorizontalScrollView horizontal(View row) {
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row, new HorizontalScrollView.LayoutParams(-2, -2));
        return scroll;
    }

    private EditText input(String hint, int length) {
        EditText field = new ZeroChillEditText(activity);
        field.setHint(hint);
        field.setTextColor(AppearanceTheme.primaryText(activity));
        field.setHintTextColor(AppearanceTheme.mutedText(activity));
        field.setTextSize(14);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
        field.setPadding(dp(10), dp(6), dp(10), dp(6));
        field.setMinimumHeight(dp(48));
        field.setBackground(ZeroChillUi.rounded(activity, AppearanceTheme.raised(activity),
                AppearanceTheme.outline(activity), R.dimen.zc_radius_medium));
        return field;
    }

    private TextView button(String label, boolean primary) {
        int accent = AppearanceTheme.accent(activity);
        TextView button = text(label, 14, primary ? AppearanceTheme.onAccent(activity) : accent);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(10), dp(5), dp(10), dp(5));
        button.setTypeface(null, Typeface.BOLD);
        button.setFocusable(true);
        button.setBackground(ZeroChillUi.rounded(activity, primary ? accent : AppearanceTheme.raised(activity),
                primary ? accent : AppearanceTheme.outline(activity), R.dimen.zc_radius_medium));
        ZeroChillMotion.installPressFeedback(button);
        return button;
    }

    private TextView text(String label, int size, int color) {
        return BrowseUi.text(activity, label, size, color);
    }

    private int dp(int value) {
        return BrowseUi.dp(activity, value);
    }
}
