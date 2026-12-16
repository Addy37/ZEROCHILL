package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Render real adapters and actions using local records without starting a session or messaging a user. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35, qualifiers = "w360dp-h780dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LibrarySocialDestinationsTest {
    private static <T extends Activity> T shell(Class<T> type) throws Exception {
        T host = Robolectric.buildActivity(type).get();
        AppearanceTheme.setAccent(host, AppearanceTheme.Accent.PURPLE);
        if (host instanceof ZeroChillMessageActivity) ReflectionHelpers.setField(host, "partnerId", "orbit");
        invoke(host, host instanceof ZeroChillSocialSettingsActivity ? "buildShell" : "buildUi");
        if (!(host instanceof UpdateInboxActivity)) field(host, "progress").setVisibility(View.GONE);
        return host;
    }

    private static View field(Activity host, String name) { return ReflectionHelpers.getField(host, name); }

    private static void invoke(Object owner, String name, Object... arguments) throws Exception {
        Class<?>[] signature = arguments.length == 0 ? new Class<?>[0]
                : new Class<?>[]{arguments[0] instanceof List ? List.class : arguments[0].getClass()};
        Method method = owner.getClass().getDeclaredMethod(name, signature);
        method.setAccessible(true);
        method.invoke(owner, arguments);
    }

    private static void capture(Activity host, String name, int width, int height) throws Exception {
        View root = ((ViewGroup) host.findViewById(android.R.id.content)).getChildAt(0);
        ZeroChillPublicProfileUiTest.capture(root, "library-social26-" + name + ".png", width, height);
    }

    private static ZeroChillSocialRepository.PublicProfile profile(String id) throws Exception {
        return new ZeroChillSocialRepository.PublicProfile(new JSONObject()
                .put("user_id", id).put("username", id).put("display_name", id.equals("orbit") ? "Nova" : id), false);
    }

    private static ZeroChillSocialRepository.DirectMessage message(String from, int minute, String text) throws Exception {
        return new ZeroChillSocialRepository.DirectMessage(new JSONObject()
                .put("id", "row" + minute).put("sender_id", from)
                .put("recipient_id", from.equals("me") ? "orbit" : "me")
                .put("created_at", "2026-12-15T19:" + minute + ":00Z").put("body", text));
    }

    @Test public void conversationsAndSelectionStayUsableOnNarrowScreen() throws Exception {
        ZeroChillInboxActivity host = shell(ZeroChillInboxActivity.class);
        RecyclerView list = (RecyclerView) field(host, "recycler");
        ArrayList<ZeroChillSocialRepository.Conversation> rows = new ArrayList<>();
        String[] names = {"orbit", "Riley", "Avery", "Morgan", "Sky", "Cass", "Reese"};
        String[] previews = {"Did you catch the finale?", "I saved a few for the weekend.",
                "Shared a video", "https://example.org/preview", "See you later!", "Shared a video",
                "That ending was worth the wait."};
        for (int i = 0; i < names.length; i++) rows.add(new ZeroChillSocialRepository.Conversation(
                profile(names[i]), message(names[i], 58 - i * 7, previews[i]), Math.max(0, 2 - i)));
        invoke(list.getAdapter(), "replace", rows);
        invoke(host, "renderCounts");
        capture(host, "inbox", 360, 780);
        TextView action = (TextView)field(host, "composeAction");
        assertNotNull(action.getCompoundDrawables()[0]);
        assertTrue(action.getHeight() >= 48);
        RecyclerView.ViewHolder media = list.findViewHolderForAdapterPosition(2);
        TextView preview = ReflectionHelpers.getField(media, "preview");
        assertNotNull(preview.getCompoundDrawables()[0]);
        RecyclerView.Adapter adapter = list.getAdapter();
        adapter.bindViewHolder(media, 0);
        assertNull(preview.getCompoundDrawables()[0]);
        adapter.bindViewHolder(media, 2);
        assertEquals("3 unread messages", ((TextView) field(host, "status")).getText().toString());
        assertTrue(list.getChildAt(0).performLongClick());
        capture(host, "selection", 320, 640);
        assertTrue(field(host, "title").getWidth() > 0);
        assertTrue(field(host, "deleteAction").getWidth() >= 48);
        assertEquals(View.GONE, field(host, "composeAction").getVisibility());
        host.onBackPressed();
        assertEquals(View.VISIBLE, field(host, "composeAction").getVisibility());
    }

    @Test public void newMessageSheetWrapsEmptySearchAndValidatesLocally() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            AppearanceTheme.setAccent(host, AppearanceTheme.Accent.PURPLE);
            android.app.Dialog dialog = ZeroChillNewMessageDialog.show(host);
            try {
                ViewGroup root = dialog.findViewById(android.R.id.content);
                root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.AT_MOST));
                assertTrue(root.getMeasuredHeight() < 400);
                ZeroChillPublicProfileUiTest.capture(root, "library-social26-new-message.png", 320, root.getMeasuredHeight());
                assertTrue(LibraryProfileTest.description(root, "Search ZEROCHILL usernames").performClick());
                assertNotNull(LibraryProfileTest.text(root, "Enter 2 to 20 username characters (letters, numbers or _)."));
            } finally {
                dialog.dismiss();
            }
        }
    }

    @Test public void realThreadShowsDraftAndBothParticipants() throws Exception {
        ZeroChillMessageActivity host = shell(ZeroChillMessageActivity.class);
        ReflectionHelpers.setField(host, "partner", profile("orbit"));
        ((TextView) field(host, "title")).setText("Nova");
        ((TextView) field(host, "subtitle")).setText("@orbit");
        ImageView avatar = (ImageView) field(host, "avatar");
        avatar.setPadding(0, 0, 0, 0);
        avatar.clearColorFilter();
        avatar.setImageDrawable(new LibrarySocialStyle.Initial(host, "Nova"));
        RecyclerView list = (RecyclerView) field(host, "recycler");
        invoke(list.getAdapter(), "replace", Arrays.asList(
                message("orbit", 11, "Did you catch the finale?"),
                message("me", 12, "Just finished it. That last scene was incredible."),
                message("me", 13, "Did you stay for the credits?"),
                message("orbit", 14, "Wait, there’s more?"),
                message("me", 18, "Right at the end!"),
                message("orbit", 40, "I’m going back to watch it now.")));
        EditText input = (EditText) field(host, "composer");
        assertFalse(field(host, "send").isEnabled());
        input.setText("Let me know what you think");
        capture(host, "thread", 360, 710);
        assertTrue(field(host, "send").isEnabled());
        assertTrue(list.getChildCount() >= 4);
        capture(host, "thread-compact", 320, 410);
        assertEquals("Let me know what you think", input.getText().toString());
        assertTrue(input.getHeight() >= 48);
        ViewGroup bar = (ViewGroup) input.getParent();
        View attach = LibraryProfileTest.description(bar, "Attach photo or GIF");
        assertTrue(attach.getTop() >= 0 && attach.getBottom() <= bar.getHeight());
        assertEquals(attach.getBottom(), field(host, "send").getBottom());
    }

    @Test public void notificationsFilterToSocialOnly() throws Exception {
        UpdateInboxActivity host = shell(UpdateInboxActivity.class);
        ArrayList<UpdateInboxStore.Entry> entries = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            UpdateInboxStore.Entry event = new UpdateInboxStore.Entry();
            event.id = "local" + i;
            event.category = i == 1 ? UpdateInboxStore.CATEGORY_APP : UpdateInboxStore.CATEGORY_SOCIAL;
            event.actorName = i == 0 ? "Nova" : "Riley";
            event.title = i == 1 ? "ZEROCHILL update" : i == 0 ? "Nova replied to your comment" : "Riley liked your comment";
            event.subtitle = i == 1 ? "A new version is available." : "That was a great episode.";
            event.socialType = i == 0 ? ZeroChillSocialRepository.SocialActivity.TYPE_REPLY
                    : i == 2 ? ZeroChillSocialRepository.SocialActivity.TYPE_LIKE : "";
            event.read = i > 0;
            event.timestamp = System.currentTimeMillis() - (i == 2 ? 86400000L : 600000L + i * 900000L);
            entries.add(event);
        }
        ReflectionHelpers.setField(host, "history", entries);
        ReflectionHelpers.setField(host, "historyReady", true);
        invoke(host, "publishHistory");
        NotificationInboxTestIdle.await(host);
        FollowRequestInbox requests = ReflectionHelpers.getField(host, "followRequests");
        ReflectionHelpers.setField(requests, "active", true);
        ReflectionHelpers.setField(requests, "available", true);
        requests.setVisible(true);
        capture(host, "notifications", 360, 670);
        assertTrue(requests.view().getHeight() >= 48);
        assertNotNull(((TextView) requests.view()).getCompoundDrawables()[0]);
        assertNotNull(((TextView) requests.view()).getCompoundDrawables()[2]);
        RecyclerView list = (RecyclerView) field(host, "recycler");
        assertEquals(3, list.getAdapter().getItemCount());
        for (String key : new String[]{"allFilter", "socialFilter", "creatorsFilter", "appFilter"}) {
            TextView tab = (TextView) field(host, key);
            assertTrue(tab.getHeight() >= 48);
            assertTrue(tab.getLayout().getLineWidth(0) > 0);
            assertTrue(tab.getLayout().getLineRight(0) <= tab.getWidth());
        }
        field(host, "socialFilter").performClick();
        NotificationInboxTestIdle.await(host);
        assertEquals(2, list.getAdapter().getItemCount());
        assertTrue(field(host, "socialFilter").isSelected());
        field(host, "appFilter").performClick();
        NotificationInboxTestIdle.await(host);
        assertEquals(View.GONE, requests.view().getVisibility());
        assertEquals(1, list.getAdapter().getItemCount());
    }

    @Test @Config(qualifiers = "w320dp-h720dp-mdpi")
    public void narrowPhoneWrapsLongNamesAndKeepsMediaPreviewsReachable() throws Exception {
        ZeroChillInboxActivity host = shell(ZeroChillInboxActivity.class);
        RecyclerView list = (RecyclerView) field(host, "recycler");
        List<ZeroChillSocialRepository.Conversation> sample = new ArrayList<>();
        String name = "The Midnight Radio Collective";
        for (int i=0; i<6; i++) {
            JSONObject data = new JSONObject().put("id", "media" + i)
                    .put("sender_id", name + i).put("recipient_id", "me")
                    .put("created_at", "2026-12-10T12:00:00Z");
            if (i == 0 || i == 4) data.put("attachment_bucket", i == 0 ? "social-gifs" : "social-photos")
                    .put("attachment_path", "fixture/" + i);
            else data.put("body", i == 2 ? "Shared a video" :
                    "The whole team agreed on a new time for the weekend preview. Can you make it after lunch?");
            sample.add(new ZeroChillSocialRepository.Conversation(
                    profile(i == 0 ? name : new String[]{"Sky","Emery","Morgan","Rowan","Sam","Riley"}[i]),
                    new ZeroChillSocialRepository.DirectMessage(data), 0));
        }
        invoke(list.getAdapter(), "replace", sample);
        invoke(host, "renderCounts");
        capture(host, "read", 320, 720);
        assertEquals("6 conversations", ((TextView) field(host, "status")).getText().toString());
        assertTrue(list.getChildAt(0).getContentDescription().toString().contains("GIF"));
        assertTrue(list.getChildAt(4).getContentDescription().toString().contains("Photo"));
        TextView longPreview = ReflectionHelpers.getField(list.findViewHolderForAdapterPosition(1), "preview");
        assertEquals(2, longPreview.getLineCount());
        assertTrue(longPreview.getLayout().getEllipsisCount(1) > 0);
    }

    @Test @Config(qualifiers = "w320dp-h740dp-mdpi")
    public void largeTextKeepsNotificationToolsAndSelectedFilterVisible() throws Exception {
        UpdateInboxActivity host = Robolectric.buildActivity(UpdateInboxActivity.class).get();
        android.content.res.Configuration config = new android.content.res.Configuration(
                host.getResources().getConfiguration());
        config.fontScale = 1.5f;
        host.getResources().updateConfiguration(config, host.getResources().getDisplayMetrics());
        AppearanceTheme.setAccent(host, AppearanceTheme.Accent.CYAN);
        invoke(host, "buildUi");
        UpdateInboxStore.Entry entry = new UpdateInboxStore.Entry();
        entry.id = "approval";
        entry.category = UpdateInboxStore.CATEGORY_SOCIAL;
        entry.socialType = ZeroChillSocialRepository.SocialActivity.TYPE_FOLLOW_APPROVED;
        entry.title = "Night Owl approved your follow request";
        entry.actorName = "Night Owl";
        entry.subtitle = "Open their profile.";
        entry.timestamp = System.currentTimeMillis() - 600000L;
        entry.read = false;
        ReflectionHelpers.setField(host, "history", java.util.Collections.singletonList(entry));
        ReflectionHelpers.setField(host, "historyReady", true);
        invoke(host, "publishHistory");
        NotificationInboxTestIdle.await(host);
        capture(host, "notifications-large", 320, 740);
        TextView count = (TextView) field(host, "count");
        assertTrue(count.getLayout().getEllipsisCount(count.getLineCount() - 1) == 0);
        assertTrue(field(host, "markAll").getWidth() >= 48);
        assertTrue(field(host, "clearAll").getRight() <= 320);
        assertTrue(field(host, "allFilter").isSelected());
        RecyclerView list = (RecyclerView) field(host, "recycler");
        TextView event = ReflectionHelpers.getField(list.findViewHolderForAdapterPosition(0), "title");
        assertEquals(0, event.getLayout().getEllipsisCount(event.getLineCount() - 1));
        assertTrue(list.getChildAt(0).getHeight() > 60);
    }

    @Test @Config(qualifiers = "w680dp-h320dp-land-mdpi")
    public void compactLandscapeLeavesSpaceForActivityAndFollowActions() throws Exception {
        UpdateInboxActivity host = shell(UpdateInboxActivity.class);
        ReflectionHelpers.setField(host, "historyReady", true);
        invoke(host, "publishHistory");
        capture(host, "empty-landscape", 680, 320);
        assertTrue(field(host, "count").getHeight() > 0);
        assertTrue(field(host, "empty").getBottom() <= 320);
    }

    @Test @Config(shadows = LibraryHeaderArtworkTest.Session.class)
    public void openFollowRequestsShowsRealPendingRowsAndActions() throws Exception {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity host = controller.get();
            AppearanceTheme.setAccent(host, AppearanceTheme.Accent.PURPLE);
            FollowRequestInbox inbox = new FollowRequestInbox(host);
            ReflectionHelpers.setField(inbox, "active", true);
            ReflectionHelpers.setField(inbox, "owner", "owner");
            ReflectionHelpers.setField(inbox, "available", true);
            ReflectionHelpers.setField(inbox, "loading", true);
            java.util.Map<String, JSONObject> pending = ReflectionHelpers.getField(inbox, "requests");
            for (String user : new String[]{"River", "Casey"}) pending.put(user, new JSONObject()
                    .put("user_id", user).put("display_name", user).put("username", user.toLowerCase(java.util.Locale.US))
                    .put("requested_at", java.time.Instant.now().minusSeconds(7200L).toString()));
            inbox.setVisible(true);
            assertEquals("Follow Requests (2)", ((TextView) inbox.view()).getText().toString());
            inbox.view().performClick();
            android.app.Dialog dialog = ReflectionHelpers.getField(inbox, "dialog");
            View content = dialog.findViewById(android.R.id.content);
            ZeroChillPublicProfileUiTest.capture(content, "library-social26-requests.png", 360, 720);
            assertNotNull(LibraryProfileTest.description(content, "Accept River"));
            assertNotNull(LibraryProfileTest.description(content, "Decline Casey"));
            inbox.stop();
            assertFalse(dialog.isShowing());
        }
    }

    @Test public void accountPreferencesPreserveLocalControlSeparation() throws Exception {
        ZeroChillSocialSettingsActivity host = shell(ZeroChillSocialSettingsActivity.class);
        invoke(host, "renderPreferences", ZeroChillNotificationPreferences.Values.defaults());
        capture(host, "preferences", 360, 900);
        assertEquals(5, ReflectionHelpers.<List<?>>getField(host, "controls").size());
        assertEquals(2, ReflectionHelpers.<List<?>>getField(host, "localControls").size());
    }
}
