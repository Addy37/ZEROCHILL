package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** The creator picker keeps the ordered selection independent of the visible search results. */
final class ProfileFeaturedPicker {
    static final int LIMIT = 6;
    final ProfileEditorPage page;
    private final LinkedHashMap<String, ZeroChillSocialRepository.SharedCreator> choices = new LinkedHashMap<>();
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private final ZeroChillEditText search;
    private final TextView count, empty;
    private final RecyclerView grid;
    private final Cards cards = new Cards();
    private final int accent;

    ProfileFeaturedPicker(Context context, List<ZeroChillSocialRepository.SharedCreator> featured,
                          List<NativeContentItem> favorites, int accent, Runnable back, Bundle draft) {
        this.accent = accent;
        for (ZeroChillSocialRepository.SharedCreator creator : featured) {
            choices.put(creator.key, creator);
            selected.add(creator.key);
        }
        ArrayList<NativeContentItem> sorted = new ArrayList<>(favorites);
        sorted.sort(Comparator.comparing(item -> item.title, String.CASE_INSENSITIVE_ORDER));
        for (NativeContentItem favorite : sorted) {
            String key = CreatorFavoriteStore.key(favorite);
            if (key.isEmpty()) continue;
            try {
                JSONObject value = new JSONObject().put("creator_key", key).put("creator_name", favorite.title);
                ZeroChillSocialRepository.SharedCreator existing = choices.get(key);
                if (existing == null || existing.metadata == null || existing.metadata.imageUrl.isEmpty()) {
                    choices.put(key, new ZeroChillSocialRepository.SharedCreator(value, favorite));
                }
            } catch (org.json.JSONException ignored) { }
        }
        if (draft != null && draft.getStringArrayList("selected") != null) {
            selected.clear();
            for (String key : draft.getStringArrayList("selected")) {
                if (choices.containsKey(key) && selected.size() < LIMIT) selected.add(key);
            }
        }

        page = new ProfileEditorPage(context, "Featured creators", back, false);
        count = page.label("", 13, true);
        count.setTextColor(ProfilePresentation.highlight(accent));
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ProfilePresentation.add(page.body, count, 0);
        search = new ZeroChillEditText(context);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE);
        search.setHint("Search favorite creators");
        search.setTextColor(AppearanceTheme.primaryText(context));
        search.setHintTextColor(AppearanceTheme.secondaryText(context));
        search.setBackground(ProfilePresentation.panel(context, AppearanceTheme.outline(context)));
        search.setMinimumHeight(dp(48));
        search.setPadding(dp(13), dp(7), dp(13), dp(7));
        ProfilePresentation.add(page.body, search, 8);
        empty = page.secondary("");
        ProfilePresentation.add(page.body, empty, 12);
        grid = new RecyclerView(context);
        int available = context.getResources().getConfiguration().screenWidthDp;
        grid.setLayoutManager(new GridLayoutManager(context, available >= 600 ? 4 : available >= 360 ? 3 : 2));
        grid.setAdapter(cards);
        grid.setItemAnimator(null);
        grid.setClipToPadding(false);
        LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        gridParams.topMargin = dp(8);
        page.body.addView(grid, gridParams);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filter(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        if (draft != null) search.setText(draft.getString("query", ""));
        filter();
        updateCount();
    }

    List<ZeroChillSocialRepository.SharedCreator> selection() {
        List<ZeroChillSocialRepository.SharedCreator> result = new ArrayList<>();
        for (String key : selected) result.add(choices.get(key));
        return result;
    }

    Bundle draft() {
        Bundle draft = new Bundle();
        draft.putStringArrayList("selected", new ArrayList<>(selected));
        draft.putString("query", search.getText().toString());
        return draft;
    }

