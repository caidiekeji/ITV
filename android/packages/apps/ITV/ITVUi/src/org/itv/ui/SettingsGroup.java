package org.itv.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * A titled block of tvOS Settings rows.
 *
 * <p>The header is a quiet gray section label (tvOS uses one for a few pages only, so it stays
 * optional). Rows themselves are flat frosted pills — no card chrome, no separator lines.
 */
public final class SettingsGroup extends LinearLayout {

    private final LinearLayout rows;
    private final List<SettingRow> items = new ArrayList<SettingRow>();
    private final String header;

    public SettingsGroup(Context c, String headerText) {
        super(c);
        this.header = headerText == null ? "" : headerText;
        setOrientation(VERTICAL);
        Itv.allowOverflow(this);
        if (this.header.length() > 0) {
            TextView h = Itv.mediumText(c, this.header, Itv.SP_GROUP, Itv.COLOR_TEXT3);
            h.setIncludeFontPadding(false);
            h.setLetterSpacing(0.04f);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.bottomMargin = Itv.dp(c, Itv.GROUP_HEADER_GAP);
            addView(h, hlp);
        }
        rows = new LinearLayout(c);
        rows.setOrientation(VERTICAL);
        Itv.allowOverflow(rows);
        addView(rows, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    public SettingsGroup add(SettingRow row) {
        if (row == null) {
            return this;
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Itv.dp(getContext(), Itv.ROW_GAP);
        rows.addView(row, lp);
        items.add(row);
        return this;
    }

    public String header() {
        return header;
    }

    public List<SettingRow> items() {
        return items;
    }

    public int size() {
        return items.size();
    }
}
