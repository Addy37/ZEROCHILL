package com.webapp.crazyshit;

/** One immutable snapshot. Only the current snapshot may dispatch an action. */
final class DockItem {
    final String title, action, second, thumbnailUrl;
    final int percent;
    final boolean playing;
    final Runnable click, secondary, expand;

    DockItem(String title, int percent, String action, Runnable click, String second,
             Runnable secondary, String thumbnailUrl, Runnable expand) {
        this(title, percent, action, click, second, secondary, thumbnailUrl, expand, false);
    }

    DockItem(String title, int percent, String action, Runnable click, String second,
             Runnable secondary, String thumbnailUrl, Runnable expand, boolean playing) {
        this.playing = playing;
        this.title = title;
        this.percent = percent;
        this.action = action;
        this.click = click;
        this.second = second;
        this.secondary = secondary;
        this.thumbnailUrl = thumbnailUrl;
        this.expand = expand;
    }
}
