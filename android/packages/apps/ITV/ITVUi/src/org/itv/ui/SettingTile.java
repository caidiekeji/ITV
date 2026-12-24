package org.itv.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Settings hub tile: glass surface, 44dp tonal icon box + title (20sp bold). No subtitle — the
 * section name says everything; the tile stays a quiet frosted pane until focused, when the glass
 * takes the accent tint, the icon box fills accent and the whole tile scales 1.06x + lifts 8dp.
 */
public final class SettingTile extends LinearLayout {
    private final IconView icon;
    private final TextView title;
    private final LinearLayout iconBox;
    private final int radiusDp = 20;
    private boolean focused;

    public SettingTile(Context c, String iconName, String titleText) {
        super(c);
        setOrientation(LinearLayout.HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setMinimumHeight(Itv.dp(c, 92));
        setPadding(Itv.dp(c, 22), Itv.dp(c, 18), Itv.dp(c, 22), Itv.dp(c, 18));
        setBackground(Itv.glass(c, radiusDp, false));

        iconBox = new LinearLayout(c);
        iconBox.setOrientation(LinearLayout.HORIZONTAL);
        iconBox.setGravity(Gravity.CENTER);
        iconBox.setFocusable(false);
        iconBox.setBackground(Itv.roundRect(Itv.COLOR_GLASS_SOFT, 12, c));
        icon = PathIcons.view(c, iconName, 24, Itv.COLOR_ACCENT);
        int pad = Itv.dp(c, 10);
        iconBox.setPadding(pad, pad, pad, pad);
        iconBox.addView(icon);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.rightMargin = Itv.dp(c, 18);
        addView(iconBox, blp);

        title = Itv.text(c, titleText, Itv.SP_TILE_TITLE, Itv.COLOR_TEXT, true);
        addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean hasFocus) {
                focused = hasFocus;
                setBackground(Itv.glass(getContext(), radiusDp, focused));
                iconBox.setBackground(Itv.roundRect(focused ? Itv.COLOR_ACCENT : Itv.COLOR_GLASS_SOFT, 12, getContext()));
                icon.setColor(focused ? Itv.COLOR_TEXT : Itv.COLOR_ACCENT);
                title.setTextColor(Itv.COLOR_TEXT);
                Itv.focusScale(v, focused, Itv.FOCUS_SCALE_TILE);
            }
        });
    }
}
