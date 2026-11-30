package com.webapp.crazyshit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Profile relationships and the four visibility-scoped content tabs. */
final class MemberProfilePanel extends LinearLayout {
    enum Tab {
        CREATORS("creators", "Creators", ProfileGlyph.Kind.CREATORS),
        LIKED("liked", "Liked", ProfileGlyph.Kind.LIKED),
        SAVED("saved", "Saved", ProfileGlyph.Kind.SAVED),
        COLLECTIONS("collections", "Collections", ProfileGlyph.Kind.COLLECTIONS);

        final String key, label;
        final ProfileGlyph.Kind glyph;
        Tab(String key, String label, ProfileGlyph.Kind glyph) { this.key = key; this.label = label; this.glyph = glyph; }
    }

    private static final int DISPLAY_PAGE = 24;
    private static final ExecutorService LIBRARY = Executors.newSingleThreadExecutor();
    private final Activity host;
    private final ScrollView scroll;
    private final String target;
    private final String viewer;
    private final boolean mine;
    private final BooleanSupplier current;
    private final Consumer<MemberProfileRepository.State> onState;
    private final ProfileGrid.RepairBudget artworkBudget = new ProfileGrid.RepairBudget();
    private final LinearLayout counts, strip, body;
    private final TabState[] pages = new TabState[Tab.values().length];
    private final TextView[] controls = new TextView[pages.length];
    private final int slop;
    private int accent, generation;
    private boolean active, closed, followWorking, followBlocked, scrollRestoring;
    private float touchX, touchY;
    private boolean swiping;
    private Tab selected = Tab.CREATORS;
    private MemberProfileRepository.State state;
    private TextView followAction;
    private ProfileGrid grid, dialogGrid;
    private AlertDialog dialog;

    MemberProfilePanel(Activity host, ScrollView scroll, String target, boolean mine, int accent,
            Bundle saved, BooleanSupplier current, Consumer<MemberProfileRepository.State> onState) {
        super(host);
        this.host = host;
        this.scroll = scroll;
        this.target = target;
        this.mine = mine;
        this.accent = accent;
        this.current = current;
        this.onState = onState;
        viewer = ZeroChillSessionStore.currentUserId(host);
        slop = ViewConfiguration.get(host).getScaledTouchSlop();
        setOrientation(VERTICAL);
        counts = new LinearLayout(host);
        counts.setGravity(Gravity.CENTER);
        counts.setVisibility(GONE);
        strip = new LinearLayout(host);
        strip.setGravity(Gravity.CENTER);
        addView(strip);
        body = new LinearLayout(host);
        body.setOrientation(VERTICAL);
        ProfilePresentation.add(this, body, 8);
        setVisibility(GONE);
        if (saved != null && target.equals(saved.getString("target")) && viewer.equals(saved.getString("viewer"))) {
            int index = saved.getInt("tab");
            if (index >= 0 && index < pages.length) selected = Tab.values()[index];
        } else saved = null;
        for (Tab tab : Tab.values()) {
            TabState page = new TabState();
            if (saved != null) {
                page.scrollY = saved.getInt(tab.key + "_scroll");
                page.restorePages = saved.getInt(tab.key + "_pages");
                page.displayLimit = saved.getInt(tab.key + "_limit", DISPLAY_PAGE);
                page.visited = page.restorePages > 0;
            }
            pages[tab.ordinal()] = page;
            TextView label = ProfilePresentation.text(host, tab.label, 12, AppearanceTheme.secondaryText(host), true);
            label.setGravity(Gravity.CENTER);
            label.setCompoundDrawablePadding(dp(2));
            label.setPadding(dp(2), dp(8), dp(2), dp(7));
            label.setMinHeight(dp(55));
            label.setOnClickListener(v -> select(tab));
            ZeroChillMotion.installPressFeedback(label);
            strip.addView(label, new LayoutParams(0, -2, 1f));
            controls[tab.ordinal()] = label;
        }
        updateStrip();
    }

    View counts() { return counts; }

    void attachFollow(TextView action) {
        followAction = action;
        followAction.setVisibility(GONE);
        followAction.setOnClickListener(v -> follow());
    }

    void setActive(boolean visible) {
        active = visible;
        if (grid != null) grid.setActive(visible && dialog == null);
        if (dialogGrid != null) dialogGrid.setActive(visible);
    }

