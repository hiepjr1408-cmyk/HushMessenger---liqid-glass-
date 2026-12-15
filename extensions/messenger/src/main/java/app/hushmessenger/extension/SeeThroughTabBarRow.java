package app.hushmessenger.extension;

import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/**
 * The levels and glass tints under Liquid glass tab bar (#194), the most solid level first. Until one is picked
 * Frosted is checked, since that's what the switch uses, and Blue is the tint until another is picked. Both save the
 * moment they're tapped. Messenger only paints the pill again when its own colors change, so a new level or tint shows
 * once Messenger restarts.
 */
final class SeeThroughTabBarRow {
    private final SettingsActivity page;
    private final List<RadioButton> choices = new ArrayList<>();
    private final List<RadioButton> tintChoices = new ArrayList<>();

    SeeThroughTabBarRow(SettingsActivity page) {
        this.page = page;
    }

    void addTo(LinearLayout content) {
        RadioGroup group = new RadioGroup(page);
        group.setTag("see_through_tab_bar_choices");
        group.setOrientation(LinearLayout.VERTICAL);
        for (String level : SeeThroughTabBar.LEVELS) {
            RadioButton choice = page.radio(SeeThroughTabBar.LEVEL + "_" + level, page.text.get(SeeThroughTabBar.KEY + "_" + level));
            choice.setOnClickListener(clicked -> pick(level));
            group.addView(choice, new RadioGroup.LayoutParams(-1, -2));
            choices.add(choice);
        }
        page.ui.add(content, group, 4);
        page.ui.add(content, page.ui.text(page.text.get("see_through_tab_bar_help"), 13, page.ui.muted, false), 8);
        page.ui.add(content, page.ui.text(page.text.get("see_through_tab_bar_tint_heading"), 14, page.ui.text, true), 12);
        RadioGroup tintGroup = new RadioGroup(page);
        tintGroup.setTag("see_through_tab_bar_tint_choices");
        tintGroup.setOrientation(LinearLayout.VERTICAL);
        for (String tint : SeeThroughTabBar.TINTS) {
            RadioButton choice = page.radio(SeeThroughTabBar.TINT + "_" + tint, page.text.get(SeeThroughTabBar.KEY + "_tint_" + tint));
            choice.setOnClickListener(clicked -> pickTint(tint));
            tintGroup.addView(choice, new RadioGroup.LayoutParams(-1, -2));
            tintChoices.add(choice);
        }
        page.ui.add(content, tintGroup, 4);
        page.ui.add(content, page.ui.text(page.text.get("see_through_tab_bar_tint_help"), 13, page.ui.muted, false), 8);
        fill();
    }

    void fill() {
        String checked = SeeThroughTabBar.LEVEL + "_" + SeeThroughTabBar.picked();
        for (RadioButton choice : choices) choice.setChecked(choice.getTag().equals(checked));
        String tintChecked = SeeThroughTabBar.TINT + "_" + SeeThroughTabBar.tint();
        for (RadioButton choice : tintChoices) choice.setChecked(choice.getTag().equals(tintChecked));
    }

    private void pick(String level) {
        if (Settings.preferences != null) Settings.preferences.edit().putString(SeeThroughTabBar.LEVEL, level).apply();
        fill();
        page.feedback(page.text.get("see_through_tab_bar_picked", page.text.get(SeeThroughTabBar.KEY + "_" + level)), Toast.LENGTH_SHORT);
    }

    private void pickTint(String tint) {
        if (Settings.preferences != null) Settings.preferences.edit().putString(SeeThroughTabBar.TINT, tint).apply();
        fill();
        page.feedback(page.text.get("see_through_tab_bar_tint_picked", page.text.get(SeeThroughTabBar.KEY + "_tint_" + tint)), Toast.LENGTH_SHORT);
    }
}
