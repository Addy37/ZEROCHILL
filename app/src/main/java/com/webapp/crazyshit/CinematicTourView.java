package com.webapp.crazyshit;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** Gesture rehearsal stays in memory. Nothing here plays, downloads or updates user data. */
final class CinematicTourView extends LinearLayout {
    private static final int FEED = 0, SHOWS = 1, SEARCH = 2, GALLERY = 3, LIBRARY = 4, DOCK = 5;
    static final int SMART_CACHE_SCENE = 6;
    private static final String[] FEATURES = {"ShitTok", "Shows", "Spotlight", "OnlyFap", "Library", "Live Dock", "Smart Cache"};
    static final String[] TITLES = {"Find your feed.", "Pick up the story.", "Search your way.",
            "Change the view.", "Keep your picks.", "Take it with you.", "Get galleries ready."};
    static final String[] COPY = {
            "Swipe up on the preview for the next clip. Tap to pause or play.",
            "Tap the Continue Watching card to resume where you left off.",
            "Search across sources. Tap the preview to narrow the results to Shows.",
            "Pinch the gallery to resize the grid, or tap to try another layout.",
            "Tap to open a collection. Tap again to return to your Library.",
            "Tap to minimize the player into the Live Dock. Tap again to bring it back.",
            "Tap Prepare gallery to see how Smart Cache works. This demo downloads nothing."
    };
    private static final String[] ACTIONS = {"Pause clip", "Resume show", "Filter by Shows", "Show three columns",
            "Open collection", "Minimize player", "Preview gallery preparation"};
    private static final String[] RETURN_ACTIONS = {"Play clip", "Return to Shows", "See all results", "Show two columns",
            "Return to Library", "Restore player", "Reset preview"};
    private final int accent;
    private final IntConsumer changed;
    private final Phone phone;
    private final TextView title, copy, eyebrow;
    private final ImageView[] dots = new ImageView[TITLES.length];
    private final ScrollView instructions;
    private int scene;
    private boolean active, touched, manualNavigation;
    private float downX, downY;
    private ValueAnimator animation;
    private final Runnable advance = () -> changeScene(scene + 1);

    CinematicTourView(Context context, int accent, int initial, IntConsumer changed) {
        super(context);
        this.accent = accent;
        this.changed = changed;
        scene = Math.max(0, Math.min(TITLES.length - 1, initial));
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setPadding(dp(16), dp(8), dp(16), dp(8));
        eyebrow = text("", 12, accent, true);
        eyebrow.setLetterSpacing(.12f);
        addView(eyebrow, new LayoutParams(-1, -2));

        LinearLayout body = new LinearLayout(context);
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        body.setOrientation(landscape ? HORIZONTAL : VERTICAL);
        body.setGravity(Gravity.CENTER);
        addView(body, new LayoutParams(-1, 0, 1));
        phone = new Phone(context);
        body.addView(phone, landscape ? new LayoutParams(0, -1, 1) : new LayoutParams(-1, 0, 1));
        LinearLayout words = new LinearLayout(context);
        words.setOrientation(VERTICAL);
        words.setGravity(Gravity.CENTER);
        words.setPadding(dp(6), dp(4), dp(6), dp(2));
        instructions = new ScrollView(context);
        instructions.setFillViewport(true);
        instructions.addView(words, new ScrollView.LayoutParams(-1, -2));
        body.addView(instructions, landscape ? new LayoutParams(0, -1, 1) : new LayoutParams(-1, -2));
        title = text("", 24, Color.WHITE, true);
        title.setLetterSpacing(-.025f);
        copy = text("", 14, 0xffb8c0cc, false);
        copy.setPadding(0, dp(4), 0, 0);
        words.addView(title, new LayoutParams(-1, -2));
        words.addView(copy, new LayoutParams(-1, -2));
        LinearLayout navigation = new LinearLayout(context);
        navigation.setGravity(Gravity.CENTER);
        addView(navigation, new LayoutParams(-1, dp(48)));
        navigation.addView(arrow(false), new LayoutParams(dp(48), -1));
        for (int i = 0; i < dots.length; i++) {
            final int index = i;
            ImageView dot = new ImageView(context);
            dot.setScaleType(ImageView.ScaleType.CENTER);
            dot.setContentDescription("Preview " + (i + 1) + " of " + dots.length + ", " + FEATURES[i]);
            dot.setOnClickListener(v -> select(index));
            dot.setFocusable(true);
            navigation.addView(dot, new LayoutParams(0, -1, 1));
            dots[i] = dot;
        }
        navigation.addView(arrow(true), new LayoutParams(dp(48), -1));
        refresh();
    }

