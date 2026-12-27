package org.itv.ui;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * tvOS Settings list row: {@code [leading squircle glyph] label ......... value >}
 *
 * <p>Three visual rules come straight from the tvOS Settings reference:
 * <ol>
 *   <li>every row is a frosted pill on the page backdrop (never loose text);</li>
 *   <li>the focused row turns into an opaque white plate with dark text and lifts 1.02x;</li>
 *   <li>rows carry no inline description — the description of the focused row is shown in the
 *       page's left pane ({@link SettingsPage}), exactly like tvOS. On narrow (non-TV) screens
 *       the page has no left pane, so {@link #setInlineHint(boolean)} puts it back under the
 *       label instead of dropping the information.</li>
 * </ol>
 */
public final class SettingRow extends LinearLayout {

    private final TextView title;
    private final TextView hint;
    private final TextView value;
    private final IconView icon;
    private final IconView chevron;
    private final FrameLayout iconWell;
    private final java.util.ArrayList<OnFocusChangeListener> watchers =
            new java.util.ArrayList<OnFocusChangeListener>();

    private boolean focused;
    private boolean scaled;
    private boolean destructive;
    private boolean chevronOn;
    private boolean inlineHint;
    private String hintText = "";

    /** Label only (a plain list entry). */
    public SettingRow(Context c, String titleText) {
        this(c, titleText, null);
    }

    /** Label + description (description is rendered by the page, not inside the row). */
    public SettingRow(Context c, String titleText, String hintText) {
        this(c, 0, null, titleText, hintText);
    }

    /** Label + leading coloured squircle glyph + description. */
    public SettingRow(Context c, int tone, String glyph, String titleText, String hintText) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setMinimumHeight(Itv.dp(c, Itv.ROW_MIN_H));
        setPadding(Itv.dp(c, Itv.ROW_PAD_L), Itv.dp(c, 7), Itv.dp(c, Itv.ROW_PAD_R), Itv.dp(c, 7));
        Itv.noFocusHighlight(this);
        Itv.allowOverflow(this);

        if (glyph != null && glyph.length() > 0) {
            // Fixed square well + zero-size glyph: FrameLayout centres the view box and IconView
            // centres the glyph's stroked ink on the box centre, so tall/wide glyphs stay optically
            // centred inside the squircle.
            int wellPx = Itv.dp(c, Itv.ROW_ICON_DP);
            iconWell = new FrameLayout(c);
            iconWell.setFocusable(false);
            iconWell.setBackground(Itv.toneTile(c, tone > 0 ? tone : Itv.TONE_GRAPHITE, Itv.ROW_ICON_RADIUS));
            icon = new IconView(c, glyph, Itv.ROW_ICON_GLYPH_DP, Color.WHITE);
            iconWell.addView(icon, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(wellPx, wellPx);
            blp.gravity = Gravity.CENTER_VERTICAL;
            blp.rightMargin = Itv.dp(c, Itv.ROW_ICON_GAP);
            addView(iconWell, blp);
        } else {
            icon = null;
            iconWell = null;
        }

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(VERTICAL);
        addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        title = Itv.mediumText(c, titleText == null ? "" : titleText, Itv.SP_ROW, Itv.COLOR_TEXT);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setIncludeFontPadding(false);
        texts.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        hint = Itv.text(c, "", Itv.SP_SMALL, Itv.COLOR_TEXT3, false);
        hint.setSingleLine(true);
        hint.setEllipsize(TextUtils.TruncateAt.END);
        hint.setVisibility(GONE);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Itv.dp(c, 3);
        texts.addView(hint, hlp);

        value = Itv.text(c, "", Itv.SP_VALUE, Itv.COLOR_TEXT2, false);
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setGravity(Gravity.CENTER_VERTICAL);
        value.setVisibility(GONE);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.leftMargin = Itv.dp(c, 12);
        addView(value, vlp);

        chevron = PathIcons.view(c, "chevron-right", 18, Itv.COLOR_TEXT2);
        chevron.setVisibility(GONE);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Itv.dp(c, 8);
        addView(chevron, clp);

        setHint(hintText);

        setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                focused = hasFocus;
                applyFocus();
                for (int i = 0; i < watchers.size(); i++) {
                    watchers.get(i).onFocusChange(v, hasFocus);
                }
            }
        });
        applyFocus();
    }

    private void applyFocus() {
        if (focused) {
            setBackground(Itv.focusPlate(getContext(), Itv.ROW_RADIUS));
            title.setTextColor(destructive ? Itv.COLOR_ERROR_ON_PLATE : Itv.COLOR_ON_PLATE);
            hint.setTextColor(Itv.COLOR_ON_PLATE_3);
            value.setTextColor(Itv.COLOR_ON_PLATE_2);
            chevron.setColor(Itv.COLOR_ON_PLATE_2);
        } else {
            setBackground(Itv.rowFill(getContext(), Itv.ROW_RADIUS));
            title.setTextColor(destructive ? Itv.COLOR_ERROR : Itv.COLOR_TEXT);
            hint.setTextColor(Itv.COLOR_TEXT3);
            value.setTextColor(Itv.COLOR_TEXT2);
            chevron.setColor(Itv.COLOR_TEXT2);
        }
        // Only animate once the row has actually been focused: constructing 20 rows must not
        // start 20 focus animations before the page is even on screen.
        if (focused || scaled) {
            Itv.focusScale(this, focused, Itv.FOCUS_SCALE_ROW);
            scaled = true;
        }
    }

    /** Right-aligned value text (empty hides the column). */
    public SettingRow setValue(String v) {
        value.setText(v == null ? "" : v);
        value.setVisibility(v == null || v.length() == 0 ? GONE : VISIBLE);
        return this;
    }

    public String valueText() {
        return value.getText().toString();
    }

    public SettingRow setTitle(String t) {
        title.setText(t == null ? "" : t);
        return this;
    }

    public String titleText() {
        return title.getText().toString();
    }

    /** Description shown by the page (left pane on wide screens, inline on narrow ones). */
    public SettingRow setHint(String h) {
        hintText = h == null ? "" : h;
        hint.setText(hintText);
        hint.setVisibility(inlineHint && hintText.length() > 0 ? VISIBLE : GONE);
        return this;
    }

    public String hint() {
        return hintText;
    }

    /** Narrow screens have no left pane, so the description moves under the label. */
    public SettingRow setInlineHint(boolean on) {
        inlineHint = on;
        hint.setVisibility(on && hintText.length() > 0 ? VISIBLE : GONE);
        return this;
    }

    /** Chevron = "this row opens something". */
    public SettingRow setChevron(boolean on) {
        chevronOn = on;
        chevron.setVisibility(on ? VISIBLE : GONE);
        return this;
    }

    public boolean isAction() {
        return chevronOn;
    }

    /** A read-only row (not focusable, no chevron). */
    public SettingRow setStatic(boolean s) {
        setFocusable(!s);
        setFocusableInTouchMode(!s);
        if (s) {
            chevronOn = false;
            chevron.setVisibility(GONE);
        }
        return this;
    }

    /** Destructive rows use the red label (never on the white plate's low-contrast red). */
    public SettingRow setDestructive(boolean d) {
        destructive = d;
        applyFocus();
        return this;
    }

    /** Extra focus observer (the page uses it to update the left-pane description). */
    public SettingRow addFocusWatcher(OnFocusChangeListener l) {
        if (l != null) {
            watchers.add(l);
        }
        return this;
    }
}
