package org.itv.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Horizontal row: no wrapping, long-press accel not required for D-pad, edge press stays put
 * (LinearLayout focus search finds no neighbour past the edge, so focus never wraps).
 */
public final class RowList extends LinearLayout {
    private final HorizontalScrollView scroll;
    private final LinearLayout items;

    public RowList(Context c, String title) {
        super(c);
        setOrientation(VERTICAL);
        if (title != null && !title.isEmpty()) {
            TextView t = Itv.text(c, title, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Itv.dp(c, 10);
            addView(t, lp);
        }
        scroll = new HorizontalScrollView(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(Itv.dp(c, 6), Itv.dp(c, 6), Itv.dp(c, 6), Itv.dp(c, 6));
        items = new LinearLayout(c);
        items.setOrientation(HORIZONTAL);
        items.setFocusable(false);
        items.setClipChildren(false);
        scroll.addView(items, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** Add a focusable item; width/height in dp (<=0 means wrap content). */
    public View addItem(View content, int widthDp, int heightDp, int endMarginDp) {
        Context c = getContext();
        FocusFrame frame = new FocusFrame(c);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                widthDp > 0 ? Itv.dp(c, widthDp) : ViewGroup.LayoutParams.WRAP_CONTENT,
                heightDp > 0 ? Itv.dp(c, heightDp) : ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.rightMargin = Itv.dp(c, endMarginDp);
        frame.setLayoutParams(flp);
        frame.addView(content, new FocusFrame.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        frame.bind(content);
        items.addView(frame);
        return content;
    }

    public void addRaw(View v) {
        items.addView(v);
    }

    public View firstFocusable() {
        for (int i = 0; i < items.getChildCount(); i++) {
            View f = items.getChildAt(i);
            if (f instanceof FocusFrame) {
                for (int j = 0; j < ((ViewGroup) f).getChildCount(); j++) {
                    View child = ((ViewGroup) f).getChildAt(j);
                    if (child.isFocusable()) {
                        return child;
                    }
                }
            }
        }
        return null;
    }

    public int itemCount() {
        return items.getChildCount();
    }
}