    private ImageView arrow(boolean next) {
        ImageView control = new ImageView(getContext());
        control.setImageResource(R.drawable.ic_more_chevron);
        control.setColorFilter(Color.WHITE);
        control.setScaleType(ImageView.ScaleType.CENTER);
        control.setRotation(next ? 0f : 180f);
        control.setContentDescription(next ? "Next preview" : "Previous preview");
        control.setOnClickListener(v -> select(scene + (next ? 1 : -1)));
        ZeroChillMotion.installPressFeedback(control);
        return control;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView v = new TextView(getContext());
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    int currentScene() { return scene; }

    void select(int index) {
        manualNavigation = true;
        changeScene(index);
    }

    private void changeScene(int index) {
        scene = (index + TITLES.length) % TITLES.length;
        changed.accept(scene);
        refresh();
        playScene();
    }

    private void refresh() {
        eyebrow.setText("TRY IT    /    " + FEATURES[scene].toUpperCase(java.util.Locale.ROOT));
        title.setText(TITLES[scene]);
        copy.setText(COPY[scene]);
        instructions.scrollTo(0, 0);
        for (int i = 0; i < dots.length; i++) {
            boolean current = i == scene;
            dots[i].setSelected(current);
            android.graphics.drawable.GradientDrawable dot = BrowseUi.rounded(getContext(),
                    current ? accent : 0xff646b76, 4);
            dot.setSize(dp(current ? 20 : 6), dp(6));
            dots[i].setImageDrawable(dot);
        }
        phone.alternate = false;
        phone.clip = 0;
        phone.direction = 0;
        phone.describe();
        phone.phase = .8f;
        phone.invalidate();
    }

    void resumeTour() {
        if (active) return;
        active = true;
        playScene();
    }

    void pauseTour() {
        active = false;
        removeCallbacks(advance);
        if (animation != null) animation.cancel();
        animation = null;
        phone.direction = 0;
        phone.transition = 0;
        phone.invalidate();
    }

    private void playScene() {
        removeCallbacks(advance);
        if (animation != null) animation.cancel();
        animation = null;
        phone.transition = 0;
        if (phone.alternate && scene == FEED) return;
        if (!active || !isAttachedToWindow() || !ZeroChillMotion.animationsEnabled(getContext())) {
            phone.phase = .8f;
            phone.invalidate();
            return;
        }
        animation = ValueAnimator.ofFloat(0f, 1f);
        animation.setDuration(3400L);
        animation.addUpdateListener(a -> {
            phone.phase = (float) a.getAnimatedValue();
            float elapsed = Math.min(1f, a.getCurrentPlayTime() / (float) ZeroChillMotion.MEDIA_MS);
            phone.transition = 1f - ZeroChillMotion.EASE_OUT.getInterpolation(elapsed);
            phone.invalidate();
        });
        animation.start();
        android.view.accessibility.AccessibilityManager accessibility =
                (android.view.accessibility.AccessibilityManager) getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (!touched && !manualNavigation && (accessibility == null || !accessibility.isTouchExplorationEnabled()))
            postDelayed(advance, 6500L);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (active) playScene();
    }

    @Override protected void onDetachedFromWindow() {
        pauseTour();
        super.onDetachedFromWindow();
    }

    private int dp(float x) { return Math.round(x * getResources().getDisplayMetrics().density); }

    private final class Phone extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path clipPath = new Path();
        private final Path ridge = new Path();
        private final WizardMascotArt mascot = new WizardMascotArt(getContext(), accent);
        private final int[] poses = {WizardMascotArt.SKATE, WizardMascotArt.POPCORN,
                WizardMascotArt.SWIPE, WizardMascotArt.SEARCH, WizardMascotArt.STACK, WizardMascotArt.GALLERY};
        private final String[] clips = {"Midnight run", "One more episode", "Off the grid"};
        private final String[] results = {"Night shift", "Night ride", "Night lights", "Night drive", "Night watch", "Night moves"};
        private final int[] icons = {R.drawable.ic_nav_series, R.drawable.ic_nav_chaos, R.drawable.ic_nav_onlyfap,
                R.drawable.ic_more_library, R.drawable.ic_player_play, R.drawable.ic_player_pause,
                R.drawable.ic_action_minimize, R.drawable.ic_action_heart_outline, R.drawable.ic_action_save_outline,
                R.drawable.ic_action_share, R.drawable.ic_nav_search};
        private final Drawable[] glyphs = new Drawable[icons.length];
        private final int[] tints = new int[icons.length];
        private final RadialGradient glow = new RadialGradient(130, 174, 180,
                (accent & 0xffffff) | 0x65000000, Color.TRANSPARENT, Shader.TileMode.CLAMP);
        private final Shader[] sky = {
                dusk(0xff321959, 0xffeb6771), dusk(0xff14394a, 0xff00b59c), dusk(0xff242161, 0xff578adb),
                dusk(0xff431548, 0xffcd67af), dusk(0xff46273a, 0xffef9f51), dusk(0xff052a55, 0xff50b0d6)};
        private final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        private boolean alternate, multiple;
        private int clip, direction;
        private float phase = .8f, pinchStart, transition;

        Phone(Context context) {
            super(context);
            setClickable(true);
            setFocusable(true);
            ridge.moveTo(0, 56);
            ridge.lineTo(22, 66);
            ridge.lineTo(41, 59);
            ridge.lineTo(74, 70);
            ridge.lineTo(89, 55);
            ridge.lineTo(100, 61);
            ridge.lineTo(100, 100);
            ridge.lineTo(0, 100);
            ridge.close();
            for (int i = 0; i < icons.length; i++)
                glyphs[i] = context.getDrawable(icons[i]).mutate();
        }

        private Shader dusk(int top, int horizon) {
            return new LinearGradient(0, 0, 0, 100, new int[]{top, horizon, 0xff080c16},
                    new float[]{0, .58f, 1}, Shader.TileMode.CLAMP);
        }

        void describe() {
            setContentDescription(FEATURES[scene] + " preview. " + (alternate ? RETURN_ACTIONS : ACTIONS)[scene]);
        }

        @Override public boolean performClick() {
            super.performClick();
            direction = 0;
            interact(!alternate);
            return true;
        }

        private void interact(boolean next) {
            manualNavigation = true;
            alternate = next;
            describe();
            invalidate();
            playScene();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    touched = true;
                    CinematicTourView.this.removeCallbacks(advance);
                    direction = 0;
                    downX = event.getX();
                    downY = event.getY();
                    multiple = false;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    multiple = true;
                    pinchStart = span(event);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (scene == GALLERY && multiple && event.getPointerCount() == 2 && pinchStart > 0) {
                        float distance = span(event);
                        if (Math.abs(distance - pinchStart) > dp(14)) {
                            interact(distance < pinchStart);
                            pinchStart = 0;
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    touched = false;
                    float dx = event.getX() - downX, dy = event.getY() - downY;
                    if (multiple) playScene();
                    else if (Math.abs(dx) > dp(30) && Math.abs(dx) > Math.abs(dy))
                        select(scene + (dx < 0 ? 1 : -1));
                    else if (scene == FEED && Math.abs(dy) > dp(30)) {
                        direction = dy < 0 ? 1 : -1;
                        clip = (clip + direction + clips.length) % clips.length;
                        interact(false);
                    } else if (Math.hypot(dx, dy) <= slop) performClick();
                    else playScene();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    touched = false;
                    playScene();
                    break;
            }
            return true;
        }

        private float span(MotionEvent event) {
            return (float) Math.hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1));
        }

        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth() / 260f, getHeight() / 356f);
            if (s <= 0) return;
            c.save();
            c.translate((getWidth() - 260 * s) / 2, (getHeight() - 356 * s) / 2);
            c.scale(s, s);
            p.setShader(glow);
            c.drawRect(-50, 0, 310, 356, p);
            p.setShader(null);
            box(c, 26, 7, 234, 349, 26, 0xff454e60);
            box(c, 27, 8, 233, 348, 25, 0xff090b12);
            c.translate(30, 11);
            clip(c, 0, 0, 200, 334, 22);
            switch (scene) {
                case FEED:
                    if (direction != 0 && transition > 0) {
                        int last = (clip - direction + clips.length) % clips.length;
                        c.save();
                        c.translate(0, -direction * 334 * (1 - transition));
                        feed(c, last);
                        c.translate(0, direction * 334);
                        feed(c, clip);
                        c.restore();
                    } else feed(c, clip);
                    break;
                case SHOWS: if (alternate) player(c); else shows(c); break;
                case SEARCH: search(c); break;
                case GALLERY: gallery(c); break;
                case LIBRARY: library(c); break;
                case DOCK: if (alternate) shows(c); else player(c); break;
                case SMART_CACHE_SCENE: smartCache(c); break;
            }
            if (scene != SEARCH && !(scene == SHOWS && alternate) && !(scene == DOCK && !alternate))
                dock(c);
            c.restore();
        }

        private void feed(Canvas c, int clip) {
            art(c, 0, 0, 200, 334, clip);
            box(c, 0, 0, 200, 35, 0, 0xa0000000);
            label(c, "OnlyFap", 40, 23, 10, 0xffcbcfdf);
            label(c, "Following", 99, 23, 10, 0xffcbcfdf);
            label(c, "Chaos", 158, 23, 11, Color.WHITE);
            box(c, 146, 29, 170, 31, 1, accent);
            for (int i = 0; i < 3; i++) {
                circle(c, 178, 177 + i*36, 14, 0x96080b14);
                icon(c, i+7, 178, 177+i*36, 18, Color.WHITE);
            }
            if (alternate) play(c, 100, 160);
            label(c, clips[clip], 78, 255, 14, Color.WHITE);
            box(c, 10, 274, 190, 277, 1, 0x55ffffff);
            box(c, 10, 274, 46 + 120 * phase, 277, 1, accent);
        }

        private void player(Canvas c) {
            label(c, "Night shift", 100, 34, 15, Color.WHITE);
            art(c, 4, 68, 192, 142, 1);
            circle(c, 100, 139, 17, 0xa0000000);
            icon(c, 5, 100, 139, 20, Color.WHITE);
            box(c, 15, 220, 185, 223, 2, 0x50ffffff);
            box(c, 15, 220, 79 + phase * 42, 223, 2, accent);
            if (scene == DOCK) {
                circle(c, 100, 270, 22, accent);
                icon(c, 6, 100, 270, 26, Color.BLACK);
                label(c, "Minimize", 100, 310, 11, Color.WHITE);
            }
        }

        private void shows(Canvas c) {
            label(c, "Shows", 100, 27, 16, Color.WHITE);
            label(c, "Continue Watching", 68, 53, 12, accent);
            art(c, 10, 62, 180, 104, 1);
            box(c, 18, 135, 78, 154, 10, accent);
            label(c, "Resume", 48, 148, 10, Color.BLACK);
            box(c, 18, 159, 182, 161, 1, 0x77ffffff);
            box(c, 18, 159, 87, 161, 1, accent);
            label(c, "Series", 29, 188, 12, Color.WHITE);
            for (int i=0; i<3; i++) art(c, 10+62*i, 197, 56, 87, i+2);
        }

        private void search(Canvas c) {
            label(c, "Spotlight", 100, 29, 16, Color.WHITE);
            box(c, 10, 44, 190, 76, 16, 0xff242635);
            icon(c, 10, 30, 60, 16, Color.WHITE);
            label(c, "night", 66, 64, 13, Color.WHITE);
            box(c, alternate ? 59 : 10, 84, alternate ? 119 : 54, 106, 11, accent);
            label(c, "All", 32, 99, 11, alternate ? Color.WHITE : Color.BLACK);
            label(c, "Shows", 89, 99, 11, alternate ? Color.BLACK : Color.WHITE);
            label(c, "OnlyFap", 154, 99, 11, Color.WHITE);
            for (int i=0; i<4; i++) {
                int index = alternate ? (i < 2 ? i * 2 : i + 2) : i;
                float y=117+i*51;
                art(c, 11, y, 66, 44, index);
                label(c, results[index%results.length], 134, y+20, 12, Color.WHITE);
                label(c, alternate || i%2==0 ? "Shows" : "Creator", 134, y+35, 10, accent);
            }
        }

        private void gallery(Canvas c) {
            label(c, "OnlyFap", 100, 28, 16, Color.WHITE);
            label(c, "All", 33, 55, 11, accent);
            label(c, "Pictures", 96, 55, 11, Color.WHITE);
            label(c, "Videos", 161, 55, 11, Color.WHITE);
            int columns = alternate ? 3 : 2;
            float width = 192f / columns;
            for (int i=0; i<columns*columns; i++)
                art(c, 5+(i%columns)*width, 66+(i/columns)*width*1.15f, width-2, width*1.15f-2, i+1);
        }

        private void library(Canvas c) {
            label(c, alternate ? "Night shift" : "Library", 100, 30, 16, Color.WHITE);
            if (alternate) {
                for (int i=0; i<4; i++) art(c, 10+92*(i%2), 51+116*(i/2), 87, 111, i);
                return;
            }
            art(c, 10, 44, 180, 65, 3);
            label(c, "My Collections", 61, 136, 13, Color.WHITE);
            for (int i=0; i<3; i++) {
                c.save();
                c.rotate((i-1)*10, 100, 245);
                art(c, 59+i*8, 154, 66, 92, i+2);
                c.restore();
            }
            label(c, "Night shift", 100, 270, 13, Color.WHITE);
        }

        private void smartCache(Canvas c) {
            label(c, "Smart Cache", 100, 29, 16, Color.WHITE);
            mascot.draw(c, 25, 39, 150, WizardMascotArt.LIGHTNING, phase);
            box(c, 25, 197, 175, 227, 15, accent);
            label(c, alternate ? "Preparing…" : "Prepare gallery", 100, 217, 12, Color.BLACK);
            for (int i=0; i<3; i++) {
                int y=244+i*12;
                box(c, 25, y, 175, y+5, 3, 0x50ffffff);
                if (alternate) box(c, 25, y, 25 + (150-i*40)*phase, y+5, 3, accent);
            }
        }

        private void dock(Canvas c) {
            if (scene == DOCK) {
                box(c, 15, 246, 185, 326, 18, 0xff586572);
                box(c, 16, 247, 184, 325, 17, 0xff101526);
                art(c, 22, 254, 42, 30, 1);
                label(c, "Night shift", 105, 273, 11, Color.WHITE);
                icon(c, 5, 164, 269, 18, accent);
            } else {
                box(c, 15, 290, 185, 326, 18, 0xff586572);
                box(c, 16, 291, 184, 325, 17, 0xff101526);
            }
            int selected = scene == FEED ? 1 : scene == GALLERY ? 2 : scene == LIBRARY ? 3 : 0;
            for (int i=0; i<4; i++) icon(c, i, 40+i*40, 308, 18, i==selected ? accent : 0xffccd2df);
        }

        private void art(Canvas c, float x, float y, float w, float h, int index) {
            int variant = index % poses.length;
            c.save();
            clip(c, x, y, w, h, 6);
            c.translate(x, y);
            c.save();
            c.scale(w / 100f, h / 100f);
            p.setShader(sky[variant]);
            c.drawRect(0, 0, 100, 100, p);
            p.setShader(null);
            p.setColor(0x62091329);
            c.drawPath(ridge, p);
            c.translate(100, 11);
            c.scale(-1, 1);
            p.setColor(0x88050815);
            c.drawPath(ridge, p);
            c.restore();
            float sun = Math.min(w,h)*.17f;
            circle(c, variant%2==0 ? w*.23f : w*.73f, h*.37f, sun, 0x88ffedce);
            for (int i = 0; i < 17; i++) {
                float radius = Math.max(.45f, Math.min(w,h) * (i % 4 == 0 ? .006f : .003f));
                circle(c, w * ((i * 37 + variant * 7) % 100) / 100, h * ((i * 11) % 43) / 100,
                        radius, 0x9bffffff);
            }
            float size = Math.min(w*.79f, h*.95f);
            mascot.draw(c, (w-size)*.5f, (h-size)*.46f, size, poses[variant], phase);
            c.restore();
        }

        private void clip(Canvas c, float x, float y, float w, float h, float radius) {
            r.set(x, y, x+w, y+h);
            clipPath.rewind();
            clipPath.addRoundRect(r, radius, radius, Path.Direction.CW);
            c.clipPath(clipPath);
        }

        private void play(Canvas c, int x, int y) {
            circle(c, x, y, 22, 0xdd101520);
            icon(c, 4, x, y, 25, Color.WHITE);
        }

        private void icon(Canvas c, int i, int x, int y, int size, int color) {
            Drawable glyph = glyphs[i];
            if (tints[i] != color) {
                tints[i] = color;
                glyph.setTint(color);
            }
            glyph.setBounds(x-size/2, y-size/2, x+size/2, y+size/2);
            glyph.draw(c);
        }

        private void box(Canvas c, float l, float t, float right, float b, float radius, int color) {
            r.set(l,t,right,b);
            p.setColor(color);
            c.drawRoundRect(r,radius,radius,p);
        }
        private void circle(Canvas c, float x, float y, float radius, int color) {
            p.setColor(color);
            c.drawCircle(x,y,radius,p);
        }
        private void label(Canvas c, String text, float x, float y, float size, int color) {
            p.setColor(color);
            p.setTextSize(size);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText(text,x,y,p);
        }
    }
}
