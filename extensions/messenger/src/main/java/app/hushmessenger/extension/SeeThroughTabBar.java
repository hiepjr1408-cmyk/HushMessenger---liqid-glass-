package app.hushmessenger.extension;

import android.annotation.TargetApi;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/**
 * #194 Liquid glass tab bar. Messenger paints its floating tab bar's pill solid. With this on, the pill's fill, its
 * hairline and its shadow come back with part of their alpha, by the level picked under the switch, so the chats that
 * scroll under the pill show through it. The shadow goes down with the fill, since a full shadow would show as a dark
 * smudge through a see-through pill. The selected tab's highlight and the icons keep theirs. The pill's paint calls
 * color() with each of the three as it reads them back. Public, since the call comes from Messenger's own package.
 *
 * <p>Frosted, the default, also turns the pill into iOS-style liquid glass (#277): it blurs what's behind the pill,
 * bends that backdrop through a lens so content near the rim refracts, lays the picked tint over it and draws specular
 * edge highlights around the rounded rim. The paint hands over the pill's view as it sets the shadow. The pill is a view
 * group whose fill a child draws, with no background of its own, so the glass goes in as that background, cut to the
 * pill's rounded outline, and the see-through fill lands on top of it. The glass tint, picked under the switch, colours
 * both the glass and the pill's opaque fill so it keeps its colour on phones that can't blur.
 */
public final class SeeThroughTabBar {
    static final String KEY = "see_through_tab_bar";
    /** The level picked, one of [LEVELS]. Nothing saved means [FROSTED]. */
    static final String LEVEL = "see_through_tab_bar_level";
    /** The tint picked, one of [TINTS]. Nothing saved means [DEFAULT_TINT]. */
    static final String TINT = "see_through_tab_bar_tint";
    /** The levels, the most solid first. */
    static final String[] LEVELS = {"frosted", "standard", "light", "clear"};
    /** How much of each color's own alpha a level keeps, in percent, by [LEVELS]. */
    static final int[] KEEPS = {85, 70, 50, 30};
    static final String STANDARD = "standard";
    static final String FROSTED = "frosted";
    /** What Frosted keeps over its blur: about the tint Translucent chat bars put over theirs. */
    static final int FROST_KEEP = 75;
    /** The glass tints, the names saved under [TINT]. Clear leaves the glass untinted. */
    static final String[] TINTS = {"clear", "blue", "violet", "pink", "mint", "gold"};
    static final String DEFAULT_TINT = "blue";
    /** Each tint's color, by [TINTS]. Clear has no color of its own. */
    static final int[] TINT_COLOURS = {0x00FFFFFF, 0xFF0A84FF, 0xFF7B61FF, 0xFFFF4D8D, 0xFF2EDC9B, 0xFFFFC857};
    /** How much of the opaque fill's color the picked tint takes over, in percent. */
    static final int TINT_SHARE = 35;
    /** How much tint sits over the blurred backdrop, out of 255. */
    static final int GLASS_TINT = 0x40;
    /** How much the glass magnifies the backdrop around its middle, so content near the rim bends inward like a lens. */
    static float REFRACTION = 1.06f;
    /** The rim light along the top-left to bottom-right edge, in pixels per dp. */
    static final float EDGE_DP = 1.4f;
    /** The softer glow just inside the rim, in pixels per dp. */
    static final float INNER_GLOW_DP = 3.5f;
    /** Whether this phone can blur without the CPU. Tests answer for themselves. */
    static BooleanSupplier blurs = () -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;

    /** The pills already listened to, so one view gets one set of listeners. */
    private static final Set<View> watched = Collections.newSetFromMap(new WeakHashMap<>());

    private SeeThroughTabBar() {}

    /** One of the pill's colors, as Messenger read it back to paint it. */
    public static int color(int color) {
        try {
            if (!Settings.enabled(KEY)) return color;
            // The pill's fill is opaque; the hairline and shadows are not, so the tint leaves them alone.
            int base = (color >>> 24) >= 0xF0 ? mix(color, tintColour(), TINT_SHARE) : color;
            return withAlpha(base, keeps(picked()));
        } catch (RuntimeException | LinkageError error) {
            Settings.hookFailed(KEY, "Can't make the tab bar see-through", error);
            return color;
        }
    }

    /**
     * The pill's view, as its paint sets the shadow. With Frosted picked on a phone that blurs, the chats behind it show
     * through blurred and tinted. Any other level, the switch off, Pause or safe mode takes a blur this put in back out.
     */
    public static void pill(View view) {
        try {
            if (view == null) return;
            Drawable now = view.getBackground();
            // The blur's render node needs Android 12; blurs says the same, but a test can swap blurs out.
            if (!frosts() || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                if (now instanceof Frost) view.setBackground(null);
                return;
            }
            if (now instanceof Frost) return;
            if (now != null) throw new IllegalStateException("the tab bar draws a background of its own");
            Frost frost = new Frost(view);
            view.setBackground(frost);
            watch(view);
            View behind = frost.behind();
            Log.i("HushMessenger", KEY + ": frosted over " + (behind == null ? "nothing yet" : behind.getClass().getName()));
        } catch (RuntimeException | LinkageError error) {
            Settings.hookFailed(KEY, "Can't blur behind the tab bar", error);
        }
    }

