package app.hushmessenger.extension;

import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/**
 * The Liquid Glass tab bar switch (#280) and the tint level beneath it. The switch starts ON, so a
 * freshly patched Messenger already shows the glass bar. A tint pick saves the moment it's tapped;
 * the bar redraws once Messenger repaints the pill.
 */
final class LiquidGlassTabBarRow {
    private final SettingsActivity page;
    private final CheckBox glassSwitch;
    private final RadioGroup tintGroup;
    private final List<RadioButton> choices = new ArrayList<>();

    LiquidGlassTabBarRow(SettingsActivity page) {
        this.page = page;
        this.glassSwitch = new CheckBox(page);
        this.tintGroup = new RadioGroup(page);
    }

    void addTo(LinearLayout content) {
        // The on/off switch, checked by default since the glass starts on.
        glassSwitch.setText(page.text.get("liquid_glass_tab_bar"));
        glassSwitch.setChecked(LiquidGlassTabBar.enabled());
        glassSwitch.setOnClickListener(clicked -> {
            boolean now = glassSwitch.isChecked();
            if (Settings.preferences != null) {
                Settings.preferences.edit().putBoolean(LiquidGlassTabBar.ENABLED, now).apply();
            }
            tintGroup.setVisibility(now ? View.VISIBLE : View.GONE);
            page.feedback(now ? page.text.get("liquid_glass_tab_bar_on")
                : page.text.get("liquid_glass_tab_bar_off"), Toast.LENGTH_SHORT);
        });
        page.ui.add(content, glassSwitch, 0);

        // The tint level radio buttons, shown only while the glass is on.
        tintGroup.setTag("liquid_glass_tab_bar_choices");
        tintGroup.setOrientation(LinearLayout.VERTICAL);
        for (String level : LiquidGlassTabBar.TINT_LEVELS) {
            String key = LiquidGlassTabBar.TINT + "_" + level;
            RadioButton choice = page.radio(key, page.text.get("liquid_glass_tab_bar_" + level));
            choice.setChecked(key.equals(LiquidGlassTabBar.TINT + "_" + LiquidGlassTabBar.pickedTint()));
            choice.setOnClickListener(clicked -> pick(level));
            tintGroup.addView(choice, new RadioGroup.LayoutParams(-1, -2));
            choices.add(choice);
        }
        tintGroup.setVisibility(LiquidGlassTabBar.enabled() ? View.VISIBLE : View.GONE);
        page.ui.add(content, tintGroup, 4);
        page.ui.add(content, page.ui.text(page.text.get("liquid_glass_tab_bar_help"), 13, page.ui.muted, false), 8);
    }

    /** Refreshes the switch and tint choices after the saved state changes. */
    void fill() {
        glassSwitch.setChecked(LiquidGlassTabBar.enabled());
        boolean on = LiquidGlassTabBar.enabled();
        tintGroup.setVisibility(on ? View.VISIBLE : View.GONE);
        for (RadioButton choice : choices) {
            String key = LiquidGlassTabBar.TINT + "_" + choice.getTag();
            choice.setChecked(key.equals(LiquidGlassTabBar.TINT + "_" + LiquidGlassTabBar.pickedTint()));
        }
    }

    private void pick(String level) {
        if (Settings.preferences != null) {
            Settings.preferences.edit().putString(LiquidGlassTabBar.TINT, level).apply();
        }
        fill();
        page.feedback(page.text.get("liquid_glass_tab_bar_picked",
            page.text.get("liquid_glass_tab_bar_" + level)), Toast.LENGTH_SHORT);
    }
}