    void setBlocked(boolean blocked) {
        followBlocked = blocked;
        updateFollow();
        updateVisibility();
    }

    void setAccent(int color) {
        if (color == accent) return;
        accent = color;
        if (state != null) renderCounts();
        updateStrip();
        updateFollow();
    }

    void load() {
        if (!valid()) return;
        int request = ++generation;
        MemberProfileRepository.loadState(host, target, (value, error) -> host.runOnUiThread(() -> {
            if (!valid() || request != generation) return;
            if (error != null) {
                setVisibility(VISIBLE);
                strip.setVisibility(GONE);
                body.removeAllViews();
                status(body, "Couldn't load profile activity.");
                button(body, "Retry", this::load);
                return;
            }
            strip.setVisibility(VISIBLE);
            state = value;
            followWorking = false;
            onState.accept(value);
            renderCounts();
            updateFollow();
            updateVisibility();
            if (value != null && !value.blocked && !followBlocked) {
                renderPage(false);
                ensurePage();
            }
        }));
    }

    void refresh() {
        if (!valid()) return;
        resetPages();
        load();
    }

    private void resetPages() {
        storeScroll();
        if (grid != null) grid.close();
        grid = null;
        for (TabState page : pages) {
            page.restorePages = page.fetched;
            page.loading = false;
            page.fetched = 0;
            page.tiles.clear();
            page.next = "";
            page.error = "";
            page.visible = true;
        }
        body.removeAllViews();
    }

    Bundle saveState() {
        if (!scrollRestoring) storeScroll();
        Bundle saved = new Bundle();
        saved.putString("target", target);
        saved.putString("viewer", viewer);
        saved.putInt("tab", selected.ordinal());
        for (Tab tab : Tab.values()) {
            TabState page = pages[tab.ordinal()];
            saved.putInt(tab.key + "_scroll", page.scrollY);
            saved.putInt(tab.key + "_pages", Math.max(page.fetched, page.restorePages));
            saved.putInt(tab.key + "_limit", page.displayLimit);
        }
        return saved;
    }

    void close() {
        closed = true;
        if (dialog != null) dialog.dismiss();
        if (grid != null) grid.close();
        if (dialogGrid != null) dialogGrid.close();
    }

    private boolean valid() { return !closed && !host.isFinishing() && !host.isDestroyed() && current.getAsBoolean(); }

    private void updateVisibility() {
        boolean show = state != null && !followBlocked && !state.blocked;
        setVisibility(show ? VISIBLE : GONE);
        counts.setVisibility(show ? VISIBLE : GONE);
        if (grid != null) grid.setActive(active && show && dialog == null);
    }

    private void renderCounts() {
        counts.removeAllViews();
        if (state == null) return;
        relationship("Following", "following", state.followingCount);
        relationship("Followers", "followers", state.followers);
        relationship("Friends", "friends", state.friends);
    }

