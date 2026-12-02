package com.webapp.crazyshit;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.OutOfQuotaPolicy;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Verifies a Firebase follow event with the current account before displaying it. */
public final class FollowAlertWorker extends Worker {
    private static final String OWNER = "owner";
    private static final String KIND = "kind";
    private static final String EVENT = "event";
    private static final String REQUEST = ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_REQUEST;
    private static final String APPROVED = ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_APPROVED;

    public FollowAlertWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    static void enqueue(Context context, String owner, String kind, String event) {
        if (!valid(kind, event) || !owner.equals(ZeroChillSessionStore.currentUserId(context))) return;
        OneTimeWorkRequest.Builder work = new OneTimeWorkRequest.Builder(FollowAlertWorker.class)
                .setInputData(new Data.Builder().putString(OWNER, owner).putString(KIND, kind)
                        .putString(EVENT, event).build())
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS);
        if (Build.VERSION.SDK_INT >= 31) {
            work.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST);
        }
        WorkManager.getInstance(context).enqueueUniqueWork("follow-alert:" + owner + ":" + event,
                ExistingWorkPolicy.KEEP, work.build());
    }

    @NonNull @Override
    public Result doWork() {
        Context context = getApplicationContext();
        String owner = getInputData().getString(OWNER);
        String kind = getInputData().getString(KIND);
        String eventId = getInputData().getString(EVENT);
        if (owner == null || owner.isEmpty() || !valid(kind, eventId)
                || !owner.equals(ZeroChillSessionStore.currentUserId(context))) return Result.success();
        try {
            JSONObject alert = ZeroChillSocialRepository.validateFollowAlert(
                    context, owner, eventId.substring(kind.length() + 1), kind);
            if (alert == null || !owner.equals(ZeroChillSessionStore.currentUserId(context))) return Result.success();
            String actorName = alert.optString("actor_name");
            if (REQUEST.equals(kind)) {
                if (rememberRequest(context, owner, eventId)) {
                    ZeroChillPushNotificationPresenter.showSocialActivity(
                            context, eventId, eventId, kind, actorName, owner);
                }
            } else {
                UpdateInboxStore.Entry entry = UpdateInboxStore.recordFollowApproval(context, owner, eventId,
                        alert.optString("actor_id"), actorName, alert.optString("avatar_path"),
                        FollowRequestInbox.timestamp(alert.optString("event_at")));
                if (entry != null) {
                    ZeroChillPushNotificationPresenter.showSocialActivity(
                            context, eventId, entry.id, kind, actorName, owner);
                }
            }
        } catch (IOException error) {
            if (getRunAttemptCount() < 2) return Result.retry();
        } catch (Exception ignored) {
            // Account revocation or malformed state must fail closed.
        }
        return Result.success();
    }

    private static boolean valid(String kind, String event) {
        return (REQUEST.equals(kind) || APPROVED.equals(kind)) && event != null
                && event.matches(kind + ":[a-fA-F0-9-]{36}");
    }

    private static synchronized boolean rememberRequest(Context context, String owner, String event) {
        SharedPreferences seen = context.getSharedPreferences("zerochill_follow_alert_receipts", Context.MODE_PRIVATE);
        String key = owner + ":" + event;
        long now = System.currentTimeMillis();
        if (seen.getLong(key, 0L) >= now - 3_600_000L) return false;
        SharedPreferences.Editor edits = seen.edit();
        for (Map.Entry<String, ?> row : seen.getAll().entrySet()) {
            if (row.getValue() instanceof Long && (Long) row.getValue() < now - 3_600_000L) {
                edits.remove(row.getKey());
            }
        }
        edits.putLong(key, now).apply();
        return true;
    }
}
