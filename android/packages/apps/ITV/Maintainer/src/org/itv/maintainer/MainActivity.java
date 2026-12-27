package org.itv.maintainer;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;
import android.view.View;

import org.itv.capability.Capability;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;
import org.itv.ui.SettingsGroup;
import org.itv.ui.SettingsPage;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * On-demand system maintenance (Settings -> System -> 系统维护, never a desktop icon).
 * No fake watchdog, no automatic recovery reboot on normal reboots, no unconditional self-check pass.
 *
 * <p>tvOS Settings page: hero squircle on the left, grouped pill rows on the right; the
 * destructive reboot entry lives in its own group and is marked with the red label.
 */
public final class MainActivity extends Activity {
    private SettingsPage page;
    private Osd osd;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private String statusLine = "";
    private boolean initialFocusDone;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        page = new SettingsPage(this, "shield", "系统维护", Itv.TONE_ORANGE,
                "查看存储与内存状态，按需清理缓存或导出日志。");
        SettingsPage.install(this, page);
        osd = Osd.attach(this);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        page.content().removeAllViews();

        StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
        long free = sf.getAvailableBytes();
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);

        SettingsGroup status = new SettingsGroup(this, "状态");
        addRow(status, "内部可用空间", "数据分区剩余容量。", formatMb(free / (1024 * 1024)), null);
        addRow(status, "可用运行内存", "空闲内存 / 总内存。", formatMb(mi.availMem / (1024 * 1024)) + " / "
                + formatMb(mi.totalMem / (1024 * 1024)), null);
        if (statusLine.length() > 0) {
            addRow(status, "操作结果", "最近一次执行结果。", statusLine, null);
        }
        page.add(status);

        SettingsGroup actions = new SettingsGroup(this, "操作");
        SettingRow clean = addRow(actions, "清理 ITV 缓存", "删除本机 ITV 应用缓存临时文件。", "立即清理",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        cleanCaches();
                    }
                });
        if (!initialFocusDone) {
            initialFocusDone = true;
            clean.post(new Runnable() {
                @Override
                public void run() {
                    clean.requestFocus();
                }
            });
        }
        addRow(actions, "运行环境检查", "检查信号源服务、安装器与存储空间。", "开始检查",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        runCheck();
                    }
                });
        addRow(actions, "导出运行日志", "脱敏设备快照 + 日志 zip，导出到共享目录。", "导出",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        exportLogs();
                    }
                });
        page.add(actions);

        SettingsGroup danger = new SettingsGroup(this, "危险操作");
        SettingRow recovery = new SettingRow(this, Itv.TONE_RED, "shield", "重启进入 Recovery",
                "系统恢复模式（操作前需二次确认）。");
        recovery.setValue("重启");
        recovery.setDestructive(true);
        recovery.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmRecovery();
            }
        });
        danger.add(recovery);
        page.add(danger);
    }

    private void runCheck() {
        final StringBuilder sb = new StringBuilder();
        org.itv.capability.Result tv = ItvRuntime.get().invoke(Capability.INPUT_SOURCE, "list", null);
        sb.append("信号源服务").append(tv.isOk() ? "正常" : "不可用（非电视输入设备）").append(" · ");
        Object pi = getPackageManager().getPackageInstaller();
        sb.append("应用安装器").append(pi != null ? "正常" : "缺失");
        StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
        long freeMb = sf.getAvailableBytes() / (1024 * 1024);
        sb.append(" · 剩余空间").append(freeMb >= 200 ? "充足" : "偏少(" + freeMb + "MB)");
        statusLine = sb.toString();
        render();
    }

    private void cleanCaches() {
        io.execute(new Runnable() {
            @Override
            public void run() {
                long freed = 0;
                File[] dirs = {getCacheDir(), getExternalCacheDir()};
                for (File d : dirs) {
                    freed += deleteTree(d);
                }
                final long out = freed;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        statusLine = "已释放 " + (out / 1024) + " KB 缓存";
                        render();
                    }
                });
            }
        });
    }

    private static long deleteTree(File f) {
        if (f == null || !f.exists()) {
            return 0;
        }
        long size = 0;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory()) {
                    size += deleteTree(c);
                } else {
                    long len = c.length();
                    if (c.delete()) {
                        size += len;
                    }
                }
            }
        }
        return size;
    }

    private void exportLogs() {
        io.execute(new Runnable() {
            @Override
            public void run() {
                final LogExporter.ExportResult r = LogExporter.export(MainActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        statusLine = r.error != null ? "导出失败：" + r.error
                                : r.file.getAbsolutePath() + "（" + r.file.length() / 1024 + " KB）";
                        osd.toast(r.error != null ? "日志导出失败" : "日志已导出到共享目录");
                        render();
                    }
                });
            }
        });
    }

    private void confirmRecovery() {
        new AlertDialog.Builder(this)
                .setTitle("重启到 Recovery？")
                .setMessage("电视将立即重启并进入系统恢复模式。")
                .setNegativeButton("取消", null)
                .setPositiveButton("重启", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            ((PowerManager) getSystemService(Context.POWER_SERVICE)).reboot("recovery");
                        } catch (Throwable t) {
                            statusLine = "系统拒绝重启：未授予 REBOOT 权限";
                            render();
                        }
                    }
                })
                .show();
    }

    private SettingRow addRow(SettingsGroup group, String title, String hint, String value,
                               View.OnClickListener click) {
        SettingRow row = new SettingRow(this, title, hint);
        row.setValue(value);
        if (click != null) {
            row.setOnClickListener(click);
        }
        group.add(row);
        return row;
    }

    private static String formatMb(long mb) {
        return String.format(Locale.US, "%d MB", mb);
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}
