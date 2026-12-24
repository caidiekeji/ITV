package org.itv.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Poster card 130x195dp (Tier T1/T2 home poster row). */
public final class CardPoster extends FrameLayout {
    public static final int WIDTH_DP = 130;
    public static final int HEIGHT_DP = 195;

    private final TextView badge;
    private final TextView title;

    public CardPoster(Context c, String titleText, String badgeText, int color) {
        super(c);
        setBackground(Itv.gradient(color, Itv.blend(color, Color.BLACK, 0.55f), 12, c, false));
        setClipToOutline(false);
        setPadding(Itv.dp(c, 10), Itv.dp(c, 10), Itv.dp(c, 10), Itv.dp(c, 10));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.BOTTOM);

        badge = Itv.text(c, badgeText == null ? "" : badgeText, Itv.SP_CAPTION, Itv.COLOR_TEXT, true);
        badge.setBackground(Itv.roundRect(0x66000000, 4, c));
        badge.setPadding(Itv.dp(c, 6), Itv.dp(c, 2), Itv.dp(c, 6), Itv.dp(c, 2));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = Itv.dp(c, 8);
        col.addView(badge, blp);

        title = Itv.text(c, titleText == null ? "" : titleText, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    public void setTitle(String s) {
        title.setText(s);
    }

    public String title() {
        return title.getText().toString();
    }
}