package com.webapp.crazyshit;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application=Application.class,sdk=35,qualifiers="w360dp-h800dp",
        shadows={ProfileSetupActivityTest.Session.class,ProfileSetupActivityTest.Privacy.class})
public class ProfileSetupActivityTest {
    private static final String OWNER="00000000-0000-0000-0000-000000000001";
    private static JSONObject server;
    private static JSONObject saved;

    @Implements(value=ZeroChillSessionStore.class,isInAndroidSdk=false)
    public static class Session {
        @Implementation protected static String currentUserId(Context context) { return OWNER; }
    }
    @Implements(value=MemberProfileRepository.class,isInAndroidSdk=false)
    public static class Privacy {
        @Implementation protected static void loadState(Context context,String target,
                ZeroChillSocialRepository.Callback<MemberProfileRepository.State> callback) {
            callback.complete(new MemberProfileRepository.State(server),null);
        }
        @Implementation protected static void savePrivacy(Context context,JSONObject changes,
                ZeroChillSocialRepository.Callback<Boolean> callback) {
            saved=changes; callback.complete(true,null);
        }
    }
    @Before public void reset() throws Exception {
        saved=null;
        RuntimeEnvironment.getApplication().getSharedPreferences("guided_experience",0).edit().clear().commit();
        JSONObject visibility=new JSONObject();
        for (String key : new String[]{"creators","liked","saved","collections","relationships"})
            visibility.put(key,"private");
        server=new JSONObject().put("visibility",visibility).put("require_follow_approval",true)
                .put("bookmark_sync",false);
    }
    @Test public void completionIsIsolatedByAccount() {
        Context context=RuntimeEnvironment.getApplication();
        assertFalse(ProfileSetupActivity.introduced(context,OWNER));
        ProfileSetupActivity.markIntroduced(context,OWNER);
        assertTrue(ProfileSetupActivity.introduced(context,OWNER));
        assertFalse(ProfileSetupActivity.introduced(context,"other"));
    }
    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void setupReviewIsLocalAndRespectsExistingAudiences() throws Exception {
        server.getJSONObject("visibility").put("liked", "everyone").put("relationships", "friends");
        ProfileSetupActivity activity = open(false);
        activity.getSharedPreferences("app_prefs", 0).edit().putBoolean("immersive_motion_enabled", false).commit();
        click(activity, "Get started");
        View root = activity.findViewById(android.R.id.content);
        assertNotNull(find(root, "Everyone"));
        assertNotNull(find(root, "Friends only"));
        ZeroChillPublicProfileUiTest.capture(root, "library-profile25-privacy.png", 360, 800);
        assertNull(saved);
    }

    @Test public void existingPreferencesAreNotRewrittenByFinish() throws Exception {
        server.getJSONObject("visibility").put("liked","everyone").put("relationships","friends");
        ProfileSetupActivity activity=open(false);
        click(activity,"Get started"); click(activity,"Next"); click(activity,"Next");
        assertNull(saved);
        click(activity,"Finish");
        assertNull(saved);
        assertTrue(ProfileSetupActivity.introduced(activity,OWNER));
    }
    @Test public void newAccountDefaultsAreSavedOnlyAfterFinish() throws Exception {
        ProfileSetupActivity activity=open(true);
        click(activity,"Get started"); click(activity,"Next"); click(activity,"Next");
        assertNull(saved);
        click(activity,"Finish");
        assertNotNull(saved);
        for (String key : new String[]{"creators","liked","saved","collections","relationships"})
            assertEquals("friends",saved.getString(key));
        assertTrue(saved.getBoolean("require_follow_approval"));
        assertFalse(saved.getBoolean("bookmark_sync"));
        assertTrue(ProfileSetupActivity.introduced(activity,OWNER));
    }
    @Test public void skippingNeverWritesPrivacy() {
        ProfileSetupActivity activity=open(true);
        click(activity,"Skip for now");
        assertNull(saved);
        assertTrue(ProfileSetupActivity.introduced(activity,OWNER));
    }
    private static ProfileSetupActivity open(boolean fresh) {
        Intent intent=new Intent(RuntimeEnvironment.getApplication(),ProfileSetupActivity.class)
                .putExtra(ProfileSetupActivity.EXTRA_NEW_ACCOUNT,fresh);
        ProfileSetupActivity activity=Robolectric.buildActivity(ProfileSetupActivity.class,intent).setup().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return activity;
    }
    private static void click(ProfileSetupActivity activity,String text) {
        TextView view=find(activity.findViewById(android.R.id.content),text);
        assertNotNull("Missing action: "+text,view);
        view.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private static TextView find(View view,String text) {
        if (view instanceof TextView && text.contentEquals(((TextView)view).getText())) return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                TextView found=find(group.getChildAt(i),text);
                if (found!=null) return found;
            }
        }
        return null;
    }
}
