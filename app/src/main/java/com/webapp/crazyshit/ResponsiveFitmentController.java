package com.webapp.crazyshit;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * One-shot responsive fitment pass for the native screens that are mostly built in Java.
 *
 * This intentionally does not animate or restyle the app. Geometry belongs here, while OLED,
 * motion and navigation chrome remain in their own controllers. Keeping this pass event-driven
 * avoids another permanent view-tree polling loop.
 */
final class ResponsiveFitmentController {
    private static final WeakHashMap<Activity, View> INSET_TARGETS = new WeakHashMap<>();
    private static final Set<Activity> MESSAGE_COMPOSER_WATCHERS =
            Collections.newSetFromMap(new WeakHashMap<>());

    private ResponsiveFitmentController() {
    }

    static void applySoon(Activity activity) {
        if (activity == null || activity.isFinishing() || !supportsFitment(activity)) return;
        View decor = activity.getWindow().getDecorView();
        if (decor.getTag(R.id.responsive_fitment_bounds_listener) == null) {
            View.OnLayoutChangeListener bounds = (view, left, top, right, bottom,
                    oldLeft, oldTop, oldRight, oldBottom) -> {
                if (view.getTag(R.id.responsive_fitment_passes) == null
                        && (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)) {
                    view.post(() -> apply(activity));
                }
            };
            decor.setTag(R.id.responsive_fitment_bounds_listener, bounds);
            decor.addOnLayoutChangeListener(bounds);
        }
        UiFoundationCoordinator.postPasses(activity, R.id.responsive_fitment_passes,
                () -> {
                    android.os.Trace.beginSection("zc.resume.fitment");
                    try {
                        apply(activity);
                    } finally {
                        android.os.Trace.endSection();
                    }
                }, 120L, 360L);
    }

    private static boolean supportsFitment(Activity activity) {
        return activity instanceof SearchActivity || activity instanceof SettingsActivity
                || activity instanceof FavoritesActivity || activity instanceof ZeroChillMessageActivity
                || activity instanceof ZeroChillAccountActivity || activity instanceof ZeroChillPublicProfileActivity
                || activity instanceof ZeroChillInboxActivity || activity instanceof WebFallbackActivity
                || activity instanceof MemeViewerActivity || activity instanceof NativeFeedBrowserActivity
                || activity instanceof NativeMainActivity;
    }

    static void apply(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Configuration config = activity.getResources().getConfiguration();
        boolean landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
        int widthDp = Math.max(1, config.screenWidthDp);

        if (activity instanceof SearchActivity) {
            fitSearch(activity, landscape, widthDp);
        } else if (activity instanceof SettingsActivity) {
            // Settings Compose owns safeDrawing insets. Do not apply native inset padding twice.
            fitSingleColumn(activity, widthDp, 720);
        } else if (activity instanceof FavoritesActivity) {
            // BrowseUi.screen owns system-bar, cutout and IME insets already.
            // Reinstalling here captures inset padding as a base and adds it twice.
            fitSingleColumn(activity, widthDp, 920);
        } else if (activity instanceof ZeroChillMessageActivity) {
            installSafeInsets(activity, true);
            fitSecondaryShell(activity, landscape, widthDp, 980, 56);
            fitMessageComposer(activity);
        } else if (activity instanceof ZeroChillInboxActivity) {
            // BrowseUi.screen already applies the full safe area to the Messages inbox.
            fitSecondaryShell(activity, landscape, widthDp, 980, 56);
        } else if (activity instanceof ZeroChillAccountActivity
                || activity instanceof ZeroChillPublicProfileActivity) {
            installSafeInsets(activity);
            fitSecondaryShell(activity, landscape, widthDp, 980, 56);
        } else if (activity instanceof WebFallbackActivity) {
            fitSecondaryShell(activity, landscape, widthDp, 1100, 54);
        } else if (activity instanceof MemeViewerActivity) {
            installSafeInsets(activity);
            fitSecondaryShell(activity, landscape, widthDp, 1100, 56);
        } else if (activity instanceof NativeFeedBrowserActivity) {
            if (((NativeFeedBrowserActivity) activity).ownsShowsDetailChrome()) return;
            installSafeInsets(activity);
            fitSecondaryShell(activity, landscape, widthDp, 1100, 54);
        }

        if (activity instanceof NativeMainActivity) {
            fitMain(activity, landscape);
            if (landscape) LandscapeUiController.apply((NativeMainActivity) activity);
        }
    }

    static void release(Activity activity) {
        if (activity == null) return;
        View decor = activity.getWindow().peekDecorView();
        Object bounds = decor == null ? null : decor.getTag(R.id.responsive_fitment_bounds_listener);
        if (bounds instanceof View.OnLayoutChangeListener) {
            decor.removeOnLayoutChangeListener((View.OnLayoutChangeListener) bounds);
            decor.setTag(R.id.responsive_fitment_bounds_listener, null);
        }
        INSET_TARGETS.remove(activity);
        MESSAGE_COMPOSER_WATCHERS.remove(activity);
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());

