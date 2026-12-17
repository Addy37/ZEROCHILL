package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The live request queue within Notifications. Actions always use the displayed request ID. */
final class FollowRequestInbox {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Activity host;
    private final TextView section;
    private final SharedPreferences session;
    private final SharedPreferences.OnSharedPreferenceChangeListener sessionChanged =
            (prefs, key) -> verifyAccount();
    private final LinkedHashMap<String, JSONObject> requests = new LinkedHashMap<>();
    private final LinkedHashSet<String> working = new LinkedHashSet<>();
    private final LinkedHashSet<String> resolved = new LinkedHashSet<>();
    private String owner = "", nextCursor = "";
    private Runnable releaseUpdates;
    private Dialog dialog;
    private LinearLayout rows;
    private boolean active, visible = true, available, loading, refreshPending, failed;
    private int generation;

    FollowRequestInbox(Activity host) {
        this.host = host;
        session = ZeroChillSessionStore.preferences(host);
        section = BrowseUi.action(host, "Follow Requests", "Follow Requests", view -> open());
        int accent = AppearanceTheme.accent(host);
        section.setMinHeight(dp(52));
        section.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        section.setPadding(dp(14), dp(9), dp(12), dp(9));
        section.setTextColor(AppearanceTheme.primaryText(host));
        section.setTypeface(null, android.graphics.Typeface.BOLD);
        section.setLetterSpacing(-.01f);
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{androidx.core.graphics.ColorUtils.blendARGB(0xff0d1117, accent, .20f), 0xff0d1117});
        surface.setCornerRadius(dp(16));
        section.setBackground(surface);
        ProfileGlyph people = new ProfileGlyph(ProfileGlyph.Kind.CREATORS, ProfilePresentation.highlight(accent));
        people.setBounds(0, 0, dp(24), dp(24));
        Drawable arrow = host.getDrawable(R.drawable.ic_more_chevron).mutate();
        arrow.setAutoMirrored(true);
        arrow.setTint(AppearanceTheme.secondaryText(host));
        arrow.setBounds(0, 0, dp(20), dp(20));
        boolean rtl = host.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        section.setCompoundDrawables(rtl ? arrow : people, null, rtl ? people : arrow, null);
        section.setCompoundDrawablePadding(dp(12));
        section.setVisibility(View.GONE);
        ZeroChillMotion.installPressFeedback(section);
    }

    View view() { return section; }

    void start() {
        owner = ZeroChillSessionStore.currentUserId(host);
        active = !owner.isEmpty();
        if (active) {
            session.registerOnSharedPreferenceChangeListener(sessionChanged);
            load("");
        }
    }

    void stop() {
        active = false;
        session.unregisterOnSharedPreferenceChangeListener(sessionChanged);
        generation++;
        loading = false;
        refreshPending = false;
        available = false;
        failed = false;
        requests.clear();
        working.clear();
        resolved.clear();
        nextCursor = "";
        if (releaseUpdates != null) {
            releaseUpdates.run();
            releaseUpdates = null;
        }
        if (dialog != null) dialog.dismiss();
        render();
    }

    void setVisible(boolean visible) {
        this.visible = visible;
        renderSection();
    }

    void open() {
        if (!current() || dialog != null) return;
        Dialog shown = new Dialog(host, android.R.style.Theme_Material_NoActionBar);
        ProfileEditorPage page = new ProfileEditorPage(host, "Follow Requests", shown::dismiss, true);
        rows = page.body;
        page.action("Done", AppearanceTheme.accent(host), false, shown::dismiss);
        shown.setContentView(page);
        dialog = shown;
        shown.setOnDismissListener(ignored -> {
            if (dialog == shown) {
                dialog = null;
                rows = null;
            }
        });
        shown.show();
        if (shown.getWindow() != null) {
            shown.getWindow().setLayout(-1,-1);
            shown.getWindow().setStatusBarColor(AppearanceTheme.background(host));
            shown.getWindow().setNavigationBarColor(AppearanceTheme.background(host));
            ProfileEditorPage.fitStandalone(shown.getWindow(),page);
        }
        render();
        if (!loading) load("");
    }

    private void load(String cursor) {
        if (!current()) return;
        if (loading) {
            if (cursor.isEmpty()) refreshPending = true;
            return;
        }
        loading = true;
        failed = false;
        int ticket = generation;
        String account = owner;
        IO.execute(() -> {
            JSONObject snapshot = null;
            boolean error = false;
            try {
                snapshot = ZeroChillSocialRepository.memberRpc(host.getApplicationContext(), account,
                        "zerochill_follow_inbox", new JSONObject().put("after_request",
                                cursor.isEmpty() ? JSONObject.NULL : cursor));
                if (snapshot != null && cursor.isEmpty()) storeApprovals(account, snapshot.optJSONArray("approvals"));
            } catch (Exception unavailable) {
                error = true;
            }
            JSONObject result = snapshot;
            boolean failure = error;
            host.runOnUiThread(() -> finishLoad(ticket, cursor, result, failure));
        });
    }

    private void finishLoad(int ticket, String cursor, JSONObject result, boolean failure) {
        if (ticket != generation || !current()) return;
        loading = false;
        failed = failure || result == null;
        if (result != null) {
            available = true;
            LinkedHashSet<String> previous = new LinkedHashSet<>(requests.keySet());
            if (cursor.isEmpty()) requests.clear();
            JSONArray page = result.optJSONArray("requests");
            for (int index = 0; page != null && index < page.length(); index++) {
                JSONObject entry = page.optJSONObject(index);
                if (entry == null) continue;
                String id = entry.optString("request_id");
                if (!id.isEmpty() && !resolved.contains(id)) requests.put(id, entry);
            }
            nextCursor = result.isNull("next_cursor") ? "" : result.optString("next_cursor");
            if (cursor.isEmpty() && nextCursor.isEmpty()) {
                previous.removeAll(requests.keySet());
                for (String request : previous) cancelPush(request);
            }
            if (releaseUpdates == null) {
                releaseUpdates = FollowRelationshipUpdates.observe(host, () -> load(""));
            }
            if (!refreshPending) resolved.clear();
        } else if (cursor.isEmpty()) {
            requests.clear();
            nextCursor = "";
        }
        render();
        if (refreshPending) {
            refreshPending = false;
            load("");
        }
    }

    private void storeApprovals(String account, JSONArray approvals) {
        for (int index = 0; approvals != null && index < approvals.length(); index++) {
            JSONObject entry = approvals.optJSONObject(index);
            if (entry == null) continue;
            UpdateInboxStore.recordFollowApproval(host.getApplicationContext(), account,
                    "follow_approved:" + entry.optString("event_id"), entry.optString("user_id"),
                    displayName(entry), entry.optString("avatar_path"), timestamp(entry.optString("approved_at")));
        }
    }

    private void renderSection() {
        boolean show = active && available && visible;
        section.setVisibility(show ? View.VISIBLE : View.GONE);
        String count = requests.isEmpty() ? "" : " (" + requests.size() + (nextCursor.isEmpty() ? ")" : "+)");
        section.setText("Follow Requests" + count);
        section.setContentDescription(section.getText());
    }

    private void render() {
        renderSection();
        if (rows == null) return;
        rows.removeAllViews();
        TextView heading = BrowseUi.text(host, requests.isEmpty() ? "Your requests" :
                requests.size() + (requests.size() == 1 ? " pending request" : " pending requests"),
                21, AppearanceTheme.primaryText(host));
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setLetterSpacing(-.02f);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        ProfilePresentation.add(rows, heading, 6);
        ProfilePresentation.add(rows, BrowseUi.text(host,
                "Accept a request to let someone follow you. You can choose to follow them back.",
                14, AppearanceTheme.secondaryText(host)), 6);
        for (String id : new ArrayList<>(requests.keySet())) addRequest(id, requests.get(id));
        if (failed) {
            rows.addView(BrowseUi.action(host, "Couldn't load requests. Try again", "Retry", action -> load("")));
        } else if (requests.isEmpty()) {
            TextView empty = BrowseUi.text(host, loading ? "Loading requests…" :
                    "You're all caught up. New follow requests will appear here.",
                    15, AppearanceTheme.secondaryText(host));
            empty.setPadding(dp(24), dp(32), dp(24), dp(22));
            empty.setGravity(Gravity.CENTER);
            ProfileGlyph badge = new ProfileGlyph(ProfileGlyph.Kind.CREATORS, ProfilePresentation.highlight(AppearanceTheme.accent(host)));
            badge.setBounds(0, 0, dp(40), dp(40));
            empty.setCompoundDrawables(null, badge, null, null);
            empty.setCompoundDrawablePadding(dp(16));
            ProfilePresentation.add(rows, empty, 16);
        } else if (!nextCursor.isEmpty()) {
            rows.addView(BrowseUi.action(host, "Load more", "Load more follow requests", action -> load(nextCursor)));
        }
    }

    private void addRequest(String id, JSONObject entry) {
        String userId = entry.optString("user_id");
        String name = displayName(entry);
        LinearLayout item = new LinearLayout(host);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(0, dp(5), 0, dp(4));

        LinearLayout identity = new LinearLayout(host);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identity.setMinimumHeight(dp(48));
        NotificationAvatar avatar = new NotificationAvatar(host);
        avatar.setEvent(NotificationAvatar.Event.FOLLOW);
        avatar.member(userId, name, ZeroChillAccountRepository.avatarUrl(entry.optString("avatar_path")));
        avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        identity.addView(avatar, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout labels = new LinearLayout(host);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(dp(12), 0, 0, 0);
        TextView title = BrowseUi.text(host, name, 16, AppearanceTheme.primaryText(host));
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        labels.addView(title);
        String handle = entry.optString("username");
        if (!handle.isEmpty()) labels.addView(BrowseUi.text(host, "@" + handle, 13,
                AppearanceTheme.secondaryText(host)));
        identity.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));
        long requested = timestamp(entry.optString("requested_at"));
        if (requested > 0L) {
            TextView when = BrowseUi.text(host, android.text.format.DateUtils.getRelativeTimeSpanString(
                    requested, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
                    android.text.format.DateUtils.FORMAT_ABBREV_RELATIVE).toString(),
                    12, AppearanceTheme.secondaryText(host));
            when.setMaxWidth(dp(96));
            when.setGravity(Gravity.END);
            identity.addView(when, new LinearLayout.LayoutParams(-2, -2));
        }
        identity.setContentDescription("Open " + name + "'s profile");
        identity.setFocusable(true);
        ZeroChillMotion.installPressFeedback(identity);
        identity.setOnClickListener(view -> {
            if (!current()) return;
            host.startActivity(new Intent(host, ZeroChillPublicProfileActivity.class)
                    .putExtra(ZeroChillPublicProfileActivity.EXTRA_USER_ID, userId));
        });
        item.addView(identity);

        int accent = AppearanceTheme.accent(host);
        LinearLayout actions = new LinearLayout(host);
        TextView accept = ProfilePresentation.action(host, "Accept", accent, true);
        TextView decline = ProfilePresentation.action(host, "Decline", accent, false);
        accept.setBackground(BrowseUi.rounded(host, accent, 16));
        accept.setTextColor(AppearanceTheme.onAccent(host));
        accept.setContentDescription("Accept " + name + "'s follow request");
        decline.setContentDescription("Decline " + name + "'s follow request");
        TextView followBack = ProfilePresentation.action(host, "Accept & follow back", accent, false);
        followBack.setBackground(null);
        followBack.setTextColor(ProfilePresentation.highlight(accent));
        followBack.setContentDescription("Accept " + name + "'s request and follow back");
        accept.setEnabled(!working.contains(id));
        decline.setEnabled(!working.contains(id));
        followBack.setEnabled(!working.contains(id));
        accept.setOnClickListener(view -> respond(id, true, false, accept, decline, followBack));
        decline.setOnClickListener(view -> respond(id, false, false, accept, decline, followBack));
        followBack.setOnClickListener(view -> respond(id, true, true, accept, decline, followBack));
        LinearLayout.LayoutParams acceptParams = new LinearLayout.LayoutParams(0, -2, 1f);
        acceptParams.setMarginEnd(dp(8));
        actions.addView(accept, acceptParams);
        actions.addView(decline, new LinearLayout.LayoutParams(0, -2, 1f));
        ProfilePresentation.add(item, actions, 12);
        ProfilePresentation.add(item, followBack, 0);
        ProfilePresentation.add(rows, item, 14);
        View line = new View(host);
        line.setBackgroundColor(0x22ffffff);
        rows.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2)));
    }

    private void respond(String id, boolean accept, boolean followBack,
                         TextView acceptView, TextView declineView, TextView followBackView) {
        if (!current() || !requests.containsKey(id) || !working.add(id)) return;
        String target = requests.get(id).optString("user_id");
        acceptView.setEnabled(false);
        declineView.setEnabled(false);
        followBackView.setEnabled(false);
        int ticket = generation;
        MemberProfileRepository.manageFollow(host, id, accept, (changed, error) -> host.runOnUiThread(() -> {
            if (ticket != generation || !current()) return;
            working.remove(id);
            if (error == null && changed != null) {
                if (loading) resolved.add(id);
                requests.remove(id);
                cancelPush(id);
                load("");
                render();
                if (followBack && accept && Boolean.TRUE.equals(changed) && !target.isEmpty()) {
                    MemberProfileRepository.changeFollow(host, target, true, "", (state, failure) ->
                            host.runOnUiThread(() -> {
                                if (ticket != generation || !current()) return;
                                String message;
                                if (failure != null || state == null) {
                                    message = "Request accepted. Couldn't follow back. Try from their profile.";
                                } else if (state.followState == MemberProfileRepository.FollowState.REQUESTED) {
                                    message = "Request accepted. Follow-back request sent.";
                                } else if (state.followState == MemberProfileRepository.FollowState.FRIENDS) {
                                    message = "You're now friends.";
                                } else {
                                    message = "Request accepted. Follow status updated.";
                                }
                                ZeroChillToast.makeText(host, message, ZeroChillToast.LENGTH_LONG).show();
                            }));
                }
            } else {
                render();
                ZeroChillToast.makeText(host, "Couldn't update the follow request. Try again.",
                        ZeroChillToast.LENGTH_SHORT).show();
            }
        }));
    }

    private void cancelPush(String request) {
        ZeroChillPushNotificationPresenter.cancelFollowRequest(host, owner, request);
    }

    private void verifyAccount() {
        if (active && !owner.equals(ZeroChillSessionStore.currentUserId(host))) stop();
    }

    private boolean current() {
        return active && !host.isFinishing() && !host.isDestroyed()
                && owner.equals(ZeroChillSessionStore.currentUserId(host));
    }

    private int dp(int value) { return BrowseUi.dp(host, value); }

    private static String displayName(JSONObject entry) {
        String name = entry.optString("display_name").trim();
        return name.isEmpty() ? entry.optString("username", "Someone on ZEROCHILL") : name;
    }

    static long timestamp(String value) {
        try { return OffsetDateTime.parse(value).toInstant().toEpochMilli(); }
        catch (Exception invalid) { return 0L; }
    }
}
