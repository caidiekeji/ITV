package org.itv.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 80dp app tile with label underneath (Android TV app-row density): accepts a real Drawable from
 * PackageManager, a Path icon name (e.g. the "全部应用" entry) or neither (monogram fallback).
 * Focus is a tonal tile (COLOR_OVERLAY) + white label; the scale/lift comes from FocusFrame.
 */
public final class AppIconView extends LinearLayout {
    public static final int ICON_DP = 80;

    private final FrameLayout iconBox;
    private final TextView label;

    public AppIconView(Context c, String labelText, Drawable drawable, int fallbackColor) {
        this(c, labelText, drawable, fallbackColor, null);
    }

    /** Path-icon tile: no app drawable, a 24-grid path icon (e.g. "apps") centred in a tonal box. */
    public AppIconView(Context c, String labelText, String iconName, int boxColor) {
        this(c, labelText, null, boxColor, iconName);
    }

    private AppIconView(Context c, String labelText, Drawable drawable, int fallbackColor, String iconName) {
        super(c);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        Itv.noFocusHighlight(this);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setPadding(Itv.dp(c, 6), Itv.dp(c, 6), Itv.dp(c, 6), Itv.dp(c, 6));
        setBackground(Itv.roundRect(0x00000000, 16, c));

        iconBox = new FrameLayout(c);
        int size = Itv.dp(c, ICON_DP);
        iconBox.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        if (drawable != null) {
            ImageView iv = new ImageView(c);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageDrawable(drawable);
            iconBox.addView(iv);
        } else if (iconName != null) {
            iconBox.setBackground(Itv.roundRect(fallbackColor, 20, c));
            IconView glyph = PathIcons.view(c, iconName, 36, Itv.COLOR_ACCENT);
            FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            glp.gravity = Gravity.CENTER;
            iconBox.addView(glyph, glp);
        } else {
            iconBox.setBackground(Itv.roundRect(fallbackColor, 20, c));
            ImageView iv = new ImageView(c);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                    Itv.dp(c, 40), Itv.dp(c, 40));
            ilp.gravity = Gravity.CENTER;
            iv.setImageDrawable(glyph(c, labelText));
            iconBox.addView(iv, ilp);
        }
        addView(iconBox);

        label = Itv.text(c, labelText == null ? "" : labelText, Itv.SP_CAPTION, Itv.COLOR_TEXT2, false);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Itv.dp(c, 100), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Itv.dp(c, 6);
        addView(label, lp);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean hasFocus) {
                setBackground(hasFocus ? Itv.glass(getContext(), 18, false) : Itv.roundRect(0x00000000, 18, getContext()));
                label.setTextColor(hasFocus ? Itv.COLOR_TEXT : Itv.COLOR_TEXT2);
            }
        });
    }

    /** Simple path-drawn monogram so no VectorDrawable / external asset is needed (FR-14). */
    private static Drawable glyph(Context c, String text) {
        String ch = (text == null || text.isEmpty()) ? "?" : text.substring(0, 1).toUpperCase();
        int s = Itv.dp(c, 40);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(s, s, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
        android.graphics.Paint p = new android.graphics.Paint(PaintFlags.ANTI);
        p.setColor(Color.WHITE);
        p.setTextSize(s * 0.62f);
        p.setFakeBoldText(true);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
        cv.drawText(ch, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2f, p);
        return new android.graphics.drawable.BitmapDrawable(c.getResources(), bmp);
    }

    private static final class PaintFlags {
        static final int ANTI = android.graphics.Paint.ANTI_ALIAS_FLAG;
    }

    public void setLabel(String s) {
        label.setText(s);
    }
}
