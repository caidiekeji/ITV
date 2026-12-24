package org.itv.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A TV shelf: title (18sp bold) + horizontal row of cards. Layout follows the Android TV card
 * spacing token (20dp between cards, 16dp between app tiles); the scroll view carries 10dp inner
 * padding top/bottom/left/right so a focused card scaled 1.10x (overflow <= 7dp) is never clipped,
 * and scrolls smoothly (250ms) so the focused card can never end up under the shelf edge.
 */
public final class RowList extends LinearLayout {
    public static final int PAD_DP = 10;
    private final LinearLayout items;
    private final SmoothRow scroll;
    private final TextView title;

    public RowList(Context c, String titleText) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        title = Itv.text(c, titleText, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Itv.dp(c, PAD_DP + 2);
        tlp.bottomMargin = Itv.dp(c, 4);
        addView(title, tlp);

        scroll = new SmoothRow(c);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setSmoothScrollingEnabled(true);
        int pad = Itv.dp(c, PAD_DP);
        scroll.setPadding(pad, pad, pad, pad);
        items = new LinearLayout(c);
        items.setOrientation(HORIZONTAL);
        items.setClipChildren(false);
        items.setClipToPadding(false);
        scroll.addView(items, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** Adds a card at the default scale (1.10 for cards/tiles) and returns the wrapped content. */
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