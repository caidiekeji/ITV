package org.itv.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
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
    /** Secondary text: lifted from #9A9AA5 so it still clears 4.5:1 on frosted glass (4.92:1 worst case). */
    public static final int COLOR_TEXT2 = 0xFFB6B6C4;
    public static final int COLOR_ACCENT = 0xFF3D8BFF;
    public static final int COLOR_ERROR = 0xFFFF5A5A;
    /** Secondary text on a focused glass surface (accent-tinted; 5.07:1 worst case). */
    public static final int COLOR_TEXT_ON_FOCUS = 0xFFE6E6F0;

    // ---- Liquid-glass theme (see design/README.md「液态玻璃主题」).
    // Surfaces are translucent frosted glass over an ambient light backdrop (ink + 3 soft radial
    // blobs); depth comes from a 1dp specular edge + a vertical white sheen, never a solid fill.
    public static final int COLOR_BASE = 0xFF0B0D12;              // tvOS-like deep-space backdrop
    public static final int COLOR_GLASS_SOFT = 0x38000000;        // 22% ink well behind icon glyphs
    public static final int COLOR_GLASS_EDGE = 0x29FFFFFF;        // 16% white hairline specular edge
    public static final int COLOR_GLASS_EDGE_FOCUS = 0x8CFFFFFF;  // 55% white edge on focus
    public static final int COLOR_GLASS_TOP = 0x24FFFFFF;         // 14% white sheen (top)
    public static final int COLOR_GLASS_BOTTOM = 0x0AFFFFFF;      // 4% white (bottom)
    public static final int COLOR_GLASS_FOCUS_TOP = 0x663D8BFF;   // 40% accent tint (top)
    public static final int COLOR_GLASS_FOCUS_BOTTOM = 0x423D8BFF;// 26% accent tint (bottom)
    // Calm, low-saturation ambient light so the colourful posters/icons carry the colour (not the wallpaper).
    public static final int AMBIENT_BLOB_INDIGO = 0x242A4C8F;     // 14% slate blue, top-left
    public static final int AMBIENT_BLOB_VIOLET = 0x1E4A347A;     // 12% muted plum, right
    public static final int AMBIENT_BLOB_TEAL = 0x1A1F5E68;       // 10% deep teal-slate, bottom
    public static final int SP_TILE_TITLE = 20;                   // settings hub tile title (no subtitle)
    public static final int SP_CLOCK = 36;
    public static final int SP_SECTION = 21;                      // shelf header
    public static final int SP_POSTER_TITLE = 22;                 // 16:9 poster bottom-left title
    public static final int SP_STATUS = 15;                       // clock-bar date / status / chip
    public static final int SP_CARD_BADGE = 11;                   // optional category pill (Store)
    public static final int SP_ICON_LABEL = 14;                   // tvOS 5:3 icon label

    public static final int SP_TITLE = 28;
    public static final int SP_SUBTITLE = 18;
    public static final int SP_BODY = 14;
    public static final int SP_CAPTION = 12;

    public static final int ANIM_FAST = 100;
    public static final int ANIM_MID = 150;
    public static final int ANIM_SLOW = 200;

    // Motion tokens: tvOS-like gentle lift (scale + soft shadow; focused icon adds a crisp white rim).
    public static final float FOCUS_SCALE_CARD = 1.08f;   // 16:9 posters & 5:3 app icons
    public static final float FOCUS_SCALE_TILE = 1.06f;   // settings hub tiles (2-column grid)
    public static final float FOCUS_SCALE_CHIP = 1.05f;   // clock-bar pill
    public static final float FOCUS_SCALE_ROW = 1.02f;    // full-width list rows
    public static final float FOCUS_PRESSED = 0.97f;      // D-pad center held down
    public static final int FOCUS_LIFT_DP = 12;           // soft elevation shadow on lift
    public static final int ANIM_FOCUS = 200;             // smooth 200ms lift, 0ms start delay
    public static final int ANIM_LABEL = 160;             // icon label fade in/out
    public static final int ANIM_PRESS = 90;              // press feedback starts within 150ms
    public static final int ANIM_ENTER = 220;             // row reveal on home load
    public static final int ANIM_ENTER_STAGGER = 40;      // per-row stagger

    public static final int GRID_GAP_DP = 32;             // shared gutter: 4x256 + 3x32 = 6x160 + 5x32 = 1120dp

    public static final String PREFS = "itv";
    public static final String KEY_OVERSCAN = "itv_overscan_percent";

    // Apple-style pure colour fields: {deep (left), mid (right), glow (upper-right bloom)}.
    // White glyph/title contrast is formula-checked in tests/test_ui_contrast.py.
    private static final int[][] PALETTES = {
            {0xFF16489E, 0xFF2A6FDB, 0xFF7CC2FF}, // cobalt — upgrade
            {0xFF0B6447, 0xFF118F67, 0xFF6BE8B8}, // emerald — store
            {0xFF2C3039, 0xFF4D5563, 0xFFB8C6DA}, // graphite — settings
            {0xFF853808, 0xFFBA5A11, 0xFFFFB663}, // amber — maintainer
            {0xFF0A4E66, 0xFF0E7594, 0xFF62DEF5}, // deep cyan — diagnostics
            {0xFF48207A, 0xFF733EC2, 0xFFC79BFF}, // plum — setup wizard
            {0xFF272C37, 0xFF3E4759, 0xFFA9BBD9}  // slate — all apps / neutral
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

    /** 24-grid white Path glyph for a built-in ITV package (null for third-party apps). */
    public static String glyphFor(String pkg) {
        if (pkg == null) {
            return null;
        }
        switch (pkg) {
            case "org.itv.ota": return "upgrade";
            case "org.itv.store": return "bag";
            case "org.itv.settings": return "gear";
            case "org.itv.maintainer": return "shield";
            case "org.itv.diag": return "pulse";
            case "org.itv.setup": return "sliders";
            default: return null;
        }
    }

    /** Deterministic curated palette for a package / seed. */
    public static int[] paletteFor(String seed) {
        if (seed == null) {
            return PALETTES[6];
        }
            switch (seed) {
                case "org.itv.ota": return PALETTES[0];
                case "org.itv.store": return PALETTES[1];
                case "org.itv.settings": return PALETTES[2];
                case "org.itv.maintainer": return PALETTES[3];
                case "org.itv.diag": return PALETTES[4];
                case "org.itv.setup": return PALETTES[5];
                default: break;
            }
        int h = seed.hashCode();
        return PALETTES[(h & 0x7FFFFFFF) % PALETTES.length];
    }

    /** Neutral graphite palette (index 6) for "all apps" / non-branded icon boxes. */
    public static int[] neutralPalette() {
        return PALETTES[6];
    }

    public static int blend(int base, int over, float ratio) {
        int r = (int) (Color.red(base) * (1 - ratio) + Color.red(over) * ratio);
        int g = (int) (Color.green(base) * (1 - ratio) + Color.green(over) * ratio);
        int b = (int) (Color.blue(base) * (1 - ratio) + Color.blue(over) * ratio);
        return Color.argb(255, r, g, b);
    }

    public static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    /**
     * Ambient liquid-light backdrop: ink base + three soft radial blobs (indigo top-left, violet
     * right, teal bottom) so the frosted surfaces above have coloured light to let through.
     * API 28 has no RenderEffect backdrop blur; the glass reads through low-alpha fills, the sheen
     * and the specular edge instead (the HTML preview additionally uses backdrop-filter).
     */
    public static android.graphics.drawable.Drawable ambient(Context c) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        float r = Math.max(dm.widthPixels, dm.heightPixels);
        GradientDrawable base = new GradientDrawable();
        base.setColor(COLOR_BASE);
        android.graphics.drawable.Drawable[] layers = {
                base,
                radialBlob(AMBIENT_BLOB_INDIGO, 0.14f, 0.02f, r * 0.62f),
                radialBlob(AMBIENT_BLOB_VIOLET, 0.96f, 0.20f, r * 0.52f),
                radialBlob(AMBIENT_BLOB_TEAL, 0.62f, 1.06f, r * 0.66f)
        };
        return new android.graphics.drawable.LayerDrawable(layers);
    }

    private static GradientDrawable radialBlob(int centerColor, float cx, float cy, float radiusPx) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{centerColor, centerColor & 0x00FFFFFF});
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientCenter(cx, cy);
        g.setGradientRadius(radiusPx);
        return g;
    }

    /** Paints a view with the ambient backdrop (replaces the old opaque COLOR_BG root fill). */
    public static void ambient(View v) {
        if (v != null) {
            v.setBackground(ambient(v.getContext()));
        }
    }

    /** Neutral frosted glass: white sheen (14% -> 4%) + 1dp specular edge; focus = accent-tinted glass. */
    public static android.graphics.drawable.Drawable glass(Context c, float radiusDp, boolean focused) {
        float r = dp(c, radiusDp);
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, focused
                ? new int[]{COLOR_GLASS_FOCUS_TOP, COLOR_GLASS_FOCUS_BOTTOM}
                : new int[]{COLOR_GLASS_TOP, COLOR_GLASS_BOTTOM});
        fill.setCornerRadius(r);
        GradientDrawable edge = new GradientDrawable();
        edge.setColor(Color.TRANSPARENT);
        edge.setCornerRadius(r);
        edge.setStroke(Math.max(2, dp(c, 1)), focused ? COLOR_GLASS_EDGE_FOCUS : COLOR_GLASS_EDGE);
        return new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{fill, edge});
    }

    /**
     * Apple TV+ style poster artwork: pure left-to-right colour field (deep -> mid) + upper-right
     * radial light bloom + bottom-only ink scrim + hairline specular rim. The fill NEVER turns
     * black-mixed olive or blue-on-focus: focus keeps the artwork intact and only sharpens the rim
     * (the lift/scale shadow comes from FocusFrame), so title contrast is identical in both states.
     */
    public static android.graphics.drawable.Drawable posterArt(Context c, float radiusDp, int[] pal,
                                                               boolean focused) {
        float r = dp(c, radiusDp);
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{pal[0], pal[1]});
        base.setCornerRadius(r);
        GradientDrawable glow = radialBlob(withAlpha(pal[2], 0x6B), 0.92f, -0.05f, dp(c, 175));
        glow.setCornerRadius(r);
        GradientDrawable scrim = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0x9E000000});
        scrim.setCornerRadius(r);
        GradientDrawable edge = new GradientDrawable();
        edge.setColor(Color.TRANSPARENT);
        edge.setCornerRadius(r);
        edge.setStroke(Math.max(2, Math.round(dp(c, focused ? 1.5f : 1f))),
                focused ? 0xB8FFFFFF : 0x24FFFFFF);
        return new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{base, glow, scrim, edge});
    }

    /** tvOS 5:3 app icon platter: bright-top/deep-bottom gradient + concentric rim (white 72% on focus). */
    public static android.graphics.drawable.Drawable iconPlatter(Context c, float radiusDp, int[] pal,
                                                                 boolean focused) {
        float r = dp(c, radiusDp);
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{pal[1], pal[0]});
        fill.setCornerRadius(r);
        GradientDrawable edge = new GradientDrawable();
        edge.setColor(Color.TRANSPARENT);
        edge.setCornerRadius(r);
        edge.setStroke(Math.max(2, Math.round(dp(c, focused ? 1.5f : 1f))),
                focused ? 0xB8FFFFFF : 0x1FFFFFFF);
        return new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{fill, edge});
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

    /** Medium-weight (500) text: the SF Pro / tvOS hierarchy voice without heavy bold blocks. */
    public static TextView mediumText(Context c, String s, int spSize, int color) {
        TextView t = text(c, s, spSize, color, false);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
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
        w.setBackgroundDrawable(ambient(a));
        w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        View decor = w.getDecorView();
        decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        w.setStatusBarColor(Color.BLACK);
        w.setNavigationBarColor(Color.BLACK);
    }

    /** False when the system animator duration scale is 0 (developer option / battery saver). */
    public static boolean motionEnabled(Context c) {
        try {
            return Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f;
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * API 26+ paints a rectangular default focus highlight over any focused View; every ITV
     * focusable already draws its own rounded glass focus state, so that system highlight is
     * switched off (it would square off the 16-20dp corners on device).
     */
    public static void noFocusHighlight(View v) {
        if (v != null && android.os.Build.VERSION.SDK_INT >= 26) {
            v.setDefaultFocusHighlightEnabled(false);
        }
    }

    /**
     * Focus feedback for self-managed focusables (rows, tiles, chips, buttons): scale + lift, no
     * outline. 180ms FastOutSlowIn (Material "standard" easing, the decelerated landing reads as
     * "the focused card came closer to the viewer").
     */
    public static void focusScale(View v, boolean focused, float scale) {
        noFocusHighlight(v);
        float s = focused ? scale : 1f;
        float lift = focused ? dp(v.getContext(), FOCUS_LIFT_DP) : 0f;
        if (!motionEnabled(v.getContext())) {
            v.setScaleX(s);
            v.setScaleY(s);
            v.setTranslationZ(lift);
            return;
        }
        v.animate().scaleX(s).scaleY(s).translationZ(lift)
                .setDuration(ANIM_FOCUS).setInterpolator(standardEasing()).start();
    }

    /**
     * Material "standard" curve cubic-bezier(0.4, 0.0, 0.2, 1.0) (same control points as
     * android.support.v4 FastOutSlowInInterpolator, which is @hide in the public android.jar).
     * Newton-Raphson solves x(t)=x then evaluates y(t).
     */
    public static android.view.animation.Interpolator standardEasing() {
        return new android.view.animation.Interpolator() {
            @Override
            public float getInterpolation(float x) {
                if (x <= 0f) {
                    return 0f;
                }
                if (x >= 1f) {
                    return 1f;
                }
                double t = x;
                for (int i = 0; i < 8; i++) {
                    double cx = 3 * 0.4 * (1 - t) * (1 - t) * t + 3 * 0.2 * (1 - t) * t * t + t * t * t;
                    double dx = 3 * 0.4 * (1 - 4 * t + 3 * t * t) + 3 * 0.2 * (2 * t - 3 * t * t) + 3 * t * t;
                    if (Math.abs(cx - x) < 1e-5) {
                        break;
                    }
                    if (Math.abs(dx) < 1e-6) {
                        break;
                    }
                    t = Math.max(0, Math.min(1, t - (cx - x) / dx));
                }
                return (float) (3 * (1 - t) * t * t + t * t * t);
            }
        };
    }

    /** Padding based on the persisted overscan percentage (0/3/5/8). Safe to call repeatedly. */
    public static void applyOverscan(Context c, View root) {
        // Cross-package setting: ItvRuntime.prefs() is backed by Settings.Global for all ITV apps.
        int percent = org.itv.capability.android.ItvRuntime.isReady()
                ? org.itv.capability.android.ItvRuntime.get().overscanPercent() : 0;
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int px = Math.round(dm.widthPixels * percent / 100f);
        int py = Math.round(dm.heightPixels * percent / 100f);
        root.setPadding(px, py, px, py);
        allowOverflow(root);
    }

    /**
     * Focused targets scale up (1.02-1.10x) and must overdraw their layout box. A ViewGroup
     * clips children to its padded content box by default (clipToPadding), which sliced the
     * rounded corners and side highlights off the focused glass at the container's inner edge;
     * every container on a focus path turns both clips off.
     */
    public static void allowOverflow(View v) {
        if (v instanceof ViewGroup) {
            ((ViewGroup) v).setClipChildren(false);
            ((ViewGroup) v).setClipToPadding(false);
        }
    }
}