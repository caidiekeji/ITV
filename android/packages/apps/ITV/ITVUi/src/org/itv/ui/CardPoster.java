package org.itv.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Wide content card 240x140dp as a tinted liquid-glass pane: app icon 52dp top-left, small glass
 * badge top-right, title 18sp bold bottom-left. No description line — the card carries identity
 * (icon + name), not prose. The app tile colour glows through the frosted fill (contrast-safe:
 * white title >= 9:1 on every tint); focus brightens the glass and relies on FocusFrame for the
 * 1.10x scale + 8dp lift.
 */
public final class CardPoster extends FrameLayout {
    public static final int WIDTH_DP = 240;
    public static final int HEIGHT_DP = 140;
    private static final int RADIUS_DP = 20;

    private final int baseColor;
    private final TextView badge;
    private final TextView title;

    public CardPoster(Context c, String titleText, String badgeText, int color) {
        this(c, titleText, badgeText, color, null);
    }

    public CardPoster(Context c, String titleText, String badgeText, int color, Drawable icon) {
        super(c);
        this.baseColor = color;
        setBackground(Itv.glassTinted(c, RADIUS_DP, color, false));
        setPadding(Itv.dp(c, 14), Itv.dp(c, 12), Itv.dp(c, 14), Itv.dp(c, 14));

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
            iconBox.setBackground(Itv.roundRect(Itv.COLOR_GLASS_SOFT, 14, c));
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
        badge.setBackground(Itv.roundRect(0x29FFFFFF, 10, c));
        badge.setPadding(Itv.dp(c, 9), Itv.dp(c, 4), Itv.dp(c, 9), Itv.dp(c, 4));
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

        addView(col, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                setBackground(Itv.glassTinted(getContext(), RADIUS_DP, baseColor, hasFocus));
            }
        });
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
