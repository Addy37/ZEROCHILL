package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
    private final SharedContentReference reference;
    private final BooleanSupplier isSheetShowing;
    private final Runnable finishShare;
    private final Consumer<Boolean> onSendingChanged;
    private final EditText search, note;
    private final TextView searchButton, status, send;
    private final LinearLayout searchRow, peopleHost, people, selectedPeople;
    private final HorizontalScrollView peopleScroll;
    private final View selectedScroll;
    private final Map<String, LinearLayout> tiles = new LinkedHashMap<>();
    private final Map<String, ZeroChillSocialRepository.PublicProfile> selected = new LinkedHashMap<>();
    private final Map<String, String> messageIds = new LinkedHashMap<>();
    private List<ZeroChillSocialRepository.PublicProfile> recents = new ArrayList<>();
    private String retryNote = "";
    private boolean started, searching, sending, showingResults, searchMode;

    SocialShareRecipientsView(Activity activity, SocialVideoReference video,
                              BooleanSupplier isSheetShowing, Runnable finishShare,
                              Consumer<Boolean> onSendingChanged) {
        this(activity, SharedContentReference.shittok(video), isSheetShowing, finishShare, onSendingChanged);
    }

    SocialShareRecipientsView(Activity activity, SharedContentReference reference,
                              BooleanSupplier isSheetShowing, Runnable finishShare,
                              Consumer<Boolean> onSendingChanged) {
        super(activity);
        this.activity = activity;
        this.reference = reference;
        this.isSheetShowing = isSheetShowing;
        this.finishShare = finishShare;
        this.onSendingChanged = onSendingChanged;
        owner = ZeroChillSessionStore.currentUserId(activity);
        setOrientation(VERTICAL);

        searchRow = new LinearLayout(activity);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        search = input("Search username", 21);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchRow.addView(search, new LayoutParams(0, -2, 1f));
        searchButton = button("Search", false);
        LayoutParams searchParams = new LayoutParams(-2, -2);
        searchParams.setMarginStart(dp(6));
        searchRow.addView(searchButton, searchParams);
        searchButton.setOnClickListener(v -> {
            if (showingResults) search.setText("");
            else searchMembers();
        });
        search.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
            searchMembers();
            return true;
        });
        addView(searchRow);
        searchRow.setVisibility(GONE);

        status = text("Loading recent conversations…", 12, AppearanceTheme.secondaryText(activity));
        status.setPadding(dp(2), dp(6), dp(2), dp(4));
        ViewCompat.setAccessibilityLiveRegion(status, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE);
        addView(status);

        people = new LinearLayout(activity);
        peopleHost = new LinearLayout(activity);
        peopleHost.setOrientation(VERTICAL);
        peopleScroll = horizontal(people);
        peopleHost.addView(peopleScroll, new LayoutParams(-1, -2));
        addView(peopleHost, new LayoutParams(-1, -2));
        selectedPeople = new LinearLayout(activity);
        selectedScroll = horizontal(selectedPeople);
        addView(selectedScroll, new LayoutParams(-1, -2));

        note = input("Add a message (optional)", reference.noteLimit());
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
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (searchMode && !sending && !searching) showRecents();
            }
        });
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

    boolean isSearchMode() { return searchMode; }

    void setSearchMode(boolean expanded) {
        if (sending || searchMode == expanded) return;
        searchMode = expanded;
        searchRow.setVisibility(expanded ? VISIBLE : GONE);
        ((ViewGroup) people.getParent()).removeView(people);
        peopleHost.removeAllViews();
        people.setOrientation(expanded ? VERTICAL : HORIZONTAL);
        if (expanded) {
            peopleHost.addView(people, new LayoutParams(-1, -2));
        } else {
            peopleScroll.addView(people, new HorizontalScrollView.LayoutParams(-2, -2));
            peopleHost.addView(peopleScroll, new LayoutParams(-1, -2));
            hideKeyboard(search);
            hideKeyboard(note);
            search.setText("");
        }
        showRecents();
        if (expanded) search.post(() -> {
            if (!active() || !searchMode || sending) return;
            search.requestFocus();
            InputMethodManager keyboard = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    boolean hasDraft() {
        return searchMode || sending || searching || showingResults || !selected.isEmpty()
                || search.length() > 0 || note.length() > 0;
    }

    private void showRecents() {
        showingResults = false;
        searchButton.setText("Search");
        String query = searchMode ? searchTerm() : "";
        List<ZeroChillSocialRepository.PublicProfile> visible = recents;
        if (!query.isEmpty()) {
            visible = new ArrayList<>();
            for (ZeroChillSocialRepository.PublicProfile profile : recents) {
                if (profile.username.toLowerCase(Locale.ROOT).contains(query)
                        || profile.displayName.toLowerCase(Locale.ROOT).contains(query)) visible.add(profile);
            }
        }
        status.setText(query.isEmpty()
                ? (recents.isEmpty() ? "No recent conversations. Search by username." : "Recent conversations")
                : (visible.isEmpty() ? "No recent matches. Search by username." : "Recent matches"));
        showPeople(visible);
    }

    private void searchMembers() {
        if (!active() || !searchMode || searching || sending) return;
        String query = searchTerm();
        if (!query.matches("[a-z0-9_]{2,20}")) {
            status.setText("Enter at least 2 username characters.");
            return;
        }
        searching = true;
        searchButton.setEnabled(false);
        status.setText("Searching…");
        ZeroChillSocialRepository.searchProfiles(activity, query, (profiles, error) -> activity.runOnUiThread(() -> {
            if (!active()) return;
            searching = false;
            searchButton.setEnabled(!sending);
            if (!searchMode || !query.equals(searchTerm())) {
                showRecents();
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
            tile.setOrientation(searchMode ? HORIZONTAL : VERTICAL);
            tile.setGravity(searchMode ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
            tile.setPadding(dp(searchMode ? 8 : 4), dp(5), dp(searchMode ? 8 : 4), dp(5));
            tile.setMinimumHeight(dp(72));
            ImageView image = new ImageView(activity);
            AccountAvatarImages.bind(image, profile.userId, profile.avatarPath);
            tile.addView(image, new LayoutParams(dp(42), dp(42)));
            TextView label = text("@" + profile.username, 12, AppearanceTheme.primaryText(activity));
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            if (searchMode) {
                LinearLayout labels = new LinearLayout(activity);
                labels.setOrientation(VERTICAL);
                labels.setPadding(dp(12), 0, dp(8), 0);
                String name = profile.displayName.trim();
                TextView display = text(name.isEmpty() ? "@" + profile.username : name,
                        15, AppearanceTheme.primaryText(activity));
                display.setTypeface(null, Typeface.BOLD);
                display.setMaxLines(1);
                display.setEllipsize(TextUtils.TruncateAt.END);
                display.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                labels.addView(display, new LayoutParams(-1, -2));
                label.setGravity(Gravity.START);
                label.setTextColor(AppearanceTheme.secondaryText(activity));
                labels.addView(label, new LayoutParams(-1, -2));
                tile.addView(labels, new LayoutParams(0, -2, 1f));
                TextView indicator = text("○", 24, AppearanceTheme.secondaryText(activity));
                indicator.setGravity(Gravity.CENTER);
                indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                tile.addView(indicator, new LayoutParams(dp(32), dp(48)));
            } else {
                tile.addView(label, new LayoutParams(-1, -2));
            }
            tile.setContentDescription("@" + profile.username + " recipient");
            tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.setFocusable(true);
            tile.setOnClickListener(v -> toggle(profile));
            ZeroChillMotion.installPressFeedback(tile);
            LayoutParams tileParams = new LayoutParams(searchMode ? -1 : dp(88), -2);
            if (!searchMode) tileParams.setMarginEnd(dp(4));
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
            if (searchMode) {
                TextView indicator = (TextView) tile.getChildAt(2);
                indicator.setText(checked ? "✓" : "○");
                indicator.setTextColor(checked ? AppearanceTheme.accent(activity)
                        : AppearanceTheme.secondaryText(activity));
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
        ZeroChillSocialRepository.sendContentShare(activity, request, reference, message, (delivered, error) ->
                activity.runOnUiThread(() -> {
                    sending = false;
                    onSendingChanged.accept(false);
                    if (!active()) return;
                    if (error != null || delivered == null) {
                        status.setText(error == null ? "Couldn't share this " + reference.kind.label + ". Try again." : error.getMessage());
                        render();
                        return;
                    }
                    for (String id : delivered) {
                        selected.remove(id);
                        messageIds.remove(id);
                    }
                    if (selected.isEmpty()) {
                        ZeroChillToast.makeText(activity, reference.legacyVideo == null ? "Link shared." : "Video shared.",
                                ZeroChillToast.LENGTH_SHORT).show();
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
