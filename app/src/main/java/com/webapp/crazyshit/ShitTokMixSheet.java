package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Button;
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
        LinearLayout content = sheetContent(sheet.getContext(), context,
                "Your Mix", "Customize Chaos");

        int accent = AppearanceTheme.accent(context);
        ColorStateList tint = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[0]},
                new int[]{accent, 0xFF747982});
        ChaosMix[] sources = ChaosMix.values();
        SwitchCompat[] switches = new SwitchCompat[sources.length];
        Button reset = footer(sheet.getContext(), accent, "Reset to default");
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
            reset.setEnabled(mask != ChaosMix.DEFAULT);
        };
        for (int i = 0; i < sources.length; i++) {
            ChaosMix source = sources[i];
            SwitchCompat toggle = new SwitchCompat(sheet.getContext());
            switches[i] = toggle;
            toggle.setTextColor(Color.WHITE);
            toggle.setTextSize(16);
            AppearanceFont.body(toggle);
            toggle.setMinimumHeight(dp(context, 48));
            toggle.setThumbTintList(tint);
            toggle.setOnClickListener(v -> {
                int mask = ChaosMix.get(context);
                ChaosMix.set(context, toggle.isChecked() ? mask | source.bit : mask & ~source.bit);
                update.run();
            });
            content.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
        }
        reset.setOnClickListener(v -> {
            ChaosMix.set(context, ChaosMix.DEFAULT);
            update.run();
        });
        content.addView(reset, new LinearLayout.LayoutParams(-1, -2));
        update.run();

        setContent(sheet, content);
        return sheet;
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
            RadioButton row = new RadioButton(viewContext);
            ids[i] = View.generateViewId();
            row.setId(ids[i]);
            row.setTag("shittok_onlyfap_option_" + option.value);
            row.setText(option.label);
            row.setTextColor(Color.WHITE);
            row.setTextSize(16);
            AppearanceFont.body(row);
            row.setMinimumHeight(dp(context, 48));
            // Put the indicator on the trailing edge, matching Chaos's switches.
            row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            row.setTextDirection(View.TEXT_DIRECTION_LTR);
            row.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            row.setButtonTintList(tint);
            choices.addView(row, new RadioGroup.LayoutParams(-1, -2));
            if (option == selected) choices.check(ids[i]);
        }
        content.addView(choices, new LinearLayout.LayoutParams(-1, -2));
        Button done = footer(viewContext, accent, "Done");
        done.setTag("shittok_onlyfap_done");
        done.setOnClickListener(v -> {
            int checked = choices.getCheckedRadioButtonId();
            for (int i = 0; i < ids.length; i++) {
                if (ids[i] == checked) {
                    onDone.accept(options[i]);
                    break;
                }
            }
            close.run();
        });
        content.addView(done, new LinearLayout.LayoutParams(-1, -2));
        return content;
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
