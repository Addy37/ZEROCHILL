package com.webapp.crazyshit;

import android.app.Activity;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.ViewGroup;
import android.widget.ImageView;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Native fragment restores an unacknowledged dialog across rotation and process recreation. */
@SuppressWarnings("deprecation")
public final class WhatsNewDialog extends DialogFragment {
    static final String TAG = "zerochill_whats_new";
    static final String NOTES_REVISION = "9.0-overdrive";
    enum Highlight {
        TOUR("Take the new tour", "Practice gestures and explore the tabs at your own pace.", "Try the tour"),
        DOCK("Meet the Live Dock", "Minimize a video to keep it playing as you browse. Tap the title to return.", "Customize appearance"),
        LIBRARY("Pick up where you left off", "Continue Watching now sits just below your Library shortcuts.", "Open Continue Watching");

        final String title, detail, action;

        Highlight(String title, String detail, String action) {
            this.title = title;
            this.detail = detail;
            this.action = action;
        }
    }
    private static final Highlight[] PAGES = Highlight.values();
    private int selected;
    private boolean expanded;
    private String destination;
    private boolean closing;

    static boolean show(Activity activity, boolean automatic) {
        if (activity.isFinishing() || activity.isDestroyed()
                || activity.getFragmentManager().isStateSaved()) return false;
        if (activity.getFragmentManager().findFragmentByTag(TAG) != null) return true;
        WhatsNewDialog dialog = new WhatsNewDialog();
        Bundle args = new Bundle();
        args.putString("version", BuildConfig.VERSION_NAME);
        args.putLong("code", BuildConfig.VERSION_CODE);
        args.putBoolean("automatic", automatic);
        dialog.setArguments(args);
        dialog.show(activity.getFragmentManager(), TAG);
        activity.getFragmentManager().executePendingTransactions();
        return true;
    }

    static boolean visible(Activity activity) {
        return activity.getFragmentManager().findFragmentByTag(TAG) != null;
    }

    static void deferAutomatic(Activity activity) {
        android.app.Fragment fragment = activity.getFragmentManager().findFragmentByTag(TAG);
        if (fragment instanceof WhatsNewDialog && fragment.getArguments().getBoolean("automatic")) {
            ((WhatsNewDialog) fragment).dismissAllowingStateLoss();
        }
    }

