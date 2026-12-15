package com.webapp.crazyshit;

import androidx.annotation.NonNull;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/** Receives Firebase installation lifecycle callbacks and privacy-safe server push data. */
public final class ZeroChillFirebaseMessagingService extends FirebaseMessagingService {
    @Override
    public void onRegistered(@NonNull String installationId) {
        super.onRegistered(installationId);
        ZeroChillPushRegistration.onRegistered(this, installationId);
    }

    @Override
    public void onUnregistered(@NonNull String installationId) {
        super.onUnregistered(installationId);
        ZeroChillPushRegistration.onUnregistered(this, installationId);
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);
        Map<String, String> data = remoteMessage.getData();
        String type = clean(data.get("type"));
        String recipientId = clean(data.get("recipient_id"));
        String currentUserId = ZeroChillSessionStore.currentUserId(this);
        if (currentUserId.isEmpty() || !currentUserId.equalsIgnoreCase(recipientId)) return;

        if ("direct_message".equals(type)) {
            ZeroChillPushNotificationPresenter.showDirectMessage(
                    this,
                    currentUserId,
                    clean(data.get("message_id")),
                    clean(data.get("sender_id")),
                    clean(data.get("sender_name"))
            );
            return;
        }

        if ("follow_request".equals(type) || "follow_approved".equals(type)) {
            FollowAlertWorker.enqueue(this, currentUserId, type, clean(data.get("event_id")));
            return;
        }

        String socialType;
        if ("comment_reply".equals(type)) socialType = ZeroChillSocialRepository.SocialActivity.TYPE_REPLY;
        else if ("comment_like".equals(type)) socialType = ZeroChillSocialRepository.SocialActivity.TYPE_LIKE;
        else if ("new_follower".equals(type)) socialType = ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW;
        else return;

        String eventId = clean(data.get("event_id"));
        UpdateInboxStore.Entry entry = UpdateInboxStore.recordSocialPush(
                this,
                recipientId,
                eventId,
                socialType,
                clean(data.get("actor_id")),
                clean(data.get("actor_name")),
                clean(data.get("page_url")),
                clean(data.get("comment_id"))
        );
        if (entry == null) return;
        ZeroChillPushNotificationPresenter.showSocialActivity(
                this,
                eventId,
                entry.id,
                socialType,
                clean(data.get("actor_name"))
        );
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