    /** Whether the pill gets the blur now: Frosted picked, the switch in use and a phone that blurs. */
    static boolean frosts() {
        return Settings.enabled(KEY) && FROSTED.equals(picked()) && blurs.getAsBoolean();
    }

    /** The color with [percent] of its own alpha, rounded, and its red, green and blue as they were. */
    static int withAlpha(int color, int percent) {
        int alpha = Math.round((color >>> 24) * percent / 100f);
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    /** [color]'s red, green and blue moved [share] percent toward [tint]'s, the alpha kept as it was. */
    static int mix(int color, int tint, int share) {
        if ((tint >>> 24) == 0) return color;
        int keep = 100 - share;
        int red = (((color >> 16) & 0xFF) * keep + ((tint >> 16) & 0xFF) * share) / 100;
        int green = (((color >> 8) & 0xFF) * keep + ((tint >> 8) & 0xFF) * share) / 100;
        int blue = ((color & 0xFF) * keep + (tint & 0xFF) * share) / 100;
        return (color & 0xFF000000) | (red << 16) | (green << 8) | blue;
    }

    /** The saved level, or [FROSTED] when nothing or something unknown is saved. */
    static String picked() {
        String saved = Settings.preferences == null ? null : Settings.preferences.getString(LEVEL, null);
        for (String level : LEVELS) if (level.equals(saved)) return level;
        return FROSTED;
    }

    /** The saved tint, or [DEFAULT_TINT] when nothing or something unknown is saved. */
    static String tint() {
        String saved = Settings.preferences == null ? null : Settings.preferences.getString(TINT, null);
        for (String tint : TINTS) if (tint.equals(saved)) return tint;
        return DEFAULT_TINT;
    }

    /** The picked tint's color, or clear when nothing matches. */
    static int tintColour() {
        String picked = tint();
        for (int i = 0; i < TINTS.length; i++) if (TINTS[i].equals(picked)) return TINT_COLOURS[i];
        return TINT_COLOURS[0];
    }

    /** A level's share of each color's alpha. Frosted lets a little more through where its blur is under it. */
    static int keeps(String level) {
        if (FROSTED.equals(level) && blurs.getAsBoolean()) return FROST_KEEP;
        for (int i = 0; i < LEVELS.length; i++) if (LEVELS[i].equals(level)) return KEEPS[i];
        return keeps(FROSTED);
    }

    /** The pill draws again whenever what's behind it scrolls or moves, so its blur keeps up with the chats. */
    private static void watch(View pill) {
        if (!watched.add(pill)) return;
        ViewTreeObserver.OnScrollChangedListener onScroll = () -> redraw(pill);
        ViewTreeObserver.OnGlobalLayoutListener onLayout = () -> redraw(pill);
        pill.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View attached) {
                attached.getViewTreeObserver().addOnScrollChangedListener(onScroll);
                attached.getViewTreeObserver().addOnGlobalLayoutListener(onLayout);
            }

            @Override public void onViewDetachedFromWindow(View detached) {
                detached.getViewTreeObserver().removeOnScrollChangedListener(onScroll);
                detached.getViewTreeObserver().removeOnGlobalLayoutListener(onLayout);
            }
        });
        if (pill.isAttachedToWindow()) {
            pill.getViewTreeObserver().addOnScrollChangedListener(onScroll);
            pill.getViewTreeObserver().addOnGlobalLayoutListener(onLayout);
        }
    }

    private static void redraw(View pill) {
        if (pill.getBackground() instanceof Frost) pill.invalidate();
    }

    /**
     * The view drawn under [pill] where it sits: walking out from the pill, the nearest view drawn before it that holds
     * the pill's middle, a view with views inside it ahead of one without, so the chats' page wins over a bare backdrop.
     * Null when nothing is under it yet.
     */
    static View behindOf(View pill) {
        int[] at = new int[2];
        pill.getLocationOnScreen(at);
        int x = at[0] + pill.getWidth() / 2, y = at[1] + pill.getHeight() / 2;
        View child = pill;
        for (ViewParent parent = pill.getParent(); parent instanceof ViewGroup; child = (View) parent, parent = parent.getParent()) {
            ViewGroup group = (ViewGroup) parent;
            View plain = null;
            for (int i = group.indexOfChild(child) - 1; i >= 0; i--) {
                View below = group.getChildAt(i);
                if (below.getVisibility() != View.VISIBLE || !holds(below, x, y)) continue;
                if (below instanceof ViewGroup && ((ViewGroup) below).getChildCount() > 0) return below;
                if (plain == null) plain = below;
            }
            if (plain != null) return plain;
        }
        return null;
    }

    private static boolean holds(View view, int x, int y) {
        if (view.getWidth() <= 0 || view.getHeight() <= 0) return false;
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        return x >= at[0] && x < at[0] + view.getWidth() && y >= at[1] && y < at[1] + view.getHeight();
    }

    /**
     * The pill's background with Frosted on: the view behind it, blurred and bent through a slight lens so the edges
     * refract what scrolls under them, inside the pill's own rounded outline. The picked tint sits over the blur and
     * specular highlights trace the rim like liquid glass, so the corners stay clear and the fill Messenger draws on top
     * colours it. Another tab's page under the pill gets a glass of its own.
     */
    @TargetApi(Build.VERSION_CODES.S)
    static final class Frost extends Drawable {
        private final WeakReference<View> pill;
        private final float density;
        private WeakReference<View> behind = new WeakReference<>(null);
        private Drawable backdrop;
        private final Outline outline = new Outline();
        private final Rect box = new Rect();
        private final RectF rim = new RectF();
        private final Path shape = new Path();
        private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Frost(View pill) {
            this.pill = new WeakReference<>(pill);
            density = pill.getResources().getDisplayMetrics().density;
        }

        /** The view behind the pill, looked up on every draw, with a new blur when it's another view than last time. */
        View behind() {
            View view = pill.get();
            if (view == null) return null;
            View source = behindOf(view);
            if (source != null && source == behind.get() && backdrop != null) return source;
            behind = new WeakReference<>(source);
            backdrop = source == null ? null
                : new IosBars.Backdrop(source, view, view.getResources().getDisplayMetrics().density * IosBars.RADIUS_DP, null);
            return source;
        }

        @Override public void draw(Canvas canvas) {
            View view = pill.get();
            ViewOutlineProvider provider = view == null ? null : view.getOutlineProvider();
            if (provider == null || behind() == null || backdrop == null) return;
            try {
                outline.setEmpty();
                provider.getOutline(view, outline);
                if (!outline.getRect(box) || box.isEmpty()) return;
                float radius = Math.max(0f, outline.getRadius());
                shape.reset();
                shape.addRoundRect(box.left, box.top, box.right, box.bottom, radius, radius, Path.Direction.CW);
                int saved = canvas.save();
                try {
                    canvas.clipPath(shape);
                    backdrop.setBounds(getBounds());
                    // The magnification is centred, so the middle of the bar stays put and only the content near the
                    // rim is pulled in and bent, the way a thick glass lens refracts what sits behind its edge.
                    int lens = canvas.save();
                    try {
                        canvas.scale(REFRACTION, REFRACTION, box.exactCenterX(), box.exactCenterY());
                        backdrop.draw(canvas);
                    } finally {
                        canvas.restoreToCount(lens);
                    }
                    int tint = tintColour();
                    if ((tint >>> 24) != 0) {
                        tintPaint.setColor((GLASS_TINT << 24) | (tint & 0x00FFFFFF));
                        canvas.drawPath(shape, tintPaint);
                    }
                    drawRim(canvas, radius);
                } finally {
                    canvas.restoreToCount(saved);
                }
            } catch (RuntimeException error) {
                Settings.hookFailedPrivately(KEY, "Can't blur behind the tab bar", error);
            }
        }

        /**
         * The liquid-glass edge: a bright rim that catches light at the top-left and a dimmer return at the bottom-right,
         * plus a soft inner glow just inside it. Both follow the pill's own rounded outline and stay inside the clip.
         */
        private void drawRim(Canvas canvas, float radius) {
            float rimWidth = Math.max(1f, density * EDGE_DP);
            float inset = rimWidth / 2f;
            rim.set(box.left + inset, box.top + inset, box.right - inset, box.bottom - inset);
            if (rim.width() <= 0f || rim.height() <= 0f) return;
            float round = Math.max(0f, radius - inset);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(rimWidth);
            rimPaint.setShader(new LinearGradient(box.left, box.top, box.right, box.bottom,
                new int[] {0xE6FFFFFF, 0x66FFFFFF, 0x14FFFFFF, 0x8CFFFFFF},
                new float[] {0f, 0.3f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rim, round, round, rimPaint);
            rimPaint.setShader(null);

            float glowWidth = Math.max(rimWidth * 2f, density * INNER_GLOW_DP);
            inset = glowWidth / 2f;
            rim.set(box.left + inset, box.top + inset, box.right - inset, box.bottom - inset);
            if (rim.width() <= 0f || rim.height() <= 0f) return;
            round = Math.max(0f, radius - inset);
            glowPaint.setStyle(Paint.Style.STROKE);
            glowPaint.setStrokeWidth(glowWidth);
            glowPaint.setShader(new LinearGradient(box.left, box.top, box.right, box.bottom,
                new int[] {0x38FFFFFF, 0x0DFFFFFF, 0x00FFFFFF, 0x24FFFFFF},
                new float[] {0f, 0.32f, 0.64f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rim, round, round, glowPaint);
            glowPaint.setShader(null);
        }

        @Override public void setAlpha(int alpha) { }

        @Override public void setColorFilter(android.graphics.ColorFilter filter) { }

        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }
}
