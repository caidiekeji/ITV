package org.itv.maintainer;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Debug;
import android.os.PowerManager;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Maintainer UI: health status, self-check, log export, recovery rollback (FR-10). */
public final class MainActivity extends Activity {
    private LinearLayout col;
    private Osd osd;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private String lastCheck = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Itv.COLOR_BG);
        col = SettingRow.container(this);
        col.setPadding(Itv.dp(this, 48), Itv.dp(this, 28), Itv.dp(this, 48), Itv.dp(this, 36));
        sv.addView(col, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        Itv.applyOverscan(this, sv);
        osd = Osd.attach(this);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        col.removeAllViews();
        col.addView(Itv.titleRow(this, "shield", "维护与自愈"));
        SettingRow.addSpaced(col, Itv.spacer(this, 10), 0);
        long hb = ItvRuntime.get().prefs().getLong(MaintainerService.KEY_HEARTBEAT, 0);
        boolean running = hb > 0 && System.currentTimeMillis() - hb < 90000;
        int attempts = ItvRuntime.get().prefs().getInt(MaintainerService.KEY_BOOT_ATTEMPTS, 0);

        addRow("守护服务", "START_STICKY，30 秒心跳，60 秒无异常视为启动成功",
                running ? "运行中" : "未运行", null);
        addRow("启动失败计数", "连续 3 次启动失败 → 尝试回滚到 Recovery", String.valueOf(attempts), null);
        addRow("最近心跳", hb == 0 ? "暂无" : new java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(new java.util.Date(hb)), "", null);

        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        addRow("系统内存", "可用 / 总计", String.format(Locale.US, "%d MB / %d MB",
                mi.availMem / (1024 * 1024), mi.totalMem / (1024 * 1024)), null);
        try {
            Debug.MemoryInfo[] pis = am.getProcessMemoryInfo(new int[]{android.os.Process.myPid()});
            if (pis != null && pis.length > 0) {
                addRow("本进程内存 (PSS)", "常驻内存", pis[0].getTotalPss() / 1024 + " MB", null);
            }
        } catch (Throwable ignored) {
            // process stats unavailable
        }
        try {
            List<ActivityManager.RunningServiceInfo> svcs = am.getRunningServices(100);
            addRow("可见服务数", "常驻预算 ≤25（Android 8+ 仅本应用可见）", String.valueOf(svcs == null ? 0 : svcs.size()), null);
        } catch (Throwable ignored) {
            // hidden on newer platforms
        }
        if (!lastCheck.isEmpty()) {
            addRow("自检结果", "", lastCheck, null);
        }

        SettingRow check = addRow("pulse", "运行自检", "探针 / 存储 / 预置链 / 服务", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runSelfCheck();
            }
        });
        check.requestFocus();

        addRow("shield", "启动守护服务", "手动拉起看门狗", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startService(new Intent(MainActivity.this, MaintainerService.class));
                render();
                osd.toast("守护服务已启动");
            }
        });

        addRow("download", "导出日志", "探针 + 本应用日志 zip（目标 ≤3 秒）", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportLogs();
            }
        });

        addRow("回滚到 Recovery", "连续启动失败时的兜底通道（需系统权限）", "受限：需刷机解锁", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                    pm.reboot("recovery");
                } catch (Throwable t) {
                    osd.toast("系统拒绝重启到 Recovery：" + t.getClass().getSimpleName() + "（需系统签名）");
                }
            }
        });

        String heal = ItvRuntime.get().prefs().getString(MaintainerService.KEY_LAST_HEAL, "");
        if (!heal.isEmpty()) {
            addRow("最近自愈记录", "", heal.replace('\n', ' '), null);
        }
    }

    private SettingRow addRow(String title, String subtitle, String value, View.OnClickListener click) {
        return addRow(null, title, subtitle, value, click);
    }

    private SettingRow addRow(String icon, String title, String subtitle, String value, View.OnClickListener click) {
        SettingRow row = new SettingRow(this, icon, title, subtitle);
        row.fullWidth();
        row.setValue(value);
        if (click != null) {
            row.setOnClickListener(click);
        }
        SettingRow.addSpaced(col, row, 10);
        return row;
    }

    private void runSelfCheck() {
        long t0 = System.nanoTime();
        int ok = 0;
        int total = 0;
        total++;
        if (ItvRuntime.get().probe() != null) {
            ok++;
        }
        total++;
        if (getFilesDir().canWrite()) {
            ok++;
        }
        total++;
        int chains = ItvRuntime.get().registry().chain(org.itv.capability.Capability.SILENT_INSTALL).size();
        if (chains > 0) {
            ok++;
        }
        total++;
        int tier = org.itv.capability.TierCalculator.tier(ItvRuntime.get().probe());
        if (tier >= 1 && tier <= 4) {
            ok++;
        }
        long ms = (System.nanoTime() - t0) / 1000000L;
        lastCheck = ok + "/" + total + " 通过（" + ms + "ms）";
        osd.toast(lastCheck);
        render();
    }

    private void exportLogs() {
        io.execute(new Runnable() {
            @Override
            public void run() {
                final LogExporter.ExportResult r = LogExporter.export(MainActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (r.error != null) {
                            osd.toast("导出失败：" + r.error);
                        } else {
                            lastCheck = "已导出 " + r.file.getName() + "（" + r.durationMs + "ms）";
                            osd.toast(lastCheck);
                            render();
                        }
                    }
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}