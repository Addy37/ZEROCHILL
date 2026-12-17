package com.webapp.crazyshit;

import android.app.Activity;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.List;
import java.util.Locale;

/** Compact range picker for source lists that do not expose season metadata. */
final class ShowsEpisodeRangeSheet {
    interface Listener {
        void onSelected(int index);
    }

    private ShowsEpisodeRangeSheet() {
    }

    static void show(
            Activity activity,
            List<NativeContentItem> episodes,
            int selectedStart,
            Listener listener
    ) {
        if (activity == null || activity.isFinishing() || episodes == null || episodes.isEmpty()) return;

        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        dialog.setDismissWithAnimation(ZeroChillMotion.animationsEnabled(activity));

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = dp(activity, 18);
        root.setPadding(side, side, side, dp(activity, 12));
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(side + bars.left, side, side + bars.right, dp(activity, 12) + bars.bottom);
            return insets;
        });
        root.setBackground(ZeroChillUi.rounded(
                activity,
                Color.rgb(8, 10, 12),
                ZeroChillUi.color(activity, R.color.zc_edge),
                R.dimen.zc_radius_large
        ));

        TextView title = text(activity, "Jump to episodes", 21f, Color.WHITE);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        ViewCompat.setAccessibilityHeading(title, true);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView count = text(
                activity,
                episodes.size() + " loaded  ·  Current range " + ShowsEpisodeRanges.label(selectedStart, episodes.size()),
                13f,
                ZeroChillUi.color(activity, R.color.zc_text_secondary)
        );
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-1, -2);
        countParams.topMargin = dp(activity, 3);
        root.addView(count, countParams);

        EditText search = new EditText(activity);
        search.setSingleLine(true);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE);
        search.setMinHeight(dp(activity, 48));
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setTextSize(15f);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(ZeroChillUi.color(activity, R.color.zc_text_muted));
        search.setHint("Search episode titles");
        search.setPadding(dp(activity, 14), 0, dp(activity, 14), 0);
        search.setBackground(ZeroChillUi.rounded(
                activity,
                ZeroChillUi.color(activity, R.color.zc_surface_glass_strong),
                ZeroChillUi.color(activity, R.color.zc_edge),
                R.dimen.zc_radius_medium
        ));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, -2);
        searchParams.topMargin = dp(activity, 14);
        root.addView(search, searchParams);

        RecyclerView list = new RecyclerView(activity);
        LinearLayoutManager layout = new LinearLayoutManager(activity);
        list.setLayoutManager(layout);
        list.setItemAnimator(null);
        list.setVerticalScrollBarEnabled(true);
        list.setClipToPadding(false);
        list.setPadding(0, dp(activity, 8), 0, dp(activity, 8));
        // A bounded viewport shrinks with the IME. Only visible rows are inflated.
        root.addView(list, new LinearLayout.LayoutParams(-1, dp(activity, 430), 1f));
        int current = ShowsEpisodeRanges.startForIndex(selectedStart, episodes.size());
        class Rows extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
            final java.util.ArrayList<Integer> matches = new java.util.ArrayList<>();
            boolean filtering;

            void filter(String query) {
                filtering = !query.isEmpty();
                matches.clear();
                if (filtering) {
                    String needle = query.toLowerCase(Locale.ROOT);
                    for (int i = 0; i < episodes.size(); i++) {
                        NativeContentItem item = episodes.get(i);
                        if (item != null && (item.title.toLowerCase(Locale.ROOT).contains(needle)
                                || BunkrAlbumTitles.display(item).toLowerCase(Locale.ROOT).contains(needle))) {
                            matches.add(i);
                        }
                    }
                }
                notifyDataSetChanged();
                layout.scrollToPositionWithOffset(filtering ? 0
                        : Math.max(0, current / ShowsEpisodeRanges.RANGE_SIZE - 1), 0);
            }

            @Override public int getItemCount() {
                return filtering ? Math.max(1, matches.size())
                        : 1 + (episodes.size() - 1) / ShowsEpisodeRanges.RANGE_SIZE;
            }

            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                TextView row = text(activity, "", 15f, Color.WHITE);
                row.setMinHeight(dp(activity, 50));
                row.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10));
                RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-1, -2);
                params.bottomMargin = dp(activity, 4);
                row.setLayoutParams(params);
                ZeroChillMotion.installPressFeedback(row);
                return new RecyclerView.ViewHolder(row) {};
            }

            @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                TextView row = (TextView) holder.itemView;
                boolean empty = filtering && matches.isEmpty();
                int index = filtering ? (empty ? -1 : matches.get(position))
                        : position * ShowsEpisodeRanges.RANGE_SIZE;
                boolean selected = !filtering && index == current;
                int accent = AppearanceTheme.accent(activity);
                row.setText(empty ? "No matching episode titles" : filtering
                        ? "#" + (index + 1) + "  " + BunkrAlbumTitles.display(episodes.get(index))
                        : "Episodes " + ShowsEpisodeRanges.label(index, episodes.size()));
                row.setGravity(empty ? Gravity.CENTER : Gravity.CENTER_VERTICAL | Gravity.START);
                row.setTextColor(selected ? accent : empty ? AppearanceTheme.secondaryText(activity)
                        : AppearanceTheme.primaryText(activity));
                row.setSelected(selected);
                row.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                row.setBackground(selected ? ZeroChillUi.rounded(activity,
                        ColorUtils.setAlphaComponent(accent, 36), accent, R.dimen.zc_radius_medium)
                        : empty ? null : ZeroChillUi.rounded(activity,
                                ZeroChillUi.color(activity, R.color.zc_surface_glass_strong),
                                Color.TRANSPARENT, R.dimen.zc_radius_medium));
                row.setOnClickListener(empty ? null : v -> {
                    if (!dialog.isShowing() || !v.isEnabled()) return;
                    v.setEnabled(false);
                    if (listener != null) listener.onSelected(index);
                    dialog.dismiss();
                });
                row.setEnabled(!empty);
                row.setClickable(!empty);
                row.setFocusable(!empty);
            }
        }
        Rows rows = new Rows();
        list.setAdapter(rows);
        rows.filter("");
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                rows.filter(s.toString().trim());
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        dialog.setContentView(root);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.show();
    }

    private static TextView text(Activity activity, String value, float size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
