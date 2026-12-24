package org.itv.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Wide content card 240x140dp (Android TV wide-card class, ~16:9.3): app icon tile 52dp top-left,
 * category badge top-right, title 18sp + one-line description bottom. The background is a vertical
 * gradient from the app's tile colour down to 80% black (contrast-safe scrim under the text, per
 * the TV compact-card guideline). Focus brightens the top of the gradient by 10% and relies on
 * FocusFrame for the 1.10x scale + 8dp lift.
 */
public final class CardPoster extends FrameLayout {
    public static final int WIDTH_DP = 240;
    public static final int HEIGHT_DP = 140;
    private static final int RADIUS_DP = 16;

    private final int baseColor;
    private TextView badge;
    private final TextView title;
    private final TextView subtitle;

    public CardPoster(Context c, String titleText, String badgeText, int color) {
        this(c, titleText, null, badgeText, color, null);
    }

    public CardPoster(Context c, String titleText, String subtitleText, String badgeText, int color, Drawable icon) {
        super(c);
        this.baseColor = color;
        setBackground(background(false, c));
        setPadding(Itv.dp(c, 14), Itv.dp(c, 12), Itv.dp(c, 14), Itv.dp(c, 12));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.TOP);

        FrameLayout iconBox = new FrameLayout(c);
        int box = Itv.dp(c, 52);
        if (icon != null) {
            ImageView iv = new ImageView(c);
            iv.setLayoutParams(new FrameLayout.LayoutParams(box, box));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageDrawable(icon);
            iconBox.addView(iv);
        } else {
            iconBox.setBackground(Itv.roundRect(0x33FFFFFF, 14, c));
            IconView glyph = PathIcons.view(c, "apps", 26, Itv.COLOR_TEXT);
            FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            glp.gravity = Gravity.CENTER;
            iconBox.addView(glyph, glp);
        }
        top.addView(iconBox, new LinearLayout.LayoutParams(box, box));

        View spacer = new View(c);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        badge = Itv.text(c, badgeText == null ? "" : badgeText, Itv.SP_CAPTION, Itv.COLOR_TEXT, true);
        badge.setBackground(Itv.roundRect(0x66000000, 6, c));
        badge.setPadding(Itv.dp(c, 8), Itv.dp(c, 3), Itv.dp(c, 8), Itv.dp(c, 3));
        badge.setVisibility(badgeText == null || badgeText.isEmpty() ? GONE : VISIBLE);
        top.addView(badge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View grow = new View(c);
        col.addView(grow, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        title = Itv.text(c, titleText == null ? "" : titleText, Itv.SP_SUBTITLE, Itv.COLOR_TEXT, true);
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        subtitle = Itv.text(c, subtitleText == null ? "" : subtitleText, Itv.SP_CAPTION, Itv.COLOR_TEXT2, false);
        subtitle.setMaxLines(1);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        subtitle.setVisibility(subtitleText == null || subtitleText.isEmpty() ? GONE : VISIBLE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Itv.dp(c, 3);
        col.addView(subtitle, slp);

        addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                setBackground(background(hasFocus, getContext()));
                subtitle.setTextColor(hasFocus ? Itv.COLOR_TEXT_ON_FOCUS : Itv.COLOR_TEXT2);
            }
        });
    }

    private GradientDrawable background(boolean focused, Context c) {
        int top = focused ? Itv.blend(baseColor, Color.WHITE, 0.10f) : baseColor;
        int bottom = Itv.blend(baseColor, Color.BLACK, 0.82f);
        return Itv.gradient(top, bottom, RADIUS_DP, c, false);
    }

    public void setTitle(String s) {
        title.setText(s);
    }

    public void setSubtitle(String s) {
        subtitle.setText(s == null ? "" : s);
        subtitle.setVisibility(s == null || s.isEmpty() ? GONE : VISIBLE);
    }

    public void setBadge(String s) {
        badge.setText(s == null ? "" : s);
        badge.setVisibility(s == null || s.isEmpty() ? GONE : VISIBLE);
    }

    public String title() {
        return title.getText().toString();
    }

    public String subtitle() {
        return subtitle.getText().toString();
    }
}