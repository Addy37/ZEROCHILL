package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class ZeroChillPushNotificationPresenterTest {
    @Test
    public void directMessageIntentOpensExactConversation() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String sender = "707ec1ff-d140-4081-a254-b2bf5d9342b2";

        Intent intent = ZeroChillPushNotificationPresenter.messageIntent(activity, sender);

        assertEquals(ZeroChillMessageActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(sender, intent.getStringExtra(ZeroChillMessageActivity.EXTRA_USER_ID));
    }

    @Test
    public void dockReplyCarriesTheRecipientAccountAndSenderConversation() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String sender = "707ec1ff-d140-4081-a254-b2bf5d9342b2";
        String recipient = "550e8400-e29b-41d4-a716-446655440000";

        Intent intent = ZeroChillPushNotificationPresenter.dockReplyIntent(activity, sender, recipient);

        assertEquals(ZeroChillMessageActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(sender, intent.getStringExtra(ZeroChillMessageActivity.EXTRA_USER_ID));
        assertEquals(recipient, intent.getStringExtra(ZeroChillMessageActivity.EXTRA_EXPECTED_ACCOUNT));
        assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
    }

    @Test
    public void dockSenderNameIsHiddenUntilPreviewsAreEnabled() {
        assertEquals("New message", ZeroChillPushNotificationPresenter.dockMessageTitle(false, "Alice"));
        assertEquals("Message from Alice", ZeroChillPushNotificationPresenter.dockMessageTitle(true, " Alice\t"));
    }

    @Test
    public void senderAndPreviewTextAreSanitized() {
        assertEquals("Someone on ZEROCHILL", ZeroChillPushNotificationPresenter.cleanSenderName(" \n\t "));
        assertEquals("vjplus", ZeroChillPushNotificationPresenter.cleanSenderName("  vjplus  "));
        assertEquals(64, ZeroChillPushNotificationPresenter.cleanSenderName("x".repeat(100)).length());
        assertEquals("hello there", ZeroChillPushNotificationPresenter.cleanMessagePreview("hello\nthere"));
        assertEquals(501, ZeroChillPushNotificationPresenter.cleanMessagePreview("x".repeat(700)).length());
    }

    @Test
    public void socialIntentOpensNotificationCenterWithExactEntry() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String entryId = "social-entry-123";

        Intent intent = ZeroChillPushNotificationPresenter.socialIntent(activity, entryId);

        assertEquals(UpdateInboxActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(entryId, intent.getStringExtra(UpdateInboxActivity.EXTRA_SOCIAL_PUSH_ENTRY_ID));
    }

    @Test
    public void socialEventProducesStableSeparateNotificationId() {
        String eventId = "reply:550e8400-e29b-41d4-a716-446655440000";
        assertEquals(
                ZeroChillPushNotificationPresenter.socialNotificationId(eventId),
                ZeroChillPushNotificationPresenter.socialNotificationId(eventId)
        );
    }

    @Test
    public void messageAndConversationIdsAreStableButDifferent() {
        String message = "12345678-1234-4234-8234-123456789012";
        String sender = "707ec1ff-d140-4081-a254-b2bf5d9342b2";
        assertEquals(
                ZeroChillPushNotificationPresenter.notificationId(message),
                ZeroChillPushNotificationPresenter.notificationId(message)
        );
        assertEquals(
                ZeroChillPushNotificationPresenter.conversationNotificationId(sender),
                ZeroChillPushNotificationPresenter.conversationNotificationId(sender)
        );
        assertNotEquals(
                ZeroChillPushNotificationPresenter.notificationId(message),
                ZeroChillPushNotificationPresenter.conversationNotificationId(sender)
        );
    }
}
