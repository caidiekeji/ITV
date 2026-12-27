package org.itv.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * tvOS app icon lockup: landscape 5:3 rounded-rectangle icon (160x96dp, radius 20dp) with a
 * concentric white specular rim on focus and NO enclosing glass box. ITV built-ins draw a pure
 * colour gradient + centred 38dp white Path glyph; third-party Drawables sit as a rounded 64dp
 * icon inside a graphite platter (AppsActivity grid). On the Home shelf (labelOnFocusOnly=true)
 * the label sits in a fixed 22dp slot and fades in only for the focused icon, exactly like tvOS 17.
 */
public final class AppIconView extends LinearLayout {
    public static final int ICON_W_DP = 160;
    public static final int ICON_H_DP = 96;
    public static final int LABEL_SLOT_DP = 22;
    private static final int RADIUS_DP = 20;

    private final FrameLayout iconBox;
    private final TextView label;
    private final int[] palette;
    private boolean labelOnFocusOnly;
    private boolean focused;
    /** Optical centre of a tvOS 5:3 platter: slightly right of geometric centre (54% x, 50% y). */
    private static final float GLYPH_CX = 0.54f;
    private static final float GLYPH_CY = 0.50f;
    private IconView glyphView;

    public static AppIconView forApp(Context c, String labelText, String pkg, Drawable drawable) {
        String glyph = Itv.glyphFor(pkg);
        if (glyph != null) {
            return new AppIconView(c, labelText, glyph, null, Itv.paletteFor(pkg));
        }
        return new AppIconView(c, labelText, null, drawable, Itv.neutralPalette());
    }

    public static AppIconView forGlyph(Context c, String labelText, String glyphName, String seed) {
        return new AppIconView(c, labelText, glyphName, null, Itv.paletteFor(seed));
    }

    private AppIconView(Context c, String labelText, String glyphName, Drawable drawable, int[] palette) {
        super(c);
        this.palette = palette;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        Itv.noFocusHighlight(this);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(Color.TRANSPARENT);

        iconBox = new FrameLayout(c) {
            @Override
            protected void dispatchDraw(android.graphics.Canvas canvas) {
                super.dispatchDraw(canvas);
                if (glyphView != null) {
                    // Centre the glyph's stroked ink (IconView.drawCentered -> IconInk shift) on the
                    // platter's optical centre, so tall/wide glyphs sit balanced in the 5:3 card.
                    float cx = getWidth() * GLYPH_CX;
                    float cy = getHeight() * GLYPH_CY;
                    glyphView.drawCentered(canvas, cx, cy, glyphView.defaultScale());
                }
            }
        };
        iconBox.setBackground(Itv.iconPlatter(c, RADIUS_DP, palette, false));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                Itv.dp(c, ICON_W_DP), Itv.dp(c, ICON_H_DP));
        addView(iconBox, blp);
        // Elevation shadow outline covers ONLY the 5:3 icon (never the transparent label slot below).
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), iconBox.getBottom(),
                        Itv.dp(view.getContext(), RADIUS_DP));
            }
        });

        if (glyphName != null) {
            glyphView = new IconView(c, glyphName, 38, Color.WHITE);
            glyphView.setVisibility(INVISIBLE); // drawn by iconBox.dispatchDraw at the optical centre
            iconBox.addView(glyphView, new FrameLayout.LayoutParams(0, 0));
        } else if (drawable != null) {
            ImageView iv = new ImageView(c);
            int box = Itv.dp(c, 64);
            iv.setBackground(Itv.roundRect(0xFF1D212B, 14, c));
            iv.setClipToOutline(true);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageDrawable(drawable);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(box, box);
            ilp.gravity = Gravity.CENTER;
            iconBox.addView(iv, ilp);
        }

        label = Itv.mediumText(c, labelText == null ? "" : labelText, Itv.SP_ICON_LABEL, Color.WHITE);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setIncludeFontPadding(false);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                Itv.dp(c, ICON_W_DP), Itv.dp(c, LABEL_SLOT_DP));
        llp.topMargin = Itv.dp(c, 8);
        addView(label, llp);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(android.view.View v, boolean hasFocus) {
                focused = hasFocus;
                iconBox.setBackground(Itv.iconPlatter(getContext(), RADIUS_DP, palette, hasFocus));
                updateLabel(hasFocus);
            }
        });
        updateLabel(false);
    }

    /** Home mode: only the focused icon reveals its name (tvOS 17 behaviour, zero height shift). */
    public AppIconView setLabelOnFocusOnly(boolean on) {
        this.labelOnFocusOnly = on;
        updateLabel(focused);
        return this;
    }

    private void updateLabel(boolean hasFocus) {
        if (labelOnFocusOnly) {
            label.setTextColor(Color.WHITE);
            float target = hasFocus ? 1f : 0f;
            if (Itv.motionEnabled(getContext())) {
                label.animate().alpha(target).setDuration(Itv.ANIM_LABEL).start();
            } else {
                label.setAlpha(target);
            }
        } else {
            label.setAlpha(1f);
            label.setTextColor(hasFocus ? Color.WHITE : Itv.COLOR_TEXT2);
        }
    }

    public void setLabel(String s) {
        label.setText(s);
    }
}
