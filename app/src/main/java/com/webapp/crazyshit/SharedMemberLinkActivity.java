package com.webapp.crazyshit;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Entry point for links containing only a profile or published collection ID. */
public final class SharedMemberLinkActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SharedContentReference reference = Intent.ACTION_VIEW.equals(getIntent().getAction())
                ? SharedContentReference.fromMemberLink(getIntent().getDataString()) : null;
        if (reference == null) {
            ZeroChillToast.makeText(this, "This ZeroChill link is unavailable.", ZeroChillToast.LENGTH_SHORT).show();
        } else if (ZeroChillSessionStore.currentUserId(this).isEmpty()) {
            ZeroChillToast.makeText(this, "Sign in to ZeroChill to open this link.", ZeroChillToast.LENGTH_LONG).show();
        } else {
            startActivity(SocialContentNavigator.sharedDestination(this, reference));
        }
        finish();
    }
}