    private void filter() {
        String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        cards.rows.clear();
        for (ZeroChillSocialRepository.SharedCreator creator : choices.values()) {
            if (name(creator).toLowerCase(Locale.ROOT).contains(query)) cards.rows.add(creator);
        }
        cards.notifyDataSetChanged();
        grid.scrollToPosition(0);
        empty.setText(choices.isEmpty() ? "Favorite creators in Library to feature them here." : "No creators match your search.");
        empty.setVisibility(cards.rows.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void updateCount() {
        count.setText(selected.size() + "/" + LIMIT + " selected"
                + (selected.size() >= LIMIT ? " · Remove one to add another" : ""));
    }

    private static String name(ZeroChillSocialRepository.SharedCreator creator) {
        return creator.name.isEmpty() ? creator.key : creator.name;
    }

    private int dp(int value) { return page.dp(value); }

    private final class Cards extends RecyclerView.Adapter<Card> {
        final List<ZeroChillSocialRepository.SharedCreator> rows = new ArrayList<>();

        @Override public Card onCreateViewHolder(ViewGroup parent, int type) {
            return new Card(parent.getContext());
        }

        @Override public void onBindViewHolder(Card holder, int position) {
            ZeroChillSocialRepository.SharedCreator item = rows.get(position);
            holder.bind(item);
            holder.itemView.setOnClickListener(v -> {
                if (!selected.remove(item.key) && selected.size() < LIMIT) selected.add(item.key);
                holder.selection(item);
                updateCount();
            });
        }

        @Override public void onViewRecycled(Card holder) {
            CreatorCoverArtwork.cancel(holder.image);
            Glide.with(holder.image).clear(holder.image);
        }
        @Override public int getItemCount() { return rows.size(); }
    }

    private final class Card extends RecyclerView.ViewHolder {
        final LinearLayout tile;
        final ImageView image;
        final TextView title, badge;

        Card(Context context) {
            super(new LinearLayout(context));
            tile = (LinearLayout) itemView;
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(dp(4), dp(4), dp(4), dp(5));
            tile.setFocusable(true);
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-1, -2);
            params.setMargins(dp(3), dp(3), dp(3), dp(3));
            tile.setLayoutParams(params);
            ZeroChillMotion.installPressFeedback(tile);
            FrameLayout art = new FrameLayout(context) {
                @Override protected void onMeasure(int width, int height) {
                    int portrait = Math.round(View.MeasureSpec.getSize(width) * 1.18f);
                    super.onMeasure(width, View.MeasureSpec.makeMeasureSpec(portrait, View.MeasureSpec.EXACTLY));
                }
            };
            art.setBackground(ProfilePresentation.panel(context, Color.TRANSPARENT));
            art.setClipToOutline(true);
            tile.addView(art, new LinearLayout.LayoutParams(-1, -2));
            image = new ImageView(context);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            art.addView(image, new FrameLayout.LayoutParams(-1, -1));
            badge = page.label("", 18, true);
            badge.setGravity(Gravity.CENTER);
            badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(dp(29), dp(29), Gravity.TOP | Gravity.END);
            badgeParams.setMargins(dp(5), dp(5), dp(5), 0);
            art.addView(badge, badgeParams);
            title = page.label("", 12, true);
            title.setMinLines(2);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            ProfilePresentation.add(tile, title, 4);
        }

        void bind(ZeroChillSocialRepository.SharedCreator item) {
            title.setText(name(item));
            image.clearColorFilter();
            Glide.with(image).clear(image);
            ProfilePresentation.creatorArtwork(image, item, false);
            selection(item);
        }

        void selection(ZeroChillSocialRepository.SharedCreator item) {
            boolean checked = selected.contains(item.key);
            tile.setSelected(checked);
            tile.setBackground(ProfilePresentation.panel(tile.getContext(),
                    checked ? accent : AppearanceTheme.outline(tile.getContext())));
            tile.setContentDescription(name(item) + (checked ? ", selected" : ", unselected"));
            badge.setText(checked ? "✓" : "+");
            badge.setTextColor(checked ? ProfilePresentation.highlight(accent) : Color.WHITE);
            badge.setBackground(ProfilePresentation.panel(tile.getContext(), checked ? accent : 0xff59636c));
        }
    }
}
