package org.itv.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Full-screen no-signal page: source name + hint, never a silent black screen (PRD FR-03). */
public final class NoSignalView extends LinearLayout {
    private final TextView source;

    public NoSignalView(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setBackgroundColor(0xFF000000);

        IconView icon = PathIcons.view(c, "no-signal", 56, Itv.COLOR_TEXT2);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.bottomMargin = Itv.dp(c, 18);
        addView(icon, ilp);

        TextView title = Itv.text(c, "无信号", Itv.SP_TITLE, Itv.COLOR_TEXT, true);
        addView(title);

        source = Itv.text(c, "", Itv.SP_SUBTITLE, Itv.COLOR_TEXT2, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Itv.dp(c, 12);
        addView(source, slp);

        TextView hint = Itv.text(c, "请检查信号线，或按返回键切换信号源", Itv.SP_BODY, Itv.COLOR_TEXT2, false);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Itv.dp(c, 24);
        addView(hint, hlp);
    }

    public void setSourceName(String name) {
        source.setText(name == null ? "" : ("信号源：" + name));
    }
}