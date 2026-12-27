package org.itv.ui;

import android.content.Context;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * tvOS Settings page shell (Apple tvOS Settings language).
 *
 * <pre>
 *   ┌──────────────────────── page ────────────────────────┐
 *   │                    Settings (centred)                │
 *   │  ┌────────┐    General                        ›        │
 *   │  │  gear  │    Users and Accounts             ›        │
 *   │  └────────┘    Video and Audio                ›        │
 *   │  网络                                                │
 *   │  描述文字…                                          │
 *   └────────────────────────────────────────────────────────┘
 * </pre>
 *
 * <p>Wide screens (>= {@link #WIDE_MIN_DP}dp, i.e. every TV) get the left pane: a large app
 * squircle, the page name and the description of the currently focused row — the description
 * moves out of the row itself, exactly like tvOS. Narrow screens drop the pane and render the
 * description inline under the label instead (never silently dropping information).
 */
public final class SettingsPage extends LinearLayout {

    /** Below this width the two-column layout no longer fits and collapses to one column. */
    public static final int WIDE_MIN_DP = 900;

    private final boolean wide;
    private final LinearLayout leftPane;
    private final LinearLayout content;
    private final TextView pageName;
    private final TextView description;
    private String defaultDescription;

    public SettingsPage(Context c, String glyph, String title, int tone) {
        this(c, glyph, title, tone, "");
    }

    public SettingsPage(Context c, String glyph, String title, int tone, String subtitle) {
        super(c);
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        float widthDp = dm.widthPixels / Math.max(1f, dm.density);
        wide = widthDp >= WIDE_MIN_DP;
        defaultDescription = subtitle == null ? "" : subtitle;
        setOrientation(VERTICAL);
        Itv.allowOverflow(this);
        setPadding(Itv.dp(c, Itv.PAGE_PAD_X), Itv.dp(c, Itv.PAGE_PAD_Y),
                Itv.dp(c, Itv.PAGE_PAD_X), Itv.dp(c, Itv.PAGE_PAD_Y));

        // ---- page title (centred over the whole page, tvOS 11 Settings) ----
        LinearLayout titleBar = new LinearLayout(c);
        titleBar.setOrientation(HORIZONTAL);
        titleBar.setGravity(Gravity.CENTER);
        pageName = Itv.text(c, title == null ? "" : title, Itv.SP_PAGE, Itv.COLOR_TEXT, true);
        pageName.setIncludeFontPadding(false);
        pageName.setGravity(Gravity.CENTER);
        titleBar.addView(pageName, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tblp.bottomMargin = Itv.dp(c, 18);
        addView(titleBar, tblp);

        // ---- body: left hero pane + right list ----
        LinearLayout body = new LinearLayout(c);
        body.setOrientation(HORIZONTAL);
        Itv.allowOverflow(body);
        addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        leftPane = new LinearLayout(c);
        leftPane.setOrientation(VERTICAL);
        Itv.allowOverflow(leftPane);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                wide ? Itv.dp(c, Itv.PANE_LEFT_W) : 0,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.rightMargin = Itv.dp(c, Itv.PAGE_GAP);
        body.addView(leftPane, llp);

        if (glyph != null && glyph.length() > 0) {
            int heroPx = Itv.dp(c, Itv.HERO_TILE_DP);
            FrameLayout hero = Itv.glyphTile(c, glyph, tone, Itv.HERO_TILE_DP, Itv.HERO_GLYPH_DP);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(heroPx, heroPx);
            hlp.bottomMargin = Itv.dp(c, 18);
            leftPane.addView(hero, hlp);
        }

        TextView name = Itv.text(c, title == null ? "" : title, Itv.SP_HERO, Itv.COLOR_TEXT, true);
        name.setIncludeFontPadding(false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.bottomMargin = Itv.dp(c, 8);
        leftPane.addView(name, nlp);

        description = Itv.text(c, defaultDescription, Itv.SP_CAPTION, Itv.COLOR_TEXT2, false);
        description.setLineSpacing(0, 1.25f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        leftPane.addView(description, dlp);

        // ---- right column: scrollable list, right-aligned and width-capped like tvOS ----
        FrameLayout right = new FrameLayout(c);
        Itv.allowOverflow(right);
        SmoothScrollView scroll = new SmoothScrollView(c);
        scroll.setFillViewport(true);
        content = new LinearLayout(c);
        content.setOrientation(VERTICAL);
        Itv.allowOverflow(content);
        content.setPadding(0, 0, 0, Itv.dp(c, 24));
        scroll.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int listW;
        if (wide) {
            float available = widthDp - Itv.PAGE_PAD_X * 2 - Itv.PANE_LEFT_W - Itv.PAGE_GAP;
            listW = Math.round(Math.min(Itv.LIST_MAX_W, Math.max(240f, available)));
            right.addView(scroll, new FrameLayout.LayoutParams(
                    Itv.dp(c, listW), FrameLayout.LayoutParams.MATCH_PARENT, Gravity.RIGHT));
        } else {
            right.addView(scroll, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        body.addView(right, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        if (!wide) {
            leftPane.setVisibility(GONE);
        }
    }

    /** The scrollable column: add groups or arbitrary views here. */
    public LinearLayout content() {
        return content;
    }

    /**
     * Wraps a page in an ambient root and installs it as the activity content.
     * The overscan inset is applied to the root, so the page keeps its own page padding.
     */
    public static android.widget.FrameLayout install(android.app.Activity a, SettingsPage page) {
        android.widget.FrameLayout root = new android.widget.FrameLayout(a);
        Itv.ambient(root);
        root.addView(page, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT));
        a.setContentView(root);
        Itv.applyOverscan(a, root);
        return root;
    }

    /** The left hero pane (hidden on narrow screens). */
    public LinearLayout leftPane() {
        return leftPane;
    }

    /** Replaces the squircle hero with a custom artwork block (e.g. a store poster). */
    public void setHero(View hero, int widthDp, int heightDp) {
        if (hero == null) {
            return;
        }
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                Itv.dp(getContext(), widthDp), Itv.dp(getContext(), heightDp));
        lp.bottomMargin = Itv.dp(getContext(), 18);
        leftPane.addView(hero, 0, lp);
    }

    public TextView pageTitle() {
        return pageName;
    }

    public void setPageTitle(String t) {
        pageName.setText(t == null ? "" : t);
    }

    /** Default description of the page (shown until a row takes focus). */
    public void setDescription(String s) {
        defaultDescription = s == null ? "" : s;
        description.setText(defaultDescription);
    }

    /** Adds a group and wires its rows to the left-pane description. */
    public SettingsPage add(SettingsGroup group) {
        if (group == null) {
            return this;
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Itv.dp(getContext(), Itv.GROUP_GAP);
        content.addView(group, lp);
        for (SettingRow row : group.items()) {
            bind(row, group.header());
        }
        return this;
    }

    /** Adds a plain content block (text, artwork, ...) to the scrollable column with bottom gap. */
    public SettingsPage addBlock(View v, int bottomGapDp) {
        Itv.addSpaced(content, v, bottomGapDp);
        return this;
    }

    /**
     * Wires a row to the left pane: focusing it swaps the pane description to the row's own
     * description (tvOS behaviour), and narrow screens get the description inline instead.
     */
    public void bind(final SettingRow row, final String fallback) {
        if (row == null) {
            return;
        }
        row.setInlineHint(!wide);
        row.addFocusWatcher(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    return;
                }
                String h = row.hint();
                description.setText(h.length() > 0 ? h : (fallback == null ? "" : fallback));
            }
        });
    }

    /** First focusable row of the page (used as the default focus target). */
    public View firstFocusable() {
        for (int i = 0; i < content.getChildCount(); i++) {
            View v = content.getChildAt(i);
            if (v instanceof SettingsGroup) {
                SettingsGroup g = (SettingsGroup) v;
                if (g.size() > 0) {
                    return g.items().get(0);
                }
            } else if (v instanceof SettingRow) {
                return v;
            }
        }
        return null;
    }
}
