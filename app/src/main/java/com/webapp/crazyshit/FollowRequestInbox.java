package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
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
    private AlertDialog dialog;
    private LinearLayout rows;
    private boolean active, visible = true, available, loading, refreshPending, failed;
    private int generation;

    FollowRequestInbox(Activity host) {
        this.host = host;
        session = ZeroChillSessionStore.preferences(host);
        section = BrowseUi.action(host, "Follow Requests", "Follow Requests", view -> open());
        section.setMinHeight(dp(48));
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
        ScrollView scroll = new ScrollView(host);
        rows = new LinearLayout(host);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(16), dp(4), dp(16), dp(8));
        scroll.addView(rows);
        dialog = new ZeroChillDialog.Builder(host)
                .setTitle("Follow Requests")
                .setView(scroll)
                .setPositiveButton("Done", null)
                .show();
        dialog.setOnDismissListener(ignored -> {
            dialog = null;
            rows = null;
        });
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
        for (String id : new ArrayList<>(requests.keySet())) addRequest(id, requests.get(id));
        if (failed) {
            rows.addView(BrowseUi.action(host, "Couldn't load requests. Try again", "Retry", action -> load("")));
        } else if (requests.isEmpty()) {
            rows.addView(BrowseUi.text(host, loading ? "Loading requests…" : "No pending follow requests.",
                    15, BrowseUi.MUTED));
        } else if (!nextCursor.isEmpty()) {
            rows.addView(BrowseUi.action(host, "Load more", "Load more follow requests", action -> load(nextCursor)));
        }
    }

    private void addRequest(String id, JSONObject entry) {
        String userId = entry.optString("user_id");
        String name = displayName(entry);
        LinearLayout item = new LinearLayout(host);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(0, dp(8), 0, dp(8));

        LinearLayout identity = new LinearLayout(host);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identity.setMinimumHeight(dp(48));
        ImageView avatar = new ImageView(host);
        AccountAvatarImages.bindUrl(avatar, userId,
                ZeroChillAccountRepository.avatarUrl(entry.optString("avatar_path")));
        identity.addView(avatar, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView title = BrowseUi.text(host, name, 15, UiPalette.TEXT_PRIMARY);
        title.setPadding(dp(10), 0, 0, 0);
        identity.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        identity.setContentDescription("Open " + name + "'s profile");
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
        accept.setContentDescription("Accept " + name + "'s follow request");
        decline.setContentDescription("Decline " + name + "'s follow request");
        accept.setEnabled(!working.contains(id));
        decline.setEnabled(!working.contains(id));
        accept.setOnClickListener(view -> respond(id, true, accept, decline));
        decline.setOnClickListener(view -> respond(id, false, accept, decline));
        LinearLayout.LayoutParams acceptParams = new LinearLayout.LayoutParams(0, -2, 1f);
        acceptParams.setMarginEnd(dp(8));
        actions.addView(accept, acceptParams);
        actions.addView(decline, new LinearLayout.LayoutParams(0, -2, 1f));
        item.addView(actions);
        rows.addView(item);
    }

    private void respond(String id, boolean accept, TextView acceptView, TextView declineView) {
        if (!current() || !requests.containsKey(id) || !working.add(id)) return;
        acceptView.setEnabled(false);
        declineView.setEnabled(false);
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
