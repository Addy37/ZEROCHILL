package com.webapp.crazyshit;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.VelocityTracker;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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
    private final LinearLayout counts;
    private final TabStrip strip;
    private final PageHost pageHost;
    private final ViewTreeObserver.OnScrollChangedListener stickyListener = this::onProfileScroll;
    private boolean paginationPosted;
    private final Runnable paginationCheck = () -> {
        paginationPosted = false;
        maybeLoadMore();
    };
    private final ViewTreeObserver.OnPreDrawListener scrollRestoreListener = this::applyPendingScroll;
    private final int[] viewportPosition = new int[2], panelPosition = new int[2], gridPosition = new int[2];
    private final TabState[] pages = new TabState[Tab.values().length];
    private final TextView[] controls = new TextView[pages.length];
    private final int slop;
    private int accent, stateRequest, peopleRequest, pendingScrollY;
    private boolean active, closed, followWorking, followBlocked, scrollRestoring;
    private boolean reconcileAfterFollow, accessRecheckFailed;
    private Runnable stopRelationshipUpdates;
    private float touchX, touchY;
    private boolean swiping, verticalGesture;
    private float dragOffset;
    private VelocityTracker velocity;
    private ValueAnimator settle;
    private Tab selected = Tab.CREATORS;
    private MemberProfileRepository.State state;
    private TextView followAction;
    private int styledFollowAccent;
    private Boolean styledFollowPrimary;
    private ProfileGrid dialogGrid;
    private AlertDialog dialog, followConfirmation;
    private LinearLayout peopleRows;
    private String peopleSection;
    private Dialog collectionDialog;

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
        counts.setBaselineAligned(false);
        counts.setVisibility(GONE);
        strip = new TabStrip();
        strip.setGravity(Gravity.CENTER);
        strip.setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(AppearanceTheme.background(host), 255));
        strip.setElevation(dp(4));
        addView(strip, new LayoutParams(-1, -2));
        pageHost = new PageHost();
        addView(pageHost, new LayoutParams(-1, -2));
        setVisibility(GONE);
        if (saved != null && target.equals(saved.getString("target")) && viewer.equals(saved.getString("viewer"))) {
            int index = saved.getInt("tab");
            if (index >= 0 && index < pages.length) selected = Tab.values()[index];
        } else saved = null;
        for (Tab tab : Tab.values()) {
            TabState page = new TabState();
            page.body = new LinearLayout(host);
            page.body.setOrientation(VERTICAL);
            page.body.setVisibility(INVISIBLE);
            pageHost.addView(page.body, new FrameLayout.LayoutParams(-1, -2));
            if (saved != null) {
                page.scrollY = saved.getInt(tab.key + "_scroll");
                page.restorePages = saved.getInt(tab.key + "_pages");
                page.displayLimit = saved.getInt(tab.key + "_limit", DISPLAY_PAGE);
                page.visited = saved.getBoolean(tab.key + "_visited", page.restorePages > 0);
                page.restoreOnLoad = tab == selected && page.scrollY > 0;
            }
            pages[tab.ordinal()] = page;
            TextView label = ProfilePresentation.text(host, tab.label, 12, AppearanceTheme.secondaryText(host), true);
            label.setGravity(Gravity.CENTER);
            label.setCompoundDrawablePadding(dp(5));
            label.setPadding(dp(2), dp(8), dp(2), dp(10));
            label.setMinHeight(dp(60));
            label.setOnClickListener(v -> {
                completeSettle();
                select(tab);
            });
            ZeroChillMotion.installPressFeedback(label);
            strip.addView(label, new LayoutParams(0, -2, 1f));
            controls[tab.ordinal()] = label;
        }
        updateStrip();
        positionPages(0f);
        if (scroll instanceof ProfileScrollView) ((ProfileScrollView) scroll).setPager(this);
    }

    View counts() { return counts; }

    void attachFollow(TextView action) {
        followAction = action;
        styledFollowPrimary = null;
        followAction.setVisibility(GONE);
        followAction.setOnClickListener(v -> follow());
        updateFollow();
    }

    void setActive(boolean visible) {
        active = visible;
        updateRelationshipObservation();
        updateGridActivity();
        if (dialogGrid != null) dialogGrid.setActive(visible);
        if (collectionDialog != null) {
            if (visible) AppPerformance.startProfileWindow(collectionDialog.getWindow());
            else AppPerformance.stopProfileWindow(collectionDialog.getWindow());
        }
        if (visible) {
            schedulePagination();
            if (stopRelationshipUpdates != null) reconcileRelationships();
        }
    }

    void setBlocked(boolean blocked) {
        if (followBlocked == blocked) return;
        followBlocked = blocked;
        if (blocked) {
            if (followConfirmation != null) followConfirmation.dismiss();
            if (dialog != null) dialog.dismiss();
            resetPages();
        }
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
        readState(true);
    }

    private void reconcileRelationships() {
        if (followWorking) {
            reconcileAfterFollow = true;
            return;
        }
        readState(state == null);
    }

    private void readState(boolean full) {
        if (!valid()) return;
        int request = ++stateRequest;
        MemberProfileRepository.loadState(host, target, (value, error) -> host.runOnUiThread(() -> {
            if (!valid() || request != stateRequest) return;
            if (!full && (error != null || value == null)) {
                if (!mine && !accessRecheckFailed) {
                    accessRecheckFailed = true;
                    if (followConfirmation != null) followConfirmation.dismiss();
                    if (dialog != null) dialog.dismiss();
                    resetPages();
                    updateFollow();
                    updateVisibility();
                    postDelayed(() -> {
                        if (active && accessRecheckFailed && request == stateRequest) reconcileRelationships();
                    }, 1_500L);
                }
                return;
            }
            if (error != null) {
                setVisibility(VISIBLE);
                strip.setVisibility(GONE);
                LinearLayout body = pages[selected.ordinal()].body;
                closeGrid(pages[selected.ordinal()]);
                body.removeAllViews();
                LinearLayout footer = new LinearLayout(host);
                footer.setOrientation(VERTICAL);
                footer.setPadding(dp(16), 0, dp(16), 0);
                pages[selected.ordinal()].footer = footer;
                body.addView(footer);
                status(footer, "Couldn't load profile activity.");
                button(footer, "Retry", this::load);
                pageHost.requestLayout();
                return;
            }
            if (value != null || full) applyState(value, full);
        }));
    }

    private void applyState(MemberProfileRepository.State value, boolean full) {
        MemberProfileRepository.State previous = state;
        accessRecheckFailed = false;
        state = value;
        updateRelationshipObservation();
        strip.setVisibility(VISIBLE);
        if (full || previous == null || value == null || previous.blocked != value.blocked
                || (previous.followState == null) != (value.followState == null)
                || (mine && ownerSettingsChanged(previous, value))) onState.accept(value);
        if (full || previous == null || value == null || !Objects.equals(previous.followingCount, value.followingCount)
                || !Objects.equals(previous.followers, value.followers) || !Objects.equals(previous.friends, value.friends)) {
            renderCounts();
        }
        updateFollow();
        updateVisibility();
        if (value == null) return;
        if (followConfirmation != null && (value.blocked || (previous != null
                && (previous.followState != value.followState || !previous.relationshipEvent.equals(value.relationshipEvent))))) {
            followConfirmation.dismiss();
        }
        if (value.blocked) {
            if (dialog != null) dialog.dismiss();
            if (previous == null || !previous.blocked) resetPages();
            return;
        }
        if (followBlocked) return;

        if (peopleSection != null && previous != null) {
            if (relationshipCount(value, peopleSection) == null) dialog.dismiss();
            else if (!Objects.equals(relationshipCount(previous, peopleSection), relationshipCount(value, peopleSection))) {
                reloadPeople();
            }
        }
        if (!mine) {
            for (Tab tab : Tab.values()) {
                Boolean oldAccess = previous == null ? null : previous.sectionAccess(tab.key);
                Boolean access = value.sectionAccess(tab.key);
                TabState page = pages[tab.ordinal()];
                if (Boolean.FALSE.equals(access) && (full || page.fetched == 0 || !Boolean.FALSE.equals(oldAccess))) {
                    if (tab == Tab.COLLECTIONS && collectionDialog != null) collectionDialog.dismiss();
                    clearPage(page);
                    page.visible = false;
                    page.fetched = 1;
                    page.restoreOnLoad = false;
                    renderPage(tab, false);
                } else if (Boolean.FALSE.equals(oldAccess) && Boolean.TRUE.equals(access)) {
                    clearPage(page);
                }
            }
        }
        if ((full || previous == null) && pages[selected.ordinal()].footer == null) renderPage(selected, false);
        ensurePage();
    }

    private static boolean ownerSettingsChanged(MemberProfileRepository.State previous, MemberProfileRepository.State value) {
        return previous.bookmarkSync != value.bookmarkSync
                || previous.legacyCreatorsShared != value.legacyCreatorsShared
                || !Objects.equals(previous.requireFollowApproval, value.requireFollowApproval)
                || !previous.visibility.toString().equals(value.visibility.toString());
    }

    private static Integer relationshipCount(MemberProfileRepository.State value, String section) {
        if ("following".equals(section)) return value.followingCount;
        if ("followers".equals(section)) return value.followers;
        return value.friends;
    }

    void refresh() {
        if (!valid()) return;
        resetPages();
        load();
    }

    private void resetPages() {
        storeScroll();
        cancelSettle();
        if (collectionDialog != null) collectionDialog.dismiss();
        for (TabState page : pages) {
            page.restorePages = Math.max(page.restorePages, page.fetched);
            page.restoreOnLoad = page == pages[selected.ordinal()] && page.scrollY > 0;
            clearPage(page);
        }
        pageHost.requestLayout();
    }

    private void clearPage(TabState page) {
        page.request++;
        closeGrid(page);
        page.body.removeAllViews();
        page.footer = null;
        page.loading = false;
        page.fetched = 0;
        page.tiles.clear();
        page.tileKeys.clear();
        page.next = "";
        page.error = "";
        page.visible = true;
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
            saved.putBoolean(tab.key + "_visited", page.visited);
        }
        return saved;
    }

    void close() {
        closed = true;
        stopRelationshipObservation();
        removeCallbacks(paginationCheck);
        paginationPosted = false;
        if (scroll instanceof ProfileScrollView) ((ProfileScrollView) scroll).clearPager(this);
        if (followConfirmation != null) followConfirmation.dismiss();
        if (dialog != null) dialog.dismiss();
        if (collectionDialog != null) collectionDialog.dismiss();
        cancelSettle();
        scrollRestoring = false;
        releaseVelocity();
        for (TabState page : pages) closeGrid(page);
        if (dialogGrid != null) dialogGrid.close();
    }

    private boolean valid() { return !closed && !host.isFinishing() && !host.isDestroyed() && current.getAsBoolean(); }

    private void updateVisibility() {
        boolean show = state != null && !followBlocked && !state.blocked && !accessRecheckFailed;
        setVisibility(show ? VISIBLE : GONE);
        counts.setVisibility(show ? VISIBLE : GONE);
        updateGridActivity();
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
        button.setMinimumHeight(dp(62));
        button.setPadding(dp(3), dp(7), dp(3), dp(7));
        button.setBackground(BrowseUi.rounded(host,
                androidx.core.graphics.ColorUtils.blendARGB(0xff11141b, accent, .055f), 14));
        String value = count == null ? "—" : NumberFormat.getIntegerInstance().format(count);
        TextView number = ProfilePresentation.text(host, value, 19, ProfilePresentation.highlight(accent), true);
        number.setGravity(Gravity.CENTER);
        button.addView(number);
        TextView label = ProfilePresentation.text(host, title, 12, AppearanceTheme.secondaryText(host), false);
        label.setGravity(Gravity.CENTER);
        button.addView(label);
        button.setContentDescription(count == null ? title + " · Private" : title + " · " + value);
        if (count != null) {
            button.setFocusable(true);
            button.setOnClickListener(v -> showPeople(title, section));
            ZeroChillMotion.installPressFeedback(button);
        }
        LayoutParams cell = new LayoutParams(0, -1, 1f);
        if (counts.getChildCount() > 0) cell.setMarginStart(dp(7));
        counts.addView(button, cell);
    }

    private void follow() {
        if (!canChangeFollow()) return;
        MemberProfileRepository.FollowState expected = state.followState;
        String expectedEvent = state.relationshipEvent;
        if (expected == MemberProfileRepository.FollowState.FOLLOW) {
            changeFollow(expected, expectedEvent);
            return;
        }
        if (followConfirmation != null) return;
        boolean pending = expected == MemberProfileRepository.FollowState.REQUESTED;
        String action = pending ? "Cancel request" : "Unfollow";
        followConfirmation = new ZeroChillDialog.Builder(host)
                .setTitle(action + "?")
                .setNegativeButton("Keep", null)
                .setPositiveButton(action, (shown, which) -> changeFollow(expected, expectedEvent))
                .show();
        followConfirmation.setOnDismissListener(ignored -> followConfirmation = null);
    }

    private boolean canChangeFollow() {
        return valid() && !followWorking && !followBlocked && state != null && !state.blocked && state.followState != null
                && hasFollowActionToken();
    }

    private boolean hasFollowActionToken() {
        return state.followState == MemberProfileRepository.FollowState.FOLLOW || !state.relationshipEvent.isEmpty();
    }

    private void changeFollow(MemberProfileRepository.FollowState expected, String expectedEvent) {
        if (!canChangeFollow() || state.followState != expected || !state.relationshipEvent.equals(expectedEvent)) return;
        boolean enabled = expected == MemberProfileRepository.FollowState.FOLLOW;
        followWorking = true;
        // An older read may finish after this mutation. Wait for the write's
        // result before applying another relationship refresh.
        ++stateRequest;
        updateFollow();
        MemberProfileRepository.changeFollow(host, target, enabled, expectedEvent, (value, error) -> host.runOnUiThread(() -> {
            if (!valid()) return;
            followWorking = false;
            if (error == null && value != null) {
                applyState(value, false);
            } else {
                updateFollow();
                ZeroChillToast.makeText(host, "Couldn't update this follow. Try again.", ZeroChillToast.LENGTH_SHORT).show();
            }
            if (reconcileAfterFollow || error != null) {
                reconcileAfterFollow = false;
                reconcileRelationships();
            }
        }));
    }

    private void updateFollow() {
        if (followAction == null) return;
        boolean show = state != null && !state.blocked && !followBlocked && !accessRecheckFailed
                && state.followState != null;
        followAction.setVisibility(show ? VISIBLE : GONE);
        followAction.setEnabled(show && !followWorking && hasFollowActionToken());
        if (show) {
            boolean canFollow = state.followState == MemberProfileRepository.FollowState.FOLLOW;
            String label = canFollow && state.followsYou ? "Follow back" : state.followState.label;
            if (!label.contentEquals(followAction.getText())) followAction.setText(label);
            String description = canFollow ? label : label + (state.followState == MemberProfileRepository.FollowState.REQUESTED
                    ? ", cancel follow request" : ", unfollow");
            followAction.setContentDescription(description);
            if (styledFollowPrimary == null || styledFollowPrimary != canFollow || styledFollowAccent != accent) {
                ProfilePresentation.styleAction(host, followAction, accent, canFollow);
                styledFollowPrimary = canFollow;
                styledFollowAccent = accent;
            }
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
            control.setBackground(chosen ? BrowseUi.rounded(host,
                    androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 23), 14) : null);
        }
        strip.invalidate();
    }

    private void select(Tab tab) {
        if (selected == tab || state == null || followBlocked || state.blocked) return;
        storeScroll();
        TabState old = pages[selected.ordinal()];
        TabState next = pages[tab.ordinal()];
        int currentScroll = scrollRestoring ? pendingScrollY : scroll.getScrollY();
        int wanted = destinationScroll(next, currentScroll);
        // A focused tile from the outgoing page must not pull the parent scroll
        // view back to its old bounds when the new page is laid out.
        View focused = old.body.findFocus();
        if (focused != null) focused.clearFocus();
        old.restoreOnLoad = false;
        next.restoreOnLoad = false;
        next.visited = true;
        next.scrollY = wanted;
        selected = tab;
        positionPages(0f);
        updateStrip();
        pageHost.requestLayout();
        restoreScroll(next);
        ensurePage();
    }

    private void storeScroll() {
        if (isShown() && !scrollRestoring) pages[selected.ordinal()].scrollY = scroll.getScrollY();
    }

    private int headerOffset() {
        scroll.getLocationInWindow(viewportPosition);
        getLocationInWindow(panelPosition);
        return Math.max(0, scroll.getScrollY() + panelPosition[1]
                + strip.getTop() - viewportPosition[1]);
    }

    // The shared header is one continuous scroll surface: keep its current
    // collapse position while it is visible, and never re-expand it merely
    // because another tab has less content or has not been visited before.
    static int alignedScroll(int current, int header, boolean visited, int remembered, int contentRange) {
        if (current < header) return Math.max(0, current);
        int wanted = visited ? Math.max(header, remembered) : header;
        return Math.min(wanted, header + Math.max(0, contentRange));
    }

    private int destinationScroll(TabState page, int currentScroll) {
        int viewport = Math.max(0, scroll.getHeight() - strip.getHeight());
        pageHost.measurePage(page.body, pageHost.getWidth());
        int range = Math.max(0, page.body.getMeasuredHeight() - viewport);
        return alignedScroll(currentScroll, headerOffset(), page.visited, page.scrollY, range);
    }

    private int directionSign() { return getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -1 : 1; }

    private int neighbor(float offset) {
        if (offset == 0f) return -1;
        int index = selected.ordinal() + (offset < 0 ? directionSign() : -directionSign());
        return index >= 0 && index < pages.length ? index : -1;
    }

    private int pageWidth() { return Math.max(1, pageHost.getWidth() > 0 ? pageHost.getWidth() : getWidth()); }

    private void positionPages(float offset) {
        dragOffset = offset;
        int incoming = neighbor(offset);
        int currentScroll = scrollRestoring ? pendingScrollY : scroll.getScrollY();
        for (int i = 0; i < pages.length; i++) {
            TabState page = pages[i];
            if (page == null) continue;
            boolean shown = i == selected.ordinal() || i == incoming;
            int visibility = shown ? VISIBLE : INVISIBLE;
            if (page.body.getVisibility() != visibility) page.body.setVisibility(visibility);
            if (shown) page.body.setTranslationX(i == selected.ordinal() ? offset
                    : offset + (i - selected.ordinal()) * directionSign() * pageWidth());
            // Incoming content follows its own vertical position without moving
            // the common header. The offset is cleared atomically on selection.
            if (i == incoming) {
                int destination = destinationScroll(page, currentScroll);
                page.body.setTranslationY(currentScroll - destination);
                pageHost.layoutPage(page.body);
            } else if (page.body.getTranslationY() != 0f) page.body.setTranslationY(0f);
            page.body.setImportantForAccessibility(i == selected.ordinal()
                    ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            if (page.grid != null) {
                page.grid.setDisplayed(shown);
                if (shown) page.grid.onViewportChanged();
            }
        }
        strip.invalidate();
        updateGridActivity();
        if (offset == 0f) schedulePagination();
    }

    private void updateGridActivity() {
        int incoming = neighbor(dragOffset);
        for (int i = 0; i < pages.length; i++) {
            TabState page = pages[i];
            if (page == null || page.grid == null) continue;
            boolean available = active && !closed && isShown() && dialog == null && collectionDialog == null
                    && !followBlocked && state != null && !state.blocked && page.visible;
            boolean enabled = available && (i == selected.ordinal() || i == incoming);
            // Only the first six artwork targets of an authorized hidden tab
            // may warm; expensive source recovery stays on the visible page.
            page.grid.setPreloading(available && !enabled);
            if (enabled != page.artworkActive) {
                page.artworkActive = enabled;
                page.grid.setActive(enabled);
            }
        }
    }

    private void closeGrid(TabState page) {
        if (page.grid != null) page.grid.close();
        page.grid = null;
        page.rendered = 0;
        page.artworkActive = false;
    }

    private void beginGesture(MotionEvent event) {
        completeSettle();
        pages[selected.ordinal()].restoreOnLoad = false;
        releaseVelocity();
        velocity = VelocityTracker.obtain();
        velocity.addMovement(event);
        // Raw coordinates do not change underneath a finger as the parent scrolls.
        touchX = event.getRawX();
        touchY = event.getRawY();
        swiping = false;
        verticalGesture = false;
    }

    private void releaseVelocity() {
        if (velocity != null) velocity.recycle();
        velocity = null;
    }

    private boolean startSwipe(MotionEvent event) {
        if (verticalGesture || state == null || state.blocked || followBlocked) return false;
        ProfileScrollView.Axis axis = ProfileScrollView.classify(
                event.getRawX() - touchX, event.getRawY() - touchY, slop);
        if (axis == ProfileScrollView.Axis.VERTICAL) {
            verticalGesture = true;
            scrollRestoring = false;
        }
        if (verticalGesture || axis != ProfileScrollView.Axis.HORIZONTAL) return false;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        swiping = true;
        return true;
    }

    private void drag(MotionEvent event) {
        float offset = Math.max(-pageWidth(), Math.min(pageWidth(), event.getRawX() - touchX));
        int incoming = neighbor(offset);
        if (incoming < 0) offset *= .18f;
        else prepare(Tab.values()[incoming]);
        positionPages(offset);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                beginGesture(event);
                break;
            case MotionEvent.ACTION_MOVE:
                if (startSwipe(event)) {
                    if (velocity != null) velocity.addMovement(event);
                    drag(event);
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!swiping) releaseVelocity();
                break;
            default:
                break;
        }
        return super.onInterceptTouchEvent(event);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && velocity == null) beginGesture(event);
        if (velocity != null) velocity.addMovement(event);
        if (action == MotionEvent.ACTION_MOVE) {
            if (!swiping) startSwipe(event);
            if (swiping) drag(event);
        } else if (action == MotionEvent.ACTION_POINTER_DOWN && swiping) {
            finishGesture(false, 0f);
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float speed = 0f;
            if (velocity != null) {
                velocity.computeCurrentVelocity(1000);
                speed = velocity.getXVelocity();
            }
            if (swiping) finishGesture(action == MotionEvent.ACTION_UP, speed);
            else releaseVelocity();
        }
        return true;
    }

    private void finishGesture(boolean commit, float speed) {
        int incoming = neighbor(dragOffset);
        boolean far = Math.abs(dragOffset) >= pageWidth() * .25f;
        boolean flick = Math.abs(dragOffset) > slop && Math.abs(speed) > dp(600)
                && Math.signum(speed) == Math.signum(dragOffset);
        final Tab destination = commit && incoming >= 0 && (far || flick) ? Tab.values()[incoming] : selected;
        swiping = false;
        releaseVelocity();
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        float end = destination == selected ? 0f : Math.copySign(pageWidth(), dragOffset);
        if (!ZeroChillMotion.animationsEnabled(host) || Math.abs(end - dragOffset) < 1f) {
            if (destination != selected) select(destination); else positionPages(0f);
            return;
        }
        settle = ValueAnimator.ofFloat(dragOffset, end);
        settle.setDuration(ZeroChillMotion.STANDARD_MS);
        settle.setInterpolator(ZeroChillMotion.EASE_OUT);
        settle.addUpdateListener(animation -> positionPages((float) animation.getAnimatedValue()));
        settle.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (settle != animation) return;
                settle = null;
                if (destination != selected) select(destination); else positionPages(0f);
            }
        });
        settle.start();
    }

    // A rapid second swipe should start on the already committed destination,
    // rather than cancel the first swipe and unexpectedly return to its origin.
    private void completeSettle() {
        if (settle != null) settle.end();
    }

    private void cancelSettle() {
        ValueAnimator old = settle;
        settle = null;
        if (old != null) old.cancel();
        swiping = false;
        positionPages(0f);
    }

    private void ensurePage() {
        pages[selected.ordinal()].visited = true;
        prepare(selected);
        // Fetch the selected first page first, then the other three first pages.
        // Each is filtered by the existing server-side audience checks.
        prepareNeighbors();
    }

    private void prepare(Tab tab) {
        TabState page = pages[tab.ordinal()];
        if (!page.loading && page.fetched == 0 && page.error.isEmpty()) fetch(tab);
    }

    private void prepareNeighbors() {
        for (int distance = 1; distance < pages.length; distance++) {
            int before = selected.ordinal() - distance, after = selected.ordinal() + distance;
            if (before >= 0) prepare(Tab.values()[before]);
            if (after < pages.length) prepare(Tab.values()[after]);
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!(scroll instanceof ProfileScrollView)) getViewTreeObserver().addOnScrollChangedListener(stickyListener);
        getViewTreeObserver().addOnPreDrawListener(scrollRestoreListener);
        updateRelationshipObservation();
    }

    @Override protected void onDetachedFromWindow() {
        stopRelationshipObservation();
        if (!(scroll instanceof ProfileScrollView)) getViewTreeObserver().removeOnScrollChangedListener(stickyListener);
        getViewTreeObserver().removeOnPreDrawListener(scrollRestoreListener);
        removeCallbacks(paginationCheck);
        paginationPosted = false;
        scrollRestoring = false;
        cancelSettle();
        releaseVelocity();
        super.onDetachedFromWindow();
    }

    private void updateRelationshipObservation() {
        if (!active || !isAttachedToWindow() || closed || state == null || state.followState == null) {
            stopRelationshipObservation();
        } else if (!viewer.isEmpty() && stopRelationshipUpdates == null && valid()) {
            stopRelationshipUpdates = FollowRelationshipUpdates.observe(host, () -> {
                if (active && isAttachedToWindow()) reconcileRelationships();
            });
        }
    }

    private void stopRelationshipObservation() {
        if (stopRelationshipUpdates == null) return;
        stopRelationshipUpdates.run();
        stopRelationshipUpdates = null;
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        updateStickyStrip();
        positionPages(dragOffset);
        schedulePagination();
    }

    void onProfileScroll() {
        if (closed || !isShown()) return;
        if (active) AppPerformance.profileScrolled(host.getWindow());
        updateStickyStrip();
        TabState page = pages[selected.ordinal()];
        if (page.grid != null) page.grid.onViewportChanged();
        int incoming = neighbor(dragOffset);
        if (incoming >= 0 && pages[incoming].grid != null) pages[incoming].grid.onViewportChanged();
        schedulePagination();
    }

    static boolean nearEnd(int remainingPixels, int rowHeight) {
        return remainingPixels <= 2 * Math.max(1, rowHeight);
    }

    private void schedulePagination() {
        if (paginationPosted || closed || !active) return;
        paginationPosted = true;
        postOnAnimation(paginationCheck);
    }

    private void maybeLoadMore() {
        if (closed || !active || state == null || state.blocked || followBlocked
                || dialog != null || collectionDialog != null || swiping || settle != null || scrollRestoring
                || !isShown() || !scroll.isAttachedToWindow()) return;
        TabState page = pages[selected.ordinal()];
        if (page.loading || !page.visible || !page.error.isEmpty() || page.fetched == 0) return;
        boolean localMore = page.tiles.size() > page.displayLimit;
        if (!localMore && page.next.isEmpty()) return;
        if (page.grid != null && page.grid.getHeight() > 0) {
            scroll.getLocationInWindow(viewportPosition);
            page.grid.getLocationInWindow(gridPosition);
            int bottom = viewportPosition[1] + scroll.getHeight();
            if (gridPosition[1] >= bottom || !nearEnd(gridPosition[1] + page.grid.getHeight() - bottom,
                    page.grid.lastRowHeight())) return;
        } else {
            if (page.body.getHeight() == 0 || !page.body.getGlobalVisibleRect(new android.graphics.Rect())) return;
        }
        // Session validation may synchronously decrypt via Android Keystore.
        // Only validate when about to append or fetch, never on idle scroll ticks.
        if (!valid()) return;
        page.displayLimit += DISPLAY_PAGE;
        if (localMore) renderPage(selected, false);
        else fetch(selected);
    }

    private void updateStickyStrip() {
        if (!isShown() || strip.getHeight() == 0 || strip.getVisibility() != VISIBLE) return;
        scroll.getLocationInWindow(viewportPosition);
        // Derive the natural location from the untranslated panel, not from a
        // previously translated/rounded strip. This is stable across flings.
        getLocationInWindow(panelPosition);
        int offset = pinnedOffset(panelPosition[1] + strip.getTop(), viewportPosition[1],
                getHeight(), strip.getHeight());
        if (strip.getTranslationY() != offset) strip.setTranslationY(offset);
    }

    static int pinnedOffset(int naturalTop, int viewportTop, int panelHeight, int stripHeight) {
        return Math.max(0, Math.min(Math.max(0, panelHeight - stripHeight), viewportTop - naturalTop));
    }

    private final class TabStrip extends LinearLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        TabStrip() { super(host); }
        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            float width = getWidth() / (float) pages.length;
            float index = selected.ordinal() - dragOffset / pageWidth() * directionSign();
            if (directionSign() < 0) index = pages.length - 1 - index;
            index = Math.max(0f, Math.min(pages.length - 1, index));
            paint.setColor(AppearanceTheme.outline(host));
            canvas.drawRect(0f, getHeight() - dp(1), getWidth(), getHeight(), paint);
            paint.setColor(accent);
            canvas.drawRoundRect((index + .19f) * width, getHeight() - dp(3),
                    (index + .81f) * width, getHeight(), dp(2), dp(2), paint);
        }
    }

    // Only the selected tab owns the scroll extent. An incoming page is
    // measured on demand so a swipe can align its remembered content position.
    private final class PageHost extends FrameLayout {
        PageHost() { super(host); setClipChildren(true); }

        void measurePage(View page, int width) {
            if (width > 0) page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            View chosen = pages[selected.ordinal()].body;
            measurePage(chosen, width);
            int incoming = neighbor(dragOffset);
            if (incoming >= 0) measurePage(pages[incoming].body, width);
            int height = chosen.getMeasuredHeight();
            if (host instanceof ZeroChillPublicProfileActivity) {
                height = Math.max(height, Math.max(0, scroll.getMeasuredHeight() - strip.getMeasuredHeight()));
            }
            setMeasuredDimension(width, resolveSize(Math.max(dp(120), height), heightSpec));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            layoutPage(pages[selected.ordinal()].body);
            int incoming = neighbor(dragOffset);
            if (incoming >= 0) layoutPage(pages[incoming].body);
        }

        private void layoutPage(View page) {
            page.layout(0, 0, page.getMeasuredWidth(), page.getMeasuredHeight());
        }
    }

    private void fetch(Tab tab) {
        TabState page = pages[tab.ordinal()];
        if (!valid() || state == null || page.loading || (page.fetched > 0 && page.next.isEmpty())) return;
        if (followBlocked || state.blocked) return;
        if (page.fetched > 0 && tab == selected && page.fetched >= page.restorePages) storeScroll();
        int token = ++page.request;
        boolean local = mine && (tab == Tab.COLLECTIONS || tab == Tab.SAVED);
        boolean localOnly = local && tab == Tab.SAVED && !state.bookmarkSync;
        page.error = "";
        page.loading = true;
        if (selected == tab) page.visited = true;
        renderPage(tab, false);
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
        TabState page = pages[tab.ordinal()];
        if (!valid() || token != page.request || state == null || state.blocked || followBlocked) return;
        page.loading = false;
        if (error == null) {
            page.fetched++;
            page.visible = visible;
            // Prevent a malformed repeating cursor from creating an automatic request loop.
            page.next = next.equals(page.next) ? "" : next;
            if (!visible) {
                page.tiles.clear();
                page.tileKeys.clear();
            }
        } else page.error = "Couldn't load " + tab.label.toLowerCase(java.util.Locale.ROOT) + ".";
        if (visible) for (ProfileContent.Tile tile : rows) {
            if (page.tileKeys.add(tile.key)) {
                page.tiles.add(tile);
            } else if (tile.publishedCollection) {
                for (ProfileContent.Tile existing : page.tiles) {
                    if (existing.key.equals(tile.key)) existing.publishedCollection = true;
                }
            }
        }
        if (tab == selected && error == null && !page.next.isEmpty() && page.fetched < page.restorePages) {
            fetch(tab);
        } else {
            boolean restore = tab == selected && page.restoreOnLoad && !swiping && settle == null;
            if (tab == selected) page.restoreOnLoad = false;
            renderPage(tab, restore);
            if (tab == selected && error == null) prepareNeighbors();
        }
    }

    private void renderPage(Tab tab, boolean restore) {
        TabState page = pages[tab.ordinal()];
        LinearLayout body = page.body;
        if (page.footer != null) body.removeView(page.footer);
        int limit = Math.min(page.displayLimit, page.tiles.size());
        if (!page.visible || limit < page.rendered) {
            closeGrid(page);
            body.removeAllViews();
        }
        if (page.visible && limit > 0) {
            if (page.grid == null) {
                page.grid = new ProfileGrid(host, tab == Tab.COLLECTIONS, page.artworkBudget);
                page.grid.setViewport(scroll);
                page.grid.setDisplayed(body.getVisibility() == VISIBLE);
                body.addView(page.grid, 0);
            }
            page.grid.build(page.tiles.subList(page.rendered, limit), tile -> {
                if (tab == selected && page.visible && page.tileKeys.contains(tile.key)) openTile(tile);
            });
            page.rendered = limit;
        }
        page.footer = new LinearLayout(host);
        page.footer.setOrientation(VERTICAL);
        page.footer.setPadding(dp(16), 0, dp(16), 0);
        body.addView(page.footer);
        if (page.loading) {
            status(page.footer, "Loading " + tab.label.toLowerCase(java.util.Locale.ROOT) + "…");
        } else if (!page.error.isEmpty()) {
            status(page.footer, page.error);
            button(page.footer, "Retry", () -> fetch(tab));
        } else if (page.fetched > 0 && !page.visible) {
            TextView notice = status(page.footer, "This tab is private.");
            ProfileGlyph lock = new ProfileGlyph(ProfileGlyph.Kind.LOCK, AppearanceTheme.secondaryText(host));
            lock.setBounds(0, 0, dp(24), dp(24));
            notice.setCompoundDrawables(null, lock, null, null);
            notice.setCompoundDrawablePadding(dp(8));
        } else if (page.fetched > 0 && page.tiles.isEmpty()) {
            if (tab == Tab.LIKED) {
                // A page may contain only unresolved legacy hashes. Keep a
                // visible footer so viewport pagination can continue by cursor.
                status(page.footer, page.next.isEmpty() ? "No playable liked videos yet." : "Looking for playable videos…");
            } else status(page.footer, "Nothing here yet.");
        }
        pageHost.requestLayout();
        updateGridActivity();
        if (restore && !page.loading) restoreScroll(page);
        schedulePagination();
    }

    private void restoreScroll(TabState page) {
        pendingScrollY = page.scrollY;
        scrollRestoring = true;
        // Apply after measurement/layout, before drawing the new tab. A posted
        // runnable can run against the previous tab's scroll range and clamp
        // the requested position incorrectly.
        pageHost.invalidate();
    }

    private boolean applyPendingScroll() {
        if (!scrollRestoring) return true;
        scrollRestoring = false;
        if (!valid() || !isShown()) return true;
        scroll.scrollTo(0, pendingScrollY);
        pages[selected.ordinal()].scrollY = scroll.getScrollY();
        positionPages(dragOffset);
        schedulePagination();
        return true;
    }

    private void openTile(ProfileContent.Tile tile) {
        if (!valid() || state == null || state.blocked || followBlocked) return;
        if (tile.contents != null) {
            openCollection(tile);
            return;
        }
        if (dialog != null) dialog.dismiss();
        if (tile.creator != null) {
            NativeContentItem creator = tile.creator.galleryItem();
            if (creator != null) host.startActivity(NativeFeedBrowserActivity.createCreatorGallery(host, creator));
        } else if (ProfileMediaViewer.open(host, pages[selected.ordinal()].tiles, tile, selected.label)) {
            return;
        } else if (tile.saved != null) {
            LibraryPlayback.openSaved(host, tile.saved);
        } else if (tile.video != null) {
            SocialContentNavigator.openSharedVideo(host, tile.video);
        } else if (tile.media != null) {
            LibraryPlayback.openSaved(host, tile.media, 0, false);
        }
    }

    private boolean canShareCollection(ProfileContent.Tile tile) {
        return tile.publishedCollection && state != null && !state.blocked && !followBlocked
                && Boolean.TRUE.equals(state.sectionAccess("collections"))
                && (!mine || "everyone".equals(state.visibility.optString("collections")));
    }

    void openSharedCollection(ZeroChillSocialRepository.SharedCollection collection) {
        if (!valid() || !active || followBlocked || (state != null && state.blocked)) return;
        ProfileContent.Tile tile = new ProfileContent.Tile(collection.id, collection.name);
        tile.contents = new ArrayList<>();
        tile.publishedCollection = true;
        for (SocialVideoReference reference : collection.videos) {
            ProfileContent.Tile media = new ProfileContent.Tile(reference.pageUrl, reference.title);
            media.video = reference;
            tile.contents.add(media);
        }
        openCollection(tile);
    }

    private void openCollection(ProfileContent.Tile tile) {
        if (collectionDialog != null) collectionDialog.dismiss();
        if (dialog != null) dialog.dismiss();
        Dialog shown = new Dialog(host, android.R.style.Theme_Material_NoActionBar);
        shown.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout shell = new LinearLayout(host);
        shell.setOrientation(VERTICAL);
        shell.setBackgroundColor(AppearanceTheme.background(host));
        ViewCompat.setOnApplyWindowInsetsListener(shell, MemberProfilePanel::applyCollectionInsets);
        LinearLayout top = new LinearLayout(host);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(4), dp(12), dp(4));
        TextView back = ProfilePresentation.text(host, "‹", 30, AppearanceTheme.primaryText(host), false);
        back.setContentDescription("Back");
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> shown.dismiss());
        top.addView(back, new LayoutParams(dp(48), dp(48)));
        LinearLayout title = new LinearLayout(host);
        title.setOrientation(VERTICAL);
        title.addView(ProfilePresentation.text(host, tile.title, 20, AppearanceTheme.primaryText(host), true));
        title.addView(ProfilePresentation.text(host, tile.contents.size() + " items", 12,
                AppearanceTheme.secondaryText(host), false));
        top.addView(title, new LayoutParams(0, -2, 1f));
        if (canShareCollection(tile)) {
            TextView share = BrowseUi.action(host, "Share", "Share collection", v -> {
                if (!valid() || !canShareCollection(tile)) return;
                shown.dismiss();
                ShitTokShareSheet.share(host, SharedContentReference.member(target, tile.key));
            });
            top.addView(share, new LayoutParams(-2, dp(48)));
        }
        shell.addView(top, new LayoutParams(-1, -2));
        ScrollView videos = new ScrollView(host);
        videos.setFillViewport(true);
        shell.addView(videos, new LayoutParams(-1, 0, 1f));
        LinearLayout content = new LinearLayout(host);
        content.setOrientation(VERTICAL);
        videos.addView(content, new ScrollView.LayoutParams(-1, -2));
        ProfileGrid gallery = new ProfileGrid(host, false, pages[Tab.COLLECTIONS.ordinal()].artworkBudget);
        gallery.setViewport(videos);
        content.addView(gallery);
        final int[] displayed = {0};
        Runnable append = () -> {
            int end = Math.min(displayed[0] + DISPLAY_PAGE, tile.contents.size());
            if (end > displayed[0]) {
                gallery.build(tile.contents.subList(displayed[0], end), item -> {
                    if (!valid() || collectionDialog != shown || !shown.isShowing()) return;
                    if (!ProfileMediaViewer.open(host, tile.contents, item, tile.title)) openTile(item);
                });
                displayed[0] = end;
            }
        };
        append.run();
        if (tile.contents.isEmpty()) status(content, "No items in this collection.");
        videos.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            gallery.onViewportChanged();
            if (active) AppPerformance.profileScrolled(shown.getWindow());
            if (shown.isShowing() && active && displayed[0] < tile.contents.size()
                    && nearEnd(content.getHeight() - y - videos.getHeight(), gallery.lastRowHeight())
                    && valid()) append.run();
        });
        collectionDialog = shown;
        dialogGrid = gallery;
        shown.setContentView(shell);
        shown.setOnDismissListener(ignored -> {
            videos.setOnScrollChangeListener(null);
            AppPerformance.stopProfileWindow(shown.getWindow());
            gallery.close();
            if (collectionDialog == shown) {
                collectionDialog = null;
                if (dialogGrid == gallery) dialogGrid = null;
            }
            updateGridActivity();
            schedulePagination();
        });
        Window window = shown.getWindow();
        if (window != null) {
            // Dialog windows do not inherit the activity's inset handling.
            // Own the edge-to-edge insets exactly once, including cutouts.
            WindowCompat.setDecorFitsSystemWindows(window, false);
            window.setBackgroundDrawable(new ColorDrawable(AppearanceTheme.background(host)));
            window.setStatusBarColor(Color.BLACK);
            window.setNavigationBarColor(Color.BLACK);
            WindowCompat.getInsetsController(window, shell).setAppearanceLightStatusBars(false);
            WindowCompat.getInsetsController(window, shell).setAppearanceLightNavigationBars(false);
        }
        shown.show();
        if (window != null) {
            window.setLayout(-1, -1);
            if (active) AppPerformance.startProfileWindow(window);
        }
        ViewCompat.requestApplyInsets(shell);
        gallery.setActive(active);
        updateGridActivity();
        // Large windows may show more than a single batch without scrolling.
        videos.post(() -> {
            if (shown.isShowing() && active && displayed[0] < tile.contents.size()
                    && nearEnd(content.getHeight() - videos.getScrollY() - videos.getHeight(), gallery.lastRowHeight())
                    && valid()) append.run();
        });
    }

    static WindowInsetsCompat applyCollectionInsets(View view, WindowInsetsCompat insets) {
        Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
        view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
        return WindowInsetsCompat.CONSUMED;
    }

    private void showPeople(String title, String section) {
        ScrollView list = new ScrollView(host);
        LinearLayout rows = new LinearLayout(host);
        rows.setOrientation(VERTICAL);
        rows.setPadding(dp(12), dp(8), dp(12), dp(8));
        list.addView(rows);
        present(title, list);
        peopleRows = rows;
        peopleSection = section;
        reloadPeople();
    }

    private void reloadPeople() {
        ++peopleRequest;
        peopleRows.removeAllViews();
        fetchPeople(dialog, peopleRows, peopleSection, "");
    }

    private void fetchPeople(AlertDialog shown, LinearLayout rows, String section, String cursor) {
        int request = peopleRequest;
        TextView loading = status(rows, "Loading…");
        MemberProfileRepository.loadPage(host, target, section, cursor, (value, error) -> host.runOnUiThread(() -> {
            if (!valid() || request != peopleRequest || dialog != shown || !shown.isShowing()) return;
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
                if (member != null) addMember(rows, member, "followers".equals(section));
            }
            if (!value.nextCursor.isEmpty()) button(rows, "Load more", () -> fetchPeople(shown, rows, section, value.nextCursor));
            else if (rows.getChildCount() == 0) status(rows, "No members yet.");
        }));
    }

    private void addMember(LinearLayout rows, JSONObject member, boolean follower) {
        String id = member.optString("user_id");
        if (id.isEmpty()) return;
        String name = SocialUi.name(member.optString("display_name"), member.optString("username"));
        LinearLayout row = new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(5), dp(6), dp(5));
        row.setMinimumHeight(dp(58));
        row.setBackground(BrowseUi.rounded(host, androidx.core.graphics.ColorUtils.blendARGB(
                AppearanceTheme.surface(host), accent, .04f), 15));
        View image = ProfilePresentation.avatar(host, ProfilePresentation.Avatar.PHOTO, accent, id, member.optString("avatar_path"));
        image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(image, new LayoutParams(dp(38), dp(38)));
        TextView title = ProfilePresentation.text(host, name, 14, AppearanceTheme.primaryText(host), true);
        title.setPadding(dp(10), 0, 0, 0);
        row.addView(title, new LayoutParams(0, -2, 1f));
        if (mine && follower && state != null && state.requireFollowApproval != null) {
            TextView remove = ProfilePresentation.action(host, "Remove", accent, false);
            remove.setContentDescription("Remove " + name + " as a follower");
            remove.setOnClickListener(v -> confirmRemoveFollower(rows, row, remove, id, name));
            row.addView(remove, new LayoutParams(-2, -2));
        }
        AlertDialog openedFrom = dialog;
        row.setOnClickListener(v -> {
            if (!valid() || dialog != openedFrom || !openedFrom.isShowing() || row.getParent() != rows) return;
            openedFrom.dismiss();
            host.startActivity(new Intent(host, ZeroChillPublicProfileActivity.class)
                    .putExtra(ZeroChillPublicProfileActivity.EXTRA_USER_ID, id));
        });
        ZeroChillMotion.installPressFeedback(row);
        ProfilePresentation.add(rows, row, 4);
    }

    private void confirmRemoveFollower(LinearLayout rows, View row, TextView remove, String id, String name) {
        if (!valid() || followConfirmation != null) return;
        AlertDialog openedFrom = dialog;
        followConfirmation = new ZeroChillDialog.Builder(host).destructive()
                .setTitle("Remove " + name + " as a follower?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (shown, which) -> {
                    if (!valid() || dialog != openedFrom || row.getParent() != rows) return;
                    remove.setEnabled(false);
                    MemberProfileRepository.removeFollower(host, id, (changed, error) -> host.runOnUiThread(() -> {
                        if (!valid()) return;
                        if (error != null) {
                            remove.setEnabled(true);
                            ZeroChillToast.makeText(host, "Couldn't remove this follower. Try again.", ZeroChillToast.LENGTH_SHORT).show();
                            return;
                        }
                        if (dialog == openedFrom) rows.removeView(row);
                        reconcileRelationships();
                    }));
                }).show();
        followConfirmation.setOnDismissListener(ignored -> followConfirmation = null);
    }

    private void present(String title, ScrollView list) {
        if (dialog != null) dialog.dismiss();
        ZeroChillDialog.Builder builder = new ZeroChillDialog.Builder(host).bottom();
        builder.setTitle(title);
        builder.setView(list);
        builder.setNegativeButton("Close", null);
        AlertDialog shown = builder.show();
        dialog = shown;
        updateGridActivity();
        shown.setOnDismissListener(ignored -> {
            if (dialog == shown) {
                if (followConfirmation != null) followConfirmation.dismiss();
                dialog = null;
                peopleRows = null;
                peopleSection = null;
            }
            if (dialogGrid != null) dialogGrid.close();
            dialogGrid = null;
            updateGridActivity();
        });
    }

    private TextView status(LinearLayout where, String message) {
        TextView status = ProfilePresentation.text(host, message, 13, AppearanceTheme.secondaryText(host), false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(10), dp(18), dp(10), dp(18));
        status.setBackground(BrowseUi.rounded(host, AppearanceTheme.surface(host), 16));
        ProfilePresentation.add(where, status, 10);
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
        // Scrolling through Liked must not exhaust Saved's recovery allowance.
        // Reopening a tab or collection still shares its original limit.
        final ProfileGrid.RepairBudget artworkBudget = new ProfileGrid.RepairBudget();
        final List<ProfileContent.Tile> tiles = new ArrayList<>();
        final java.util.Set<String> tileKeys = new java.util.HashSet<>();
        LinearLayout body, footer;
        int rendered;
        ProfileGrid grid;
        boolean artworkActive;
        String next = "", error = "";
        int fetched, scrollY, restorePages, request;
        int displayLimit = DISPLAY_PAGE;
        boolean visible = true, loading, visited, restoreOnLoad;
    }
}
