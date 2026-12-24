package org.itv.ui;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Focus feedback without an outline (Android TV "scale + glow" indication): the focused child
 * scales up around its own centre (1.10 cards/tiles, 1.06 chips, 1.02 full-width rows) and lifts
 * by an 8dp translationZ shadow; while the D-pad centre is held the child settles to 0.97x.
 * The 180ms FastOutSlowIn curve is Material's "standard" easing (begin and end on screen).
 * Parents must allow overdraw (clipChildren=false + >=10dp row padding) so the scaled card is not
 * clipped by its row. Wraps exactly one focusable child and chains any focus/key listener it had.
 */
public final class FocusFrame extends FrameLayout {
    public static final float DEFAULT_SCALE = Itv.FOCUS_SCALE_CARD;
    private float scale = DEFAULT_SCALE;
    private View target;
    private boolean focused;

    public FocusFrame(Context c) {
        super(c);
        setClipChildren(false);
        setClipToPadding(false);
    }

    public static FocusFrame wrap(Context c, View child) {
        return wrap(c, child, DEFAULT_SCALE);
    }

    public static FocusFrame wrap(Context c, View child, float scale) {
        FocusFrame f = new FocusFrame(c);
        f.scale = scale;
        f.addView(child, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        f.bind(child);
        return f;
    }

    public void bind(final View child) {
        this.target = child;
        Itv.noFocusHighlight(child);
        child.setFocusable(true);
        child.setFocusableInTouchMode(true);
        final OnFocusChangeListener prev = child.getOnFocusChangeListener();
        child.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                focused = hasFocus;
                animateScale(v, hasFocus ? scale : 1f);
                if (prev != null) {
                    prev.onFocusChange(v, hasFocus);
                }
            }
        });
        // No ITV view installs its own OnKeyListener, so the press listener is set directly.
        child.setOnKeyListener(new OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                        || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    int action = event.getAction();
                    if (action == KeyEvent.ACTION_DOWN) {
                        animateScale(v, (focused ? scale : 1f) * Itv.FOCUS_PRESSED);
                    } else if (action == KeyEvent.ACTION_UP) {
                        animateScale(v, focused ? scale : 1f);
                    }
                }
                return false;
            }
        });
    }

    private void animateScale(View v, float s) {
        float lift = focused ? Itv.dp(v.getContext(), Itv.FOCUS_LIFT_DP) : 0f;
        if (!Itv.motionEnabled(v.getContext())) {
            v.setScaleX(s);
            v.setScaleY(s);
            v.setTranslationZ(lift);
            return;
        }
        v.animate().scaleX(s).scaleY(s).translationZ(lift)
                .setDuration(Itv.ANIM_FOCUS).setInterpolator(Itv.standardEasing()).start();
    }

    public boolean isFocusedChild() {
        return focused;
    }

    public View target() {
        return target;
    }
}