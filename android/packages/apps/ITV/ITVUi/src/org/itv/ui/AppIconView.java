package org.itv.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 88dp app icon with label underneath; accepts a real Drawable from PackageManager or null. */
public final class AppIconView extends LinearLayout {
    public static final int ICON_DP = 88;

    private final ImageView icon;
    private final TextView label;

    public AppIconView(Context c, String labelText, Drawable drawable, int fallbackColor) {
        super(c);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setFocusable(true);
        setFocusableInTouchMode(false);
        setPadding(Itv.dp(c, 4), Itv.dp(c, 4), Itv.dp(c, 4), Itv.dp(c, 4));
        setBackground(Itv.roundRect(0x00000000, 12, c));

        icon = new ImageView(c);
        int size = Itv.dp(c, ICON_DP);
        icon.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (drawable != null) {
            icon.setImageDrawable(drawable);
        } else {
            icon.setBackground(Itv.roundRect(fallbackColor, 16, c));
            icon.setImageDrawable(glyph(c, labelText));
        }
        addView(icon);

        label = Itv.text(c, labelText == null ? "" : labelText, Itv.SP_CAPTION, Itv.COLOR_TEXT, false);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Itv.dp(c, 100), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Itv.dp(c, 6);
        addView(label, lp);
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