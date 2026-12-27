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

/**
 * ITVUi design tokens + small factory helpers (PRD §9). All values are code constants.
 *
 * <p>Visual language: Apple tvOS Settings (deep-space backdrop, inset-grouped dark cards, a white
 * focus plate with dark text, coloured squircle glyph tiles, two-column list pages). Every colour
 * pair used for text/glyphs is formula-checked in tests/test_ui_contrast.py.
 */
public final class Itv {
    // ---- Surface scale (dark appearance) ----
    /** Deep-space backdrop behind everything (also the dark label colour on the white focus plate). */
    public static final int COLOR_BASE = 0xFF0B0D12;
    /** Dark text / glyph on a white focused plate or accent fill (17.7:1 on plate, 5.3:1 on accent). */
    public static final int COLOR_BG = COLOR_BASE;
    /** Inset-grouped card surface; all list rows sit on it (15.6:1 with TEXT, 8.5:1 with TEXT2). */
    public static final int COLOR_SURFACE = 0xFF1C1C1E;
    /** Hairline separator inside grouped cards (decorative, never carries meaning on its own). */
    public static final int COLOR_SEPARATOR = 0xFF38383A;
    /** White focus plate of the focused list row (tvOS Settings highlight). */
    public static final int COLOR_FOCUS_PLATE = 0xFFF2F2F7;
    /** Primary label on the white plate (17.7:1). */
    public static final int COLOR_ON_PLATE = 0xFF0B0D12;
    /** Secondary label / chevron on the white plate (8.1:1). */
    public static final int COLOR_ON_PLATE_2 = 0xFF48484F;
    /** Tertiary hint on the white plate (4.5:1). */
    public static final int COLOR_ON_PLATE_3 = 0xFF6E6E77;
    /** Destructive label on the white plate (4.8:1; COLOR_ERROR would drop to 3.1:1 on white). */
    public static final int COLOR_ERROR_ON_PLATE = 0xFFC9302C;
    /** HUD fill for OSD volume panel / toasts / home source pill (95% opaque dark, 15.1:1 with TEXT). */
    public static final int COLOR_HUD = 0xF21F1F23;
    /** Neutral track behind the volume segments / progress (decorative). */
    public static final int COLOR_TRACK = 0xFF3A3A3C;
    /**
     * Unfocused list row fill: 6% white over the backdrop. tvOS Settings draws every row as a
     * frosted pill, so the list reads as a column of objects instead of loose text; the focused
     * row swaps to the opaque white plate. 6% is the largest value that keeps the red destructive
     * label above 4.5:1 against the brightest ambient blob behind the list.
     */
    public static final int COLOR_ROW_FILL = 0x0FFFFFFF;

    // ---- Content colours ----
    /** Primary label on dark surfaces (17.9:1 on BASE, 15.6:1 on SURFACE). */
    public static final int COLOR_TEXT = 0xFFF5F5F7;
    /** Secondary label / value / caption on dark surfaces (9.7:1 on BASE, 8.5:1 on SURFACE). */
    public static final int COLOR_TEXT2 = 0xFFB6B6C4;
    /** Tertiary label: group headers, hint text (7.0:1 on BASE, 6.1:1 on SURFACE). */
    public static final int COLOR_TEXT3 = 0xFF9A9AA6;
    /** System blue accent: focus-independent details only (section glyphs, checks, links). 5.3:1 on BASE. */
    public static final int COLOR_ACCENT = 0xFF0A84FF;
    /** Error text / glyphs on dark surfaces (5.7:1 on BASE, 5.0:1 on SURFACE). */
    public static final int COLOR_ERROR = 0xFFFF453A;

    // Calm, low-saturation ambient light so the colourful posters/icons carry the colour (not the wallpaper).
    public static final int AMBIENT_BLOB_INDIGO = 0x242A4C8F;     // 14% slate blue, top-left
    public static final int AMBIENT_BLOB_VIOLET = 0x1E4A347A;     // 12% muted plum, right
    public static final int AMBIENT_BLOB_TEAL = 0x1A1F5E68;       // 10% deep teal-slate, bottom

