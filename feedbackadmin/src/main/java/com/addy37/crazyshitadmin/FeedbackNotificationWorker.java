package com.addy37.crazyshitadmin;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.util.List;

public final class FeedbackNotificationWorker extends Worker {
    private static final String PREFS = "zerochill_7_notification_state";
    private static final String LAST_EVENT = "last_feedback_event";

    public FeedbackNotificationWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull @Override public Result doWork() {
        String token = SecureTokenStore.read(getApplicationContext());
        if (token.isEmpty()) return Result.success();
        try {
            List<AdminRepository.Item> items = AdminRepository.list(token);
            if (items.isEmpty()) return Result.success();
            String previous = getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(LAST_EVENT, "");
            AdminRepository.Item newest = items.get(0);
            String current = newest.id + "|" + newest.lastMessageAt;
            getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(LAST_EVENT, current).apply();
            if (previous == null || previous.isEmpty() || previous.equals(current)) {
                return Result.success();
            }
            if ("user".equals(newest.lastSender)) notify(newest);
            return Result.success();
        } catch (SecurityException error) {
            return Result.failure();
        } catch (Exception error) {
            return Result.retry();
        }
    }

    private void notify(AdminRepository.Item item) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                getApplicationContext(), Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        Intent intent = new Intent(getApplicationContext(), FeedbackThreadActivity.class)
                .putExtra(FeedbackThreadActivity.EXTRA_FEEDBACK_ID, item.id);
        PendingIntent pending = PendingIntent.getActivity(
                getApplicationContext(),
                item.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = item.type.replace('_', ' ');
        String copy = item.lastMessage == null || item.lastMessage.trim().isEmpty()
                ? item.message : item.lastMessage;
        if (!"developer".equals(item.lastSender)) {
            copy = FeedbackDiagnostics.parseOriginal(item.type, item.section, item.message, copy).report;
        }
        NotificationCompat.Builder builder = new NotificationCompat.Builder(
                getApplicationContext(), AdminApplication.CHANNEL_ID)
                .setSmallIcon(com.addy37.crazyshitadmin.R.drawable.ic_admin_notification)
                .setContentTitle("ZeroChill feedback: " + title)
                .setContentText(copy)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(copy))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);
        NotificationManagerCompat.from(getApplicationContext())
                .notify(item.id.hashCode(), builder.build());
    }
}
