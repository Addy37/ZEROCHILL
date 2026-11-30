package com.webapp.crazyshit;

import android.content.Context;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded profile and relationship requests against the member-scoped RPCs. */
final class MemberProfileRepository {
    private static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static volatile long retrySchemaAfter;

    static final class State {
        final boolean following, blocked, bookmarkSync, legacyCreatorsShared;
        final Integer followers, followingCount, friends;
        final JSONObject visibility;

        State(JSONObject row) {
            following = row.optBoolean("following");
            blocked = row.optBoolean("blocked");
            bookmarkSync = row.optBoolean("bookmark_sync");
            legacyCreatorsShared = row.optBoolean("legacy_creators_shared");
            followers = count(row, "followers");
            followingCount = count(row, "following_count");
            friends = count(row, "friends");
            JSONObject values = row.optJSONObject("visibility");
            visibility = values == null ? new JSONObject() : values;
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

    static void setFollowing(Context context, String target, boolean enabled,
                             ZeroChillSocialRepository.Callback<State> callback) {
        load(context, owner -> {
            JSONObject result = ZeroChillSocialRepository.memberRpc(context, owner, "zerochill_set_following",
                    new JSONObject().put("target", target).put("enabled", enabled));
            if (result == null) throw new IllegalStateException("Following is unavailable on this server.");
            return new State(result);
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
