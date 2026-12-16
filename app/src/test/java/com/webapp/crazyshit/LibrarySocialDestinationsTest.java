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
        ZeroChillPublicProfileUiTest.capture(root, "library-social25-" + name + ".png", width, height);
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
        String[] names = {"orbit", "Riley", "Avery", "Morgan", "Sky"};
        String[] previews = {"Did you catch the finale?", "I saved a few for the weekend.",
                "That ending was worth the wait.", "Just sent the link.", "See you later!"};
        for (int i = 0; i < names.length; i++) rows.add(new ZeroChillSocialRepository.Conversation(
                profile(names[i]), message(names[i], 58 - i * 9, previews[i]), Math.max(0, 2 - i)));
        invoke(list.getAdapter(), "replace", rows);
        invoke(host, "renderCounts");
        capture(host, "inbox", 360, 680);
        assertEquals("3 unread messages", ((TextView) field(host, "status")).getText().toString());
        assertTrue(list.getChildAt(0).performLongClick());
        capture(host, "selection", 320, 640);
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
                ZeroChillPublicProfileUiTest.capture(root, "library-social25-new-message.png", 320, root.getMeasuredHeight());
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
        capture(host, "notifications", 360, 670);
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
    }

    @Test public void accountPreferencesPreserveLocalControlSeparation() throws Exception {
        ZeroChillSocialSettingsActivity host = shell(ZeroChillSocialSettingsActivity.class);
        invoke(host, "renderPreferences", ZeroChillNotificationPreferences.Values.defaults());
        capture(host, "preferences", 360, 900);
        assertEquals(5, ReflectionHelpers.<List<?>>getField(host, "controls").size());
        assertEquals(2, ReflectionHelpers.<List<?>>getField(host, "localControls").size());
    }
}
