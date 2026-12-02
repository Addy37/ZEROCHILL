package com.webapp.crazyshit;

import android.content.Context;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded profile and relationship requests against the member-scoped RPCs. */
final class MemberProfileRepository {
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static volatile long retrySchemaAfter;

    enum FollowState {
        FOLLOW("Follow"), REQUESTED("Requested"), FOLLOWING("Following"), FRIENDS("Friends");

        final String label;

        FollowState(String label) { this.label = label; }

        static FollowState from(String value) {
            try {
                return value.isEmpty() ? null : valueOf(value.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException unknown) {
                return null;
            }
        }
    }

    static final class State {
        final boolean blocked, bookmarkSync, legacyCreatorsShared, followsYou;
        final Boolean requireFollowApproval;
        final FollowState followState;
        final String relationshipEvent;
        final Integer followers, followingCount, friends;
        final JSONObject visibility;
        private final JSONObject sectionAccess;

        State(JSONObject row) {
            blocked = row.optBoolean("blocked");
            bookmarkSync = row.optBoolean("bookmark_sync");
            legacyCreatorsShared = row.optBoolean("legacy_creators_shared");
            followsYou = row.optBoolean("follows_you");
            followState = FollowState.from(row.optString("follow_state", ""));
            relationshipEvent = row.isNull("relationship_event") ? "" : row.optString("relationship_event");
            Object approval = row.opt("require_follow_approval");
            requireFollowApproval = approval instanceof Boolean ? (Boolean) approval : null;
            followers = count(row, "followers");
            followingCount = count(row, "following_count");
            friends = count(row, "friends");
            JSONObject values = row.optJSONObject("visibility");
            visibility = values == null ? new JSONObject() : values;
            sectionAccess = row.optJSONObject("section_access");
        }

        Boolean sectionAccess(String section) {
            Object allowed = sectionAccess == null ? null : sectionAccess.opt(section);
            return allowed instanceof Boolean ? (Boolean) allowed : null;
        }

        private static Integer count(JSONObject row, String key) {
            return row.isNull(key) ? null : row.optInt(key);
        }
    }

    static final class Page {
        final JSONArray rows;
        final String nextCursor;
        final boolean visible;

        Page(JSONObject row) {
            JSONArray values = row.optJSONArray("rows");
            rows = values == null ? new JSONArray() : values;
            nextCursor = row.optString("next_cursor");
            visible = row.optBoolean("visible");
        }
    }

    private interface Request<T> { T load(String owner) throws Exception; }

    private MemberProfileRepository() {}

    static void loadState(Context context, String target, ZeroChillSocialRepository.Callback<State> callback) {
        load(context, owner -> {
            if (owner.isEmpty() || SystemClock.elapsedRealtime() < retrySchemaAfter) return null;
            long generation = MemberBookmarkSync.generation(context, owner);
            JSONObject result = ZeroChillSocialRepository.memberRpc(context, owner,
                    "zerochill_member_state", new JSONObject().put("target", target));
            if (result == null) {
                retrySchemaAfter = SystemClock.elapsedRealtime() + 60_000L;
                return null;
            }
            State state = new State(result);
            if (owner.equals(target)) {
                MemberBookmarkSync.observeSetting(context, owner, state.bookmarkSync, generation);
            }
            return state;
        }, callback);
    }

    static void loadPage(Context context, String target, String section, String cursor,
                         ZeroChillSocialRepository.Callback<Page> callback) {
        load(context, owner -> {
            if (owner.isEmpty() || SystemClock.elapsedRealtime() < retrySchemaAfter) return null;
            JSONObject result = ZeroChillSocialRepository.memberRpc(context, owner, "zerochill_member_page",
                    new JSONObject().put("target", target).put("section", section).put("cursor_key", cursor));
            return result == null ? null : new Page(result);
        }, callback);
    }

    static void changeFollow(Context context, String target, boolean enabled, String expectedEvent,
                             ZeroChillSocialRepository.Callback<State> callback) {
        load(context, owner -> {
            if (!enabled && expectedEvent.isEmpty()) throw new IllegalStateException("This follow has changed.");
            JSONObject result = ZeroChillSocialRepository.memberRpc(context, owner, "zerochill_change_follow",
                    new JSONObject().put("target", target).put("enabled", enabled)
                            .put("expected_event", enabled ? JSONObject.NULL : expectedEvent));
            State state = result == null ? null : new State(result);
            if (state == null || state.followState == null) {
                throw new IllegalStateException("Following is unavailable on this server.");
            }
            return state;
        }, callback);
    }

    static void manageFollow(Context context, String requestId, boolean accept,
                             ZeroChillSocialRepository.Callback<Boolean> callback) {
        load(context, owner -> {
            JSONObject result = ZeroChillSocialRepository.memberRpc(context, owner, "zerochill_manage_follow",
                    new JSONObject().put("request_id", requestId).put("accept", accept));
            if (result == null) throw new IllegalStateException("Follow requests are unavailable on this server.");
            return result.getBoolean("changed");
        }, callback);
    }

    static void removeFollower(Context context, String follower,
                               ZeroChillSocialRepository.Callback<Boolean> callback) {
        load(context, owner -> {
            JSONObject result = ZeroChillSocialRepository.memberRpc(context, owner, "zerochill_remove_follower",
                    new JSONObject().put("follower", follower));
            if (result == null) throw new IllegalStateException("Removing followers is unavailable on this server.");
            return result.getBoolean("changed");
        }, callback);
    }

    static void savePrivacy(Context context, JSONObject changes, ZeroChillSocialRepository.Callback<Boolean> callback) {
        load(context, owner -> {
            if (changes.length() == 0) return true;
            JSONObject result = ZeroChillSocialRepository.memberRpc(context, owner,
                    "zerochill_save_profile_privacy", new JSONObject().put("changes", changes));
            if (result == null) throw new IllegalStateException("Profile privacy is unavailable on this server.");
            if (changes.has("bookmark_sync")) {
                MemberBookmarkSync.setFromEditor(context, owner, changes.getBoolean("bookmark_sync"));
            }
            return true;
        }, callback);
    }

    private static <T> void load(Context context, Request<T> request, ZeroChillSocialRepository.Callback<T> callback) {
        String owner = ZeroChillSessionStore.currentUserId(context);
        IO.execute(() -> {
            T value = null;
            Exception error = null;
            try {
                value = request.load(owner);
                if (!owner.equals(ZeroChillSessionStore.currentUserId(context))) return;
            } catch (Exception failure) {
                error = failure;
            }
            if (owner.equals(ZeroChillSessionStore.currentUserId(context))) callback.complete(value, error);
        });
    }
}
