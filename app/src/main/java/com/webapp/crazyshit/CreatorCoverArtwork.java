package com.webapp.crazyshit;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.view.View;
import android.widget.ImageView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import java.io.File;
import java.util.*;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Shared creator artwork binding. Never writes favorites, sharing settings or gallery progress. */
final class CreatorCoverArtwork {
    private CreatorCoverArtwork() {}

    static CreatorCatalog.FavoriteGroup singleGroup(NativeContentItem item) {
        return new CreatorCatalog.FavoriteGroup(item, new LinkedHashMap<>(),
                Collections.singleton(CreatorFavoriteStore.key(item)), false);
    }

    static CreatorCatalog.FavoriteGroup sharedGroup(ZeroChillSocialRepository.SharedCreator creator) {
        if (creator == null) return null;
        NativeContentItem item = creator.metadata;
        if (item == null) {
            String name = creator.name.isEmpty() ? creator.key : creator.name;
            if (name.isEmpty()) return null;
            item = new NativeContentItem(NativeContentItem.KIND_CREATOR, name, "",
                    "", "", "", "", "", creator.key.isEmpty() ? name : creator.key);
        }
        return singleGroup(item);
    }

    static CreatorAvatarOverrideStore.Override localOverride(Context context, NativeContentItem item) {
        List<CreatorAvatarOverrideStore.Override> overrides = CreatorAvatarOverrideStore.load(context);
        CreatorAvatarOverrideStore.Override custom = CreatorAvatarOverrideStore.find(overrides,
                Collections.singleton(CreatorFavoriteStore.key(item)));
        return custom != null ? custom : CreatorAvatarOverrideStore.find(overrides,
                CreatorFavoriteStore.linkedKeys(item));
    }

    static void bind(ImageView view, CreatorCatalog.FavoriteGroup group,
            CreatorAvatarOverrideStore.Override custom, boolean circle, boolean placeholder,
            String scope, BooleanSupplier current, Consumer<Drawable> finished) {
        bind(view, group, custom, circle, placeholder, scope, current, null, finished);
    }

    static void bind(ImageView view, CreatorCatalog.FavoriteGroup group,
            CreatorAvatarOverrideStore.Override custom, boolean circle, boolean placeholder,
            String scope, BooleanSupplier current, Runnable recovering, Consumer<Drawable> finished) {
        cancel(view);
        if (placeholder) view.setImageResource(R.drawable.ic_more_account);
        else view.setImageDrawable(null);
        if (group == null || group.item == null) {
            if (finished != null) finished.accept(null);
            return;
        }
        Binding binding = new Binding(view, group, custom, circle, placeholder, scope, current, recovering, finished);
        view.setTag(R.id.zc_creator_cover_binding, binding);
        view.addOnAttachStateChangeListener(binding);
        if (view.isAttachedToWindow()) binding.start();
    }

    static void cancel(ImageView view) {
        Object tag = view.getTag(R.id.zc_creator_cover_binding);
        if (!(tag instanceof Binding)) return;
        Binding binding = (Binding) tag;
        view.setTag(R.id.zc_creator_cover_binding, null);
        view.removeOnAttachStateChangeListener(binding);
        binding.stop();
    }

    private static final class Binding implements View.OnAttachStateChangeListener {
        final ImageView image;
        final CreatorCatalog.FavoriteGroup group;
        final CreatorAvatarOverrideStore.Override custom;
        final boolean circle, placeholder;
        final String scope;
        final BooleanSupplier current;
        final Runnable recovering;
        final Consumer<Drawable> finished;
        final Set<String> keys;
        Future<?> lookup;
        boolean running;
        int generation;

        Binding(ImageView image, CreatorCatalog.FavoriteGroup group,
                CreatorAvatarOverrideStore.Override custom, boolean circle, boolean placeholder,
                String scope, BooleanSupplier current, Runnable recovering, Consumer<Drawable> finished) {
            this.image = image;
            this.group = group;
            this.custom = custom;
            this.circle = circle;
            this.placeholder = placeholder;
            this.scope = scope;
            this.current = current;
            this.recovering = recovering;
            this.finished = finished;
            keys = CreatorAvatarFallback.favoriteSessionKeys(CreatorGallerySpec.from(group));
        }

        boolean valid(int token) {
            return running && generation == token && image.isAttachedToWindow()
                    && image.getTag(R.id.zc_creator_cover_binding) == this && current.getAsBoolean();
        }

        boolean online() {
            ConnectivityManager cm = image.getContext().getSystemService(ConnectivityManager.class);
            return cm != null && cm.getActiveNetwork() != null;
        }

