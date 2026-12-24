package org.itv.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Single option row with a check mark; used for mode lists, overscan steps, codecs. */
public final class OptionRow extends LinearLayout {
    private final TextView check;

    public OptionRow(Context c, String titleText, boolean selected) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(false);
        setPadding(Itv.dp(c, 20), Itv.dp(c, 14), Itv.dp(c, 20), Itv.dp(c, 14));
        setBackground(Itv.roundRect(Itv.COLOR_CARD, 12, c));

        TextView title = Itv.text(c, titleText, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, false);
        addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        check = Itv.text(c, selected ? "● 已选择" : "", Itv.SP_BODY, Itv.COLOR_ACCENT, true);
        addView(check);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean hasFocus) {
                v.setBackground(Itv.roundRect(hasFocus ? Itv.blend(Itv.COLOR_CARD, Itv.COLOR_ACCENT, 0.35f)
                        : Itv.COLOR_CARD, 12, v.getContext()));
            }
        });
    }

    public void setSelectedState(boolean selected) {
        check.setText(selected ? "● 已选择" : "");
    }
}