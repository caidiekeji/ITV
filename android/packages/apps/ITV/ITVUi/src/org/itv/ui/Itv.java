package org.itv.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/** ITVUi design tokens + small factory helpers (PRD §9). All values are code constants. */
public final class Itv {
    public static final int COLOR_BG = 0xFF0B0B0F;
    public static final int COLOR_CARD = 0xFF16161C;
    public static final int COLOR_OVERLAY = 0xFF1F1F27;
    public static final int COLOR_TEXT = 0xFFF5F5F7;
    public static final int COLOR_TEXT2 = 0xFF9A9AA5;
    public static final int COLOR_ACCENT = 0xFF3D8BFF;
    public static final int COLOR_FOCUS = 0xFFFFFFFF;
    public static final int COLOR_ERROR = 0xFFFF5A5A;

    public static final int SP_TITLE = 28;
    public static final int SP_SUBTITLE = 18;
    public static final int SP_BODY = 14;
    public static final int SP_CAPTION = 12;

    public static final int ANIM_FAST = 100;
    public static final int ANIM_MID = 150;
    public static final int ANIM_SLOW = 200;

    public static final String PREFS = "itv";
    public static final String KEY_OVERSCAN = "itv_overscan_percent";

    private static final int[] TILE_COLORS = {
            0xFF1E3A5F, 0xFF3B2F63, 0xFF1F4E46, 0xFF5A3A22, 0xFF4A2840, 0xFF2A3F5A,
            0xFF3F4A22, 0xFF502D2D, 0xFF1D4652, 0xFF45355B, 0xFF2F4B3A, 0xFF55462A
    };

    private Itv() {
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static float sp(Context c, float v) {
        // Respects the system font scale so 1.3x text never gets clipped by fixed heights.
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics());
    }

    public static int tileColor(String seed) {
        int h = seed == null ? 0 : seed.hashCode();
        return TILE_COLORS[Math.abs(h) % TILE_COLORS.length];
    }

    public static int blend(int base, int over, float ratio) {
        int r = (int) (Color.red(base) * (1 - ratio) + Color.red(over) * ratio);
        int g = (int) (Color.green(base) * (1 - ratio) + Color.green(over) * ratio);
        int b = (int) (Color.blue(base) * (1 - ratio) + Color.blue(over) * ratio);
        return Color.argb(255, r, g, b);
    }

    public static GradientDrawable roundRect(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable gradient(int from, int to, float radiusDp, Context c, boolean horizontal) {
        GradientDrawable g = new GradientDrawable(
                horizontal ? GradientDrawable.Orientation.LEFT_RIGHT : GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{from, to});
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static TextView text(Context c, String s, int spSize, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        t.setLineSpacing(0, 1.1f);
        return t;
    }

    /** Page title with a leading path-drawn accent icon (28dp title, 28dp icon). */
    public static android.widget.LinearLayout titleRow(Context c, String iconName, String title) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(c);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        if (iconName != null) {
            android.view.View icon = PathIcons.view(c, iconName, 28, COLOR_ACCENT);
            android.widget.LinearLayout.LayoutParams ilp = new android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
            ilp.rightMargin = dp(c, 10);
            row.addView(icon, ilp);
        }
        row.addView(text(c, title, SP_TITLE, COLOR_TEXT, true));
        return row;
    }

    public static FrameLayout.LayoutParams match(int width, int height) {
        return new FrameLayout.LayoutParams(width, height);
    }

    /**
     * Fixed-height blank spacer. The height lives in onMeasure, not only in LayoutParams: a plain
     * View under an AT_MOST spec (a vertical LinearLayout with MATCH_PARENT height, e.g. the setup
     * wizard) reports the whole remaining height as its measured height, and addSpaced() replaces
     * the LayoutParams with WRAP_CONTENT anyway. Either way the spacer would swallow the screen.
     */
    public static View spacer(Context c, final int heightDp) {
        final Context ctx = c;
        View v = new View(c) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthMeasureSpec), dp(ctx, heightDp));
            }
        };
        v.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, heightDp)));
        return v;
    }

    /** Fullscreen dark window; status/navigation bars hidden on TV and phones alike. */
    public static void setupWindow(Activity a) {
        Window w = a.getWindow();
        w.setBackgroundDrawableResource(android.R.color.black);
        w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        View decor = w.getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        w.setStatusBarColor(Color.BLACK);
        w.setNavigationBarColor(Color.BLACK);
    }

    /** Padding based on the persisted overscan percentage (0/3/5/8). Safe to call repeatedly. */
    public static void applyOverscan(Context c, View root) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int percent = sp.getInt(KEY_OVERSCAN, 5);
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int px = Math.round(dm.widthPixels * percent / 100f);
        int py = Math.round(dm.heightPixels * percent / 100f);
        root.setPadding(px, py, px, py);
    }
}