        void crop(boolean override) {
            image.clearColorFilter();
            image.setPadding(0,0,0,0);
            if (image instanceof CreatorAvatarImageView) {
                CreatorAvatarImageView avatar = (CreatorAvatarImageView) image;
                if (override && custom != null) avatar.setAvatarCrop(custom.focusX, custom.focusY, custom.zoom);
                else avatar.clearAvatarCrop();
            } else image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        }

        RequestBuilder<Drawable> request(Object model, boolean override) {
            int dp = circle ? 96 : 160;
            int side = Math.max(1, Math.round(dp * image.getResources().getDisplayMetrics().density));
            RequestBuilder<Drawable> request = Glide.with(image).load(model)
                    .override(side, side).priority(Priority.NORMAL);
            if (override && image instanceof CreatorAvatarImageView) {
                int zoomed = Math.min(1024, Math.round(side * custom.zoom));
                return request.override(zoomed, zoomed).dontTransform();
            }
            return circle ? request.circleCrop() : request.dontTransform()
                    .downsample(com.bumptech.glide.load.resource.bitmap.DownsampleStrategy.AT_MOST);
        }

        RequestListener<Drawable> listener(int token, Runnable miss, boolean override) {
            return new RequestListener<Drawable>() {
                @Override public boolean onLoadFailed(GlideException error, Object model,
                        Target<Drawable> target, boolean first) {
                    if (miss != null) image.post(() -> { if (valid(token)) miss.run(); });
                    return !valid(token);
                }
                @Override public boolean onResourceReady(Drawable drawable, Object model,
                        Target<Drawable> target, DataSource source, boolean first) {
                    if (!valid(token)) return true;
                    crop(override);
                    if (finished != null) image.post(() -> {
                        if (valid(token)) finished.accept(drawable);
                    });
                    return false;
                }
            };
        }

        void start() {
            if (running || !current.getAsBoolean()) return;
            running = true;
            int token = ++generation;
            boolean connected = online();
            crop(false);
            RequestBuilder<Drawable> chain = request(null, false)
                    .listener(listener(token, () -> recover(token, connected), false));
            List<GlideUrl> official = CreatorAvatarFallback.favoriteOfficialArtwork(group);
            if (connected) for (int i = official.size() - 1; i >= 0; i--)
                chain = request(official.get(i), false).listener(listener(token, null, false)).error(chain);
            chain = request(CreatorAvatarFallback.favoriteCoverFile(image.getContext(), keys), false)
                    .listener(listener(token, null, false)).error(chain);
            for (int i = official.size() - 1; i >= 0; i--)
                chain = request(official.get(i), false).onlyRetrieveFromCache(true)
                        .listener(listener(token, null, false)).error(chain);
            if (custom != null) {
                chain = request(CreatorAvatarFallback.model(custom.imageUrl, custom.referer), true)
                        .onlyRetrieveFromCache(!connected).listener(listener(token, null, true)).error(chain);
            }
            if (placeholder) chain.placeholder(R.drawable.ic_more_account);
            chain.transition(SharedArtworkReveal.artwork(scope, group.item.url, circle)).into(image);
        }

        void recover(int token, boolean connected) {
            if (!valid(token) || lookup != null) return;
            if (recovering != null) recovering.run();
            Context app = image.getContext().getApplicationContext();
            lookup = CreatorAvatarFallback.COVER_IO.submit(() -> {
                File cover = null;
                try { cover = CreatorAvatarFallback.resolveFavoriteArtwork(app, keys, connected, group); }
                catch (RuntimeException ignored) {}
                File result = cover;
                image.post(() -> {
                    if (!valid(token)) return;
                    lookup = null;
                    if (result == null) { missing(token); return; }
                    request(result, false).listener(listener(token, () -> missing(token), false))
                            .transition(SharedArtworkReveal.artwork(scope, group.item.url, circle)).into(image);
                });
            });
        }

        void missing(int token) {
            if (!valid(token)) return;
            if (placeholder) image.setImageResource(R.drawable.ic_more_account);
            else image.setImageDrawable(null);
            if (finished != null) finished.accept(null);
        }

        void stop() {
            running = false;
            generation++;
            if (lookup != null) {
                lookup.cancel(true);
                CreatorAvatarFallback.COVER_IO.remove((Runnable) lookup);
                lookup = null;
            }
            Glide.with(image).clear(image);
        }

        @Override public void onViewAttachedToWindow(View view) { start(); }
        @Override public void onViewDetachedFromWindow(View view) { stop(); }
    }
}
