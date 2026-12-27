package org.itv.ui;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * Apple TV+ / Top Shelf style landscape card: exact 16:9 (256x144dp), concentric 22dp radius,
 * pure colour field with an upper-right light bloom, one large white 24-grid Path glyph on the
 * left (or typographic monogram for unbranded store entries), optional dark frosted category pill
 * top-right (Home passes null -> no badge), and a single 22sp Medium white title bottom-left.
 * Focus never washes the artwork in blue: it keeps the colour intact and sharpens the specular
 * rim while FocusFrame lifts 1.08x with a soft 12dp shadow.
 */
public final class CardPoster extends FrameLayout {
    public static final int WIDTH_DP = 256;
    public static final int HEIGHT_DP = 144;
    public static final int RADIUS_DP = 22;

    /** Artwork zone (top-left): 24dp inset, 84dp square; the glyph's ink is centred on its middle. */
    private static final int ART_INSET_DP = 24;
    private static final int ART_BOX_DP = 84;
    private static final int MONOGRAM_BOX_DP = 48;

    private final FrameLayout artZone;
    private final int[] palette;
    private final TextView badge;
    private final TextView title;
    private IconView glyphView;

    public CardPoster(Context c, String titleText, String badgeText, String glyphName, String seed) {
        super(c);
        this.palette = Itv.paletteFor(seed);
        setBackground(Itv.posterArt(c, RADIUS_DP, palette, false));
        Itv.noFocusHighlight(this);
        setFocusable(true);
        setFocusableInTouchMode(true);

        int artInset = Itv.dp(c, ART_INSET_DP);
        int artBox = Itv.dp(c, ART_BOX_DP);
        // Artwork zone: a real, non-focusable child (first child, so drawChild paints the glyph
        // before badge/title) that is only a geometry anchor — it draws nothing itself.
        artZone = new FrameLayout(c);
        artZone.setFocusable(false);
        artZone.setWillNotDraw(true);
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(artBox, artBox);
        alp.gravity = Gravity.TOP | Gravity.LEFT;
        alp.leftMargin = artInset;
        alp.topMargin = artInset;
        addView(artZone, alp);
        if (glyphName != null) {
            glyphView = new IconView(c, glyphName, 48, Color.WHITE);
        } else {
            // Monogram fallback for catalogue entries without a built-in Path glyph: a 48dp square
            // centred in the 84dp artwork zone, so the letter sits where a glyph's ink would.
            String name = titleText == null || titleText.isEmpty() ? "?" : titleText.substring(0, 1).toUpperCase();
            TextView mono = Itv.mediumText(c, name, 34, Color.WHITE);
            mono.setGravity(Gravity.CENTER);
            mono.setIncludeFontPadding(false);
            int monoBox = Itv.dp(c, MONOGRAM_BOX_DP);
            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(monoBox, monoBox);
            mlp.gravity = Gravity.TOP | Gravity.LEFT;
            mlp.leftMargin = artZone.getLeft() + (artBox - monoBox) / 2;
            mlp.topMargin = artZone.getTop() + (artBox - monoBox) / 2;
            addView(mono, mlp);
        }

        badge = Itv.mediumText(c, badgeText == null ? "" : badgeText, Itv.SP_CARD_BADGE, Color.WHITE);
        badge.setBackground(Itv.roundRect(0xA60B0E14, 10, c)); // 65% ink frosted pill over the light bloom
        badge.setPadding(Itv.dp(c, 9), Itv.dp(c, 4), Itv.dp(c, 9), Itv.dp(c, 4));
        badge.setVisibility(badgeText == null || badgeText.isEmpty() ? GONE : VISIBLE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.TOP | Gravity.RIGHT;
        blp.topMargin = Itv.dp(c, 14);
        blp.rightMargin = Itv.dp(c, 14);
        addView(badge, blp);

        title = Itv.mediumText(c, titleText == null ? "" : titleText, Itv.SP_POSTER_TITLE, Color.WHITE);
        title.setMaxLines(1);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        tlp.leftMargin = Itv.dp(c, 22);
        tlp.rightMargin = Itv.dp(c, 22);
        tlp.bottomMargin = Itv.dp(c, 15);
        addView(title, tlp);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                setBackground(Itv.posterArt(getContext(), RADIUS_DP, palette, hasFocus));
            }
        });
    }

    /** Paints the glyph over the poster artwork in the current draw pass. */
    @Override
    protected boolean drawChild(android.graphics.Canvas canvas, android.view.View child, long drawingTime) {
        boolean r = super.drawChild(canvas, child, drawingTime);
        if (child == artZone && glyphView != null) {
            float cx = artZone.getLeft() + artZone.getWidth() / 2f;
            float cy = artZone.getTop() + artZone.getHeight() / 2f;
            glyphView.drawCentered(canvas, cx, cy, glyphView.defaultScale());
            r = true;
        }
        return r;
    }

    /** Consumer app poster: ITV glyph palette for known apps, real app icon tile otherwise. */
    public static CardPoster forApp(Context c, String label, String pkg, android.graphics.drawable.Drawable icon) {
        String glyph = Itv.glyphFor(pkg);
        CardPoster p = glyph != null
                ? new CardPoster(c, label, null, glyph, pkg)
                : new CardPoster(c, label, null, (String) null, pkg);
        if (glyph == null && icon != null) {
            p.setTopIcon(icon);
        }
        return p;
    }

    private void setTopIcon(android.graphics.drawable.Drawable icon) {
        ImageView iv = new ImageView(getContext());
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImageDrawable(icon);
        // real app icon tile: centred on the same artwork zone as the glyph fallback
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(Itv.dp(getContext(), 56), Itv.dp(getContext(), 56));
        glp.gravity = Gravity.TOP | Gravity.LEFT;
        glp.leftMargin = artZone.getLeft() + (artZone.getWidth() - glp.width) / 2;
        glp.topMargin = artZone.getTop() + (artZone.getHeight() - glp.height) / 2;
        addView(iv, 1, glp); // index 1: above the artwork zone anchor, below badge/title
    }

    public void setTitle(String s) {
        title.setText(s);
    }

    public void setBadge(String s) {
        badge.setText(s == null ? "" : s);
        badge.setVisibility(s == null || s.isEmpty() ? GONE : VISIBLE);
    }

    public String title() {
        return title.getText().toString();
    }
}
