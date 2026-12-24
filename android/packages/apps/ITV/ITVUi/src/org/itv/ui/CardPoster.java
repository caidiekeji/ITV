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

    private final int[] palette;
    private final TextView badge;
    private final TextView title;

    public CardPoster(Context c, String titleText, String badgeText, String glyphName, String seed) {
        super(c);
        this.palette = Itv.paletteFor(seed);
        setBackground(Itv.posterArt(c, RADIUS_DP, palette, false));
        Itv.noFocusHighlight(this);
        setFocusable(true);
        setFocusableInTouchMode(true);

        int glyphBox = Itv.dp(c, 48);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(glyphBox, glyphBox);
        glp.gravity = Gravity.TOP | Gravity.LEFT;
        glp.leftMargin = Itv.dp(c, 24);
        glp.topMargin = Itv.dp(c, 28);
        if (glyphName != null) {
            IconView glyph = new IconView(c, glyphName, 48, Color.WHITE);
            addView(glyph, glp);
        } else {
            // Monogram fallback for catalogue entries without a built-in Path glyph.
            String name = titleText == null || titleText.isEmpty() ? "?" : titleText.substring(0, 1).toUpperCase();
            TextView mono = Itv.mediumText(c, name, 34, Color.WHITE);
            mono.setGravity(Gravity.CENTER);
            mono.setIncludeFontPadding(false);
            addView(mono, glp);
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
        if (getChildCount() > 0) {
            removeViewAt(0);
        }
        ImageView iv = new ImageView(getContext());
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImageDrawable(icon);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(Itv.dp(getContext(), 56), Itv.dp(getContext(), 56));
        glp.gravity = Gravity.TOP | Gravity.LEFT;
        glp.leftMargin = Itv.dp(getContext(), 20);
        glp.topMargin = Itv.dp(getContext(), 24);
        addView(iv, 0, glp);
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
