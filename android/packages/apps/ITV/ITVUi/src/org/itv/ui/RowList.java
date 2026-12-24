package org.itv.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A TV shelf: medium-weight section title (21sp) + horizontal row. Horizontal inner padding is 0 so
 * the title and the first card share the exact left edge (Apple HIG grid discipline); vertical inner
 * padding (18dp) gives a 1.08x focused target room to lift without clipping. Callers space items with
 * the shared 32dp gutter (Itv.GRID_GAP_DP).
 */
public final class RowList extends LinearLayout {
    public static final int V_PAD_DP = 18;
    private final LinearLayout items;
    private final SmoothRow scroll;
    private final TextView title;

    public RowList(Context c, String titleText) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        title = Itv.mediumText(c, titleText, Itv.SP_SECTION, Itv.COLOR_TEXT);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = 0;
        tlp.bottomMargin = Itv.dp(c, 14);
        addView(title, tlp);

        scroll = new SmoothRow(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setHorizontalFadingEdgeEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setPadding(0, Itv.dp(c, V_PAD_DP), 0, Itv.dp(c, V_PAD_DP));
        items = new LinearLayout(c);
        items.setOrientation(HORIZONTAL);
        items.setClipChildren(false);
        items.setClipToPadding(false);
        scroll.addView(items, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Adds a card at the default scale (1.08 cards/icons) and returns the wrapped content. */
    public View addItem(View content, int widthDp, int heightDp, int gapDp) {
        return addItem(content, widthDp, heightDp, gapDp, Itv.FOCUS_SCALE_CARD);
    }

    public View addItem(View content, int widthDp, int heightDp, int gapDp, float focusScale) {
        Context c = getContext();
        FocusFrame frame = FocusFrame.wrap(c, content, focusScale);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                widthDp > 0 ? Itv.dp(c, widthDp) : ViewGroup.LayoutParams.WRAP_CONTENT,
                heightDp > 0 ? Itv.dp(c, heightDp) : ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Itv.dp(c, gapDp);
        items.addView(frame, lp);
        return content;
    }

    public void setTitle(String s) {
        title.setText(s);
    }

    public void setTitleColor(int color) {
        title.setTextColor(color);
    }

    public LinearLayout items() {
        return items;
    }

    public int itemCount() {
        return items.getChildCount();
    }

    /** First focusable content (used as default focus). */
    public View firstFocusable() {
        return firstItem();
    }

    public View firstItem() {
        if (items.getChildCount() == 0) {
            return null;
        }
        ViewGroup f = (ViewGroup) items.getChildAt(0);
        return f.getChildCount() > 0 ? f.getChildAt(0) : f;
    }

    private static final class SmoothRow extends HorizontalScrollView {
        SmoothRow(Context c) {
            super(c);
        }

        @Override
        public void requestChildFocus(View child, View focused) {
            int before = getScrollX();
            super.requestChildFocus(child, focused);
            int target = getScrollX();
            if (target != before) {
                // super jumped straight to the target: rewind, then animate there (250ms)
                scrollTo(before, getScrollY());
                smoothScrollTo(target, 0);
            }
        }
    }
}