package app.hushmessenger.extension;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowToast;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** #194: the floating tab bar's pill keeps part of its alpha, by the level picked under See-through tab bar. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class SeeThroughTabBarTest {
    /** 588's dark pill fill, its hairline and its shadow. */
    private static final int FILL = 0xFF242526, EDGE = 0x1FFFFFFF, SHADOW = 0x33000000;
    /** The pill's size and the solid color the chats' page sits on. */
    private static final int PILL_WIDTH = 200, PILL_HEIGHT = 60, PAGE = 0xFF0A0B0C;
    private static final BooleanSupplier STOCK = SeeThroughTabBar.blurs;
    private static final float STOCK_REFRACTION = SeeThroughTabBar.REFRACTION;

    private ActivityController<Activity> screen;
    private FrameLayout chats;
    private View backdrop;
    private FrameLayout pill;

    @Before public void reset() {
        Settings.initialize(RuntimeEnvironment.getApplication());
        Settings.preferences.edit().clear().commit();
        Settings.hookErrors.clear();
        Settings.activeAt.clear();
        CrashGuard.resetForTests();
        SeeThroughTabBar.blurs = () -> true;
        SeeThroughTabBar.REFRACTION = STOCK_REFRACTION;
    }

    @After public void close() {
        SeeThroughTabBar.blurs = STOCK;
        SeeThroughTabBar.REFRACTION = STOCK_REFRACTION;
        if (screen != null) screen.pause().stop().destroy();
    }

    /**
     * A tab screen like 588's: the chats' page with its rows, a bare view also under the pill, then the floating pill on
     * top, a view group whose fill a child draws, with a rounded outline and no background.
     */
    private void openTabs() {
        screen = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = screen.get();
        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(PAGE);
        chats = new FrameLayout(activity);
        chats.addView(new View(activity), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 120));
        root.addView(chats, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop = new View(activity);
        root.addView(backdrop, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pill = new FrameLayout(activity);
        pill.addView(new View(activity), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pill.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), view.getHeight() / 2f);
            }
        });
        root.addView(pill, new FrameLayout.LayoutParams(PILL_WIDTH, PILL_HEIGHT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        activity.setContentView(root);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
    }

    private void pick(boolean on, String level) {
        Settings.preferences.edit().putBoolean(SeeThroughTabBar.KEY, on).putString(SeeThroughTabBar.LEVEL, level).commit();
    }

    private static Bitmap drawFrost(Drawable frost) {
        Bitmap drawn = Bitmap.createBitmap(PILL_WIDTH, PILL_HEIGHT, Bitmap.Config.ARGB_8888);
        frost.setBounds(0, 0, PILL_WIDTH, PILL_HEIGHT);
        frost.draw(new Canvas(drawn));
        return drawn;
    }

    private static int luminance(int color) {
        return Math.round(0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color));
    }

    @Test public void freshInstallStartsOnWithFrostedGlassAndBlueTint() {
        assertEquals("frosted", SeeThroughTabBar.picked());
        assertEquals("blue", SeeThroughTabBar.tint());
        assertTrue(Settings.enabled(SeeThroughTabBar.KEY));
        assertTrue(SeeThroughTabBar.frosts());
    }

    @Test public void offThePillKeepsMessengersColors() {
        Settings.preferences.edit().putBoolean(SeeThroughTabBar.KEY, false).commit();
        for (int color : new int[] {FILL, EDGE, SHADOW}) assertEquals(color, SeeThroughTabBar.color(color));
    }

    @Test public void onEachColorKeepsTheLevelsShareOfItsOwnAlpha() {
        Settings.preferences.edit().putBoolean(SeeThroughTabBar.KEY, true).putString(SeeThroughTabBar.TINT, "clear").commit();
        // Nothing picked is Frosted, 75%: 255 to 191, 0x1F to 23 and 0x33 to 38, the color itself untouched.
        assertEquals(0xBF242526, SeeThroughTabBar.color(FILL));
        assertEquals(0x17FFFFFF, SeeThroughTabBar.color(EDGE));
        assertEquals(0x26000000, SeeThroughTabBar.color(SHADOW));
        // Frosted keeps 75% over its blur (255 to 191), the rest 70, 50 and 30.
        int[] fills = {0xBF242526, 0xB3242526, 0x80242526, 0x4D242526};
        for (int i = 0; i < SeeThroughTabBar.LEVELS.length; i++) {
            Settings.preferences.edit().putString(SeeThroughTabBar.LEVEL, SeeThroughTabBar.LEVELS[i]).commit();
            assertEquals(SeeThroughTabBar.LEVELS[i], fills[i], SeeThroughTabBar.color(FILL));
        }
        // A phone that can't blur keeps Frosted the most solid, 85%: 255 to 217.
        SeeThroughTabBar.blurs = () -> false;
        Settings.preferences.edit().putString(SeeThroughTabBar.LEVEL, "frosted").commit();
        assertEquals(0xD9242526, SeeThroughTabBar.color(FILL));
        // A level this build doesn't know reads as Frosted.
        SeeThroughTabBar.blurs = () -> true;
        Settings.preferences.edit().putString(SeeThroughTabBar.LEVEL, "glass").commit();
        assertEquals(0xBF242526, SeeThroughTabBar.color(FILL));
        assertEquals("a clear color stays clear", 0x00FFFFFF, SeeThroughTabBar.color(0x00FFFFFF));
    }

    @Test public void pickedTintColoursTheOpaqueFillButNotTheHairlineOrShadow() {
        Settings.preferences.edit().putBoolean(SeeThroughTabBar.KEY, true).putString(SeeThroughTabBar.TINT, "blue").commit();
        // Blue takes 35% of the opaque fill's color (24,37,38 to 1a,46,71), then Frosted keeps 75% alpha.
        assertEquals(0xBF1A4671, SeeThroughTabBar.color(FILL));
        assertEquals(0x17FFFFFF, SeeThroughTabBar.color(EDGE));
        assertEquals(0x26000000, SeeThroughTabBar.color(SHADOW));
        Settings.preferences.edit().putString(SeeThroughTabBar.TINT, "violet").commit();
        assertEquals(0xBF423A71, SeeThroughTabBar.color(FILL));
        Settings.preferences.edit().putString(SeeThroughTabBar.TINT, "clear").commit();
        assertEquals(0xBF242526, SeeThroughTabBar.color(FILL));
        // A tint this build doesn't know reads as Blue.
        Settings.preferences.edit().putString(SeeThroughTabBar.TINT, "rainbow").commit();
        assertEquals(0xBF1A4671, SeeThroughTabBar.color(FILL));
    }

    @Test public void pausedOrInSafeModeThePillIsMessengers() {
        Settings.preferences.edit().putBoolean(SeeThroughTabBar.KEY, true).putBoolean("paused", true).commit();
        assertEquals(FILL, SeeThroughTabBar.color(FILL));
    }

    @Test public void theLevelsSitUnderTheSwitchAndATapSavesOne() {
        String[] spec = null;
        for (String[] control : SettingsActivity.CONTROLS) if (SeeThroughTabBar.KEY.equals(control[0])) spec = control;
        assertNotNull(spec);
        assertEquals("tab_bar", spec[3]);
        assertTrue(spec[2].contains("Restart Messenger to see the change."));
        try (var screen = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            View root = screen.get().getWindow().getDecorView();
            RadioGroup group = root.findViewWithTag("see_through_tab_bar_choices");
            assertNotNull(group);
            View row = root.findViewWithTag(SeeThroughTabBar.KEY);
            assertSame("inside the switch's block", ((View) row.getParent()).getParent(), group.getParent());
            assertEquals(SeeThroughTabBar.LEVELS.length, group.getChildCount());
            RadioButton frosted = root.findViewWithTag(SeeThroughTabBar.LEVEL + "_frosted");
            assertTrue("Frosted shows until one is picked", frosted.isChecked());
            RadioButton clear = root.findViewWithTag(SeeThroughTabBar.LEVEL + "_clear");
            assertEquals("Most see-through", clear.getText().toString());
            clear.performClick();
            assertEquals("clear", Settings.preferences.getString(SeeThroughTabBar.LEVEL, null));
            assertTrue(clear.isChecked());
            assertFalse(frosted.isChecked());
            assertEquals("Most see-through shows once Messenger restarts", ShadowToast.getTextOfLatestToast());

            RadioGroup tints = root.findViewWithTag("see_through_tab_bar_tint_choices");
            assertNotNull(tints);
            assertEquals(SeeThroughTabBar.TINTS.length, tints.getChildCount());
            RadioButton blue = root.findViewWithTag(SeeThroughTabBar.TINT + "_blue");
            assertTrue("Blue shows until one is picked", blue.isChecked());
            RadioButton violet = root.findViewWithTag(SeeThroughTabBar.TINT + "_violet");
            assertEquals("Violet", violet.getText().toString());
            violet.performClick();
            assertEquals("violet", Settings.preferences.getString(SeeThroughTabBar.TINT, null));
            assertTrue(violet.isChecked());
            assertFalse(blue.isChecked());
            assertEquals("Violet tint shows once Messenger restarts", ShadowToast.getTextOfLatestToast());
        }
    }

    /** #277: Frosted puts the chats' page, blurred, behind the pill, cut to its rounded outline. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test public void frostedBlursTheChatsBehindThePillInsideItsOutline() {
        pick(true, "frosted");
        openTabs();
        SeeThroughTabBar.pill(pill);
        Drawable frost = pill.getBackground();
        assertTrue(frost instanceof SeeThroughTabBar.Frost);
        assertSame("the page with the chats on it, over the bare view nearer the pill", chats, ((SeeThroughTabBar.Frost) frost).behind());
        assertFalse(Settings.hookErrors.containsKey(SeeThroughTabBar.KEY));

        SeeThroughTabBar.pill(pill);
        assertSame("the next paint keeps the blur it has", frost, pill.getBackground());

        Bitmap drawn = Bitmap.createBitmap(PILL_WIDTH, PILL_HEIGHT, Bitmap.Config.ARGB_8888);
        frost.setBounds(0, 0, PILL_WIDTH, PILL_HEIGHT);
        frost.draw(new Canvas(drawn));
        int tinted = drawn.getPixel(PILL_WIDTH / 2, PILL_HEIGHT / 2);
        assertNotEquals("the default blue tint colours the blurred glass", PAGE, tinted);
        assertEquals("the page's red stays, the blue tint raises green and blue", PAGE & 0xFF0000, tinted & 0xFF0000);
        assertTrue("green rises", ((tinted >> 8) & 0xFF) > ((PAGE >> 8) & 0xFF));
        assertTrue("blue rises", (tinted & 0xFF) > (PAGE & 0xFF));
        assertEquals("the rounded corners stay clear", 0, drawn.getPixel(0, 0));
        assertEquals(0, drawn.getPixel(PILL_WIDTH - 1, PILL_HEIGHT - 1));

        Settings.preferences.edit().putString(SeeThroughTabBar.TINT, "clear").commit();
        Bitmap clear = drawFrost(frost);
        assertEquals("Clear leaves the blur on the page's own color", PAGE, clear.getPixel(PILL_WIDTH / 2, PILL_HEIGHT / 2));
    }

    /**
     * Liquid glass beyond the blur: a specular highlight catches the top rim, and the backdrop is magnified through the
     * glass so content just outside the pill bends into its edge (the refraction). Native graphics so the pixels are real.
     */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test public void liquidGlassHighlightsItsRimAndRefractsTheBackdropAtItsEdge() {
        Settings.preferences.edit().putString(SeeThroughTabBar.TINT, "clear").commit();
        pick(true, "frosted");
        openTabs();
        Paint red = new Paint();
        red.setColor(0xFFFF2200);
        View stripes = new View(screen.get()) {
            @Override protected void onDraw(Canvas canvas) {
                canvas.drawColor(0xFF0055FF);
                // A red band across the pill's left edge, so the lens moves where red ends inside the glass.
                int left = pill.getLeft();
                canvas.drawRect(left - 30, 0, left + 12, getHeight(), red);
            }
        };
        chats.addView(stripes, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Let the new stripe layer take its place under the pill before the glass draws it.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        assertTrue(stripes.getWidth() > 0 && stripes.getHeight() > 0);

        SeeThroughTabBar.pill(pill);
        Drawable frost = pill.getBackground();
        assertTrue(frost instanceof SeeThroughTabBar.Frost);

        Bitmap glass = drawFrost(frost);
        int centre = glass.getPixel(PILL_WIDTH / 2, PILL_HEIGHT / 2);
        int rim = glass.getPixel(PILL_WIDTH / 2, 1);
        assertTrue("the rim catches a specular highlight", luminance(rim) > luminance(centre) + 12);
        assertEquals("the rounded corner stays clear", 0, glass.getPixel(0, 0));

        SeeThroughTabBar.REFRACTION = 1f;
        Bitmap flat = drawFrost(frost);
        SeeThroughTabBar.REFRACTION = STOCK_REFRACTION;
        Bitmap bent = drawFrost(frost);
        int changed = 0;
        for (int x = 4; x < 16; x++) for (int y = 24; y < 36; y++) if (flat.getPixel(x, y) != bent.getPixel(x, y)) changed++;
        assertTrue("the lens bends the chats into the left edge", changed > 0);
    }

    @Test public void anotherLevelOrTheSwitchOffTakesTheBlurBackOut() {
        pick(true, "frosted");
        openTabs();
        SeeThroughTabBar.pill(pill);
        assertTrue(pill.getBackground() instanceof SeeThroughTabBar.Frost);
        pick(true, "light");
        SeeThroughTabBar.pill(pill);
        assertNull(pill.getBackground());

        pick(true, "frosted");
        SeeThroughTabBar.pill(pill);
        assertTrue(pill.getBackground() instanceof SeeThroughTabBar.Frost);
        pick(false, "frosted");
        SeeThroughTabBar.pill(pill);
        assertNull(pill.getBackground());

        pick(true, "frosted");
        Settings.preferences.edit().putBoolean("paused", true).commit();
        SeeThroughTabBar.pill(pill);
        assertNull("Pause leaves the pill as Messenger draws it", pill.getBackground());
    }

    @Test public void aPhoneThatCantBlurGetsNoBlur() {
        SeeThroughTabBar.blurs = () -> false;
        pick(true, "frosted");
        openTabs();
        SeeThroughTabBar.pill(pill);
        assertNull(pill.getBackground());
        assertFalse(Settings.hookErrors.containsKey(SeeThroughTabBar.KEY));
    }

    /** A pill that paints a background of its own on some build is left with it, and the failure is recorded. */
    @Test public void aPillWithABackgroundOfItsOwnIsLeftAlone() {
        pick(true, "frosted");
        openTabs();
        ColorDrawable own = new ColorDrawable(FILL);
        pill.setBackground(own);
        SeeThroughTabBar.pill(pill);
        assertSame(own, pill.getBackground());
        assertTrue(Settings.hookErrors.containsKey(SeeThroughTabBar.KEY));
    }

    @Test public void withNothingUnderThePillYetTheBlurWaitsForIt() {
        pick(true, "frosted");
        openTabs();
        chats.setVisibility(View.GONE);
        backdrop.setVisibility(View.GONE);
        SeeThroughTabBar.pill(pill);
        SeeThroughTabBar.Frost frost = (SeeThroughTabBar.Frost) pill.getBackground();
        assertNull(frost.behind());
        backdrop.setVisibility(View.VISIBLE);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        assertSame("a bare view is used when it's all there is", backdrop, frost.behind());
    }

    @Test public void aBackupCarriesTheLevelAndTintOnlyWithTheSwitch() {
        Settings.preferences.edit().putBoolean(SeeThroughTabBar.KEY, true).putString(SeeThroughTabBar.LEVEL, "frosted")
            .putString(SeeThroughTabBar.TINT, "violet").commit();
        String backup = ChoiceCodec.encode(Settings.preferences, Set.of(SeeThroughTabBar.KEY));
        assertEquals(Map.of("paused", false, SeeThroughTabBar.KEY, true, SeeThroughTabBar.LEVEL, "frosted",
            SeeThroughTabBar.TINT, "violet"), ChoiceCodec.parse(backup));
        assertFalse(ChoiceCodec.encode(Settings.preferences, Set.of("stories")).contains(SeeThroughTabBar.LEVEL));
        assertFalse(ChoiceCodec.encode(Settings.preferences, Set.of("stories")).contains(SeeThroughTabBar.TINT));
    }
}
