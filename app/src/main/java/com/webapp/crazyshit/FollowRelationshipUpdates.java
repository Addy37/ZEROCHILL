package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/** A shared foreground connection carrying account-scoped invalidations. */
final class FollowRelationshipUpdates {
    private static final String TOPIC = "realtime:zerochill-relationships";
    private static final String TABLE = "zerochill_relationship_revision";
    private static final long HEARTBEAT_MS = 25_000L;
    private static final long JOIN_TIMEOUT_MS = 15_000L;
    private static final long TOKEN_REFRESH_MS = 45 * 60_000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService AUTH = Executors.newSingleThreadExecutor();
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS).build();
    private static FollowRelationshipUpdates active;

    private final Context context;
    private final String owner;
    private final SharedPreferences session;
    private final LinkedHashSet<Runnable> listeners = new LinkedHashSet<>();
    private final Runnable reconnect = this::connect;
    private final Runnable reconnectNow = this::restart;
    private final Runnable invalidate = this::notifyListeners;
    private final Runnable heartbeat = this::heartbeat;
    private final SharedPreferences.OnSharedPreferenceChangeListener sessionChanged = (prefs, key) ->
            MAIN.post(this::checkAccount);
    private WebSocket socket;
    private int generation, failures, counter;
    private String heartbeatRef = "";
    private boolean joined, subscribed, invalidationQueued;

    private FollowRelationshipUpdates(Context context, String owner) {
        this.context = context.getApplicationContext();
        this.owner = owner;
        session = ZeroChillSessionStore.preferences(this.context);
        session.registerOnSharedPreferenceChangeListener(sessionChanged);
    }

    /** Called on the main thread. The returned callback releases this foreground observer. */
    static Runnable observe(Context context, Runnable refresh) {
        String owner = ZeroChillSessionStore.currentUserId(context);
        if (owner.isEmpty()) return () -> {};
        if (active != null && !active.owner.equals(owner)) active.close();
        if (active == null) active = new FollowRelationshipUpdates(context, owner);
        FollowRelationshipUpdates connection = active;
        boolean first = connection.listeners.isEmpty();
        connection.listeners.add(refresh);
        if (first) connection.connect();
        return () -> {
            connection.listeners.remove(refresh);
            if (connection.listeners.isEmpty()) connection.close();
        };
    }

    private void connect() {
        if (active != this || listeners.isEmpty()) return;
        if (!checkAccount()) return;
        int attempt = ++generation;
        AUTH.execute(() -> {
            String token = "";
            try {
                if (owner.equals(ZeroChillSessionStore.currentUserId(context))) {
                    token = ZeroChillAccountRepository.accessTokenBlocking(context);
                }
            } catch (Exception ignored) {
                // Keep the existing screen usable while auth or connectivity recovers.
            }
            String accessToken = token;
            MAIN.post(() -> {
                if (active != this || attempt != generation || !checkAccount()) return;
                if (accessToken.isEmpty()) {
                    retry();
                    return;
                }
                String url = BuildConfig.ACCOUNT_SUPABASE_URL.replaceFirst("^https:", "wss:")
                        + "/realtime/v1/websocket";
                Request base = new Request.Builder().url(url).build();
                Request request = base.newBuilder().url(base.url().newBuilder()
                        .addQueryParameter("apikey", BuildConfig.ACCOUNT_SUPABASE_PUBLISHABLE_KEY)
                        .addQueryParameter("vsn", "1.0.0").build()).build();
                socket = CLIENT.newWebSocket(request, listener(accessToken));
                MAIN.postDelayed(() -> {
                    if (attempt == generation && !subscribed) retry();
                }, JOIN_TIMEOUT_MS);
            });
        });
    }

    private WebSocketListener listener(String token) {
        return new WebSocketListener() {
            @Override public void onOpen(WebSocket connection, Response response) {
                MAIN.post(() -> {
                    if (!current(connection)) return;
                    try {
                        JSONArray changes = new JSONArray();
                        for (String event : new String[]{"INSERT", "UPDATE"}) {
                            changes.put(new JSONObject().put("event", event).put("schema", "public")
                                    .put("table", TABLE).put("filter", "user_id=eq." + owner));
                        }
                        JSONObject config = new JSONObject()
                                .put("broadcast", new JSONObject().put("ack", false).put("self", false))
                                .put("presence", new JSONObject().put("key", "").put("enabled", false))
                                .put("postgres_changes", changes);
                        send(TOPIC, "phx_join", new JSONObject().put("config", config)
                                .put("access_token", token), "join");
                    } catch (JSONException invalid) {
                        retry();
                    }
                });
            }

            @Override public void onMessage(WebSocket connection, String text) {
                MAIN.post(() -> {
                    if (current(connection)) receive(text);
                });
            }

            @Override public void onClosing(WebSocket connection, int code, String reason) {
                MAIN.post(() -> { if (current(connection)) retry(); });
            }

            @Override public void onFailure(WebSocket connection, Throwable error, Response response) {
                MAIN.post(() -> { if (current(connection)) retry(); });
            }
        };
    }

    private void receive(String text) {
        try {
            JSONObject message = new JSONObject(text);
            String event = message.optString("event");
            String topic = message.optString("topic");
            String ref = message.optString("ref");
            JSONObject payload = message.optJSONObject("payload");
            if ("phx_reply".equals(event) && "phoenix".equals(topic) && ref.equals(heartbeatRef)) {
                heartbeatRef = "";
            } else if (TOPIC.equals(topic)) {
                if ("phx_reply".equals(event) && "join".equals(ref) && payload != null
                        && "ok".equals(payload.optString("status"))) {
                    JSONObject response = payload.optJSONObject("response");
                    JSONArray bindings = response == null ? null : response.optJSONArray("postgres_changes");
                    if (bindings == null || bindings.length() != 2) {
                        retry();
                        return;
                    }
                    joined = true;
                    MAIN.postDelayed(heartbeat, HEARTBEAT_MS);
                    confirmSubscription();
                } else if ("system".equals(event) && joined && payload != null
                        && "postgres_changes".equals(payload.optString("extension"))) {
                    if (!"ok".equals(payload.optString("status"))) {
                        retry();
                        return;
                    }
                    // The database subscription can finish after the channel join response.
                    queueInvalidation();
                } else if ("postgres_changes".equals(event) && joined && payload != null) {
                    JSONObject data = payload.optJSONObject("data");
                    JSONObject record = data == null ? null : data.optJSONObject("record");
                    if (record != null && owner.equals(record.optString("user_id"))) queueInvalidation();
                } else if ("phx_error".equals(event) || "phx_close".equals(event)
                        || ("phx_reply".equals(event) && "join".equals(ref))) {
                    retry();
                }
            }
        } catch (JSONException ignored) {
            // Non-protocol messages are never used to update account state.
        }
    }

    private void confirmSubscription() {
        subscribed = true;
        failures = 0;
        MAIN.removeCallbacks(reconnectNow);
        MAIN.postDelayed(reconnectNow, TOKEN_REFRESH_MS);
        queueInvalidation();
    }

    private void queueInvalidation() {
        if (!invalidationQueued) {
            invalidationQueued = true;
            MAIN.postDelayed(invalidate, 100L);
        }
    }

    private void notifyListeners() {
        invalidationQueued = false;
        if (checkAccount()) {
            for (Runnable listener : new LinkedHashSet<>(listeners)) {
                if (listeners.contains(listener)) listener.run();
            }
        }
    }

    private void heartbeat() {
        if (!joined || !checkAccount()) return;
        if (!heartbeatRef.isEmpty()) {
            retry();
            return;
        }
        heartbeatRef = Integer.toString(++counter);
        send("phoenix", "heartbeat", new JSONObject(), heartbeatRef);
        if (joined) MAIN.postDelayed(heartbeat, HEARTBEAT_MS);
    }

    private void send(String topic, String event, JSONObject payload, String ref) {
        try {
            if (socket == null || !socket.send(new JSONObject().put("topic", topic).put("event", event)
                    .put("payload", payload).put("ref", ref).toString())) retry();
        } catch (JSONException invalid) {
            retry();
        }
    }

    private boolean current(WebSocket connection) {
        return connection == socket && active == this && checkAccount();
    }

    private boolean checkAccount() {
        if (active != this) return false;
        if (owner.equals(ZeroChillSessionStore.currentUserId(context))) return true;
        close();
        return false;
    }

    private void restart() {
        stopSocket();
        connect();
    }

    private void retry() {
        stopSocket();
        failures = Math.min(6, failures + 1);
        MAIN.postDelayed(reconnect, Math.min(60_000L, 1_000L << failures));
    }

    private void stopSocket() {
        generation++;
        joined = false;
        subscribed = false;
        invalidationQueued = false;
        heartbeatRef = "";
        MAIN.removeCallbacks(heartbeat);
        MAIN.removeCallbacks(reconnectNow);
        MAIN.removeCallbacks(reconnect);
        MAIN.removeCallbacks(invalidate);
        WebSocket previous = socket;
        socket = null;
        if (previous != null) previous.cancel();
    }

    private void close() {
        stopSocket();
        listeners.clear();
        session.unregisterOnSharedPreferenceChangeListener(sessionChanged);
        if (active == this) active = null;
    }
}
