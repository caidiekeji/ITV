package org.itv.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.itv.capability.android.ItvRuntime;
import org.itv.ui.AppIconView;
import org.itv.ui.FocusFrame;
import org.itv.ui.Itv;

import java.util.List;

/** Full app grid (4 columns on TV, matches compact home geometry). */
public final class AppsActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Itv.COLOR_BG);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(Itv.dp(this, 32), Itv.dp(this, 24), Itv.dp(this, 32), Itv.dp(this, 24));

        List<AppRepository.Entry> apps = AppRepository.load(this);
        LinearLayout row = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % 4 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setFocusable(false);
                grid.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            final AppRepository.Entry e = apps.get(i);
            AppIconView icon = new AppIconView(this, e.label, e.icon, Itv.tileColor(e.pkg));
            icon.setClickable(true);
            icon.setOnClickListener(new android.view.View.OnClickListener() {
                @Override
                public void onClick(android.view.View v) {
                    try {
                        startActivity(AppRepository.launchIntent(e));
                    } catch (Throwable ignored) {
                        // target vanished
                    }
                }
            });
            FocusFrame ff = FocusFrame.wrap(this, icon);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.topMargin = Itv.dp(this, 10);
            lp.bottomMargin = Itv.dp(this, 10);
            row.addView(ff, lp);
        }
        sv.addView(grid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        Itv.applyOverscan(this, sv);
    }
}