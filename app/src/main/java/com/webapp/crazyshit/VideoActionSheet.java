package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Contextual actions displayed in the shared content sheet. */
final class VideoActionSheet {
    private VideoActionSheet() {
    }

    static Action action(int iconRes, String title, String subtitle, Runnable run) {
        return new Action(iconRes, title, subtitle, run);
    }

    static Section section(String label, Action... actions) {
        return new Section(label, new ArrayList<>(Arrays.asList(actions)));
    }

    static final class Action {
        final int iconRes;
        final String title;
        final String subtitle;
        final Runnable run;

        Action(int iconRes, String title, String subtitle, Runnable run) {
            this.iconRes = iconRes;
            this.title = title;
            this.subtitle = subtitle;
            this.run = run;
        }
    }

    static final class Section {
        final String label;
        final List<Action> actions;

        Section(String label, List<Action> actions) {
            this.label = label;
            this.actions = actions;
        }
    }
}
