package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class SocialShareRecipientsViewTest {
    @Test public void recentOrderAndSelectionSurviveSwitchingToSearchResults() throws Exception {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        host.setTheme(R.style.Theme_CrazyShit);
        SocialVideoReference video = SocialVideoReference.fromItem(new NativeContentItem(
                NativeContentItem.KIND_MEDIA, "Clip", "https://efukt.com/video.html", "", "", "", ""));
        SocialShareRecipientsView picker = new SocialShareRecipientsView(host, video, () -> true,
                () -> { }, sending -> { });
        host.setContentView(picker);

        ZeroChillSocialRepository.PublicProfile recent = profile("a", "recent");
        ZeroChillSocialRepository.PublicProfile older = profile("b", "older");
        ReflectionHelpers.setField(picker, "recents", Arrays.asList(recent, older));
        ReflectionHelpers.callInstanceMethod(picker, "showRecents");

        LinearLayout people = ReflectionHelpers.getField(picker, "people");
        View recentTile = people.getChildAt(0);
        assertEquals("@recent recipient", recentTile.getContentDescription().toString());
        assertEquals("@older recipient", people.getChildAt(1).getContentDescription().toString());
        recentTile.performClick();
        assertSame(recentTile, people.getChildAt(0));
        assertEquals("Selected", ViewCompat.getStateDescription(recentTile).toString());

        EditText note = ReflectionHelpers.getField(picker, "note");
        note.setText("Optional note");
        ReflectionHelpers.callInstanceMethod(picker, "showPeople",
                ReflectionHelpers.ClassParameter.from(List.class, Collections.singletonList(older)));
        people.getChildAt(0).performClick();
        TextView send = ReflectionHelpers.getField(picker, "send");
        assertEquals("Send to 2 recipients", send.getText().toString());
        assertEquals("Optional note", note.getText().toString());

        LinearLayout selected = ReflectionHelpers.getField(picker, "selectedPeople");
        selected.getChildAt(0).performClick();
        assertEquals("Send to 1 recipient", send.getText().toString());
        assertTrue(picker.hasDraft());
        host.finish();
    }

    private static ZeroChillSocialRepository.PublicProfile profile(String id, String username) throws Exception {
        return new ZeroChillSocialRepository.PublicProfile(
                new JSONObject().put("user_id", id).put("username", username), false);
    }
}