        if (activity instanceof SearchActivity) {
            closeResolvers(rawField(activity, "adapter"), visited);
        } else if (activity instanceof FavoritesActivity) {
            closeResolvers(activity, visited);
        } else if (activity instanceof VideoDetailActivity) {
            closeResolvers(activity, visited);
        } else if (activity instanceof NativeFeedBrowserActivity) {
            closeResolvers(rawField(activity, "adapter"), visited);
        } else if (activity instanceof NativeMainActivity) {
            Object pagerAdapter = rawField(activity, "primaryPagerAdapter");
            Object pages = rawField(pagerAdapter, "pages");
            if (pages instanceof Object[]) {
                for (Object page : (Object[]) pages) {
                    closeResolvers(rawField(page, "feedAdapter"), visited);
                }
            }
        }
    }

    private static void fitMain(Activity activity, boolean landscape) {
        if (!landscape && activity instanceof NativeMainActivity) {
            StableBottomNavigationController.applyOrientation((NativeMainActivity) activity);
            return;
        }
        BottomNavigationView nav = findFirst(
                activity.findViewById(android.R.id.content),
                BottomNavigationView.class
        );
        if (nav == null || nav.getLayoutParams() == null) return;

        ViewGroup.LayoutParams raw = nav.getLayoutParams();
        int height = dp(activity, landscape ? 56 : 60);
        boolean changed = raw.height != height;
        raw.height = height;
        if (raw instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) raw;
            int side = dp(activity, landscape ? 8 : 10);
            int top = dp(activity, 2);
            int bottom = dp(activity, landscape ? 3 : 6);
            if (margins.leftMargin != side || margins.topMargin != top
                    || margins.rightMargin != side || margins.bottomMargin != bottom) {
                margins.setMargins(side, top, side, bottom);
                changed = true;
            }
        }
        if (nav.getMinimumHeight() != 0) nav.setMinimumHeight(0);
        if (changed) nav.setLayoutParams(raw);
    }

    private static void fitSearch(Activity activity, boolean landscape, int widthDp) {
        View content = activity.findViewById(android.R.id.content);
        View root = firstChild(content);
        if (!(root instanceof FrameLayout)) return;
        View shellView = firstChild(root);
        if (!(shellView instanceof LinearLayout)) return;
        LinearLayout shell = (LinearLayout) shellView;

        setCenteredWidth(activity, shell, widthDp, 980);
        if (shell.getChildCount() >= 3) {
            setHeight(activity, shell.getChildAt(0), landscape ? 54 : 66);
            setHeight(activity, shell.getChildAt(1), landscape ? 50 : 62);
            setHeight(activity, shell.getChildAt(2), landscape ? 44 : 52);
        }

        RecyclerView recycler = findFirst(shell, RecyclerView.class);
        if (recycler != null) {
            recycler.setPadding(0, dp(activity, landscape ? 2 : 4), 0, dp(activity, landscape ? 12 : 22));
        }
    }

    private static void fitSingleColumn(Activity activity, int widthDp, int maxWidthDp) {
        View content = activity.findViewById(android.R.id.content);
        View page = firstChild(content);
        if (page == null) return;
        setCenteredWidth(activity, page, widthDp, maxWidthDp);
    }

    private static void fitSecondaryShell(
            Activity activity,
            boolean landscape,
            int widthDp,
            int maxWidthDp,
            int landscapeTopDp
    ) {
        View content = activity.findViewById(android.R.id.content);
        View root = firstChild(content);
        if (root == null) return;

        View shell = root;
        if (root instanceof FrameLayout) {
            View candidate = firstChild(root);
            if (candidate != null) shell = candidate;
        }
        setCenteredWidth(activity, shell, widthDp, maxWidthDp);

        if (landscape && shell instanceof ViewGroup
                && !(activity instanceof NativeFeedBrowserActivity
                && ((NativeFeedBrowserActivity) activity).ownsCreatorGalleryChrome())) {
            View top = findTopBar(shell, activity);
            setHeight(activity, top, landscapeTopDp);
        }
    }

    private static void fitMessageComposer(Activity activity) {
        EditText composer = findFirst(activity.findViewById(android.R.id.content), EditText.class);
        if (composer == null) return;

        composer.setGravity(Gravity.CENTER_VERTICAL);
        if (MESSAGE_COMPOSER_WATCHERS.add(activity)) {
            composer.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence text, int start, int before, int count) {
                }

                @Override
                public void afterTextChanged(Editable text) {
                    composer.post(() -> fitMessageComposerHeight(activity, composer));
                    composer.postDelayed(() -> fitMessageComposerHeight(activity, composer), 32L);
                }
            });
        }
        composer.post(() -> fitMessageComposerHeight(activity, composer));
    }

    private static void fitMessageComposerHeight(Activity activity, EditText composer) {
        if (activity == null || activity.isFinishing() || composer == null) return;
        int lines = Math.max(1, composer.getLineCount());
        int compactHeight = dp(activity, 44);
        int maximumHeight = dp(activity, 104);
        int textHeight = composer.getLineHeight() * lines
                + composer.getPaddingTop()
                + composer.getPaddingBottom();
        int wanted = Math.min(maximumHeight, Math.max(compactHeight, textHeight));
        ViewGroup.LayoutParams params = composer.getLayoutParams();
        if (params == null || params.height == wanted) return;
        params.height = wanted;
        composer.setLayoutParams(params);
    }

    private static View findTopBar(View view, Activity activity) {
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            ViewGroup.LayoutParams params = child.getLayoutParams();
            if (params != null && params.height > 0 && params.height <= dp(activity, 80) &&
                    child instanceof ViewGroup) {
                return child;
            }
            View nested = findTopBar(child, activity);
            if (nested != null) return nested;
        }
        return null;
    }

    private static void installSafeInsets(Activity activity) {
        installSafeInsets(activity, false);
    }

    private static void installSafeInsets(Activity activity, boolean includeIme) {
        if (INSET_TARGETS.containsKey(activity)) return;
        View content = activity.findViewById(android.R.id.content);
        View target = firstChild(content);
        if (target == null) return;

        final int baseLeft = target.getPaddingLeft();
        final int baseTop = target.getPaddingTop();
        final int baseRight = target.getPaddingRight();
        final int baseBottom = target.getPaddingBottom();
        target.setOnApplyWindowInsetsListener((view, insets) -> {
            int left;
            int top;
            int right;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                );
                left = safe.left;
                top = safe.top;
                right = safe.right;
                bottom = safe.bottom;
                if (includeIme) {
                    android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                    bottom = Math.max(bottom, ime.bottom);
                }
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(
                    baseLeft + left,
                    baseTop + top,
                    baseRight + right,
                    baseBottom + bottom
            );
            return insets;
        });
        INSET_TARGETS.put(activity, target);
        target.requestApplyInsets();
    }

    private static void setCenteredWidth(Activity activity, View view, int widthDp, int maxWidthDp) {
        if (view == null) return;
        ViewGroup.LayoutParams raw = view.getLayoutParams();
        if (raw == null) return;
        int wanted = widthDp > maxWidthDp + 48 ? dp(activity, maxWidthDp) : ViewGroup.LayoutParams.MATCH_PARENT;
        if (raw.width == wanted) return;
        raw.width = wanted;
        if (raw instanceof FrameLayout.LayoutParams) {
            ((FrameLayout.LayoutParams) raw).gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        }
        view.setLayoutParams(raw);
    }

    private static void setHeight(Activity activity, View view, int valueDp) {
        if (view == null || view.getLayoutParams() == null) return;
        ViewGroup.LayoutParams params = view.getLayoutParams();
        int px = dp(activity, valueDp);
        if (params.height == px) return;
        params.height = px;
        view.setLayoutParams(params);
    }

    private static View firstChild(View view) {
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        return group.getChildCount() == 0 ? null : group.getChildAt(0);
    }

    private static <T> T findFirst(View view, Class<T> type) {
        if (type.isInstance(view)) return type.cast(view);
        if (!(view instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            T found = findFirst(group.getChildAt(i), type);
            if (found != null) return found;
        }
        return null;
    }

    private static void closeResolvers(Object owner, Set<Object> visited) {
        if (owner == null || visited.contains(owner)) return;
        visited.add(owner);

        if (owner instanceof NativeFeedAdapter) {
            ((NativeFeedAdapter) owner).close();
            return;
        }
        if (owner instanceof GlobalSearchAdapter) {
            ((GlobalSearchAdapter) owner).close();
            return;
        }
        if (owner instanceof RenderedThumbnailResolver) {
            ((RenderedThumbnailResolver) owner).close();
            return;
        }

        Object one = rawField(owner, "thumbnailResolver");
        if (one instanceof RenderedThumbnailResolver) closeResolvers(one, visited);

        Object many = rawField(owner, "thumbnailResolvers");
        if (many instanceof RenderedThumbnailResolver[]) {
            for (RenderedThumbnailResolver resolver : (RenderedThumbnailResolver[]) many) {
                closeResolvers(resolver, visited);
            }
        }
    }

    private static Object rawField(Object target, String name) {
        if (target == null) return null;
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