    private void relationship(String title, String section, Integer count) {
        LinearLayout button = new LinearLayout(host);
        button.setOrientation(VERTICAL);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(58));
        String value = count == null ? "—" : NumberFormat.getIntegerInstance().format(count);
        button.addView(ProfilePresentation.text(host, value, 19, AppearanceTheme.primaryText(host), true));
        button.addView(ProfilePresentation.text(host, title, 12, AppearanceTheme.secondaryText(host), false));
        button.setContentDescription(count == null ? title + " · Private" : title + " · " + value);
        if (count != null) {
            button.setFocusable(true);
            button.setOnClickListener(v -> showPeople(title, section));
            ZeroChillMotion.installPressFeedback(button);
        }
        counts.addView(button, new LayoutParams(0, -2, 1f));
    }

    private void follow() {
        if (!valid() || followWorking || followBlocked || state == null || state.blocked) return;
        followWorking = true;
        updateFollow();
        MemberProfileRepository.setFollowing(host, target, !state.following, (value, error) -> host.runOnUiThread(() -> {
            if (!valid()) return;
            followWorking = false;
            if (error == null && value != null) {
                state = value;
                onState.accept(value);
                renderCounts();
                updateFollow();
                updateVisibility();
                resetPages();
                generation++;
                ensurePage();
            } else {
                updateFollow();
                ZeroChillToast.makeText(host, "Couldn't update following. Try again.", ZeroChillToast.LENGTH_SHORT).show();
            }
        }));
    }

    private void updateFollow() {
        if (followAction == null) return;
        boolean show = state != null && !state.blocked && !followBlocked;
        followAction.setVisibility(show ? VISIBLE : GONE);
        followAction.setEnabled(!followWorking);
        if (show) {
            followAction.setText(state.following ? "Unfollow" : "Follow");
            ProfilePresentation.styleAction(host, followAction, accent, !state.following);
        }
    }

    private void updateStrip() {
        for (Tab tab : Tab.values()) {
            TextView control = controls[tab.ordinal()];
            boolean chosen = tab == selected;
            int color = chosen ? ProfilePresentation.highlight(accent) : AppearanceTheme.mutedText(host);
            ProfileGlyph icon = new ProfileGlyph(tab.glyph, color);
            icon.setBounds(0, 0, dp(19), dp(19));
            control.setCompoundDrawables(null, icon, null, null);
            control.setTextColor(color);
            control.setSelected(chosen);
            control.setBackground(chosen ? ProfilePresentation.panel(host, accent) : null);
        }
    }

    private void select(Tab tab) {
        if (selected == tab || state == null) return;
        storeScroll();
        TabState next = pages[tab.ordinal()];
        if (!next.visited) {
            int[] pos = new int[2], stripPos = new int[2];
            scroll.getLocationInWindow(pos);
            strip.getLocationInWindow(stripPos);
            next.scrollY = Math.max(0, Math.min(scroll.getScrollY(), scroll.getScrollY() + stripPos[1] - pos[1]));
            next.visited = true;
        }
        selected = tab;
        updateStrip();
        renderPage(true);
        ensurePage();
    }

    private void storeScroll() {
        if (isShown() && !scrollRestoring) pages[selected.ordinal()].scrollY = scroll.getScrollY();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchX = event.getX();
                touchY = event.getY();
                swiping = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (startSwipe(event)) return true;
                break;
            default:
                break;
        }
        return super.onInterceptTouchEvent(event);
    }

    private boolean startSwipe(MotionEvent event) {
        float x = Math.abs(event.getX() - touchX);
        float y = Math.abs(event.getY() - touchY);
        if (x <= slop * 2 || x <= y * 1.5f) return false;
        getParent().requestDisallowInterceptTouchEvent(true);
        swiping = true;
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && !swiping) startSwipe(event);
        if (event.getActionMasked() == MotionEvent.ACTION_UP && swiping) {
            float distance = event.getX() - touchX;
            int direction = distance > 0f ? -1 : 1;
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) direction = -direction;
            int next = selected.ordinal() + direction;
            if (Math.abs(distance) > dp(36) && next >= 0 && next < pages.length) select(Tab.values()[next]);
            swiping = false;
        } else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) swiping = false;
        return true;
    }

    private void ensurePage() {
        TabState page = pages[selected.ordinal()];
        if (!page.loading && page.fetched == 0 && page.error.isEmpty()) fetch(selected);
    }

    private void fetch(Tab tab) {
        TabState page = pages[tab.ordinal()];
        if (!valid() || state == null || page.loading || (page.fetched > 0 && page.next.isEmpty())) return;
        if (page.fetched > 0 && tab == selected && page.fetched >= page.restorePages) storeScroll();
        int token = generation;
        boolean local = mine && (tab == Tab.COLLECTIONS || tab == Tab.SAVED);
        boolean localOnly = local && tab == Tab.SAVED && !state.bookmarkSync;
        page.error = "";
        page.loading = true;
        page.visited = true;
        if (selected == tab) renderPage(false);
        if (localOnly) {
            LIBRARY.execute(() -> {
                List<ProfileContent.Tile> rows = ProfileContent.local(host.getApplicationContext(), tab.key);
                host.runOnUiThread(() -> finishPage(tab, token, true, "", rows, null));
            });
            return;
        }
        String cursor = page.next;
        MemberProfileRepository.loadPage(host, target, tab.key, cursor, (value, error) -> LIBRARY.execute(() -> {
            List<ProfileContent.Tile> rows = new ArrayList<>();
            if (local && cursor.isEmpty()) rows.addAll(ProfileContent.local(host.getApplicationContext(), tab.key));
            if (value != null && value.visible) rows.addAll(ProfileContent.remote(host.getApplicationContext(), viewer, tab.key, value.rows));
            boolean visible = local || (value != null && value.visible);
            String next = value == null ? "" : value.nextCursor;
            host.runOnUiThread(() -> finishPage(tab, token, visible, next, rows, error));
        }));
    }

    private void finishPage(Tab tab, int token, boolean visible, String next, List<ProfileContent.Tile> rows, Exception error) {
        if (!valid() || token != generation) return;
        TabState page = pages[tab.ordinal()];
        page.loading = false;
        if (error == null) {
            page.fetched++;
            page.visible = visible;
            page.next = next;
            if (!visible) page.tiles.clear();
        } else page.error = "Couldn't load " + tab.label.toLowerCase(java.util.Locale.ROOT) + ".";
        for (ProfileContent.Tile tile : rows) page.tiles.putIfAbsent(tile.key, tile);
        if (tab == selected) {
            if (error == null && !next.isEmpty() && page.fetched < page.restorePages) fetch(tab);
            else renderPage(true);
        }
    }

    private void renderPage(boolean restore) {
        if (grid != null) grid.close();
        grid = null;
        body.removeAllViews();
        TabState page = pages[selected.ordinal()];
        if (!page.tiles.isEmpty()) {
            grid = new ProfileGrid(host, selected == Tab.COLLECTIONS, artworkBudget);
            List<ProfileContent.Tile> visible = new ArrayList<>(page.displayLimit);
            for (ProfileContent.Tile tile : page.tiles.values()) {
                if (visible.size() == page.displayLimit) break;
                visible.add(tile);
            }
            grid.build(visible, this::openTile);
            body.addView(grid);
            grid.setActive(active && dialog == null);
        }
        if (page.loading) {
            status(body, "Loading " + selected.label.toLowerCase(java.util.Locale.ROOT) + "…");
        } else if (!page.error.isEmpty()) {
            status(body, page.error);
            button(body, "Retry", () -> fetch(selected));
        } else if (page.fetched > 0 && !page.visible) {
            status(body, "This tab is private.");
        } else if (page.fetched > 0 && page.tiles.isEmpty()) {
            status(body, "Nothing here yet.");
        }
        if (!page.loading && page.error.isEmpty()) {
            if (page.tiles.size() > page.displayLimit) button(body, "Load more", () -> {
                storeScroll();
                page.displayLimit += DISPLAY_PAGE;
                renderPage(true);
            });
            else if (!page.next.isEmpty()) button(body, "Load more", () -> {
                page.displayLimit += DISPLAY_PAGE;
                fetch(selected);
            });
        }
        if (restore && !page.loading) restoreScroll(page);
    }

    private void restoreScroll(TabState page) {
        int wanted = page.scrollY;
        if (wanted <= 0 && scroll.getScrollY() <= 0) return;
        scrollRestoring = true;
        body.post(() -> {
            if (valid() && pages[selected.ordinal()] == page) scroll.scrollTo(0, wanted);
            scrollRestoring = false;
        });
    }

    private void openTile(ProfileContent.Tile tile) {
        if (!valid()) return;
        if (tile.contents != null) {
            ScrollView videos = new ScrollView(host);
            videos.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout collection = new LinearLayout(host);
            collection.setOrientation(VERTICAL);
            videos.addView(collection);
            buildCollection(collection, tile.contents, DISPLAY_PAGE);
            present(tile.title, videos);
            dialogGrid.setActive(active);
            return;
        }
        if (dialog != null) dialog.dismiss();
        if (tile.creator != null) {
            NativeContentItem metadata = tile.creator.metadata;
            String name = metadata == null || metadata.title.isEmpty() ? tile.title : metadata.title;
            host.startActivity(NativeFeedBrowserActivity.createCreatorGallery(host, name, name,
                    metadata == null ? "" : NativeFeedBrowserActivity.creatorProfileHint(metadata)));
        } else if (tile.saved != null) {
            LibraryPlayback.openSaved(host, tile.saved);
        } else if (tile.video != null) {
            SocialContentNavigator.openSharedVideo(host, tile.video);
        } else if (tile.media != null) {
            LibraryPlayback.openSaved(host, tile.media, 0, false);
        }
    }

    private void buildCollection(LinearLayout section, List<ProfileContent.Tile> tiles, int limit) {
        if (dialogGrid != null) dialogGrid.close();
        section.removeAllViews();
        dialogGrid = new ProfileGrid(host, false, artworkBudget);
        section.addView(dialogGrid);
        dialogGrid.build(tiles.subList(0, Math.min(limit, tiles.size())), this::openTile);
        if (tiles.isEmpty()) status(section, "No items in this collection.");
        if (tiles.size() > limit) button(section, "Load more", () -> buildCollection(section, tiles, limit + DISPLAY_PAGE));
        dialogGrid.setActive(active);
    }

    private void showPeople(String title, String section) {
        ScrollView list = new ScrollView(host);
        LinearLayout rows = new LinearLayout(host);
        rows.setOrientation(VERTICAL);
        rows.setPadding(dp(12), dp(8), dp(12), dp(8));
        list.addView(rows);
        AlertDialog shown = present(title, list);
        fetchPeople(shown, rows, section, "");
    }

    private void fetchPeople(AlertDialog shown, LinearLayout rows, String section, String cursor) {
        TextView loading = status(rows, "Loading…");
        MemberProfileRepository.loadPage(host, target, section, cursor, (value, error) -> host.runOnUiThread(() -> {
            if (!valid() || dialog != shown || !shown.isShowing()) return;
            rows.removeView(loading);
            if (error != null || value == null) {
                button(rows, "Retry", () -> fetchPeople(shown, rows, section, cursor));
                return;
            }
            if (!value.visible) {
                rows.removeAllViews();
                status(rows, "This list is private.");
                return;
            }
            for (int i = 0; i < value.rows.length(); i++) {
                JSONObject member = value.rows.optJSONObject(i);
                if (member != null) addMember(rows, member);
            }
            if (!value.nextCursor.isEmpty()) button(rows, "Load more", () -> fetchPeople(shown, rows, section, value.nextCursor));
            else if (rows.getChildCount() == 0) status(rows, "No members yet.");
        }));
    }

    private void addMember(LinearLayout rows, JSONObject member) {
        String id = member.optString("user_id");
        if (id.isEmpty()) return;
        String name = SocialUi.name(member.optString("display_name"), member.optString("username"));
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(5), dp(6), dp(5));
        row.setMinimumHeight(dp(52));
        View image = ProfilePresentation.avatar(host, ProfilePresentation.Avatar.PHOTO, accent, id, member.optString("avatar_path"));
        image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(image, new LayoutParams(dp(38), dp(38)));
        TextView title = ProfilePresentation.text(host, name, 14, AppearanceTheme.primaryText(host), true);
        title.setPadding(dp(10), 0, 0, 0);
        row.addView(title, new LayoutParams(0, -2, 1f));
        row.setOnClickListener(v -> {
            if (dialog != null) dialog.dismiss();
            host.startActivity(new Intent(host, ZeroChillPublicProfileActivity.class)
                    .putExtra(ZeroChillPublicProfileActivity.EXTRA_USER_ID, id));
        });
        ZeroChillMotion.installPressFeedback(row);
        ProfilePresentation.add(rows, row, 4);
    }

    private AlertDialog present(String title, ScrollView list) {
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle(title);
        builder.setView(list);
        builder.setNegativeButton("Close", null);
        AlertDialog shown = builder.show();
        dialog = shown;
        if (grid != null) grid.setActive(false);
        shown.setOnDismissListener(ignored -> {
            if (dialog == shown) dialog = null;
            if (dialogGrid != null) dialogGrid.close();
            dialogGrid = null;
            if (grid != null) grid.setActive(active && !closed);
        });
        return shown;
    }

    private TextView status(LinearLayout where, String message) {
        TextView status = ProfilePresentation.text(host, message, 13, AppearanceTheme.secondaryText(host), false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(4), dp(14), dp(4), dp(14));
        ProfilePresentation.add(where, status, 3);
        return status;
    }

    private void button(LinearLayout where, String label, Runnable action) {
        TextView button = ProfilePresentation.action(host, label, accent, false);
        button.setOnClickListener(v -> {
            where.removeView(button);
            action.run();
        });
        ProfilePresentation.add(where, button, 6);
    }

    private int dp(int value) { return ProfilePresentation.dp(host, value); }

    private static final class TabState {
        final LinkedHashMap<String, ProfileContent.Tile> tiles = new LinkedHashMap<>();
        String next = "", error = "";
        int fetched, scrollY, restorePages;
        int displayLimit = DISPLAY_PAGE;
        boolean visible = true, loading, visited;
    }
}