    // ---- Icon tile tones: saturated squircle + white glyph (all >= 4.6:1 white-on-tone) ----
    public static final int TONE_BLUE = 0xFF0A6FD6;       // network, downloads, store
    public static final int TONE_GREEN = 0xFF1E843E;      // developer, install success
    public static final int TONE_INDIGO = 0xFF5E5CE6;     // display, wizard
    public static final int TONE_ORANGE = 0xFFB05A05;     // apps, maintenance
    public static final int TONE_PINK = 0xFFD23658;       // sound, diagnostics
    public static final int TONE_PURPLE = 0xFF9B4CD0;     // remote, key remap
    public static final int TONE_TEAL = 0xFF11788D;       // storage, sources
    public static final int TONE_GRAPHITE = 0xFF6E6E77;   // system, neutral info
    public static final int TONE_RED = 0xFFD9382E;        // destructive / alerts

    // ---- Type scale (sp) ----
    public static final int SP_PAGE = 34;                         // settings page title (centered, bold)
    public static final int SP_HERO = 26;                         // store/wizard page title
    public static final int SP_ROW = 20;                          // list row label (medium)
    public static final int SP_VALUE = 16;                        // list row value
    public static final int SP_GROUP = 14;                        // group header above a card
    public static final int SP_CAPTION = 16;                      // left-pane focused-row description
    public static final int SP_CLOCK = 36;
    public static final int SP_SECTION = 21;                      // shelf header
    public static final int SP_POSTER_TITLE = 22;                 // 16:9 poster bottom-left title
    public static final int SP_STATUS = 15;                       // clock-bar date / status / chip
    public static final int SP_CARD_BADGE = 11;                   // optional category pill (Store)
    public static final int SP_ICON_LABEL = 14;                   // tvOS 5:3 icon label
    public static final int SP_TITLE = 26;                        // state / dialog title
    public static final int SP_SUBTITLE = 18;
    public static final int SP_BODY = 15;
    public static final int SP_SMALL = 13;

    // ---- Layout (dp) ----
    public static final int PAGE_PAD_X = 56;                      // page side padding inside overscan
    public static final int PAGE_PAD_Y = 20;
    public static final int PAGE_GAP = 40;                        // left pane <-> right list gutter
    public static final int PANE_LEFT_W = 340;                    // fixed left hero column
    public static final int HERO_TILE_DP = 240;                   // big squircle on the left pane
    public static final int HERO_GLYPH_DP = 108;                  // glyph inside the hero squircle
    public static final float SQUIRCLE_RADIUS_F = 0.225f;         // tvOS superellipse approximation
    public static final int LIST_MAX_W = 720;                     // right column list width cap
    public static final int ROW_MIN_H = 54;                       // list row height
    public static final int ROW_PAD_L = 16;
    public static final int ROW_PAD_R = 14;
    public static final int ROW_GAP = 6;                          // vertical gap between rows
    public static final int ROW_ICON_DP = 30;                     // row squircle tile (30dp)
    public static final int ROW_ICON_RADIUS = 7;
    public static final int ROW_ICON_GLYPH_DP = 19;
    public static final int ROW_ICON_GAP = 12;
    public static final int ROW_RADIUS = 12;                      // focus plate corner radius
    public static final int GROUP_GAP = 22;                       // vertical gap between groups
    public static final int GROUP_HEADER_GAP = 6;
    public static final int TITLE_TILE_DP = 44;
    public static final int TITLE_GLYPH_DP = 24;

    public static final int ANIM_FAST = 100;
    public static final int ANIM_MID = 150;
    public static final int ANIM_SLOW = 200;

    // Motion tokens: tvOS-like gentle lift (scale + soft shadow; focused icon adds a crisp white rim).
    public static final float FOCUS_SCALE_CARD = 1.08f;   // 16:9 posters & 5:3 app icons
    public static final float FOCUS_SCALE_TILE = 1.06f;   // compact grid icons
    public static final float FOCUS_SCALE_CHIP = 1.05f;   // clock-bar pill
    public static final float FOCUS_SCALE_ROW = 1.02f;    // list rows (white plate + lift)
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

    private static int blend(int base, int over, float ratio) {
        int r = (int) (Color.red(base) * (1 - ratio) + Color.red(over) * ratio);
        int g = (int) (Color.green(base) * (1 - ratio) + Color.green(over) * ratio);
        int b = (int) (Color.blue(base) * (1 - ratio) + Color.blue(over) * ratio);
        return Color.argb(255, r, g, b);
    }

