package com.webapp.crazyshit;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.common.util.UnstableApi;

/** Main-thread, one-shot transfer between a player and the Live Dock in this process. */
@UnstableApi
final class DockPlayback {
    static final String ACTION = "com.webapp.crazyshit.action.DOCK_PLAYBACK";
    static final String EXTRA_SPEED = "dock_speed";
    static final String EXTRA_VOLUME = "dock_volume";
    static final String EXTRA_CREATOR = "dock_creator";
    static final String EXTRA_RETURN_RESULT = "dock_return_result";
    private static final String GALLERY = "dock_gallery";
    private static final String TICKET = "dock_playback_ticket";

    private DockPlayback() {}

    static float speed(Intent data) {
        float speed = data.getFloatExtra(EXTRA_SPEED, 1f);
        return Float.isFinite(speed) ? Math.max(.25f, Math.min(3f, speed)) : 1f;
    }

    static float volume(Intent data) {
        float volume = data.getFloatExtra(EXTRA_VOLUME, 1f);
        return Float.isFinite(volume) ? Math.max(0f, Math.min(1f, volume)) : 1f;
    }

    static boolean isGallery(Intent data) {
        return data != null && data.getBooleanExtra(GALLERY, false);
    }

    static String session(Intent data) {
        return data.getStringExtra(isGallery(data)
                ? BunkrGalleryActivity.EXTRA_SESSION_ID : ShowsWatchSession.EXTRA_ALBUM_SESSION);
    }

    static int destination(Intent data) {
        String media = data.getStringExtra(PlayerActivity.EXTRA_MEDIA_URL);
        if (data.getBooleanExtra(VideoDetailActivity.EXTRA_LIBRARY_CONTEXT, false)
                || (media != null && (media.startsWith("content:") || media.startsWith("file:"))))
            return MainPagerAdapter.PAGE_LIBRARY;
        if (data.getBooleanExtra(VideoDetailActivity.EXTRA_SHOWS_ORIGIN, false))
            return MainPagerAdapter.PAGE_SERIES;
        return isGallery(data) || data.hasExtra(OnlyFapVideoMetadata.EXTRA_CONTENT)
                ? MainPagerAdapter.PAGE_ONLYFAP : MainPagerAdapter.PAGE_LIBRARY;
    }

    static boolean minimizeGallery(Activity child, Intent result) {
        Intent source = child.getIntent();
        if (source.hasExtra(ProfileMediaViewer.ACCOUNT)
                || source.getBooleanExtra(BunkrGalleryActivity.EXTRA_SHARED_MESSAGE_VIDEO, false)) return false;
        return minimize(child, result.putExtra(GALLERY, true));
    }

    static boolean minimize(Activity child, Intent result) {
        String url = result.getStringExtra(PlayerActivity.EXTRA_MEDIA_URL);
        if (child.isFinishing() || child.isDestroyed() || url == null || url.trim().isEmpty()) return false;
        ComponentName caller = child.getCallingActivity();
        boolean internal = caller != null && child.getPackageName().equals(caller.getPackageName());
        result.putExtra(PlayerActivity.EXTRA_MINIMIZED, true);
        if (internal && MainActivity.class.getName().equals(caller.getClassName())) {
            // The legacy web host still consumes its original activity result.
            child.setResult(Activity.RESULT_OK, result);
        } else {
            boolean debugHost = BuildConfig.DEBUG && internal
                    && child.getIntent().getBooleanExtra(EXTRA_RETURN_RESULT, false);
            if (debugHost) result.putExtra(EXTRA_RETURN_RESULT, true);
            Ticket ticket = new Ticket(result);
            Bundle extras = new Bundle();
            extras.putBinder(TICKET, ticket);
            Intent envelope = new Intent(ACTION).putExtras(extras)
                    .putExtra(PlayerActivity.EXTRA_MINIMIZED, true);
            boolean returnResult = debugHost || (internal
                    && NativeMainActivity.class.getName().equals(caller.getClassName()));
            if (returnResult) {
                child.setResult(Activity.RESULT_OK, envelope);
            } else {
                // Nested browsers and downloads don't own a dock or forward player results.
                // Pop to the existing host without leaving a second player underneath it.
                envelope.setClass(child, NativeMainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                try {
                    child.startActivity(envelope);
                } catch (ActivityNotFoundException | SecurityException failure) {
                    ticket.run();
                    ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOCK,
                            ZeroChillDiagnostics.Event.HANDOFF_REJECTED);
                    return false;
                }
            }
        }
        child.finish();
        child.overridePendingTransition(0, 0);
        return true;
    }

    static Intent take(Intent envelope) {
        if (envelope == null || !ACTION.equals(envelope.getAction())) return null;
        Bundle extras = envelope.getExtras();
        if (extras == null || !(extras.getBinder(TICKET) instanceof Ticket ticket)) return null;
        envelope.removeExtra(TICKET);
        return ticket.take();
    }

    // A local Binder survives the framework parcel round trip, but cannot replay a URL,
    // credentials or a gallery selection after process death. No global "last video".
    private static final class Ticket extends Binder implements Runnable {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final long account = ZeroChillSessionStore.accountEpoch();
        private final String session;
        private Intent payload;

        Ticket(Intent result) {
            payload = new Intent().putExtras(result);
            session = session(payload);
            BunkrGallerySessionStore.pin(session);
            main.postDelayed(this, 30_000L);
        }

        Intent take() {
            if (payload == null) return null;
            if (account != ZeroChillSessionStore.accountEpoch()) {
                run();
                ZeroChillDiagnostics.event(ZeroChillDiagnostics.Area.DOCK,
                        ZeroChillDiagnostics.Event.SESSION_MISMATCH);
                return null;
            }
            Intent data = payload;
            payload = null;
            main.removeCallbacks(this);
            // The host synchronously acquires its own pin before this one is released.
            main.post(this);
            return data;
        }

        @Override public void run() {
            main.removeCallbacks(this);
            payload = null;
            BunkrGallerySessionStore.unpin(session);
        }
    }
}
