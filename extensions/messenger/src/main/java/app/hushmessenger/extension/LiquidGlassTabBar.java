package app.hushmessenger.extension;

import android.annotation.TargetApi;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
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
 * #280 Liquid Glass tab bar. The bottom tab bar's pill gets iOS-style Liquid Glass: a blur of the
 * chats behind it, a bright edge highlight along its top rim, and an adjustable tint over the
 * whole pill. The tint level is saved under [TINT] and picked up by [color] and [pill].
 *
 * <p>The switch starts ON, so a freshly patched Messenger already shows the glass bar until the
 * user turns it off. The tint defaults to [DEFAULT_TINT] (a light, subtle glass tint).
 *
 * <p>The pill's paint calls [color] with each of the three colors as Messenger reads them back to
 * paint the pill. [color] answers with the glass color: the original hue, the tint mixed in, and
 * reduced alpha so the chats show through. Right before the pill sets its shadow, [pill] receives
 * the pill's view and installs the glass background — a blurred backdrop cut to the pill's rounded
 * outline, plus an edge-highlight gradient along the top. Public, since the call comes from
 * Messenger's own package.
 */
public final class LiquidGlassTabBar {
    static final String KEY = "liquid_glass_tab_bar";
    /** Whether the glass bar is on. Saved as true, so it starts ON. */
    static final String ENABLED = "liquid_glass_tab_bar_enabled";
    /** The tint level picked, one of [TINT_LEVELS]. Nothing saved means [DEFAULT_TINT]. */
    static final String TINT = "liquid_glass_tab_bar_tint";
    /** The tint levels, from lightest to strongest. */
    static final String[] TINT_LEVELS = {"none", "light", "medium", "strong"};
    /** How much of the tint color is mixed in, out of 255, by [TINT_LEVELS]. */
    static final int[] TINT_STRENGTHS = {0, 60, 120, 180};
    static final String DEFAULT_TINT = "light";
    /** The tint color, a cool glass cyan-blue. */
    static final int TINT_COLOR = 0xFF4FC3F7;
    /** How much of each color's own alpha [color] keeps, out of 100. */
    static final int ALPHA_KEEP = 55;
    /** Whether this phone can blur without the CPU. */
    static BooleanSupplier blurs = () -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;

    /** The pills already listened to, so one view gets one set of listeners. */
    private static final Set<View> watched = Collections.newSetFromMap(new WeakHashMap<>());

    private LiquidGlassTabBar() {}

    /** One of the pill's colors, as Messenger read it back to paint it. */
    public static int color(int color) {
        try {
            if (!enabled()) return color;
            return tinted(color, ALPHA_KEEP);
        } catch (RuntimeException | LinkageError error) {
            Settings.hookFailed(KEY, "Can't make the tab bar Liquid Glass", error);
            return color;
        }
    }

    /**
     * The pill's view, as its paint sets the shadow. Installs the glass background: the chats
     * behind blurred, cut to the pill's rounded outline, with an edge highlight along the top rim
     * and the tint over it. The see-through fill Messenger draws lands on top.
     */
    public static void pill(View view) {
        try {
            if (view == null) return;
            if (!enabled()) return;
            Drawable now = view.getBackground();
            if (now instanceof Glass) return;
            if (now != null) throw new IllegalStateException("the tab bar draws a background of its own");
            Glass glass = new Glass(view);
            view.setBackground(glass);
            watch(view);
            View behind = glass.behind();
            Log.i("HushMessenger", KEY + ": glass over " + (behind == null ? "nothing yet" : behind.getClass().getName()));
        } catch (RuntimeException | LinkageError error) {
            Settings.hookFailed(KEY, "Can't put Liquid Glass behind the tab bar", error);
        }
    }

    /** Whether the glass bar is active now: the switch on and the preference saved as on. */
    static boolean enabled() {
        try {
            if (Settings.preferences == null) return true; // starts ON until the user turns it off
            return Settings.preferences.getBoolean(ENABLED, true);
        } catch (RuntimeException error) {
            return true;
        }
    }