    private static int withAlpha(int color, int alpha) {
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

    // ---- Surface helpers (tvOS Settings language, no glass/blur) ----

    /** Inset-grouped card surface: flat COLOR_SURFACE rounded rect. */
    public static GradientDrawable surface(Context c, float radiusDp) {
        return roundRect(COLOR_SURFACE, radiusDp, c);
    }

    /** White focus plate of the focused list row: flat COLOR_FOCUS_PLATE rounded rect. */
    public static GradientDrawable focusPlate(Context c, float radiusDp) {
        return roundRect(COLOR_FOCUS_PLATE, radiusDp, c);
    }

    /** Dark HUD capsule (OSD volume panel, toasts, home source pill). */
    public static GradientDrawable hud(Context c, float radiusDp) {
        return roundRect(COLOR_HUD, radiusDp, c);
    }

    /** Unfocused list row: frosted 8%-white pill over the backdrop (tvOS Settings row). */
    public static GradientDrawable rowFill(Context c, float radiusDp) {
        return roundRect(COLOR_ROW_FILL, radiusDp, c);
    }

    /** Vertical column that lets focused children overdraw their layout box. */
    public static android.widget.LinearLayout column(Context c) {
        android.widget.LinearLayout l = new android.widget.LinearLayout(c);
        l.setOrientation(android.widget.LinearLayout.VERTICAL);
        allowOverflow(l);
        return l;
    }

    /** Adds a child to a vertical column with a fixed bottom gap. */
    public static void addSpaced(android.widget.LinearLayout parent, View child, int gapDp) {
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(parent.getContext(), gapDp);
        parent.addView(child, lp);
    }

    /**
     * Coloured squircle tile: a TONE_* fill with a slight top-down shade (top 8% darker, never
     * lighter) so white glyph contrast stays >= 4.6:1 at every pixel, plus a 1dp soft rim.
     */
    public static android.graphics.drawable.Drawable toneTile(Context c, int tone, float radiusDp) {
        float r = dp(c, radiusDp);
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{blend(tone, Color.BLACK, 0.08f), tone});
        fill.setCornerRadius(r);
        GradientDrawable rim = new GradientDrawable();
        rim.setColor(Color.TRANSPARENT);
        rim.setCornerRadius(r);
        rim.setStroke(Math.max(1, Math.round(dp(c, 1f))), 0x26FFFFFF);
        return new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{fill, rim});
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

    /**
     * Page title with a leading coloured squircle glyph tile (tvOS Settings icon language): the
     * tile is a fixed square so the title baseline never moves with the glyph, and IconView
     * centres the glyph's ink inside the tile.
     */
    public static android.widget.LinearLayout titleRow(Context c, String iconName, String title) {
        return titleRow(c, iconName, title, TONE_GRAPHITE);
    }

    public static android.widget.LinearLayout titleRow(Context c, String iconName, String title, int tone) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(c);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        if (iconName != null) {
            int box = dp(c, TITLE_TILE_DP);
            android.widget.FrameLayout tile = new android.widget.FrameLayout(c);
            tile.setFocusable(false);
            tile.setBackground(toneTile(c, tone > 0 ? tone : TONE_GRAPHITE, TITLE_TILE_DP * SQUIRCLE_RADIUS_F));
            IconView icon = new IconView(c, iconName, TITLE_GLYPH_DP, Color.WHITE);
            tile.addView(icon, new android.widget.FrameLayout.LayoutParams(0, 0, android.view.Gravity.CENTER));
            android.widget.LinearLayout.LayoutParams ilp = new android.widget.LinearLayout.LayoutParams(box, box);
            ilp.rightMargin = dp(c, 14);
            row.addView(tile, ilp);
        }
        android.widget.TextView t = text(c, title, SP_TITLE, COLOR_TEXT, true);
        t.setIncludeFontPadding(false);
        row.addView(t);
        return row;
    }

    /** Coloured squircle glyph tile for headings and empty states. */
    public static android.widget.FrameLayout glyphTile(Context c, String iconName, int tone, float sizeDp, float glyphDp) {
        android.widget.FrameLayout tile = new android.widget.FrameLayout(c);
        tile.setFocusable(false);
        float radius = sizeDp * SQUIRCLE_RADIUS_F;
        tile.setBackground(toneTile(c, tone, radius));
        IconView icon = new IconView(c, iconName, glyphDp, Color.WHITE);
        tile.addView(icon, new android.widget.FrameLayout.LayoutParams(0, 0, android.view.Gravity.CENTER));
        return tile;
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