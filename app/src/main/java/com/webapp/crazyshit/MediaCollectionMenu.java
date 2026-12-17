package com.webapp.crazyshit;

import android.app.Activity;
import android.view.View;
import java.util.function.Consumer;

/** One set of collection actions from either the stack or its open gallery. */
final class MediaCollectionMenu {
    private MediaCollectionMenu() { }

    static void show(Activity activity, View anchor, String id, String name, boolean canChoose,
            Runnable choose, Consumer<String> renamed, Runnable deleted) {
        ZeroChillMenu menu = new ZeroChillMenu(activity, anchor);
        boolean pinned = MediaCollectionStore.pinned(activity, id);
        menu.getMenu().add(pinned ? "Unpin collection" : "Pin collection").setOnMenuItemClickListener(item -> {
            MediaCollectionStore.setPinned(activity, id, !pinned);
            ZeroChillToast.makeText(activity, pinned ? "Collection unpinned" : "Pinned to My Collections",
                    ZeroChillToast.LENGTH_SHORT).show();
            return true;
        });
        if (canChoose) menu.getMenu().add("Choose cover").setOnMenuItemClickListener(item -> {
            choose.run();
            return true;
        });
        if (MediaCollectionStore.hasCover(activity, id)) {
            menu.getMenu().add("Use automatic cover").setOnMenuItemClickListener(item -> {
                MediaCollectionStore.setCover(activity, id, null);
                ZeroChillToast.makeText(activity, "Automatic cover restored", ZeroChillToast.LENGTH_SHORT).show();
                return true;
            });
        }
        menu.getMenu().add("Rename collection").setOnMenuItemClickListener(item -> {
            MediaCollectionPicker.name(activity, "Rename collection", name, value -> {
                MediaCollectionStore.rename(activity, id, value);
                renamed.accept(value);
            });
            return true;
        });
        menu.getMenu().add("Delete collection").setOnMenuItemClickListener(item -> {
            new ZeroChillDialog.Builder(activity).destructive().setTitle("Delete collection?")
                    .setMessage("Your saved favorites will remain.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                        try { MediaCollectionStore.delete(activity, id); deleted.run(); }
                        catch (Exception error) { MediaCollectionPicker.failure(activity); }
                    }).show();
            return true;
        });
        menu.show();
    }
}
