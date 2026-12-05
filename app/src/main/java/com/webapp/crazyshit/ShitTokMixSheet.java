package com.webapp.crazyshit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.widget.SwitchCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;

final class ShitTokMixSheet {
    private ShitTokMixSheet() {}

    static void show(Context context) {
        BottomSheetDialog sheet = new BottomSheetDialog(context);
        LinearLayout content = new LinearLayout(sheet.getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(AppearanceTheme.surface(context));
        content.setPadding(dp(context, 20), dp(context, 16), dp(context, 20), dp(context, 12));
        TextView title = new TextView(sheet.getContext());
        title.setText("Your Mix");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        content.addView(title);

        int accent = AppearanceTheme.accent(context);
        ColorStateList tint = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[0]},
                new int[]{accent, 0xFF747982});
        ChaosMix[] sources = ChaosMix.values();
        SwitchCompat[] switches = new SwitchCompat[sources.length];
        Button reset = new Button(sheet.getContext(), null, android.R.attr.borderlessButtonStyle);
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
            toggle.setMinimumHeight(dp(context, 48));
            toggle.setThumbTintList(tint);
            toggle.setOnClickListener(v -> {
                int mask = ChaosMix.get(context);
                ChaosMix.set(context, toggle.isChecked() ? mask | source.bit : mask & ~source.bit);
                update.run();
            });
            content.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
        }
        reset.setText("Reset to default");
        reset.setAllCaps(false);
        reset.setTextColor(ColorStateList.valueOf(accent));
        reset.setOnClickListener(v -> {
            ChaosMix.set(context, ChaosMix.DEFAULT);
            update.run();
        });
        content.addView(reset, new LinearLayout.LayoutParams(-1, -2));
        update.run();

        ScrollView scroll = new ScrollView(sheet.getContext());
        scroll.addView(content);
        sheet.setContentView(scroll);
        sheet.show();
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
