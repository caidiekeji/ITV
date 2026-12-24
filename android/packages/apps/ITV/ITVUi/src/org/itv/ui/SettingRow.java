package org.itv.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Focusable settings row: title + subtitle + value + chevron. */
public final class SettingRow extends LinearLayout {
    private final TextView title;
    private final TextView subtitle;
    private final TextView value;

    public SettingRow(Context c, String titleText, String subtitleText) {
        super(c);
        setOrientation(VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(false);
        setPadding(Itv.dp(c, 20), Itv.dp(c, 12), Itv.dp(c, 20), Itv.dp(c, 12));
        setBackground(Itv.roundRect(Itv.COLOR_CARD, 12, c));

        LinearLayout top = new LinearLayout(c);
        top.setOrientation(HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        title = Itv.text(c, titleText, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, false);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        value = Itv.text(c, "", Itv.SP_BODY, Itv.COLOR_TEXT2, false);
        top.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView arrow = Itv.text(c, " ›", Itv.SP_SUBTITLE, Itv.COLOR_TEXT2, false);
        top.addView(arrow);
        addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        subtitle = Itv.text(c, subtitleText == null ? "" : subtitleText, Itv.SP_CAPTION, Itv.COLOR_TEXT2, false);
        subtitle.setVisibility(subtitleText == null || subtitleText.isEmpty() ? GONE : VISIBLE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Itv.dp(c, 4);
        addView(subtitle, slp);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean hasFocus) {
                v.setBackground(Itv.roundRect(hasFocus ? Itv.blend(Itv.COLOR_CARD, Itv.COLOR_ACCENT, 0.35f)
                        : Itv.COLOR_CARD, 12, v.getContext()));
            }
        });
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