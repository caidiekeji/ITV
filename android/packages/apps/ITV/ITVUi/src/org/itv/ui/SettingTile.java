package org.itv.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Hub tile: icon tile (44dp tonal box) + title (18sp bold) + subtitle (12sp), radius 16.
 * Used by the Settings hub 2-column grid so 8 sections are scannable on one TV screen
 * instead of eight equal-weight full-width rows. Focus = 1.06x scale + 8dp lift + tonal fill
 * (no outline); subtitle brightens to COLOR_TEXT_ON_FOCUS so it keeps >= 4.5:1 on the fill.
 */
public final class SettingTile extends LinearLayout {
    private final IconView icon;
    private final TextView title;
    private final TextView subtitle;
    private final LinearLayout iconBox;
    private boolean focused;

    public SettingTile(Context c, String iconName, String titleText, String subtitleText) {
        super(c);
        setOrientation(LinearLayout.HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(false);
        setMinimumHeight(Itv.dp(c, 96));
        setPadding(Itv.dp(c, 20), Itv.dp(c, 18), Itv.dp(c, 20), Itv.dp(c, 18));
        setBackground(Itv.roundRect(Itv.COLOR_CARD, 16, c));

        iconBox = new LinearLayout(c);
        iconBox.setOrientation(LinearLayout.HORIZONTAL);
        iconBox.setGravity(Gravity.CENTER);
        iconBox.setFocusable(false);
        iconBox.setBackground(Itv.roundRect(Itv.COLOR_OVERLAY, 12, c));
        icon = PathIcons.view(c, iconName, 24, Itv.COLOR_ACCENT);
        int pad = Itv.dp(c, 10);
        iconBox.setPadding(pad, pad, pad, pad);
        iconBox.addView(icon);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.rightMargin = Itv.dp(c, 16);
        addView(iconBox, blp);

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        title = Itv.text(c, titleText, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, true);
        texts.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        subtitle = Itv.text(c, subtitleText == null ? "" : subtitleText, Itv.SP_CAPTION, Itv.COLOR_TEXT2, false);
        subtitle.setSingleLine(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Itv.dp(c, 4);
        texts.addView(subtitle, slp);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean hasFocus) {
                focused = hasFocus;
                setBackground(Itv.roundRect(focused ? Itv.blend(Itv.COLOR_CARD, Itv.COLOR_ACCENT, 0.30f)
                        : Itv.COLOR_CARD, 16, getContext()));
                iconBox.setBackground(Itv.roundRect(focused ? Itv.COLOR_ACCENT : Itv.COLOR_OVERLAY, 12, getContext()));
                icon.setColor(focused ? Itv.COLOR_TEXT : Itv.COLOR_ACCENT);
                title.setTextColor(Itv.COLOR_TEXT);
                subtitle.setTextColor(focused ? Itv.COLOR_TEXT_ON_FOCUS : Itv.COLOR_TEXT2);
                Itv.focusScale(v, focused, Itv.FOCUS_SCALE_TILE);
            }
        });
    }

    public void setSubtitle(String s) {
        subtitle.setText(s == null ? "" : s);
    }
}