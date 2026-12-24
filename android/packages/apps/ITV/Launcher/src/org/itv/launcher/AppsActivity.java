package org.itv.launcher;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import org.itv.capability.android.ItvRuntime;
import org.itv.ui.AppIconView;
import org.itv.ui.FocusFrame;
import org.itv.ui.Itv;
import org.itv.ui.SmoothScrollView;

import java.util.List;

/** Full app grid (4 columns on TV, 20dp gaps): the "全部应用" destination of the home app row. */
public final class AppsActivity extends Activity {
    private static final int COLUMNS = 4;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);

        SmoothScrollView sv = new SmoothScrollView(this);
        sv.setBackgroundColor(Itv.COLOR_BG);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setPadding(Itv.dp(this, 48), Itv.dp(this, 24), Itv.dp(this, 48), Itv.dp(this, 24));

        LinearLayout title = Itv.titleRow(this, "apps", "全部应用");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = Itv.dp(this, 16);
        grid.addView(title, tlp);

        List<AppRepository.Entry> apps = AppRepository.load(this);
        LinearLayout row = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setFocusable(false);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = Itv.dp(this, 12);
                grid.addView(row, rlp);
            }
            final AppRepository.Entry e = apps.get(i);
            AppIconView icon = new AppIconView(this, e.label, e.icon, Itv.tileColor(e.pkg));
            icon.setClickable(true);
            icon.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        AppRepository.recordLaunch(AppsActivity.this, e);
                        startActivity(AppRepository.launchIntent(e));
                    } catch (Throwable ignored) {
                        // target vanished
                    }
                }
            });
            FocusFrame ff = FocusFrame.wrap(this, icon, Itv.FOCUS_SCALE_TILE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.topMargin = Itv.dp(this, 6);
            lp.bottomMargin = Itv.dp(this, 6);
            row.addView(ff, lp);
        }
        sv.addView(grid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        Itv.applyOverscan(this, sv);
    }
}