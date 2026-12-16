package com.webapp.crazyshit;

import android.app.Application;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Spanned;
import android.text.style.URLSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ZeroChillMessageThreadUiTest {
    @Test public void tappingReceivedAndSentLinksOffersOpenAndCopiesOnlyTheUrl() throws Exception {
        ZeroChillMessageActivity activity = shell();
        TextView body = new TextView(activity);
        String url = "https://github.com/Addy37/ZEROCHILL?q=1&tab=readme";
        for (String prefix : new String[]{"Received: ", "Sent: "}) {
            ZeroChillMessageActivity.bindMessageLinks(body, prefix + url, AppearanceTheme.accent(activity));
            URLSpan span = ((Spanned) body.getText()).getSpans(0, body.length(), URLSpan.class)[0];
            span.onClick(body);
            android.app.AlertDialog dialog = (android.app.AlertDialog)
                    org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertEquals("Open link", dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).getText());
            assertEquals("Copy link", dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).getText());
            dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                    activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            assertEquals(url, clipboard.getPrimaryClip().getItemAt(0).getText().toString());
            assertEquals(prefix + url, body.getText().toString());
        }
    }

    @Test public void openLinkUsesBrowsableHttpAndUnsafeSchemesHaveNoActions() throws Exception {
        ZeroChillMessageActivity activity = shell();
        TextView body = new TextView(activity);
        ZeroChillMessageActivity.bindMessageLinks(body, "HTTP://example.org/page", Color.CYAN);
        ((Spanned) body.getText()).getSpans(0, body.length(), URLSpan.class)[0].onClick(body);
        android.app.AlertDialog dialog = (android.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        android.content.Intent opened = org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(android.content.Intent.ACTION_VIEW, opened.getAction());
        assertEquals("http://example.org/page", opened.getDataString());
        assertTrue(opened.hasCategory(android.content.Intent.CATEGORY_BROWSABLE));
        ZeroChillMessageActivity.bindMessageLinks(body, "javascript:alert(1) intent://test file:///test", Color.CYAN);
        assertNull(body.getMovementMethod());
    }
    private ZeroChillSocialRepository.DirectMessage message(String sender, String time, String body) throws Exception {
        return new ZeroChillSocialRepository.DirectMessage(new JSONObject()
                .put("id", time).put("sender_id", sender).put("recipient_id", "me")
                .put("created_at", time).put("body", body));
    }

    @Test public void groupingBreaksOnSenderPauseInvalidTimeAndDayBoundary() throws Exception {
        ZeroChillSocialRepository.DirectMessage a = message("other", "2026-09-30T12:00:00Z", "one");
        assertTrue(ZeroChillMessageActivity.grouped(a, message("other", "2026-09-30T12:05:00Z", "two")));
        assertFalse(ZeroChillMessageActivity.grouped(a, message("me", "2026-09-30T12:01:00Z", "reply")));
        assertFalse(ZeroChillMessageActivity.grouped(a, message("other", "2026-09-30T12:05:01Z", "later")));
        assertFalse(ZeroChillMessageActivity.grouped(a, message("other", "bad", "invalid")));
        assertFalse(ZeroChillMessageActivity.grouped(a, message("other", "2026-09-30T11:59:00Z", "older")));
        assertFalse(ZeroChillMessageActivity.grouped(null, a));
        java.util.TimeZone previous = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
            assertFalse(ZeroChillMessageActivity.grouped(
                    message("other", "2026-09-30T23:59:00Z", "night"),
                    message("other", "2026-10-01T00:01:00Z", "morning")));
        } finally { java.util.TimeZone.setDefault(previous); }
    }

    @Test public void dateSeparatorsOnlyAppearForDatesAndMeaningfulGaps() throws Exception {
        ZeroChillSocialRepository.DirectMessage a=message("other","2026-09-30T12:00:00Z","one");
        assertFalse(ZeroChillMessageActivity.separator(null,a).isEmpty());
        assertEquals("",ZeroChillMessageActivity.separator(a,message("me","2026-09-30T12:02:00Z","two")));
        assertFalse(ZeroChillMessageActivity.separator(a,message("me","2026-09-30T13:00:00Z","later")).isEmpty());
        assertFalse(ZeroChillMessageActivity.separator(a,message("me","2026-10-01T12:00:00Z","next day")).isEmpty());
    }
    @Test public void selectionHighlightsMediaAndExposesOnlySupportedActions() throws Exception {
        AppearanceTheme.setAccent(org.robolectric.RuntimeEnvironment.getApplication(), AppearanceTheme.Accent.PURPLE);
        ZeroChillMessageActivity activity=shell();RecyclerView recycler=(RecyclerView)field(activity,"recycler");
        RecyclerView.Adapter adapter=recycler.getAdapter();Method replace=adapter.getClass().getDeclaredMethod("replace",java.util.List.class);replace.setAccessible(true);
        ZeroChillSocialRepository.DirectMessage media=new ZeroChillSocialRepository.DirectMessage(new JSONObject().put("id","media").put("sender_id","other").put("body","GIF").put("created_at","2026-09-30T12:00:00Z").put("attachment_path","other/test.gif").put("attachment_bucket","social-gifs"));
        replace.invoke(adapter,Arrays.asList(media));RecyclerView.ViewHolder holder=adapter.createViewHolder(recycler,0);adapter.bindViewHolder(holder,0);
        assertEquals(View.GONE,((View)field(holder,"body")).getVisibility());assertFalse(ZeroChillMessageActivity.canCopy(media));
        Method select=activity.getClass().getDeclaredMethod("showReactions",View.class,ZeroChillSocialRepository.DirectMessage.class);select.setAccessible(true);
        select.invoke(activity,field(holder,"bubble"),media);assertSame(media,field(activity,"selectedMessage"));
        android.widget.PopupWindow popup=(android.widget.PopupWindow)field(activity,"reactionPopup");assertTrue(popup.isShowing());
        LinearLayout panel=(LinearLayout)popup.getContentView();
        assertEquals(1,panel.getChildCount());
        assertEquals(6,((LinearLayout)panel.getChildAt(0)).getChildCount());
        LinearLayout actions=(LinearLayout)field(activity,"selectionActions");assertEquals(1,actions.getChildCount());assertEquals("Report",((TextView)actions.getChildAt(0)).getText().toString());
        adapter.bindViewHolder(holder,0);assertEquals(AppearanceTheme.selectionSurface(activity),((GradientDrawable)((View)field(holder,"bubble")).getBackground()).getColor().getDefaultColor());
        activity.onBackPressed();assertNull(field(activity,"selectedMessage"));assertFalse(popup.isShowing());
        setField(activity,"blockedByMe",true);select.invoke(activity,field(holder,"bubble"),media);assertNull(field(activity,"selectedMessage"));
    }
    @Test public void textSelectionActionsRespectSenderAndCopyExactText() throws Exception {
        ZeroChillMessageActivity activity=shell();RecyclerView recycler=(RecyclerView)field(activity,"recycler");
        RecyclerView.Adapter adapter=recycler.getAdapter();RecyclerView.ViewHolder holder=adapter.createViewHolder(recycler,0);
        Method select=activity.getClass().getDeclaredMethod("showReactions",View.class,ZeroChillSocialRepository.DirectMessage.class);select.setAccessible(true);
        select.invoke(activity,field(holder,"bubble"),message("other","2026-09-30T12:00:00Z","Incoming text"));
        LinearLayout actions=(LinearLayout)field(activity,"selectionActions");assertEquals(2,actions.getChildCount());
        LinearLayout panel=(LinearLayout)((android.widget.PopupWindow)field(activity,"reactionPopup")).getContentView();
        assertEquals("Copy message",((TextView)panel.getChildAt(1)).getText().toString());
        panel.getChildAt(1).performClick();
        android.content.ClipboardManager clipboard=(android.content.ClipboardManager)activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        assertEquals("Incoming text",clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        assertNull(field(activity,"selectedMessage"));
        select.invoke(activity,field(holder,"bubble"),message("me","2026-09-30T12:00:00Z","Own exact text"));
        assertEquals(1,actions.getChildCount());assertEquals("Copy",((TextView)actions.getChildAt(0)).getText().toString());actions.getChildAt(0).performClick();
        assertNull(field(activity,"selectedMessage"));
        assertEquals("Own exact text",clipboard.getPrimaryClip().getItemAt(0).getText().toString());
    }
    @Test public void webLinksAreExplicitSafeAndResetOnHolderReuse() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        RecyclerView.Adapter adapter = recycler.getAdapter();
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        replace.setAccessible(true);
        String original = "Hi https://example.com/path?q=1, then HTTP://example.org/x! "
                + "https://en.wikipedia.org/wiki/Function_(mathematics)😀 "
                + "javascript:alert(1) and www.example.net";
        replace.invoke(adapter, Arrays.asList(message("other", "2026-09-30T12:00:00Z", original)));
        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        adapter.bindViewHolder(holder, 0);
        TextView body = (TextView) field(holder, "body");
        assertEquals(original, body.getText().toString());
        URLSpan[] spans = ((Spanned) body.getText()).getSpans(0, body.length(), URLSpan.class);
        assertEquals(3, spans.length);
        assertEquals("https://example.com/path?q=1", spans[0].getURL());
        assertEquals("HTTP://example.org/x", spans[1].getURL());
        assertEquals("https://en.wikipedia.org/wiki/Function_(mathematics)", spans[2].getURL());
        assertEquals(AppearanceTheme.accent(activity), body.getLinkTextColors().getDefaultColor());
        assertNotNull(body.getMovementMethod());
        assertTrue(body.performLongClick());
        LinearLayout actions = (LinearLayout) field(activity, "selectionActions");
        assertEquals("Copy", ((TextView) actions.getChildAt(0)).getText().toString());
        assertEquals("Copy full message", actions.getChildAt(0).getContentDescription());
        actions.getChildAt(0).performClick();
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        assertEquals(original, clipboard.getPrimaryClip().getItemAt(0).getText().toString());
        replace.invoke(adapter, Arrays.asList(message("me", "2026-09-30T12:01:00Z", "Plain text")));
        adapter.bindViewHolder(holder, 0);
        assertEquals("Plain text", body.getText().toString());
        assertNull(body.getMovementMethod());
        replace.invoke(adapter, Arrays.asList(message("me", "2026-09-30T12:02:00Z", "https://example.org/sent")));
        adapter.bindViewHolder(holder, 0);
        assertEquals("https://example.org/sent", ((Spanned) body.getText())
                .getSpans(0, body.length(), URLSpan.class)[0].getURL());
    }
    @Test public void sharedAlbumBindsInTheDmAndRecycledRowResetsToOrdinaryText() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        RecyclerView.Adapter adapter = recycler.getAdapter();
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        replace.setAccessible(true);
        SharedContentReference album = SharedContentReference.fromItem(new NativeContentItem(
                NativeContentItem.KIND_SERIES, "An album", "https://bunkr.cr/a/TestAlbum", "", "", "", ""));
        replace.invoke(adapter, Arrays.asList(message("other", "2026-09-30T12:00:00Z", album.body("Have a look"))));
        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        adapter.bindViewHolder(holder, 0);
        View card = (View) field(holder, "sharedVideo");
        TextView body = (TextView) field(holder, "body");
        assertEquals(View.VISIBLE, card.getVisibility());
        assertEquals("Open An album · album", card.getContentDescription());
        assertEquals("Have a look", body.getText().toString());
        assertTrue(card.hasOnClickListeners());
        assertTrue(card.performLongClick());
        android.app.Dialog sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertTrue(sheet instanceof ShitTokShareSheet);
        View actions = sheet.getWindow().getDecorView();
        assertNotNull(GlassMenuTestSupport.description(actions, "Share Link"));
        assertNotNull(GlassMenuTestSupport.description(actions, "React"));
        sheet.dismiss();
        replace.invoke(adapter, Arrays.asList(message("other", "2026-09-30T12:01:00Z", "Plain text")));
        adapter.bindViewHolder(holder, 0);
        assertEquals(View.GONE, card.getVisibility());
        assertFalse(card.hasOnClickListeners());
        assertEquals("Plain text", body.getText().toString());
    }

    @Test public void videoCardBodyRetainsMessageReactionAndSelectionGesture() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        RecyclerView.Adapter adapter = recycler.getAdapter();
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        replace.setAccessible(true);
        String card = ZeroChillVideoCard.encode(new NativeContentItem(NativeContentItem.KIND_MEDIA,
                "Shared clip", "https://crazyshit.com/cnt/medias/123", "", "", "", ""));
        ZeroChillSocialRepository.DirectMessage message = message("other", "2026-09-30T12:00:00Z", card);
        replace.invoke(adapter, Arrays.asList(message));
        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        adapter.bindViewHolder(holder, 0);
        TextView body = (TextView) field(holder, "body");
        assertTrue(body.isClickable());
        assertTrue(body.getText().toString().contains("Tap to play in ZEROCHILL"));
        assertTrue(body.performLongClick());
        assertSame(message, field(activity, "selectedMessage"));
        activity.onBackPressed();
    }
    @Test public void rowsDistinguishSendersGroupAvatarsAndResetRecycledState() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        RecyclerView.Adapter adapter = recycler.getAdapter();
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        replace.setAccessible(true);
        replace.invoke(adapter, Arrays.asList(
                message("other", "2026-09-30T12:00:00Z", "Hi"),
                message("other", "2026-09-30T12:01:00Z", "Another incoming message"),
                message("me", "2026-09-30T12:02:00Z", "Hello"),
                message("me", "2026-09-30T12:03:00Z", new String(new char[2000]).replace('\0', 'W'))));
        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        LinearLayout row = (LinearLayout) field(holder,"row");
        ImageView avatar = (ImageView) row.getChildAt(0);
        LinearLayout bubble = (LinearLayout) ((LinearLayout) row.getChildAt(1)).getChildAt(0);
        TextView body = (TextView) bubble.getChildAt(0);
        TextView time = (TextView) field(holder,"time");
        adapter.bindViewHolder(holder, 0);
        assertEquals(Gravity.LEFT, row.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK);
        assertEquals(View.INVISIBLE, avatar.getVisibility());
        assertEquals(View.GONE, time.getVisibility());
        assertEquals(AppearanceTheme.surface(activity), ((GradientDrawable) bubble.getBackground()).getColor().getDefaultColor());
        int firstGap = ((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin;
        adapter.bindViewHolder(holder, 1);
        assertEquals(View.VISIBLE, avatar.getVisibility());
        assertEquals(View.VISIBLE, time.getVisibility());
        assertNotNull(avatar.getDrawable());
        assertTrue(((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin < firstGap);
        adapter.bindViewHolder(holder, 2);
        assertEquals(Gravity.RIGHT, row.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK);
        assertEquals(View.GONE, avatar.getVisibility());
        int[] outgoing = ((GradientDrawable) bubble.getBackground()).getColors();
        assertNotNull(outgoing);
        assertEquals(2, outgoing.length);
        assertNotEquals(outgoing[0], outgoing[1]);
        for (int color : outgoing)
            assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(body.getCurrentTextColor(), color) >= 4.5);
        assertEquals(AppearanceTheme.primaryText(activity), body.getCurrentTextColor());
        assertEquals(View.GONE, time.getVisibility());
        adapter.bindViewHolder(holder, 3);
        assertEquals(View.VISIBLE, time.getVisibility());
        assertFalse(time.getText().toString().isEmpty());
        row.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, 320, row.getMeasuredHeight());
        assertEquals(2000, body.getText().length());
        assertTrue(body.getLineCount() > 1);
        assertTrue(bubble.getMeasuredWidth() < row.getMeasuredWidth());
        adapter.bindViewHolder(holder, 1);
        assertEquals(View.VISIBLE, avatar.getVisibility());
        assertEquals(View.VISIBLE, time.getVisibility());
        assertEquals("Another incoming message", body.getText().toString());
    }

    @Test public void sentMessageContrastIsReadableAcrossAllSavedAccents() throws Exception {
        ZeroChillMessageActivity activity = shell();
        for (AppearanceTheme.Accent accent : AppearanceTheme.Accent.values()) {
            AppearanceTheme.setAccent(activity, accent);
            int[] gradient = MessageThreadArt.outgoing(activity);
            int timestamp = androidx.core.graphics.ColorUtils.blendARGB(
                    AppearanceTheme.accent(activity), android.graphics.Color.WHITE, .88f);
            for (int color : gradient) {
                assertTrue(accent.name(), androidx.core.graphics.ColorUtils.calculateContrast(
                        AppearanceTheme.primaryText(activity), color) >= 4.5);
                assertTrue(accent.name(), androidx.core.graphics.ColorUtils.calculateContrast(timestamp, color) >= 4.5);
            }
        }
    }

    @Test public void sentMessageUpsertKeepsCompleteBodyAndNewestPosition() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        RecyclerView.Adapter adapter = recycler.getAdapter();
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        replace.setAccessible(true);
        Method upsert = adapter.getClass().getDeclaredMethod(
                "upsert",
                ZeroChillSocialRepository.DirectMessage.class
        );
        upsert.setAccessible(true);
        replace.invoke(adapter, Arrays.asList(
                message("me", "2026-09-30T12:00:00Z", "previous")
        ));
        String fullBody = "this looks the same chatgpt";
        upsert.invoke(adapter, message("me", "2026-09-30T12:01:00Z", fullBody));
        assertEquals(2, adapter.getItemCount());

        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        adapter.bindViewHolder(holder, 1);
        LinearLayout row = (LinearLayout) field(holder,"row");
        LinearLayout bubble = (LinearLayout) ((LinearLayout) row.getChildAt(1)).getChildAt(0);
        TextView body = (TextView) bubble.getChildAt(0);
        assertEquals(Gravity.RIGHT, row.getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK);
        assertEquals(fullBody, body.getText().toString());
    }

    @Test public void completeWrappedTextFitsAfterSendRefreshAndHolderReuse() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        RecyclerView.Adapter adapter = recycler.getAdapter();
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        replace.setAccessible(true);
        String[] bodies = {"this looks the same chatgpt", "Hi", "first line\nsecond line\nthird line",
                new String(new char[2000]).replace('\0', 'W')};
        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        LinearLayout row = (LinearLayout) field(holder,"row");
        LinearLayout bubble = (LinearLayout) ((LinearLayout) row.getChildAt(1)).getChildAt(0);
        TextView body = (TextView) bubble.getChildAt(0);
        // Reproduce the prior default params: all text is in the layout, but lines
        // extend below the measured TextView. A getText/lineCount check misses this.
        replace.invoke(adapter, Arrays.asList(message("me", "2026-09-30T12:00:00Z", bodies[0])));
        adapter.bindViewHolder(holder, 0);
        body.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        measureRow(row);
        assertTrue("Legacy measurement must reproduce visual clipping",
                body.getLayout().getHeight() > body.getHeight() - body.getCompoundPaddingTop()
                        - body.getCompoundPaddingBottom());
        body.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        for (String sender : new String[]{"me", "other"}) {
            for (String value : bodies) {
                ZeroChillSocialRepository.DirectMessage item = message(sender, "2026-09-30T12:00:00Z", value);
                replace.invoke(adapter, Arrays.asList(item, message(sender, "2026-09-30T12:01:00Z", "next")));
                adapter.bindViewHolder(holder, 0); // grouped, hidden timestamp
                assertComplete(row, body, value);
                replace.invoke(adapter, Arrays.asList(item)); // refreshed, visible timestamp
                adapter.bindViewHolder(holder, 0);
                assertComplete(row, body, value);
            }
        }
    }

    private void measureRow(LinearLayout row) {
        row.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, 320, row.getMeasuredHeight());
    }

    private void assertComplete(LinearLayout row, TextView body, String value) {
        measureRow(row);
        assertEquals(value, body.getText().toString());
        android.text.Layout text = body.getLayout();
        assertNotNull(text);
        assertEquals(value.length(), text.getLineEnd(text.getLineCount() - 1));
        assertTrue("Every line must fit visibly", text.getHeight() <= body.getHeight()
                - body.getCompoundPaddingTop() - body.getCompoundPaddingBottom());
        assertTrue(body.getBottom() <= ((View) body.getParent()).getHeight());
        for (int line = 0; line < text.getLineCount(); line++) {
            assertEquals(0, text.getEllipsisCount(line));
        }
    }

    @Test public void sendUsesExactBodyAndUuidRefreshResolvesPendingWithoutDuplicates() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        EditText composer = (EditText) field(activity, "composer");
        java.util.ArrayList<ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.DirectMessage>> callbacks = new java.util.ArrayList<>();
        String[] sent = new String[2];
        setField(activity, "messageSender", (ZeroChillMessageActivity.MessageSender) (context, recipient, id, value, callback) -> {
            sent[0] = id;
            sent[1] = value;
            callbacks.add(callback);
        });
        setField(activity, "threadLoader", (ZeroChillMessageActivity.ThreadLoader) (context, partner, callback) -> {});
        String value = "  this looks the same chatgpt\nsecond line  ";
        composer.setText(value);
        composer.requestFocus();
        LinearLayout root = (LinearLayout) recycler.getParent().getParent();
        layout(root, 420, recycler, composer); // keyboard-sized window
        invoke(activity, "sendMessage");
        assertEquals(value, sent[1]);
        invoke(activity, "sendMessage");
        assertEquals("Only one POST while sending", 1, callbacks.size());
        JSONObject payload = ZeroChillSocialRepository.directMessagePayload(sent[0], "other", sent[1]);
        assertEquals(value, payload.getString("body"));
        assertEquals(sent[0], payload.getString("id"));
        RecyclerView.Adapter adapter = recycler.getAdapter();
        assertEquals(1, adapter.getItemCount());
        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        adapter.bindViewHolder(holder, 0);
        TextView body = (TextView) field(holder, "body");
        TextView status = (TextView) field(holder, "status");
        assertEquals("Sending…", status.getText().toString());
        assertComplete((LinearLayout) holder.itemView, body, value);
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        replace.setAccessible(true);
        replace.invoke(adapter, java.util.Collections.emptyList()); // stale refresh
        assertEquals(1, adapter.getItemCount());
        adapter.bindViewHolder(holder, 0);
        assertEquals(value, body.getText().toString());
        ZeroChillSocialRepository.DirectMessage confirmed = new ZeroChillSocialRepository.DirectMessage(
                payload.put("sender_id", "me").put("created_at", "2026-09-30T12:01:00Z"));
        replace.invoke(adapter, Arrays.asList(confirmed)); // server copy arrives before POST callback
        assertEquals(1, adapter.getItemCount());
        adapter.bindViewHolder(holder, 0);
        assertEquals(View.GONE, status.getVisibility());
        assertComplete((LinearLayout) holder.itemView, body, value);
        callbacks.get(0).complete(confirmed, null);
        assertEquals(1, adapter.getItemCount());
        assertEquals("", composer.getText().toString());
        replace.invoke(adapter, java.util.Collections.emptyList()); // keep confirmed local echo
        assertEquals(1, adapter.getItemCount());
        replace.invoke(adapter, Arrays.asList(confirmed));
        adapter.bindViewHolder(holder, 0);
        assertComplete((LinearLayout) holder.itemView, body, value);
        assertEquals(1, adapter.getItemCount());
    }

    @Test public void seenMovesToLatestReadOutgoingAndResetsOnRecycling() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        RecyclerView.Adapter adapter = recycler.getAdapter();
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        replace.setAccessible(true);
        ZeroChillSocialRepository.DirectMessage first = readMessage("me", "2026-09-30T12:00:00Z", "first");
        ZeroChillSocialRepository.DirectMessage lastRead = readMessage("me", "2026-09-30T12:01:00Z", "read");
        ZeroChillSocialRepository.DirectMessage last = message("me", "2026-09-30T12:02:00Z", "unread");
        ZeroChillSocialRepository.DirectMessage incoming = readMessage("other", "2026-09-30T12:03:00Z", "reply");
        replace.invoke(adapter, Arrays.asList(first, lastRead, last, incoming));
        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        TextView status = (TextView) field(holder, "status");
        for (int position : new int[]{0, 1, 2, 3, 1, 0}) {
            adapter.bindViewHolder(holder, position);
            assertEquals(position == 1 ? View.VISIBLE : View.GONE, status.getVisibility());
            assertEquals(position == 1 ? "Seen" : "", status.getText().toString());
        }
        replace.invoke(adapter, Arrays.asList(first, lastRead,
                readMessage("me", "2026-09-30T12:02:00Z", "unread"), incoming));
        adapter.bindViewHolder(holder, 1);
        assertEquals(View.GONE, status.getVisibility());
        adapter.bindViewHolder(holder, 2);
        assertEquals("Seen", status.getText().toString());
    }

    @Test public void failedSendKeepsDraftAndEditedComposerSurvivesSuccess() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        EditText composer = (EditText) field(activity, "composer");
        java.util.ArrayList<ZeroChillSocialRepository.Callback<ZeroChillSocialRepository.DirectMessage>> callbacks = new java.util.ArrayList<>();
        String[] id = new String[1];
        setField(activity, "messageSender", (ZeroChillMessageActivity.MessageSender) (context, recipient, clientId, body, callback) -> {
            id[0] = clientId;
            callbacks.add(callback);
        });
        setField(activity, "threadLoader", (ZeroChillMessageActivity.ThreadLoader) (context, partner, callback) -> {});
        composer.setText("original complete message");
        invoke(activity, "sendMessage");
        callbacks.get(0).complete(null, new Exception("offline"));
        assertEquals(0, recycler.getAdapter().getItemCount());
        assertEquals("original complete message", composer.getText().toString());
        invoke(activity, "sendMessage");
        composer.setText("next draft");
        callbacks.get(1).complete(new ZeroChillSocialRepository.DirectMessage(new JSONObject()
                .put("id", id[0]).put("sender_id", "me").put("recipient_id", "other")
                .put("body", "original complete message").put("created_at", "2026-09-30T12:00:00Z")), null);
        assertEquals("next draft", composer.getText().toString());
        assertEquals(1, recycler.getAdapter().getItemCount());
    }

    @Test public void identicalMessagesHaveDistinctIdsAndReadRefreshBeatsOlderPostResponse() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView.Adapter adapter = ((RecyclerView) field(activity, "recycler")).getAdapter();
        Method upsert = adapter.getClass().getDeclaredMethod("upsert", ZeroChillSocialRepository.DirectMessage.class);
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        upsert.setAccessible(true);
        replace.setAccessible(true);
        String firstId = java.util.UUID.randomUUID().toString();
        String secondId = java.util.UUID.randomUUID().toString();
        upsert.invoke(adapter, new ZeroChillSocialRepository.DirectMessage(firstId, "other", "same full text"));
        upsert.invoke(adapter, new ZeroChillSocialRepository.DirectMessage(secondId, "other", "same full text"));
        ZeroChillSocialRepository.DirectMessage first = new ZeroChillSocialRepository.DirectMessage(new JSONObject()
                .put("id", firstId).put("sender_id", "me").put("body", "same full text")
                .put("created_at", "2026-09-30T12:00:00Z").put("read_at", "2026-09-30T12:02:00Z"));
        replace.invoke(adapter, Arrays.asList(first));
        assertEquals(2, adapter.getItemCount());
        upsert.invoke(adapter, new ZeroChillSocialRepository.DirectMessage(new JSONObject()
                .put("id", firstId).put("sender_id", "me").put("body", "same full text")
                .put("created_at", "2026-09-30T12:00:00Z")));
        assertEquals(2, adapter.getItemCount());
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        adapter.bindViewHolder(holder, 0);
        assertEquals("Seen", ((TextView) field(holder, "status")).getText().toString());
        adapter.bindViewHolder(holder, 1);
        assertEquals("Sending…", ((TextView) field(holder, "status")).getText().toString());
    }

    @Test public void shortPendingBubbleKeepsRightEdgeAndRecycledIncomingResetsOpacity() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        RecyclerView.Adapter adapter = recycler.getAdapter();
        Method upsert = adapter.getClass().getDeclaredMethod("upsert", ZeroChillSocialRepository.DirectMessage.class);
        Method replace = adapter.getClass().getDeclaredMethod("replace", java.util.List.class);
        upsert.setAccessible(true);
        replace.setAccessible(true);
        upsert.invoke(adapter, new ZeroChillSocialRepository.DirectMessage(java.util.UUID.randomUUID().toString(), "other", "Hi"));
        RecyclerView.ViewHolder holder = adapter.createViewHolder(recycler, 0);
        adapter.bindViewHolder(holder, 0);
        LinearLayout row = (LinearLayout) field(holder,"row");
        LinearLayout bubble = (LinearLayout) field(holder, "bubble");
        measureRow(row);
        assertEquals(((View) bubble.getParent()).getWidth(), bubble.getRight());
        assertEquals(0.82f, bubble.getAlpha(), 0.001f);
        replace.invoke(adapter, Arrays.asList(message("other", "2026-09-30T12:00:00Z", "incoming")));
        adapter.bindViewHolder(holder, 0);
        assertEquals(View.GONE, ((TextView) field(holder, "status")).getVisibility());
        assertEquals(1f, bubble.getAlpha(), 0.001f);
        assertComplete(row, (TextView) field(holder, "body"), "incoming");
    }

    @Test public void initialFailureHasMountedLoaderAndRetryRetainsConversation() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        View progress = (View) field(activity, "progress");
        View state = (View) field(activity, "threadState");
        View retry = (View) field(activity, "retryThread");
        java.util.ArrayList<ZeroChillSocialRepository.Callback<java.util.ArrayList<ZeroChillSocialRepository.DirectMessage>>> requests = new java.util.ArrayList<>();
        setField(activity, "threadLoader", (ZeroChillMessageActivity.ThreadLoader)
                (context, partner, callback) -> requests.add(callback));
        Method load = activity.getClass().getDeclaredMethod("loadThread", boolean.class);
        load.setAccessible(true);
        load.invoke(activity, true);
        assertNotNull(progress.getParent());
        assertEquals(View.VISIBLE, progress.getVisibility());
        requests.get(0).complete(null, new java.io.IOException("offline"));
        assertEquals(View.GONE, progress.getVisibility());
        assertEquals(View.VISIBLE, state.getVisibility());
        assertEquals(View.VISIBLE, retry.getVisibility());
        retry.performClick();
        assertEquals(2, requests.size());
        assertEquals(View.GONE, state.getVisibility());
        requests.get(1).complete(new java.util.ArrayList<>(Arrays.asList(message("me", "2026-09-30T12:00:00Z", "Retained"))), null);
        assertEquals(View.GONE, state.getVisibility());
        load.invoke(activity, true);
        assertEquals(View.GONE, progress.getVisibility());
        requests.get(2).complete(null, new java.io.IOException("offline"));
        assertEquals(View.GONE, state.getVisibility());
        assertEquals(1, recycler.getAdapter().getItemCount());
    }

    private ZeroChillSocialRepository.DirectMessage readMessage(String sender, String time, String value) throws Exception {
        return new ZeroChillSocialRepository.DirectMessage(new JSONObject().put("id", time)
                .put("sender_id", sender).put("body", value).put("created_at", time)
                .put("read_at", "2026-09-30T12:05:00Z"));
    }

    private void invoke(Object target, String name) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test public void resizedConversationKeepsComposerBelowScrollableThreadAndRestoresHeight() throws Exception {
        ZeroChillMessageActivity activity = shell();
        RecyclerView recycler = (RecyclerView) field(activity, "recycler");
        EditText composer = (EditText) field(activity, "composer");
        LinearLayout root = (LinearLayout) recycler.getParent().getParent();
        int fullHeight = layout(root, 800, recycler, composer);
        composer.setText("Typing with the keyboard open");
        composer.requestFocus();
        int resizedHeight = layout(root, 420, recycler, composer);
        assertTrue(resizedHeight < fullHeight);
        assertEquals("Typing with the keyboard open", composer.getText().toString());
        assertTrue(recycler.isFocusableInTouchMode() || recycler.getLayoutManager().canScrollVertically());
        assertEquals(fullHeight, layout(root, 800, recycler, composer));
    }

    private int layout(LinearLayout root, int height, RecyclerView recycler, EditText composer) {
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 360, height);
        View compose = (View) composer.getParent();
        assertTrue(compose.getBottom() <= height);
        assertTrue(((View) recycler.getParent()).getBottom() <= compose.getTop());
        assertTrue(composer.getBottom() <= compose.getHeight());
        return recycler.getHeight();
    }

    // Build the real UI without account/network calls. This tests resize geometry, not a device IME.
    @Test public void queuedFailuresBackOffAndPermanentErrorsRequireExplicitRetry() throws Exception {
        org.junit.Assume.assumeTrue(BuildConfig.ZEROCHILL_V7_TRAFFIC);
        ZeroChillMessageActivity activity = shell();
        setField(activity, "reactionsLoading", true);
        java.util.ArrayList<ZeroChillSocialRepository.Callback<java.util.ArrayList<ZeroChillSocialRepository.DirectMessage>>> requests = new java.util.ArrayList<>();
        setField(activity, "threadLoader", (ZeroChillMessageActivity.ThreadLoader)
                (context, partner, callback) -> requests.add(callback));
        Method load = activity.getClass().getDeclaredMethod("loadThread", boolean.class);
        load.setAccessible(true);
        load.invoke(activity, true);
        load.invoke(activity, false); // A poll arrives while the slow request is running.
        requests.get(0).complete(null, new java.io.IOException("offline"));
        assertEquals("Failure must not drain the queued poll into an immediate retry", 1, requests.size());
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(4_999));
        load.invoke(activity, false); assertEquals(1, requests.size());
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(1));
        load.invoke(activity, false); assertEquals(2, requests.size());
        requests.get(1).complete(null, new ZeroChillSocialRepository.BackendHttpException(503, "unavailable"));
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(9));
        load.invoke(activity, false); assertEquals(2, requests.size());
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(1));
        load.invoke(activity, false); assertEquals(3, requests.size());
        requests.get(2).complete(null, new ZeroChillSocialRepository.BackendHttpException(401, "expired"));
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofHours(1));
        load.invoke(activity, false); assertEquals(3, requests.size());
        ((View) field(activity, "retryThread")).performClick();
        assertEquals(4, requests.size());
        requests.get(3).complete(new java.util.ArrayList<>(), null);
        load.invoke(activity, false); assertEquals("Successful manual refresh restores ordinary polling", 5, requests.size());
    }

    @Test public void manualRefreshQueuedDuringFailureRunsOnceWithoutRestartingAutomaticLoop() throws Exception {
        org.junit.Assume.assumeTrue(BuildConfig.ZEROCHILL_V7_TRAFFIC);
        ZeroChillMessageActivity activity = shell();
        setField(activity, "reactionsLoading", true);
        java.util.ArrayList<ZeroChillSocialRepository.Callback<java.util.ArrayList<ZeroChillSocialRepository.DirectMessage>>> requests = new java.util.ArrayList<>();
        setField(activity, "threadLoader", (ZeroChillMessageActivity.ThreadLoader)
                (context, partner, callback) -> requests.add(callback));
        Method load = activity.getClass().getDeclaredMethod("loadThread", boolean.class);
        load.setAccessible(true);
        Method manual = activity.getClass().getDeclaredMethod("loadThread", boolean.class, boolean.class);
        manual.setAccessible(true);
        load.invoke(activity, false);
        manual.invoke(activity, true, true);
        manual.invoke(activity, true, true);
        assertEquals(1, requests.size());
        requests.get(0).complete(null, new ZeroChillSocialRepository.BackendHttpException(401, "expired"));
        assertEquals("Coalesce queued manual requests but preserve one after failure", 2, requests.size());
        requests.get(1).complete(null, new java.io.IOException("offline"));
        load.invoke(activity, false);
        assertEquals("Consumed manual request cannot become a retry loop", 2, requests.size());
        manual.invoke(activity, true, true);
        assertEquals(3, requests.size());
    }

    private ZeroChillMessageActivity shell() throws Exception {
        ZeroChillMessageActivity activity = Robolectric.buildActivity(ZeroChillMessageActivity.class).get();
        Field partnerId = ZeroChillMessageActivity.class.getDeclaredField("partnerId");
        partnerId.setAccessible(true);
        partnerId.set(activity, "other");
        Method build = ZeroChillMessageActivity.class.getDeclaredMethod("buildUi");
        build.setAccessible(true);
        build.invoke(activity);
        return activity;
    }

    private Object field(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }
}
