package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.widget.SwitchCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.function.Consumer;

final class ShitTokMixSheet {
    private ShitTokMixSheet() {}

    static void show(Context context) {
        mixSheet(context).show();
    }

    static BottomSheetDialog mixSheet(Context context) {
        BottomSheetDialog sheet = new BottomSheetDialog(context);
        setContent(sheet, mixContent(sheet.getContext(), context, sheet::dismiss));
        return sheet;
    }

    static LinearLayout mixContent(Context viewContext, Context context, Runnable close) {
        LinearLayout content = sheetContent(viewContext, context,
                "Your Mix", "Choose sources for Chaos. Keep at least one on.");

        int accent = AppearanceTheme.accent(context);
        ColorStateList tint = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[0]},
                new int[]{accent, 0xFF747982});
        ChaosMix[] sources = ChaosMix.values();
        SwitchCompat[] switches = new SwitchCompat[sources.length];
        Runnable update = () -> {
            int mask = ChaosMix.get(context);
            for (int i = 0; i < sources.length; i++) {
                ChaosMix source = sources[i];
                SwitchCompat toggle = switches[i];
                boolean available = source.available();
                toggle.setText(available ? source.label : source.label + " (unavailable)");
                toggle.setChecked(source.selected(mask));
                toggle.setEnabled(mask != source.bit);
                androidx.core.view.ViewCompat.setStateDescription(toggle, mask == source.bit ? "On, keep at least one source" : null);
            }
        };
        for (int i = 0; i < sources.length; i++) {
            ChaosMix source = sources[i];
            SwitchCompat toggle = toggle(viewContext, tint);
            switches[i] = toggle;
            toggle.setOnClickListener(v -> {
                int mask = ChaosMix.get(context);
                ChaosMix.set(context, toggle.isChecked() ? mask | source.bit : mask & ~source.bit);
                update.run();
            });
            content.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
        }
        update.run();

        ShitTokMixPreferences saved = ShitTokMixPreferences.load(context);
        heading(content, "Recommendations");
        note(content, "OnlyFap and Chaos can prioritize new clips by available counts. Following keeps its own order.");
        RadioGroup choices = new RadioGroup(viewContext);
        choices.setOrientation(RadioGroup.VERTICAL);
        ShitTokMixPreferences.Order[] options = ShitTokMixPreferences.Order.values();
        int[] ids = new int[options.length];
        for (int i = 0; i < options.length; i++) {
            ShitTokMixPreferences.Order option = options[i];
            RadioButton row = option(viewContext, tint, option.label);
            row.setTag("shittok_order_" + option.name());
            ids[i] = row.getId();
            choices.addView(row, new RadioGroup.LayoutParams(-1, -2));
            if (option == saved.order) choices.check(ids[i]);
        }
        content.addView(choices, new LinearLayout.LayoutParams(-1, -2));
        TextView interestsLabel = heading(content, "Interests");
        note(content, "Boost up to 8 words or phrases in titles and creator names. Saved on this device.");
        EditText interests = new EditText(viewContext);
        interests.setTag("shittok_interests");
        interests.setId(View.generateViewId());
        interestsLabel.setLabelFor(interests.getId());
        interests.setSingleLine(true);
        interests.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        interests.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_DONE);
        interests.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        interests.setSaveEnabled(false);
        interests.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ShitTokMixPreferences.MAX_LENGTH)});
        interests.setHint("Separate interests with commas");
        interests.setText(saved.interests);
        interests.setTextColor(Color.WHITE);
        interests.setHintTextColor(0xFFBFC3CA);
        interests.setBackgroundTintList(tint);
        interests.setMinimumHeight(dp(context, 48));
        interests.setTextSize(16);
        AppearanceFont.body(interests);
        content.addView(interests, new LinearLayout.LayoutParams(-1, -2));
        feedbackNote(content);
        Button apply = footer(viewContext, accent, "Apply recommendations");
        apply.setTag("shittok_mix_apply");
        apply.setOnClickListener(v -> {
            for (int i = 0; i < options.length; i++) {
                if (choices.getCheckedRadioButtonId() == ids[i]) {
                    new ShitTokMixPreferences(options[i], interests.getText().toString()).save(context);
                    break;
                }
            }
            close.run();
        });
        content.addView(apply, new LinearLayout.LayoutParams(-1, -2));
        Button reset = footer(viewContext, accent, "Reset to default");
        reset.setTag("shittok_mix_reset");
        reset.setOnClickListener(v -> {
            ChaosMix.set(context, ChaosMix.DEFAULT);
            ShitTokMixPreferences.DEFAULT.save(context);
            choices.check(ids[ShitTokMixPreferences.Order.RECOMMENDED.ordinal()]);
            interests.setText("");
            update.run();
        });
        content.addView(reset, new LinearLayout.LayoutParams(-1, -2));
        return content;
    }

    /** Both header chevrons use the same sheet, without changing the underlying feed IDs. */
    static BottomSheetDialog categorySheet(Context context, ShitTokCategoryStrip.Tab[] options,
            ShitTokCategoryStrip.Tab selected, Consumer<ShitTokCategoryStrip.Tab> onDone) {
        BottomSheetDialog sheet = new BottomSheetDialog(context);
        setContent(sheet, categoryContent(sheet.getContext(), context, options,
                selected, onDone, sheet::dismiss));
        return sheet;
    }

    static LinearLayout categoryContent(Context viewContext, Context context,
            ShitTokCategoryStrip.Tab[] options, ShitTokCategoryStrip.Tab selected,
            Consumer<ShitTokCategoryStrip.Tab> onDone, Runnable close) {
        LinearLayout content = sheetContent(viewContext, context, "OnlyFap", "Choose your category");
        RadioGroup choices = new RadioGroup(viewContext);
        choices.setOrientation(RadioGroup.VERTICAL);
        choices.setTag("shittok_onlyfap_choices");
        int accent = AppearanceTheme.accent(context);
        ColorStateList tint = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[0]},
                new int[]{accent, 0xFF747982});
        int[] ids = new int[options.length];
        for (int i = 0; i < options.length; i++) {
            ShitTokCategoryStrip.Tab option = options[i];
            RadioButton row = option(viewContext, tint, option.label);
            ids[i] = row.getId();
            row.setTag("shittok_onlyfap_option_" + option.value);
            choices.addView(row, new RadioGroup.LayoutParams(-1, -2));
            if (option == selected) choices.check(ids[i]);
        }
        content.addView(choices, new LinearLayout.LayoutParams(-1, -2));
        SwitchCompat creators = toggle(viewContext, tint);
        creators.setTag("shittok_creators_only");
        creators.setText(R.string.shittok_creators_only);
        creators.setChecked(ShitTokContentPreference.creatorsOnly(context, selected.preference));
        content.addView(creators, new LinearLayout.LayoutParams(-1, -2));
        note(content, "Show only clips linked to creator galleries across all OnlyFap categories. Set interests in Chaos → Your Mix.");
        feedbackNote(content);
        Button done = footer(viewContext, accent, "Done");
        done.setTag("shittok_onlyfap_done");
        done.setOnClickListener(v -> {
            int checked = choices.getCheckedRadioButtonId();
            for (int i = 0; i < ids.length; i++) {
                if (ids[i] == checked) {
                    ShitTokContentPreference.setCreatorsOnly(context, creators.isChecked());
                    onDone.accept(options[i]);
                    break;
                }
            }
            close.run();
        });
        content.addView(done, new LinearLayout.LayoutParams(-1, -2));
        return content;
    }

    private static SwitchCompat toggle(Context context, ColorStateList tint) {
        SwitchCompat toggle = new SwitchCompat(context);
        toggle.setTextColor(Color.WHITE);
        toggle.setTextSize(16);
        AppearanceFont.body(toggle);
        toggle.setMinimumHeight(dp(context, 48));
        toggle.setThumbTintList(tint);
        return toggle;
    }

    private static RadioButton option(Context context, ColorStateList tint, String label) {
        RadioButton row = new RadioButton(context);
        row.setId(View.generateViewId());
        row.setText(label);
        row.setTextColor(Color.WHITE);
        row.setTextSize(16);
        AppearanceFont.body(row);
        row.setMinimumHeight(dp(context, 48));
        // Place the indicator at the trailing edge, matching the source switches.
        boolean rtl = context.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        row.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL);
        row.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.setButtonTintList(tint);
        return row;
    }

    private static TextView heading(LinearLayout content, String text) {
        Context context = content.getContext();
        TextView title = new TextView(context);
        title.setText(text);
        title.setTextSize(17);
        title.setTextColor(Color.WHITE);
        title.setPadding(0, dp(context, 12), 0, dp(context, 4));
        AppearanceFont.heading(title);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        content.addView(title, new LinearLayout.LayoutParams(-1, -2));
        return title;
    }

    private static void feedbackNote(LinearLayout content) {
        note(content, "Open Share on a clip for Not Interested or Block Creator. Unblock creators in Settings → ShitTok.");
    }

    private static void note(LinearLayout content, String text) {
        TextView note = new TextView(content.getContext());
        note.setText(text);
        note.setTextSize(14);
        note.setTextColor(0xFFBFC3CA);
        note.setPadding(0, 0, 0, dp(content.getContext(), 8));
        AppearanceFont.body(note);
        content.addView(note, new LinearLayout.LayoutParams(-1, -2));
    }

    private static LinearLayout sheetContent(Context viewContext, Context context,
            String heading, String description) {
        LinearLayout content = new LinearLayout(viewContext);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(AppearanceTheme.surface(context));
        content.setPadding(dp(context, 20), dp(context, 12), dp(context, 20), dp(context, 12));

        View handle = new View(viewContext);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xFF62666E);
        shape.setCornerRadius(dp(context, 2));
        handle.setBackground(shape);
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(context, 32), dp(context, 4));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        grip.bottomMargin = dp(context, 12);
        content.addView(handle, grip);

        TextView title = new TextView(viewContext);
        title.setText(heading);
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        AppearanceFont.heading(title);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        content.addView(title);

        TextView subtitle = new TextView(viewContext);
        subtitle.setText(description);
        subtitle.setTextColor(0xFFBFC3CA);
        subtitle.setTextSize(14);
        AppearanceFont.body(subtitle);
        LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(-1, -2);
        descriptionParams.bottomMargin = dp(context, 8);
        content.addView(subtitle, descriptionParams);
        return content;
    }

    private static Button footer(Context context, int accent, String label) {
        Button button = new Button(context, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setAllCaps(false);
        button.setMinimumHeight(dp(context, 48));
        AppearanceFont.body(button);
        button.setTextColor(ColorStateList.valueOf(accent));
        return button;
    }

    private static void setContent(BottomSheetDialog sheet, LinearLayout content) {
        ScrollView scroll = new ScrollView(sheet.getContext());
        scroll.addView(content);
        sheet.setContentView(scroll);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
