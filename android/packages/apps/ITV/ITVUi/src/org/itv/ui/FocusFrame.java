package org.itv.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Focus frame: 1.05 scale + 2dp white outline, 100ms transition (PRD FR-02/FR-14).
 * Wraps exactly one focusable child; the child keeps its own focus listener.
 */
public final class FocusFrame extends FrameLayout {
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private View target;
    private boolean focused;

    public FocusFrame(Context c) {
        super(c);
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(Itv.COLOR_FOCUS);
        stroke.setStrokeWidth(Itv.dp(c, 2));
    }

    public static FocusFrame wrap(Context c, View child) {
        FocusFrame f = new FocusFrame(c);
        f.addView(child, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        f.bind(child);
        return f;
    }

    public void bind(final View child) {
        this.target = child;
        child.setFocusable(true);
        child.setFocusableInTouchMode(false);
        final OnFocusChangeListener prev = child.getOnFocusChangeListener();
        child.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                focused = hasFocus;
                float s = hasFocus ? 1.05f : 1.0f;
                v.animate().scaleX(s).scaleY(s).setDuration(Itv.ANIM_FAST).start();
                invalidate();
                if (prev != null) {
                    prev.onFocusChange(v, hasFocus);
                }
            }
        });
    }

    public boolean isFocusedChild() {
        return focused;
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (!focused || target == null) {
            return;
        }
        float inset = stroke.getStrokeWidth() / 2f;
        float pad = Itv.dp(getContext(), 3);
        rect.set(target.getLeft() - pad + inset, target.getTop() - pad + inset,
                target.getRight() + pad - inset, target.getBottom() + pad - inset);
        float r = Itv.dp(getContext(), 12);
        canvas.drawRoundRect(rect, r, r, stroke);
    }
}