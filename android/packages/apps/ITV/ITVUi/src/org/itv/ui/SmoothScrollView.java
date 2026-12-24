package org.itv.ui;

import android.content.Context;
import android.view.View;
import android.widget.ScrollView;

/**
 * Vertical ScrollView whose focus-driven scroll is animated (250ms, Android TV's default list
 * scroll duration) instead of the instant jump of the platform ScrollView.
 */
public final class SmoothScrollView extends ScrollView {
    public SmoothScrollView(Context c) {
        super(c);
        setVerticalScrollBarEnabled(false);
        setSmoothScrollingEnabled(true);
        setClipChildren(false);
        setClipToPadding(false);
    }

    @Override
    public void requestChildFocus(View child, View focused) {
        int before = getScrollY();
        super.requestChildFocus(child, focused);
        int target = getScrollY();
        if (target != before) {
            scrollTo(getScrollX(), before);
            smoothScrollTo(getScrollX(), target);
        }
    }
}
