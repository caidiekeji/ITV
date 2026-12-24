package org.itv.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Main banner / video card, at most one on the home screen (PRD FR-02). */
public final class CardBanner extends FrameLayout {
    private final TextView title;
    private final TextView subtitle;
    private final TextView action;

    public CardBanner(Context c, String titleText, String subtitleText, String actionText, int from, int to) {
        super(c);
        setBackground(Itv.gradient(from, to, 16, c, true));
        setPadding(Itv.dp(c, 28), Itv.dp(c, 20), Itv.dp(c, 28), Itv.dp(c, 20));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_VERTICAL);

        action = Itv.text(c, actionText == null ? "" : actionText, Itv.SP_CAPTION, Itv.COLOR_TEXT, true);
        action.setBackground(Itv.roundRect(0x553D8BFF, 6, c));
        action.setPadding(Itv.dp(c, 8), Itv.dp(c, 3), Itv.dp(c, 8), Itv.dp(c, 3));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.bottomMargin = Itv.dp(c, 10);
        col.addView(action, alp);

        title = Itv.text(c, titleText == null ? "" : titleText, Itv.SP_TITLE, Itv.COLOR_TEXT, true);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        subtitle = Itv.text(c, subtitleText == null ? "" : subtitleText, Itv.SP_BODY, Itv.blend(Itv.COLOR_TEXT, Color.BLACK, 0.25f), false);
        subtitle.setMaxLines(1);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Itv.dp(c, 6);
        col.addView(subtitle, slp);

        addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public void setTitle(String s) {
        title.setText(s);
    }

    public void setSubtitle(String s) {
        subtitle.setText(s);
    }

    public void setAction(String s) {
        action.setText(s);
    }
}