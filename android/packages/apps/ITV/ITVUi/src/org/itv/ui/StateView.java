package org.itv.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Four-state container: every screen implements Loading / Empty / Error / Ready (PRD §9).
 */
public final class StateView extends FrameLayout {
    private LinearLayout center;

    public StateView(Context c) {
        super(c);
        Itv.ambient(this);
        Itv.allowOverflow(this);
    }

    private LinearLayout ensureCenter() {
        if (getChildCount() > 0) {
            removeAllViews();
        }
        center = new LinearLayout(getContext());
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        Itv.allowOverflow(center);
        addView(center, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        return center;
    }

    public void showLoading(String label) {
        LinearLayout c = ensureCenter();
        ProgressBar pb = new ProgressBar(getContext());
        c.addView(pb);
        TextView t = Itv.text(getContext(), label == null ? "加载中…" : label, Itv.SP_SUBTITLE, Itv.COLOR_TEXT2, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Itv.dp(getContext(), 16);
        c.addView(t, lp);
    }

    public void showEmpty(String label, String hint) {
        LinearLayout c = ensureCenter();
        IconView icon = PathIcons.view(getContext(), "inbox", 40, Itv.COLOR_TEXT2);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.bottomMargin = Itv.dp(getContext(), 14);
        c.addView(icon, ilp);
        TextView t = Itv.text(getContext(), label == null ? "暂无内容" : label, Itv.SP_TITLE, Itv.COLOR_TEXT, true);
        c.addView(t);
        TextView h = Itv.text(getContext(), hint == null ? "" : hint, Itv.SP_BODY, Itv.COLOR_TEXT2, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Itv.dp(getContext(), 10);
        c.addView(h, lp);
    }

    public void showError(String message, String retryLabel, View.OnClickListener retry) {
        LinearLayout c = ensureCenter();
        IconView icon = PathIcons.view(getContext(), "alert", 36, Itv.COLOR_ERROR);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.bottomMargin = Itv.dp(getContext(), 12);
        c.addView(icon, ilp);
        TextView t = Itv.text(getContext(), message == null ? "出错了" : message, Itv.SP_SUBTITLE, Itv.COLOR_ERROR, true);
        t.setGravity(Gravity.CENTER);
        c.addView(t);
        if (retry != null) {
            // dark label on accent = 5.9:1; focused swaps to light fill + dark label = 17.9:1
            final TextView btn = Itv.text(getContext(), retryLabel == null ? "重试" : retryLabel, Itv.SP_SUBTITLE, Itv.COLOR_BG, true);
            btn.setFocusable(true);
            btn.setFocusableInTouchMode(true);
            btn.setPadding(Itv.dp(getContext(), 24), Itv.dp(getContext(), 12), Itv.dp(getContext(), 24), Itv.dp(getContext(), 12));
            btn.setBackground(Itv.roundRect(Itv.COLOR_ACCENT, 12, getContext()));
            btn.setOnClickListener(retry);
            btn.setOnFocusChangeListener(new OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    v.setBackground(Itv.roundRect(hasFocus ? Itv.COLOR_TEXT : Itv.COLOR_ACCENT, 12, v.getContext()));
                    btn.setTextColor(Itv.COLOR_BG);
                    Itv.focusScale(v, hasFocus, Itv.FOCUS_SCALE_CHIP);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Itv.dp(getContext(), 20);
            c.addView(btn, lp);
        }
    }

    public void showReady(View content) {
        removeAllViews();
        if (content != null) {
            addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
    }
}