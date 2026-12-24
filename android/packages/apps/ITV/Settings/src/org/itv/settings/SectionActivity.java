package org.itv.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.itv.capability.Capability;
import org.itv.capability.DegradationMatrix;
import org.itv.capability.Keymap;
import org.itv.capability.Probe;
import org.itv.capability.Result;
import org.itv.capability.TierCalculator;
import org.itv.capability.VendorHooks;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Section detail. Every hardware-dependent row is gated by DegradationMatrix: a missing
 * capability hides the row instead of showing an option that fails (PRD L3).
 */
public final class SectionActivity extends Activity {
    private LinearLayout col;
    private Osd osd;
    private String section;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        section = getIntent().getStringExtra("section");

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
        if (col != null) {
            render();
        }
    }

    private void render() {
        col.removeAllViews();
        android.widget.TextView title = Itv.text(this, sectionTitle(), Itv.SP_TITLE, Itv.COLOR_TEXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = Itv.dp(this, 16);
        col.addView(title, tlp);

        if ("network".equals(section)) {
            buildNetwork();
        } else if ("display".equals(section)) {
            buildDisplay();
        } else if ("sound".equals(section)) {
            buildSound();
        } else if ("storage".equals(section)) {
            buildStorage();
        } else if ("apps".equals(section)) {
            buildApps();
        } else if ("system".equals(section)) {
            buildSystem();
        } else if ("remote".equals(section)) {
            buildRemote();
        } else if ("developer".equals(section)) {
            buildDeveloper();
        }
        postFocus();
    }

    private String sectionTitle() {
        for (String[] s : SettingsActivity.SECTIONS) {
            if (s[0].equals(section)) {
                return s[1];
            }
        }
        return "设置";
    }

    private SettingRow addRow(String title, String subtitle, String value, View.OnClickListener click) {
        SettingRow row = new SettingRow(this, title, subtitle);
        row.fullWidth();
        row.setValue(value);
        if (click != null) {
            row.setOnClickListener(click);
        }
        SettingRow.addSpaced(col, row, 10);
        return row;
    }

    private void postFocus() {
        col.post(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < col.getChildCount(); i++) {
                    View v = col.getChildAt(i);
                    if (v instanceof SettingRow) {
                        v.requestFocus();
                        return;
                    }
                }
            }
        });
    }

    // ---------------- network ----------------
    private void buildNetwork() {
        addRow("连接状态", "当前活动网络", online() ? "已联网" : "离线", null);
        Probe p = ItvRuntime.get().probe();
        if (DegradationMatrix.isSettingVisible("settings.net.wifi", p)) {
            addRow("Wi-Fi", "打开系统 Wi-Fi 设置", "", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
                    } catch (Throwable t) {
                        osd.toast("无法打开 Wi-Fi 设置");
                    }
                }
            });
        }
        if (DegradationMatrix.isSettingVisible("settings.net.ethernet", p)) {
            addRow("以太网", "有线网络由系统管理", ethernetUp() ? "已连接" : "未连接", null);
        }
        if (DegradationMatrix.isSettingVisible("settings.net.bluetooth", p)) {
            addRow("蓝牙", "打开系统蓝牙设置", "", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                    } catch (Throwable t) {
                        osd.toast("无法打开蓝牙设置");
                    }
                }
            });
        }
        addRow("说明", "断网时桌面仍可用，仅右上角显示离线标记", "", null);
    }

    private boolean online() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo info = cm == null ? null : cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean ethernetUp() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> nis = java.net.NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                java.net.NetworkInterface ni = nis.nextElement();
                if (ni.getName() != null && ni.getName().startsWith("eth") && ni.isUp()) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // no permission / no interface
        }
        return false;
    }

    // ---------------- display ----------------
    private void buildDisplay() {
        final Probe p = ItvRuntime.get().probe();
        if (DegradationMatrix.isSettingVisible("settings.display.mode", p)) {
            final List<String> modes = p.displayModes();
            final SettingRow row = addRow("显示模式", "按 OK 切换，仅列出设备报告的模式", currentMode(modes), null);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<String> list = p.displayModes();
                    if (list.isEmpty()) {
                        return;
                    }
                    int idx = list.indexOf(ItvRuntime.get().prefs().getString(ItvRuntime.KEY_DISPLAY_MODE, list.get(0)));
                    String next = list.get((idx + 1) % list.size());
                    Map<String, Object> args = new LinkedHashMap<String, Object>();
                    args.put("mode", next);
                    Result r = ItvRuntime.get().invoke(Capability.DISPLAY_MODE, "apply", args);
                    if (r.isOk()) {
                        osd.toast("显示模式：" + next);
                        row.setValue(next);
                    } else {
                        osd.toast(r.message);
                    }
                }
            });
        }
        if (DegradationMatrix.isSettingVisible("settings.display.hdr", p)) {
            addRow("HDR", "由屏幕与解码器协商（只读）", join(p.hdrModes()), null);
        }
        if (DegradationMatrix.isSettingVisible("settings.display.overscan", p)) {
            final SettingRow row = addRow("过扫描校正", "0 / 3 / 5 / 8%", ItvRuntime.get().overscanPercent() + "%", null);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int cur = ItvRuntime.get().overscanPercent();
                    int[] steps = {0, 3, 5, 8};
                    int next = steps[0];
                    for (int i = 0; i < steps.length; i++) {
                        if (steps[i] == cur) {
                            next = steps[(i + 1) % steps.length];
                        }
                    }
                    Map<String, Object> args = new LinkedHashMap<String, Object>();
                    args.put("percent", Long.valueOf(next));
                    Result r = ItvRuntime.get().invoke(Capability.OVERSCAN, "apply", args);
                    if (r.isOk()) {
                        row.setValue(next + "%");
                        Itv.applyOverscan(SectionActivity.this, getWindow().getDecorView().findViewById(android.R.id.content));
                    } else {
                        osd.toast(r.message);
                    }
                }
            });
        }
        if (DegradationMatrix.isSettingVisible("settings.display.screensaver", p)) {
            final int[] steps = {5, 10, 30};
            final SettingRow row = addRow("屏保", "无操作后进入纯黑屏保", ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_SCREENSAVER, 5) + " 分钟", null);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int cur = ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_SCREENSAVER, 5);
                    int next = steps[0];
                    for (int i = 0; i < steps.length; i++) {
                        if (steps[i] == cur) {
                            next = steps[(i + 1) % steps.length];
                        }
                    }
                    ItvRuntime.get().prefs().edit().putInt(ItvRuntime.KEY_SCREENSAVER, next).apply();
                    row.setValue(next + " 分钟");
                }
            });
        }
    }

    private String currentMode(List<String> modes) {
        String saved = ItvRuntime.get().prefs().getString(ItvRuntime.KEY_DISPLAY_MODE, "");
        if (!saved.isEmpty()) {
            return saved;
        }
        return modes.isEmpty() ? "默认" : "默认（" + modes.get(0) + "）";
    }

    // ---------------- sound ----------------
    private void buildSound() {
        final Probe p = ItvRuntime.get().probe();
        final SettingRow vol = addRow("输出音量", "0–100，首次开机默认 20%",
                ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_VOLUME, 20) + "%", null);
        vol.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int cur = ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_VOLUME, 20);
                int next = cur >= 100 ? 0 : Math.min(100, cur + 10);
                Map<String, Object> args = new LinkedHashMap<String, Object>();
                args.put("percent", Long.valueOf(next));
                Result r = ItvRuntime.get().invoke(Capability.AUDIO_PASSTHROUGH, "set_volume", args);
                if (r.isOk()) {
                    vol.setValue(next + "%");
                    osd.showVolume(next);
                } else {
                    osd.toast(r.message);
                }
            }
        });
        if (DegradationMatrix.isSettingVisible("settings.audio.passthrough", p)) {
            final List<String> codecs = p.audioPassthrough();
            final String[] all = new String[codecs.size() + 1];
            all[0] = "pcm";
            for (int i = 0; i < codecs.size(); i++) {
                all[i + 1] = codecs.get(i);
            }
            final SettingRow row = addRow("HDMI 音频直通", "仅列出硬件探测支持的编码", passthroughValue(), null);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String cur = ItvRuntime.get().prefs().getString(ItvRuntime.KEY_PASSTHROUGH, "pcm");
                    int idx = 0;
                    for (int i = 0; i < all.length; i++) {
                        if (all[i].equals(cur)) {
                            idx = i;
                        }
                    }
                    String next = all[(idx + 1) % all.length];
                    if ("pcm".equals(next)) {
                        ItvRuntime.get().prefs().edit().putString(ItvRuntime.KEY_PASSTHROUGH, "pcm").apply();
                        row.setValue("PCM");
                        return;
                    }
                    Map<String, Object> args = new LinkedHashMap<String, Object>();
                    args.put("codec", next);
                    Result r = ItvRuntime.get().invoke(Capability.AUDIO_PASSTHROUGH, "set_passthrough", args);
                    if (r.isOk()) {
                        row.setValue(next.toUpperCase(Locale.ROOT));
                        osd.toast("已选择直通 " + next + "（路由由系统应用）");
                    } else {
                        osd.toast(r.message);
                    }
                }
            });
        }
        final int[] syncSteps = {-200, -40, 0, 40, 200};
        final SettingRow sync = addRow("音画同步", "手动 ±200ms / 自动 ±40ms",
                ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_AUDIO_SYNC, 0) + " ms", null);
        sync.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int cur = ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_AUDIO_SYNC, 0);
                int next = syncSteps[0];
                for (int i = 0; i < syncSteps.length; i++) {
                    if (syncSteps[i] == cur) {
                        next = syncSteps[(i + 1) % syncSteps.length];
                    }
                }
                ItvRuntime.get().prefs().edit().putInt(ItvRuntime.KEY_AUDIO_SYNC, next).apply();
                sync.setValue(next + " ms");
            }
        });
    }

    private String passthroughValue() {
        String v = ItvRuntime.get().prefs().getString(ItvRuntime.KEY_PASSTHROUGH, "pcm");
        return "pcm".equals(v) ? "PCM" : v.toUpperCase(Locale.ROOT);
    }

    // ---------------- storage ----------------
    private void buildStorage() {
        try {
            StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
            long total = sf.getTotalBytes();
            long free = sf.getAvailableBytes();
            addRow("内部存储", "数据分区", fmtGb(free) + " 可用 / " + fmtGb(total), null);
        } catch (Throwable t) {
            addRow("内部存储", "读取失败", "未知", null);
        }
        if (DegradationSettings.visible("settings.storage.usb", ItvRuntime.get().probe())) {
            addRow("USB 存储", "U 盘导入商店目录 / 升级包", "由系统挂载", null);
        }
    }

    private static String fmtGb(long bytes) {
        return String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    // ---------------- apps ----------------
    private void buildApps() {
        List<AppRepository.Entry> apps = AppRepository.load(this);
        addRow("已安装应用", "共 " + apps.size() + " 个可启动应用", "", null);
        for (final AppRepository.Entry e : apps) {
            SettingRow row = addRow(e.label, e.pkg, "详情", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        i.setData(android.net.Uri.parse("package:" + e.pkg));
                        startActivity(i);
                    } catch (Throwable t) {
                        osd.toast("无法打开应用详情");
                    }
                }
            });
            row.setTag(e.pkg);
        }
    }

    // ---------------- system ----------------
    private void buildSystem() {
        Probe p = ItvRuntime.get().probe();
        addRow("SoC", p.socVendor() + " · " + p.socModel(), "", null);
        addRow("内核", p.kernel(), "", null);
        addRow("Android", p.androidRelease() + "（API " + p.api() + "）", "", null);
        addRow("内存", p.ramMb() + " MB", "", null);
        addRow("性能档位", "由 itv-probe 判定，可手动覆盖", "T" + TierCalculator.tier(p), null);
        String patch = "未知";
        if (Build.VERSION.SDK_INT >= 23) {
            patch = Build.VERSION.SECURITY_PATCH == null ? "未知" : Build.VERSION.SECURITY_PATCH;
        }
        addRow("安全补丁", "如实显示系统声明值", patch, null);
        addRow("构建类型", "userdebug 为实验版", Build.TYPE, null);
        addRow("交付通道", "当前 APK 所属通道", "E · 应用覆盖（" + lane() + "）", null);
        addRow("构建标识", "ro.itv.build", ItvRuntime.systemProp("ro.itv.build", "dev"), null);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        addRow("屏幕", dm.widthPixels + "×" + dm.heightPixels + " @ " + dm.densityDpi + "dpi", "", null);
    }

    private String lane() {
        String l = ItvRuntime.systemProp("ro.itv.lane", "E");
        return "ro.itv.lane=" + l;
    }

    // ---------------- remote ----------------
    private void buildRemote() {
        VendorHooks.Hook h = ItvRuntime.get().hook();
        addRow("键位配置文件", "来自 vendor_hooks", h.keylayout(), null);
        addRow("红外配置路径", "各家 IR 原始码由原厂提供", h.remoteCfg().isEmpty() ? "内置 / 由系统加载" : h.remoteCfg(), null);
        Map<Integer, String> km = ItvRuntime.get().keymap();
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> e : km.entrySet()) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(e.getKey()).append("→").append(e.getValue());
        }
        addRow("当前按键映射", "ITV 应用内生效", sb.toString(), null);
        SettingRow remap = addRow("按键重映射", "按下遥控键绑定到指定动作", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SectionActivity.this, RemapActivity.class));
            }
        });
        remap.setTag("remap");
    }

    // ---------------- developer ----------------
    private void buildDeveloper() {
        String adb = "未知";
        try {
            int v = Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, -1);
            adb = v == 1 ? "已开启" : (v == 0 ? "关闭" : "未知");
        } catch (Throwable ignored) {
            // not readable
        }
        addRow("ADB 调试", "系统设置值", adb, null);
        addRow("ro.debuggable", "user 版为 0", ItvRuntime.systemProp("ro.debuggable", "未知"), null);
        addRow("实验版", "仅 userdebug 显示", "userdebug".equals(Build.TYPE) ? "实验版（允许调试）" : "正式版", null);
        addRow("受限项", "系统级操作（分区写入 / 静默安装 / CEC 开关）", "需刷机解锁", null);
        if (DegradationMatrix.isSettingVisible("settings.dev.ota_ab", ItvRuntime.get().probe())) {
            addRow("OTA A/B", "AVB 可用且 verity 可关闭", "支持", null);
        }
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(s);
        }
        return sb.toString();
    }

    /** Small indirection so a null probe never NPEs the settings screen. */
    private static final class DegradationSettings {
        static boolean visible(String key, Probe p) {
            try {
                return DegradationMatrix.isSettingVisible(key, p);
            } catch (Throwable t) {
                return false;
            }
        }
    }
}