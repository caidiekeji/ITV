package org.itv.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Focusable settings row: optional leading icon + title + subtitle + value + chevron.
 * The chevron is a path-drawn IconView (no text glyph), keeping the row usable on API 14+.
 */
public final class SettingRow extends LinearLayout {
    private final TextView title;
    private final TextView subtitle;
    private final TextView value;
    private final IconView icon;
    private final IconView chevron;
    private boolean focused;

    public SettingRow(Context c, String titleText, String subtitleText) {
        this(c, null, titleText, subtitleText);
    }

    public SettingRow(Context c, String iconName, String titleText, String subtitleText) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(false);
        setPadding(Itv.dp(c, 20), Itv.dp(c, 12), Itv.dp(c, 16), Itv.dp(c, 12));
        setBackground(Itv.roundRect(Itv.COLOR_CARD, 12, c));

        if (iconName != null) {
            LinearLayout box = new LinearLayout(c);
            box.setOrientation(HORIZONTAL);
            box.setGravity(Gravity.CENTER);
            box.setFocusable(false);
            box.setBackground(Itv.roundRect(Itv.COLOR_OVERLAY, 10, c));
            icon = PathIcons.view(c, iconName, 22, Itv.COLOR_ACCENT);
            int pad = Itv.dp(c, 8);
            box.setPadding(pad, pad, pad, pad);
            box.addView(icon);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.rightMargin = Itv.dp(c, 16);
            addView(box, blp);
        } else {
            icon = null;
        }

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        addView(texts, tlp);

        LinearLayout top = new LinearLayout(c);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        title = Itv.text(c, titleText, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, false);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        value = Itv.text(c, "", Itv.SP_BODY, Itv.COLOR_TEXT2, false);
        top.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        texts.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        subtitle = Itv.text(c, subtitleText == null ? "" : subtitleText, Itv.SP_CAPTION, Itv.COLOR_TEXT2, false);
        subtitle.setVisibility(subtitleText == null || subtitleText.isEmpty() ? GONE : VISIBLE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Itv.dp(c, 4);
        texts.addView(subtitle, slp);

        chevron = PathIcons.view(c, "chevron-right", 18, Itv.COLOR_TEXT2);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Itv.dp(c, 8);
        addView(chevron, clp);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean hasFocus) {
                focused = hasFocus;
                applyFocus();
            }
        });
    }

    private void applyFocus() {
        setBackground(Itv.roundRect(focused ? Itv.blend(Itv.COLOR_CARD, Itv.COLOR_ACCENT, 0.30f)
                : Itv.COLOR_CARD, 12, getContext()));
        chevron.setColor(focused ? Itv.COLOR_TEXT : Itv.COLOR_TEXT2);
        subtitle.setTextColor(focused ? Itv.COLOR_TEXT_ON_FOCUS : Itv.COLOR_TEXT2);
        value.setTextColor(focused ? Itv.COLOR_TEXT_ON_FOCUS : Itv.COLOR_TEXT2);
        Itv.focusScale(this, focused, Itv.FOCUS_SCALE_ROW);
    }

    public void setValue(String v) {
        value.setText(v == null ? "" : v);
    }

    public void setTitle(String t) {
        title.setText(t);
    }

    public void setSubtitle(String s) {
        subtitle.setText(s == null ? "" : s);
        subtitle.setVisibility(s == null || s.isEmpty() ? GONE : VISIBLE);
    }

    public SettingRow fullWidth() {
        setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return this;
    }

    public static LinearLayout container(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static void addSpaced(LinearLayout parent, android.view.View child, int gapDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Itv.dp(parent.getContext(), gapDp);
        parent.addView(child, lp);
    }
}