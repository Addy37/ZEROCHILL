package com.webapp.crazyshit;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.bumptech.glide.Glide;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Builds privacy-preserving Android notifications for server-delivered ZEROCHILL events. */
final class ZeroChillPushNotificationPresenter {
    static final String CHANNEL_MESSAGES = "messages_v1";
    static final String CHANNEL_SOCIAL = "social_v1";
    static final String PREF_MESSAGE_PREVIEWS = "message_notification_previews_enabled";
    static final String PREF_GROUP_MESSAGES = "message_notification_grouping_enabled";

    private static final String APP_PREFS = "app_prefs";
    private static final String GROUP_MESSAGES = "zerochill_direct_messages";
    private static final String GROUP_SOCIAL = "zerochill_social";
    private static final String FOLLOW_ALERT_TAG = "zerochill_follow:";
    private static final int MAX_PREVIEW_MESSAGES = 6;
    private static SharedPreferences.OnSharedPreferenceChangeListener appPrefsListener;

    private ZeroChillPushNotificationPresenter() { }

    static void initialize(Context context) {
        Context app = context.getApplicationContext();
        createMessagesChannel(app);
        createSocialChannel(app);
        SharedPreferences prefs = app.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE);
        if (appPrefsListener == null) {
            appPrefsListener = (shared, key) -> {
                if (PREF_MESSAGE_PREVIEWS.equals(key) || PREF_GROUP_MESSAGES.equals(key)) {
                    clearMessageNotifications(app);
                } else if (NotificationCoordinator.PREF_NEW_VIDEO_ALERTS.equals(key)
                        && !shared.getBoolean(NotificationCoordinator.PREF_NEW_VIDEO_ALERTS, true)) {
                    CreatorSystemNotificationPresenter.clear(app);
                }
            };
            prefs.registerOnSharedPreferenceChangeListener(appPrefsListener);
        }
    }

    static void showDirectMessage(
            Context context,
            String recipientId,
            String messageId,
            String senderId,
            String senderName
    ) {
        Context app = context.getApplicationContext();
        if (!isUuid(messageId) || !isUuid(senderId)) return;
        long accountEpoch = ZeroChillSessionStore.accountEpoch();
        if (!allowsDirectMessage(app, recipientId, accountEpoch)) return;

        offerDockMessage(app, recipientId, accountEpoch, messageId, senderId, senderName);
        if (!canPost(app)) return;

        createMessagesChannel(app);
        String name = cleanSenderName(senderName);
        SharedPreferences prefs = app.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE);
        boolean groupMessages = prefs.getBoolean(PREF_GROUP_MESSAGES, true);

        // Alert immediately with a local mascot fallback. The background worker upgrades the
        // notification with the sender's profile avatar and optional preview text without
        // holding the FCM callback open on network access.
        postDirectMessage(
                app,
                messageId,
                senderId,
                name,
                Collections.emptyList(),
                false,
                groupMessages,
                false,
                fallbackSenderAvatar(app)
        );
        enqueuePreviewUpgrade(app, recipientId, accountEpoch, messageId, senderId, name, groupMessages);
    }

    private static boolean allowsDirectMessage(Context app, String recipientId, long accountEpoch) {
        return isUuid(recipientId) && recipientId.equals(ZeroChillSessionStore.currentUserId(app))
                && accountEpoch == ZeroChillSessionStore.accountEpoch()
                && ZeroChillNotificationPreferences.cachedForAccount(app, recipientId).directMessages;
    }

    private static void offerDockMessage(Context app, String recipientId, long accountEpoch,
                                         String messageId, String senderId, String senderName) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (!allowsDirectMessage(app, recipientId, accountEpoch)) return;
            LiveDock.message(app, messageId, dockMessageTitle(messagePreviewsEnabled(app), senderName), () -> {
                if (allowsDirectMessage(app, recipientId, accountEpoch)) {
                    app.startActivity(dockReplyIntent(app, senderId, recipientId));
                }
            });
        });
    }

    private static boolean messagePreviewsEnabled(Context app) {
        return app.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE).getBoolean(PREF_MESSAGE_PREVIEWS, false);
    }

    static String dockMessageTitle(boolean previews, String senderName) {
        return previews ? "Message from " + cleanSenderName(senderName) : "New message";
    }

    static Intent dockReplyIntent(Context app, String senderId, String recipientId) {
        return messageIntent(app, senderId)
                .putExtra(ZeroChillMessageActivity.EXTRA_EXPECTED_ACCOUNT, recipientId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static void upgradeDirectMessagePreview(
            Context context,
            String recipientId,
            long receiptAccountEpoch,
            String messageId,
            String senderId,
            String senderName
    ) {
        Context app = context.getApplicationContext();
        if (!isUuid(messageId) || !isUuid(senderId) || !canPost(app)) return;
        long accountEpoch = ZeroChillSessionStore.accountEpoch();
        String account = recipientId.isEmpty() ? ZeroChillSessionStore.currentUserId(app) : recipientId;
        if (!allowsDirectMessage(app, account, accountEpoch)) return;

        SharedPreferences prefs = app.getSharedPreferences(APP_PREFS, Context.MODE_PRIVATE);
        boolean showPreviews = prefs.getBoolean(PREF_MESSAGE_PREVIEWS, false);
        boolean groupMessages = prefs.getBoolean(PREF_GROUP_MESSAGES, true);
        int notificationId = groupMessages
                ? conversationNotificationId(senderId)
                : notificationId(messageId);
        if (!isMessageNotificationActive(app, notificationId)) return;

        Bitmap avatar = senderAvatar(app, senderId);
        List<PreviewMessage> previews = showPreviews
                ? unreadPreviews(app, account, senderId, messageId, groupMessages)
                : Collections.emptyList();
        if (!isMessageNotificationActive(app, notificationId) || !allowsDirectMessage(app, account, accountEpoch)) return;

        boolean showPreview = !previews.isEmpty() && messagePreviewsEnabled(app);
        if (showPreview && accountEpoch == receiptAccountEpoch && !recipientId.isEmpty()) {
            for (PreviewMessage preview : previews) {
                if (!messageId.equalsIgnoreCase(preview.id)) continue;
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (allowsDirectMessage(app, account, receiptAccountEpoch) && messagePreviewsEnabled(app)) {
                        LiveDock.preview(messageId, preview.body);
                    }
                });
                break;
            }
        }

        postDirectMessage(
                app,
                messageId,
                senderId,
                cleanSenderName(senderName),
                previews,
                showPreview,
                groupMessages,
                true,
                avatar
        );
    }

    static void clearMessageNotifications(Context context) {
        LiveDock.clearMessage();
        if (context == null || Build.VERSION.SDK_INT < 23) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        for (StatusBarNotification active : manager.getActiveNotifications()) {
            Notification notification = active.getNotification();
            if (notification != null && CHANNEL_MESSAGES.equals(notification.getChannelId())) {
                manager.cancel(active.getId());
            }
        }
    }

    private static boolean isMessageNotificationActive(Context context, int id) {
        if (Build.VERSION.SDK_INT < 23) return true;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        for (StatusBarNotification active : manager.getActiveNotifications()) {
            if (active.getId() != id) continue;
            Notification notification = active.getNotification();
            return notification != null && CHANNEL_MESSAGES.equals(notification.getChannelId());
        }
        return false;
    }

    private static void enqueuePreviewUpgrade(
            Context context,
            String recipientId,
            long accountEpoch,
            String messageId,
            String senderId,
            String senderName,
            boolean grouped
    ) {
        Data input = new Data.Builder()
                .putString(DirectMessagePreviewWorker.INPUT_RECIPIENT_ID, recipientId)
                .putLong(DirectMessagePreviewWorker.INPUT_ACCOUNT_EPOCH, accountEpoch)
                .putString(DirectMessagePreviewWorker.INPUT_MESSAGE_ID, messageId)
                .putString(DirectMessagePreviewWorker.INPUT_SENDER_ID, senderId)
                .putString(DirectMessagePreviewWorker.INPUT_SENDER_NAME, senderName)
                .build();
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(DirectMessagePreviewWorker.class)
                .setInputData(input)
                .setConstraints(constraints)
                .build();
        String key = grouped ? senderId : messageId;
        WorkManager.getInstance(context).enqueueUniqueWork(
                "zerochill-dm-preview-" + key,
                ExistingWorkPolicy.REPLACE,
                request
        );
    }

    private static void postDirectMessage(
            Context app,
            String messageId,
            String senderId,
            String senderName,
            List<PreviewMessage> previews,
            boolean showPreviews,
            boolean groupMessages,
            boolean silentUpdate,
            Bitmap senderAvatar
    ) {
        int id = groupMessages ? conversationNotificationId(senderId) : notificationId(messageId);
        PendingIntent open = messagePendingIntent(app, senderId, id);

        Notification publicVersion = new NotificationCompat.Builder(app, CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_notification_crazyshit)
                .setContentTitle("New ZEROCHILL message")
                .setContentText("Open ZEROCHILL to view it.")
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build();

        NotificationCompat.Builder builder = new NotificationCompat.Builder(app, CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_notification_crazyshit)
                .setColor(UiPalette.PRIMARY)
                .setContentTitle(senderName)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis())
                .setOnlyAlertOnce(silentUpdate);
        if (senderAvatar != null) builder.setLargeIcon(senderAvatar);
        if (groupMessages) builder.setGroup(GROUP_MESSAGES);

        if (showPreviews && previews != null && !previews.isEmpty()) {
            Person you = new Person.Builder().setName("You").build();
            Person.Builder senderBuilder = new Person.Builder()
                    .setName(senderName)
                    .setKey(senderId);
            if (senderAvatar != null) {
                senderBuilder.setIcon(IconCompat.createWithBitmap(senderAvatar));
            }
            Person sender = senderBuilder.build();
            NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(you)
                    .setGroupConversation(false);
            for (PreviewMessage preview : previews) {
                style.addMessage(preview.body, preview.timestamp, sender);
            }
            PreviewMessage latest = previews.get(previews.size() - 1);
            builder.setContentText(latest.body)
                    .setStyle(style)
                    .setNumber(previews.size());
        } else {
            builder.setContentText("Sent you a message")
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(
                            senderName + " sent you a message."
                    ));
        }

        NotificationManagerCompat.from(app).notify(id, builder.build());
    }

    static void showSocialActivity(
            Context context,
            String eventId,
            String entryId,
            String socialType,
            String actorName
    ) {
        showSocialActivity(context, eventId, entryId, socialType, actorName, "");
    }

    static void showSocialActivity(Context context, String eventId, String entryId,
                                   String socialType, String actorName, String owner) {
        Context app = context.getApplicationContext();
        if (clean(eventId).isEmpty() || clean(entryId).isEmpty() || !isSocialType(socialType) || !canPost(app)) return;
        if (!ZeroChillAccountRepository.hasStoredSession(app)) return;
        if (!ZeroChillNotificationPreferences.cached(app).allowsSocial(socialType)) return;

        createSocialChannel(app);
        String name = cleanSenderName(actorName);
        boolean reply = ZeroChillSocialRepository.SocialActivity.TYPE_REPLY.equals(socialType);
        boolean request = ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_REQUEST.equals(socialType);
        boolean approved = ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_APPROVED.equals(socialType);
        boolean relationshipAlert = request || approved;
        if (relationshipAlert && !ownsFollowAlert(app, owner)) return;
        String action = request ? "Requested to follow you" : approved ? "Approved your follow request"
                : ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW.equals(socialType)
                ? "Followed you" : reply ? "Replied to your comment" : "Liked your comment";
        PendingIntent open = socialPendingIntent(app, request ? "" : entryId, eventId, owner);

        Notification publicVersion = new NotificationCompat.Builder(app, CHANNEL_SOCIAL)
                .setSmallIcon(R.drawable.ic_notification_crazyshit)
                .setContentTitle("New ZEROCHILL social activity")
                .setContentText("Open ZEROCHILL to view it.")
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build();

        Notification notification = new NotificationCompat.Builder(app, CHANNEL_SOCIAL)
                .setSmallIcon(R.drawable.ic_notification_crazyshit)
                .setColor(UiPalette.PRIMARY)
                .setContentTitle(name)
                .setContentText(action)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(name + " " + action.toLowerCase() + "."))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setGroup(GROUP_SOCIAL)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(request ? 3_600_000L : 0L)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis())
                .build();

        NotificationManagerCompat manager = NotificationManagerCompat.from(app);
        int id = socialNotificationId(eventId);
        if (!relationshipAlert) {
            manager.notify(id, notification);
        } else if (ownsFollowAlert(app, owner)) {
            String tag = FOLLOW_ALERT_TAG + owner;
            manager.notify(tag, id, notification);
            if (!ownsFollowAlert(app, owner)) manager.cancel(tag, id);
        }
    }

    private static boolean ownsFollowAlert(Context context, String owner) {
        return !owner.isEmpty() && owner.equals(ZeroChillSessionStore.currentUserId(context));
    }

    static void cancelFollowRequest(Context context, String owner, String requestId) {
        NotificationManagerCompat.from(context).cancel(FOLLOW_ALERT_TAG + owner,
                socialNotificationId("follow_request:" + requestId));
    }

    static void clearFollowAlerts(Context context, String keepOwner) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        for (android.service.notification.StatusBarNotification notice : manager.getActiveNotifications()) {
            String tag = notice.getTag();
            if (tag != null && tag.startsWith(FOLLOW_ALERT_TAG) && !tag.equals(FOLLOW_ALERT_TAG + keepOwner)) {
                manager.cancel(tag, notice.getId());
            }
        }
    }

    static Intent messageIntent(Context context, String senderId) {
        Intent intent = new Intent(context, ZeroChillMessageActivity.class);
        intent.putExtra(ZeroChillMessageActivity.EXTRA_USER_ID, senderId);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    static Intent socialIntent(Context context, String entryId) {
        Intent intent = new Intent(context, UpdateInboxActivity.class);
        intent.putExtra(UpdateInboxActivity.EXTRA_SOCIAL_PUSH_ENTRY_ID, entryId);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return intent;
    }

    static int notificationId(String messageId) {
        return 12_000 + Math.abs((messageId == null ? "" : messageId).hashCode() % 20_000);
    }

    static int conversationNotificationId(String senderId) {
        return 52_000 + Math.abs((senderId == null ? "" : senderId).hashCode() % 20_000);
    }

    static int socialNotificationId(String eventId) {
        return 32_000 + Math.abs((eventId == null ? "" : eventId).hashCode() % 20_000);
    }

    static String cleanSenderName(String value) {
        String clean = value == null ? "" : value.replaceAll("[\\p{Cntrl}]", "")
                .replaceAll("\\s+", " ").trim();
        if (clean.length() > 64) clean = clean.substring(0, 64).trim();
        return clean.isEmpty() ? "Someone on ZEROCHILL" : clean;
    }

    static String cleanMessagePreview(String value) {
        value = ZeroChillVideoCard.preview(value);
        String clean = value == null ? "" : value.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "")
                .replaceAll("[\\n\\r\\t]+", " ")
                .replaceAll("\\s+", " ").trim();
        if (clean.length() > 500) clean = clean.substring(0, 500).trim() + "…";
        return clean;
    }

    private static List<PreviewMessage> unreadPreviews(
            Context context,
            String account,
            String senderId,
            String messageId,
            boolean grouped
    ) {
        try {
            String raw = ZeroChillAccountRepository.restBlocking(
                    context,
                    account,
                    "GET",
                    "/rest/v1/rpc/visible_zerochill_direct_messages"
                            + "?select=id,body,created_at"
                            + "&sender_id=eq." + senderId
                            + "&recipient_id=eq." + account
                            + "&read_at=is.null"
                            + "&order=created_at.desc"
                            + "&limit=" + MAX_PREVIEW_MESSAGES,
                    null
            );
            JSONArray rows = new JSONArray(raw);
            ArrayList<PreviewMessage> result = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String id = clean(row.optString("id"));
                String body = cleanMessagePreview(row.optString("body"));
                if (body.isEmpty()) continue;
                if (!grouped && !messageId.equalsIgnoreCase(id)) continue;
                result.add(new PreviewMessage(id, body, timestamp(row.optString("created_at"))));
            }
            Collections.reverse(result);
            return result;
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
    }

    private static Bitmap senderAvatar(Context context, String senderId) {
        Bitmap fallback = fallbackSenderAvatar(context);
        String account = ZeroChillSessionStore.currentUserId(context);
        if (!isUuid(account) || !isUuid(senderId)) return fallback;
        try {
            String raw = ZeroChillAccountRepository.restBlocking(
                    context,
                    account,
                    "GET",
                    "/rest/v1/profiles?select=avatar_path&user_id=eq." + senderId + "&limit=1",
                    null
            );
            JSONArray rows = new JSONArray(raw);
            if (rows.length() == 0) return fallback;
            JSONObject row = rows.optJSONObject(0);
            String avatarPath = row == null ? "" : clean(row.optString("avatar_path"));
            String avatarUrl = ZeroChillAccountRepository.avatarUrl(avatarPath);
            if (avatarUrl.isEmpty()) return fallback;
            int size = senderAvatarSize(context);
            return Glide.with(context.getApplicationContext())
                    .asBitmap()
                    .load(avatarUrl)
                    .circleCrop()
                    .submit(size, size)
                    .get();
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static Bitmap fallbackSenderAvatar(Context context) {
        Drawable drawable = ContextCompat.getDrawable(context, R.drawable.ic_zerochill_loader_devil);
        if (drawable == null) return null;
        int size = senderAvatarSize(context);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, size, size);
        drawable.draw(canvas);
        return bitmap;
    }

    private static int senderAvatarSize(Context context) {
        return Math.max(128, Math.round(
                72f * context.getResources().getDisplayMetrics().density
        ));
    }

    private static long timestamp(String value) {
        try {
            return Instant.parse(clean(value)).toEpochMilli();
        } catch (Exception ignored) {
            return System.currentTimeMillis();
        }
    }

    private static PendingIntent messagePendingIntent(Context context, String senderId, int requestCode) {
        return PendingIntent.getActivity(
                context,
                requestCode,
                messageIntent(context, senderId),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private static PendingIntent socialPendingIntent(Context context, String entryId, String eventId, String owner) {
        Intent intent = socialIntent(context, entryId);
        if (!owner.isEmpty()) {
            intent.setData(android.net.Uri.parse("zerochill://follow-alert/" + owner + "/" + eventId));
            if (entryId.isEmpty()) intent.putExtra(UpdateInboxActivity.EXTRA_FOLLOW_REQUESTS, owner);
        }
        return PendingIntent.getActivity(context, socialNotificationId(eventId), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static boolean canPost(Context context) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_GRANTED) return false;
        return NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    private static void createMessagesChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_MESSAGES,
                "Messages",
                NotificationManager.IMPORTANCE_DEFAULT
        );
        channel.setDescription("Direct message alerts from other ZEROCHILL users");
        channel.enableLights(true);
        channel.setLightColor(UiPalette.PRIMARY);
        channel.setShowBadge(true);
        manager.createNotificationChannel(channel);
    }

    private static void createSocialChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_SOCIAL,
                "Social",
                NotificationManager.IMPORTANCE_DEFAULT
        );
        channel.setDescription("Replies and likes on your ZEROCHILL comments");
        channel.enableLights(true);
        channel.setLightColor(UiPalette.PRIMARY);
        channel.setShowBadge(true);
        manager.createNotificationChannel(channel);
    }

    private static boolean isUuid(String value) {
        try {
            String clean = value == null ? "" : value.trim();
            return UUID.fromString(clean).toString().equalsIgnoreCase(clean);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isSocialType(String value) {
        return ZeroChillSocialRepository.SocialActivity.TYPE_REPLY.equals(value)
                || ZeroChillSocialRepository.SocialActivity.TYPE_LIKE.equals(value)
                || ZeroChillSocialRepository.SocialActivity.opensProfile(value)
                || ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_REQUEST.equals(value);
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class PreviewMessage {
        final String id;
        final String body;
        final long timestamp;

        PreviewMessage(String id, String body, long timestamp) {
            this.id = id;
            this.body = body;
            this.timestamp = timestamp;
        }
    }
}
