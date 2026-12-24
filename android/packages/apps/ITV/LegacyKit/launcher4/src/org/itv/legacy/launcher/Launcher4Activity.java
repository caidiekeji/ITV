package org.itv.legacy.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.itv.legacy.common.LegacyUi;

import java.util.List;

/**
 * ITVLauncher4 (FR-20, minSdk 14): app grid + source switch entry. Capabilities that need
 * Android 5.0+ (TvView) or system privileges are labelled "需刷机解锁" instead of failing silently.
 */
public final class Launcher4Activity extends Activity {
    private static final int COLS = 4;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LegacyUi.setupWindow(getWindow());
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        col.addView(LegacyUi.title(this, "ITV 桌面 4"));
        col.addView(LegacyUi.note(this, "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT
                + ") · 兼容套件（应用覆盖通道）", LegacyUi.TEXT2));

        final LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView source = LegacyUi.text(this, "信号源", 18, LegacyUi.TEXT, true);
        source.setPadding(LegacyUi.dp(this, 18), LegacyUi.dp(this, 12), LegacyUi.dp(this, 18), LegacyUi.dp(this, 12));
        source.setBackground(LegacyUi.bg(LegacyUi.CARD, 10, this));
        source.setFocusable(true);
        source.setFocusableInTouchMode(false);
        source.setClickable(true);
        source.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSource();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        slp.rightMargin = LegacyUi.dp(this, 8);
        actionRow.addView(source, slp);

        TextView settings = LegacyUi.text(this, "设置", 18, LegacyUi.TEXT, true);
        settings.setPadding(LegacyUi.dp(this, 18), LegacyUi.dp(this, 12), LegacyUi.dp(this, 18), LegacyUi.dp(this, 12));
        settings.setBackground(LegacyUi.bg(LegacyUi.CARD, 10, this));
        settings.setFocusable(true);
        settings.setFocusableInTouchMode(false);
        settings.setClickable(true);
        settings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = getPackageManager().getLaunchIntentForPackage("org.itv.settings");
                if (i != null) {
                    startActivity(i);
                } else {
                    Toast.makeText(Launcher4Activity.this, "未安装 ITV 设置（需 Android 5.0+）", Toast.LENGTH_SHORT).show();
                }
            }
        });
        actionRow.addView(settings, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        arlp.bottomMargin = LegacyUi.dp(this, 14);
        col.addView(actionRow, arlp);

        PackageManager pm = getPackageManager();
        List<ResolveInfo> apps = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        if (apps.isEmpty()) {
            col.addView(LegacyUi.note(this, "没有可显示的应用", LegacyUi.TEXT2));
        }
        LinearLayout row = null;
        int count = 0;
        for (final ResolveInfo ri : apps) {
            if (ri.activityInfo == null || getPackageName().equals(ri.activityInfo.packageName)) {
                continue;
            }
            if (count % COLS == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = LegacyUi.dp(this, 8);
                col.addView(row, rlp);
            }
            final String pkg = ri.activityInfo.packageName;
            final String act = ri.activityInfo.name;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(LegacyUi.dp(this, 6), LegacyUi.dp(this, 10), LegacyUi.dp(this, 6), LegacyUi.dp(this, 10));
            cell.setBackground(LegacyUi.bg(LegacyUi.CARD, 10, this));
            cell.setFocusable(true);
            cell.setFocusableInTouchMode(false);
            cell.setClickable(true);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent launch = new Intent(Intent.ACTION_MAIN);
                    launch.addCategory(Intent.CATEGORY_LAUNCHER);
                    launch.setClassName(pkg, act);
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(launch);
                    } catch (Throwable t) {
                        Toast.makeText(Launcher4Activity.this, "无法启动", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            ImageView icon = new ImageView(this);
            Drawable d = null;
            try {
                d = ri.loadIcon(pm);
            } catch (Throwable ignored) {
                // fall back to text-only cell
            }
            if (d != null) {
                icon.setImageDrawable(d);
            }
            int iconSize = LegacyUi.dp(this, 56);
            cell.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));
            String label = String.valueOf(ri.loadLabel(pm));
            TextView tv = LegacyUi.text(this, label.length() > 8 ? label.substring(0, 8) + "…" : label, 12, LegacyUi.TEXT, false);
            tv.setGravity(Gravity.CENTER);
            cell.addView(tv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            int gap = LegacyUi.dp(this, 8);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.rightMargin = gap;
            row.addView(cell, clp);
            count++;
        }
        // pad the last row so cells keep equal width
        if (row != null) {
            int missing = (COLS - (count % COLS)) % COLS;
            for (int i = 0; i < missing; i++) {
                View spacer = new View(this);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, 1, 1f);
                clp.rightMargin = LegacyUi.dp(this, 8);
                row.addView(spacer, clp);
            }
        }
        col.addView(LegacyUi.note(this,
                "受限项说明：TvView 换源、系统级静默安装、Recovery 升级需要 Android 5.0+ 或刷机解锁。",
                LegacyUi.TEXT2));

        setContentView(LegacyUi.page(this, col));
        source.requestFocus();
    }

    private void openSource() {
        if (Build.VERSION.SDK_INT < 21) {
            Toast.makeText(this, "信号源切换需 Android 5.0+（需刷机解锁）", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            Class<?> c = Class.forName("org.itv.legacy.launcher.LegacySource21");
            c.getMethod("open", Activity.class).invoke(null, this);
        } catch (Throwable t) {
            Toast.makeText(this, "信号源切换不可用：" + t.getClass().getSimpleName(), Toast.LENGTH_LONG).show();
        }
    }

    /** Root back does nothing, same as the main launcher. */
    @Override
    public void onBackPressed() {
        // intentionally empty
    }
}