package org.itv.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Single option row with a check mark; used for mode lists, overscan steps, codecs. */
public final class OptionRow extends LinearLayout {
    private final TextView check;
    private final IconView checkIcon;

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

        checkIcon = PathIcons.view(c, "check", 18, Itv.COLOR_ACCENT);
        addView(checkIcon);

        check = Itv.text(c, "", Itv.SP_BODY, Itv.COLOR_ACCENT, true);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chlp.leftMargin = Itv.dp(c, 6);
        addView(check, chlp);
        applySelected(selected);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean hasFocus) {
                v.setBackground(Itv.roundRect(hasFocus ? Itv.blend(Itv.COLOR_CARD, Itv.COLOR_ACCENT, 0.35f)
                        : Itv.COLOR_CARD, 12, v.getContext()));
                Itv.focusScale(v, hasFocus, Itv.FOCUS_SCALE_ROW);
            }
        });
    }

    private void applySelected(boolean selected) {
        check.setText(selected ? "已选择" : "");
        checkIcon.setVisibility(selected ? VISIBLE : INVISIBLE);
    }

    public void setSelectedState(boolean selected) {
        applySelected(selected);
    }
}