    /** The saved tint level, or [DEFAULT_TINT] when nothing or something unknown is saved. */
    static String pickedTint() {
        try {
            String saved = Settings.preferences == null ? null : Settings.preferences.getString(TINT, null);
            for (String level : TINT_LEVELS) if (level.equals(saved)) return level;
            return DEFAULT_TINT;
        } catch (RuntimeException error) {
            return DEFAULT_TINT;
        }
    }

    /** The tint strength for the saved level, out of 255. */
    static int tintStrength() {
        for (int i = 0; i < TINT_LEVELS.length; i++) if (TINT_LEVELS[i].equals(pickedTint())) return TINT_STRENGTHS[i];
        return TINT_STRENGTHS[1]; // light
    }

    /**
     * The color with [percent] of its own alpha and the tint mixed in: each channel is pulled
     * toward the glass tint color by the saved strength, then alpha is reduced so the chats show
     * through.
     */
    static int tinted(int color, int percent) {
        int strength = tintStrength();
        if (strength == 0) {
            int alpha = Math.round((color >>> 24) * percent / 100f);
            return (alpha << 24) | (color & 0x00FFFFFF);
        }
        int srcR = (color >>> 16) & 0xFF;
        int srcG = (color >>> 8) & 0xFF;
        int srcB = color & 0xFF;
        int dstR = (TINT_COLOR >>> 16) & 0xFF;
        int dstG = (TINT_COLOR >>> 8) & 0xFF;
        int dstB = TINT_COLOR & 0xFF;
        int outR = srcR + ((dstR - srcR) * strength / 255);
        int outG = srcG + ((dstG - srcG) * strength / 255);
        int outB = srcB + ((dstB - srcB) * strength / 255);
        int alpha = Math.round((color >>> 24) * percent / 100f);
        return (alpha << 24) | (outR << 16) | (outG << 8) | outB;
    }

    /** The pill draws again whenever what's behind it scrolls or moves, so its glass keeps up. */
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
        if (pill.getBackground() instanceof Glass) pill.invalidate();
    }

    /** The view drawn under [pill] where it sits: walking out from the pill, the nearest view drawn
     * before it that holds the pill's middle, a view with views inside it ahead of one without. */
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
     * The pill's background with Liquid Glass on: the view behind it blurred, inside the pill's own
     * rounded outline, with an edge-highlight gradient along the top rim. The fill Messenger draws
     * on top tints it.
     */
    @TargetApi(Build.VERSION_CODES.S)
    static final class Glass extends Drawable {
        private final WeakReference<View> pill;
        private WeakReference<View> behind = new WeakReference<>(null);
        private Drawable backdrop;
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Outline outline = new Outline();
        private final Rect box = new Rect();
        private final Path shape = new Path();
        private float density;

        Glass(View pill) {
            this.pill = new WeakReference<>(pill);
            this.density = pill.getResources().getDisplayMetrics().density;
            int highlight = Math.round(2f * density);
            edge.setStrokeWidth(highlight);
            edge.setStyle(Paint.Style.STROKE);
            edge.setColor(0x80FFFFFF); // soft white edge
        }

        /** The view behind the pill, looked up on every draw, with a new blur when it changes. */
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
            if (view == null) return;
            ViewOutlineProvider provider = view.getOutlineProvider();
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
                    // Blurred backdrop of whatever is behind the pill.
                    backdrop.setBounds(getBounds());
                    backdrop.draw(canvas);
                    // Edge highlight along the top rim: a soft white line just inside the top edge.
                    float cx = box.centerX();
                    float top = box.top + outline.getRadius() / 2f;
                    float halfW = box.width() / 2f - outline.getRadius();
                    canvas.drawRoundRect(
                        box.left + outline.getRadius(), top,
                        box.right - outline.getRadius(), top + edge.getStrokeWidth(),
                        outline.getRadius() / 2f, outline.getRadius() / 2f, edge);
                } finally {
                    canvas.restoreToCount(saved);
                }
            } catch (RuntimeException error) {
                Settings.hookFailedPrivately(KEY, "Can't draw Liquid Glass edge highlight", error);
            }
        }

        @Override public void setAlpha(int alpha) { }

        @Override public void setColorFilter(android.graphics.ColorFilter filter) { }

        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }
}
