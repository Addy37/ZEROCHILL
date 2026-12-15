package com.webapp.crazyshit;

import android.app.Activity;
import android.os.Bundle;
import android.os.Trace;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Offline host for the real Shows episode picker in the toolkit APK. */
public final class ShowsToolkitActivity extends Activity {
    private final List<NativeContentItem> episodes = new ArrayList<>();
    private int selected;
    private TextView selection;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getIntent().getBooleanExtra("journey", false)) {
            new ShowsJourney(this);
            return;
        }
        for (int number = 1; number <= 124; number++) {
            episodes.add(new NativeContentItem(
                    NativeContentItem.KIND_MEDIA, "Sample episode " + number, "", "", "", "", ""));
        }

        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(padding, 2 * padding, padding, padding);

        TextView heading = new TextView(this);
        heading.setText("Shows episode picker");
        heading.setTextSize(24);
        content.addView(heading);

        selection = new TextView(this);
        content.addView(selection);
        updateSelection(0);

        Button open = new Button(this);
        open.setText("Browse episodes");
        open.setOnClickListener(view -> openPicker());
        content.addView(open);
        setContentView(content);
    }

    void openPicker() {
        Trace.beginSection("ShowsToolkit.openEpisodePicker");
        try {
            ShowsEpisodeRangeSheet.show(this, episodes, selected, this::updateSelection);
        } finally {
            Trace.endSection();
        }
    }

    private void updateSelection(int index) {
        selected = index;
        selection.setText("Selected: Episodes " + ShowsEpisodeRanges.label(index, episodes.size()));
    }
}