    @Override public Dialog onCreateDialog(Bundle state) {
        boolean sameVersion = getArguments().getLong("code") == BuildConfig.VERSION_CODE;
        closing = sameVersion && state != null && state.getBoolean("closing", false);
        if (sameVersion && state != null) {
            selected = state.getInt("feature");
            expanded = state.getBoolean("expanded");
            destination = state.getString("action");
        }
        // Android may restore a task saved before the package was updated.
        if (!sameVersion) {
            getArguments().putLong("code", BuildConfig.VERSION_CODE);
            getArguments().putString("version", BuildConfig.VERSION_NAME);
        }
        Activity activity = getActivity();
        BottomSheetDialog dialog = new BottomSheetDialog(activity,
                com.google.android.material.R.style.Theme_Material3_Dark_BottomSheetDialog);
        View panel = buildSheet(activity);
        dialog.setContentView(panel, new ViewGroup.LayoutParams(-1, -2));
        int offset = state != null && sameVersion ? state.getInt("offset") : 0;
        if (offset > 0) {
            View scroll = panel.findViewWithTag("whats-new-scroll");
            scroll.post(() -> scroll.scrollTo(0, offset));
        }
        dialog.getBehavior().setMaxWidth(dp(520));
        dialog.getBehavior().setMaxHeight((int) (getResources().getDisplayMetrics().heightPixels * .92f));
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        View surface = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (surface != null) surface.setBackgroundColor(Color.TRANSPARENT);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setDimAmount(.53f);
            if (!ZeroChillMotion.animationsEnabled(activity)) window.setWindowAnimations(0);
        }
        return dialog;
    }

    private View buildSheet(Activity activity) {
        int accent = AppearanceTheme.accent(activity);
        int secondary = AppearanceTheme.secondaryText(activity);
        LinearLayout panel = column();
        panel.setTag("whats-new-sheet");
        int opacity = 255 - Math.round(AppearanceTheme.glassTransparency(activity) * 22);
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{
                ColorUtils.setAlphaComponent(ColorUtils.blendARGB(AppearanceTheme.surface(activity),
                        accent, .12f), opacity), ColorUtils.setAlphaComponent(0xff10131c, opacity), 0xff080a10});
        float r = dp(28);
        fill.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        fill.setStroke(dp(1), ColorUtils.setAlphaComponent(accent, 60));
        panel.setBackground(fill);
        ViewCompat.setOnApplyWindowInsetsListener(panel, (v, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(safe.left, 0, safe.right, safe.bottom);
            return insets;
        });

        View handle = new View(activity);
        handle.setBackground(BrowseUi.rounded(activity, 0x55ffffff, 8));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(38), dp(4));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        grip.topMargin = dp(9);
        panel.addView(handle, grip);
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(22), dp(9), dp(10), dp(10));
        LinearLayout heading = column();
        TextView title = text("What’s New", 25, Color.WHITE, true);
        ViewCompat.setAccessibilityHeading(title, true);
        heading.addView(title);
        String version = getArguments().getString("version");
        heading.addView(text("ZEROCHILL   /   " + version, 12, accent, true));
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(icon(R.drawable.ic_more_close, "Close What’s New", () -> close(null)));
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));

        NestedScrollView scroll = new NestedScrollView(activity);
        scroll.setTag("whats-new-scroll");
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout content = column();
        content.setPadding(dp(20), 0, dp(20), dp(14));
        scroll.addView(content);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        ViewPager2 pages = new ViewPager2(activity);
        pages.setTag("whats-new-pages");
        pages.setAdapter(new Illustrations());
        content.addView(pages, new LinearLayout.LayoutParams(-1,
                dp(getResources().getConfiguration().screenHeightDp < 600 ? 118 : 172)));

        LinearLayout navigation = new LinearLayout(activity);
        navigation.setGravity(Gravity.CENTER);
        ImageView back = icon(R.drawable.ic_more_chevron, "Previous highlight", () ->
                pages.setCurrentItem(selected - 1, ZeroChillMotion.animationsEnabled(activity)));
        back.setRotation(180);
        navigation.addView(back);
        LinearLayout dots = new LinearLayout(activity);
        dots.setGravity(Gravity.CENTER);
        dots.setTag("whats-new-position");
        for (int i = 0; i < PAGES.length; i++) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(7), dp(7));
            size.setMargins(dp(3), 0, dp(3), 0);
            dots.addView(new View(activity), size);
        }
        navigation.addView(dots, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView next = icon(R.drawable.ic_more_chevron, "Next highlight", () ->
                pages.setCurrentItem(selected + 1, ZeroChillMotion.animationsEnabled(activity)));
        navigation.addView(next);
        content.addView(navigation, new LinearLayout.LayoutParams(-1, -2));
        TextView feature = text("", 21, Color.WHITE, true);
        feature.setGravity(Gravity.CENTER);
        feature.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(feature, new LinearLayout.LayoutParams(-1, -2));
        TextView detail = text("", 15, secondary, false);
        detail.setGravity(Gravity.CENTER);
        detail.setPadding(dp(6), dp(5), dp(6), dp(18));
        content.addView(detail, new LinearLayout.LayoutParams(-1, -2));
        TextView action = button("", true);
        action.setOnClickListener(v -> close(PAGES[selected]));
        content.addView(action, new LinearLayout.LayoutParams(-1, -2));
        ViewPager2.OnPageChangeCallback callback = new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int position) {
                if (selected == position && feature.length() != 0) return;
                selected = position;
                Highlight item = PAGES[position];
                feature.setText(item.title);
                feature.setContentDescription(item.title + ", " + (position + 1) + " of " + PAGES.length);
                detail.setText(item.detail);
                action.setText(item.action);
                back.setEnabled(position > 0);
                next.setEnabled(position < PAGES.length - 1);
                back.setAlpha(back.isEnabled() ? 1f : .25f);
                next.setAlpha(next.isEnabled() ? 1f : .25f);
                for (int i = 0; i < PAGES.length; i++) {
                    View dot = dots.getChildAt(i);
                    dot.setBackground(BrowseUi.rounded(activity, i == position ? accent : 0x80ffffff, 4));
                    dot.getLayoutParams().width = dp(i == position ? 21 : 7);
                    dot.requestLayout();
                }
            }
        };
        pages.setCurrentItem(selected, false);
        callback.onPageSelected(selected);
        pages.registerOnPageChangeCallback(callback);

        LinearLayout notes = column();
        notes.addView(text(summary(activity, version), 15, Color.WHITE, true));
        for (String line : notes(activity, version)) {
            TextView row = text("•  " + line, 14, secondary, false);
            row.setPadding(0, dp(12), 0, 0);
            row.setLineSpacing(dp(2), 1f);
            notes.addView(row);
        }
        TextView more = button("", false);
        Runnable toggle = () -> {
            more.setText(expanded ? "Hide release notes" : "All release notes");
            notes.setVisibility(expanded ? View.VISIBLE : View.GONE);
        };
        toggle.run();
        more.setOnClickListener(v -> {
            expanded = !expanded;
            toggle.run();
            if (expanded) notes.post(() -> scroll.scrollTo(0, more.getTop()));
            else scroll.scrollTo(0, 0);
        });
        content.addView(more, new LinearLayout.LayoutParams(-1, -2));
        content.addView(notes, new LinearLayout.LayoutParams(-1, -2));
        return panel;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(getActivity());
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private ImageView icon(int resource, String label, Runnable click) {
        ImageView icon = new ImageView(getActivity());
        icon.setImageResource(resource);
        icon.setColorFilter(AppearanceTheme.primaryText(getActivity()));
        icon.setContentDescription(label);
        icon.setFocusable(true);
        icon.setPadding(dp(13), dp(13), dp(13), dp(13));
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        icon.setOnClickListener(v -> click.run());
        ZeroChillMotion.installPressFeedback(icon);
        return icon;
    }

    private static final class Illustrations extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemCount() { return PAGES.length; }
        @Override public int getItemViewType(int position) { return position; }
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            View art = new WhatsNewPreview(parent.getContext(), PAGES[type]);
            art.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
            return new RecyclerView.ViewHolder(art) {};
        }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {}
    }

    @Override public void onStart() {
        super.onStart();
        if (closing) dismissAllowingStateLoss();
    }

    @Override public void onSaveInstanceState(Bundle out) {
        out.putBoolean("closing", closing);
        out.putString("action", destination);
        out.putInt("feature", selected);
        out.putBoolean("expanded", expanded);
        if (getDialog() != null && getDialog().getWindow() != null) {
            View scroll = getDialog().getWindow().getDecorView().findViewWithTag("whats-new-scroll");
            if (scroll != null) out.putInt("offset", scroll.getScrollY());
        }
        super.onSaveInstanceState(out);
    }

    @Override public void onCancel(DialogInterface dialog) {
        // Back and a swipe down are explicit dismissals. Rotation and deferral are not.
        acknowledge(null);
        super.onCancel(dialog);
    }

    private void close(Highlight action) {
        if (!acknowledge(action)) return;
        dismissAllowingStateLoss();
    }

    private boolean acknowledge(Highlight action) {
        if (closing || getActivity() == null) return false;
        closing = true;
        destination = action == null ? null : action.name();
        WhatsNewPolicy.acknowledge(getActivity(), getArguments().getLong("code"));
        return true;
    }

    @Override public void onDismiss(DialogInterface dialog) {
        super.onDismiss(dialog);
        Activity activity = getActivity();
        if (!closing || activity == null || activity.isChangingConfigurations()
                || activity.isFinishing() || activity.isDestroyed()) return;
        if (getArguments().getBoolean("automatic")
                && !WhatsNewPolicy.allowsAutomaticDisplay(activity.getIntent())) return;
        if (activity instanceof NativeMainActivity) {
            ((NativeMainActivity) activity).onWhatsNewAcknowledged();
        }
        if (Highlight.TOUR.name().equals(destination)) {
            activity.startActivity(new Intent(activity, StartupWizardActivity.class)
                    .putExtra(StartupWizardPolicy.EXTRA_PREVIEW, true));
        } else if (Highlight.DOCK.name().equals(destination)) {
            activity.startActivity(new Intent(activity, AppearanceActivity.class));
        } else if (Highlight.LIBRARY.name().equals(destination)) {
            activity.startActivity(new Intent(activity, FavoritesActivity.class)
                    .putExtra(FavoritesActivity.EXTRA_START_TAB, FavoritesActivity.START_CONTINUE));
        }
    }

    static String summary(Activity activity, String version) {
        return hasGuidedExperience(version)
                ? "A quieter startup and easier-to-find guides." : activity.getString(R.string.whats_new_summary);
    }

    private static boolean hasGuidedExperience(String version) {
        return version != null && version.contains("-guided-experience.");
    }

    static List<String> notes(Activity activity, String version) {
        if (hasGuidedExperience(version)) {
            return java.util.Arrays.asList(
                    "Startup spaces out automatic tips and notices.",
                    "Settings → Help & support has the startup tour and gestures. Smart Cache has its own guide.");
        }
        // This source revision bundles verified changes in this binary. Its display version
        // comes from packaging, which also supports local/custom Beta version labels.
        try (InputStream input = activity.getResources().openRawResource(R.raw.whats_new_7_0);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            List<String> highlights = ReleaseNotesSummary.highlights(
                    new String(output.toByteArray(), StandardCharsets.UTF_8));
            if (!highlights.isEmpty()) return highlights;
        } catch (java.io.IOException ignored) { }
        return java.util.Collections.singletonList("Your installed version is ready. You can personalize ZEROCHILL in Appearance settings.");
    }

    private TextView button(String label, boolean primary) {
        TextView view = text(label, 14, primary ? AppearanceTheme.onAccent(getActivity())
                : AppearanceTheme.accent(getActivity()), true);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(50));
        view.setPadding(dp(12), dp(8), dp(12), dp(8));
        view.setClickable(true);
        view.setFocusable(true);
        if (primary) {
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(AppearanceTheme.accent(getActivity()));
            fill.setCornerRadius(dp(16));
            view.setBackground(fill);
        }
        ZeroChillMotion.installPressFeedback(view);
        return view;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(getActivity());
        view.setText(value);
        view.setIncludeFontPadding(false);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
