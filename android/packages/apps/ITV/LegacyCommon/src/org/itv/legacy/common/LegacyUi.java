package org.itv.legacy.common;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Minimal UI kit for the Android 4.x Legacy Kit (API 14+). Uses only API 14 classes
 * (no VectorDrawable, no Material, no AndroidX).
 */
public final class LegacyUi {
    public static final int BG = 0xFF0B0B0F;
    public static final int CARD = 0xFF16161C;
    public static final int TEXT = 0xFFF5F5F7;
    public static final int TEXT2 = 0xFF9A9AA5;
    public static final int ACCENT = 0xFF3D8BFF;
    public static final int ERROR = 0xFFFF5A5A;

    private LegacyUi() {
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable bg(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return t;
    }

    public static void setupWindow(Window w) {
        w.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        w.setBackgroundDrawableResource(android.R.color.black);
    }

    public static ScrollView page(Context c, LinearLayout col) {
        ScrollView sv = new ScrollView(c);
        sv.setBackgroundColor(BG);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(c, 24);
        col.setPadding(pad, pad, pad, pad);
        sv.addView(col, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    /** Focusable row: title + value. */
    public static LinearLayout row(Context c, String title, String value, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(c, 14);
        r.setPadding(p, p, p, p);
        r.setFocusable(true);
        r.setFocusableInTouchMode(false);
        r.setBackground(bg(CARD, 10, c));
        final Context ctx = c;
        final LinearLayout self = r;
        r.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                self.setBackground(bg(hasFocus ? ACCENT : CARD, 10, ctx));
            }
        });
        TextView t = text(c, title, 18, TEXT, false);
        r.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null && value.length() > 0) {
            r.addView(text(c, value, 14, TEXT2, false));
        }
        if (click != null) {
            r.setOnClickListener(click);
            r.setClickable(true);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 8);
        r.setLayoutParams(lp);
        return r;
    }

    public static TextView title(Context c, String s) {
        TextView t = text(c, s, 26, TEXT, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 14);
        t.setLayoutParams(lp);
        return t;
    }

    public static TextView note(Context c, String s, int color) {
        TextView t = text(c, s, 14, color, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 12);
        t.setLayoutParams(lp);
        return t;
    }
}