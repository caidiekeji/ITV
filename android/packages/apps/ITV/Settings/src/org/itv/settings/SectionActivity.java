package org.itv.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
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

import org.itv.capability.Capability;
import org.itv.capability.DegradationMatrix;
import org.itv.capability.Probe;
import org.itv.capability.Result;
import org.itv.capability.TierCalculator;
import org.itv.capability.VendorHooks;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;
import org.itv.ui.SettingsGroup;
import org.itv.ui.SettingsPage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Section detail (one of the eight hub categories).
 *
 * <p>Same tvOS page shell as the hub: hero squircle on the left, flat pill rows on the right.
 * Every hardware-dependent row is gated by DegradationMatrix: a missing capability hides the row
 * instead of showing an option that fails (PRD L3).
 */
public final class SectionActivity extends Activity {
    private SettingsPage page;
    private Osd osd;
    private String section;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        section = getIntent().getStringExtra("section");

        page = new SettingsPage(this, SettingsActivity.glyphFor(section), sectionTitle(),
                SettingsActivity.toneFor(section), "本页设置会立即生效。");
        SettingsPage.install(this, page);
        osd = Osd.attach(this);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (page != null) {
            render();
        }
    }

    private void render() {
        page.content().removeAllViews();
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
        focusFirst();
    }

    private String sectionTitle() {
        for (String[] s : SettingsActivity.SECTIONS) {
            if (s[0].equals(section)) {
                return s[1];
            }
        }
        return "设置";
    }

    /** Adds a row to the current group. */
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

    private void focusFirst() {
        page.post(new Runnable() {
            @Override
            public void run() {
                View f = page.firstFocusable();
                if (f != null) {
                    f.requestFocus();
                }
            }
        });
    }

    // ---------------- network ----------------
    private void buildNetwork() {
        SettingsGroup group = new SettingsGroup(this, "连接");
        addRow(group, "连接状态", "当前活动网络。", online() ? "已联网" : "离线", null).setStatic(true);
        Probe p = ItvRuntime.get().probe();
        if (DegradationMatrix.isSettingVisible("settings.net.wifi", p)) {
            addRow(group, "Wi-Fi 与无线网络", "打开无线网络面板连接或切换热点。", "", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
                    } catch (Throwable t) {
                        osd.toast("无法打开 Wi-Fi 设置");
                    }
                }
            }).setChevron(true);
        }
        if (DegradationMatrix.isSettingVisible("settings.net.ethernet", p)) {
            addRow(group, "以太网", "有线网络由系统管理。", ethernetUp() ? "已连接" : "未连接", null);
        }
        if (DegradationMatrix.isSettingVisible("settings.net.bluetooth", p)) {
            addRow(group, "蓝牙", "打开系统蓝牙设置。", "", new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                    } catch (Throwable t) {
                        osd.toast("无法打开蓝牙设置");
                    }
                }
            }).setChevron(true);
        }
        page.add(group);

        SettingsGroup note = new SettingsGroup(this, "说明");
        addRow(note, "断网时桌面仍可用", "仅右上角显示离线标记，其余功能照常。", "", null).setStatic(true);
        page.add(note);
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
        SettingsGroup group = new SettingsGroup(this, "画面");
        if (DegradationMatrix.isSettingVisible("settings.display.mode", p)) {
            final List<String> modes = p.displayModes();
            final SettingRow row = addRow(group, "显示模式", "按 OK 切换，仅列出设备报告的模式。",
                    currentMode(modes), null);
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
            addRow(group, "HDR", "由屏幕与解码器协商（只读）。", join(p.hdrModes()), null);
        }
        page.add(group);

        SettingsGroup ui = new SettingsGroup(this, "界面");
        if (DegradationMatrix.isSettingVisible("settings.display.overscan", p)) {
            final SettingRow row = addRow(ui, "界面安全边距",
                    "仅对 ITV 界面内缩生效（第三方视频应用不受影响）：0 / 3 / 5 / 8%。",
                    ItvRuntime.get().overscanPercent() + "%", null);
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
                        Itv.applyOverscan(SectionActivity.this,
                                getWindow().getDecorView().findViewById(android.R.id.content));
                    } else {
                        osd.toast(r.message);
                    }
                }
            });
        }
        if (DegradationMatrix.isSettingVisible("settings.display.screensaver", p)) {
            final SettingRow row = addRow(ui, "信号源待机黑屏",
                    "信号源播放无操作后自动黑屏，按任意键唤醒。",
                    screensaverLabel(), null);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int cur = ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_SCREENSAVER, 5);
                    int[] steps = {0, 5, 10, 30};
                    int next = steps[0];
                    for (int i = 0; i < steps.length; i++) {
                        if (steps[i] == cur) {
                            next = steps[(i + 1) % steps.length];
                        }
                    }
                    ItvRuntime.get().prefs().edit().putInt(ItvRuntime.KEY_SCREENSAVER, next).apply();
                    row.setValue(screensaverLabel());
                }
            });
        }
        page.add(ui);
    }

    private String screensaverLabel() {
        int m = ItvRuntime.get().prefs().getInt(ItvRuntime.KEY_SCREENSAVER, 5);
        return m <= 0 ? "关闭" : m + " 分钟";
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
        SettingsGroup group = new SettingsGroup(this, "音频");
        final SettingRow vol = addRow(group, "输出音量", "媒体音量（与系统音量同步，0–100%）。",
                volumePercent() + "%", null);
        vol.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int cur = volumePercent();
                int next = cur >= 100 ? 0 : Math.min(100, cur + 10);
                Map<String, Object> args = new LinkedHashMap<String, Object>();
                args.put("percent", Long.valueOf(next));
                Result r = ItvRuntime.get().invoke(Capability.AUDIO_PASSTHROUGH, "set_volume", args);
                if (r.isOk()) {
                    vol.setValue(volumePercent() + "%");
                    osd.showVolume(volumePercent());
                } else {
                    osd.toast(r.message);
                }
            }
        });
        if (DegradationMatrix.isSettingVisible("settings.audio.passthrough", p) && !p.audioPassthrough().isEmpty()) {
            final List<String> codecs = p.audioPassthrough();
            final String[] all = new String[codecs.size() + 1];
            all[0] = "pcm";
            for (int i = 0; i < codecs.size(); i++) {
                all[i + 1] = codecs.get(i);
            }
            final SettingRow row = addRow(group, "HDMI 音频编码偏好",
                    "列出硬件探测支持的编码；路由由系统音频策略执行。",
                    passthroughValue(), null);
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
                        if (Boolean.FALSE.equals(r.data.get("routeApplied"))) {
                            osd.toast("已记录编码偏好；当前设备未开放直接切换音频路由接口");
                        } else {
                            osd.toast("已切换直通编码 " + next);
                        }
                    } else {
                        osd.toast(r.message);
                    }
                }
            });
        }
        final SettingRow muteRow = addRow(group, "媒体静音", "静音或恢复电视媒体音量。",
                isMuted() ? "已静音" : "正常输出", null);
        muteRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am == null) {
                    return;
                }
                if (isMuted()) {
                    am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                            Math.max(1, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) / 3), 0);
                } else {
                    am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0);
                }
                muteRow.setValue(isMuted() ? "已静音" : "正常输出");
            }
        });
        page.add(group);
    }

    private String passthroughValue() {
        String v = ItvRuntime.get().prefs().getString(ItvRuntime.KEY_PASSTHROUGH, "pcm");
        return "pcm".equals(v) ? "PCM" : v.toUpperCase(Locale.ROOT);
    }

    private int volumePercent() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return 0;
        }
        int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        return max > 0 ? Math.round(cur * 100f / max) : 0;
    }

    private boolean isMuted() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
        return am != null && am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0;
    }

    // ---------------- storage ----------------
    private void buildStorage() {
        SettingsGroup group = new SettingsGroup(this, "存储");
        try {
            StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
            long total = sf.getTotalBytes();
            long free = sf.getAvailableBytes();
            addRow(group, "内部存储", "数据分区可用容量。", fmtGb(free) + " 可用 / " + fmtGb(total), null);
        } catch (Throwable t) {
            addRow(group, "内部存储", "读取失败。", "未知", null);
        }
        if (DegradationSettings.visible("settings.storage.usb", ItvRuntime.get().probe())) {
            addRow(group, "USB 存储", "U 盘导入商店目录 / 升级包。", "由系统挂载", null);
        }
        page.add(group);
    }

    private static String fmtGb(long bytes) {
        return String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    // ---------------- apps ----------------
    private void buildApps() {
        List<AppRepository.Entry> apps = AppRepository.load(this);
        SettingsGroup group = new SettingsGroup(this, "已安装应用");
        addRow(group, "应用总数", "本机可启动的应用数量。", apps.size() + " 个", null);
        page.add(group);

        SettingsGroup list = new SettingsGroup(this, null);
        for (final AppRepository.Entry e : apps) {
            SettingRow row = addRow(list, e.label, e.pkg, "详情", new View.OnClickListener() {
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
            row.setChevron(true);
            row.setTag(e.pkg);
        }
        if (list.size() > 0) {
            page.add(list);
        }
    }

    // ---------------- system ----------------
    private void buildSystem() {
        Probe p = ItvRuntime.get().probe();
        SettingsGroup group = new SettingsGroup(this, "系统");
        SettingRow ota = addRow(group, "系统更新", "检查、校验并安装系统或 ITV 应用升级包。",
                currentSystemVersion(), new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openExplicit("org.itv.ota", "org.itv.ota.OtaActivity");
                    }
                });
        ota.setTag("row-system-update");
        ota.setChevron(true);
        addRow(group, "系统维护", "存储与内存状态、缓存清理、运行日志导出。", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExplicit("org.itv.maintainer", "org.itv.maintainer.MainActivity");
            }
        }).setChevron(true);
        addRow(group, "重播首启向导", "重新执行初始设置（网络 / 遥控 / 显示校正）。", "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExplicit("org.itv.setup", "org.itv.setup.SetupActivity");
            }
        }).setChevron(true);
        page.add(group);

        SettingsGroup info = new SettingsGroup(this, "设备信息");
        addRow(info, "处理器", "SoC 型号。", p.socVendor() + " · " + p.socModel(), null);
        addRow(info, "Android 版本", "系统版本。", p.androidRelease() + "（API " + p.api() + "）", null);
        addRow(info, "运行内存", "硬件报告容量。", p.ramMb() + " MB", null);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        addRow(info, "屏幕分辨率", "当前显示规格。",
                dm.widthPixels + "×" + dm.heightPixels + " @ " + dm.densityDpi + "dpi", null);
        String patch = Build.VERSION.SDK_INT >= 23 && Build.VERSION.SECURITY_PATCH != null
                ? Build.VERSION.SECURITY_PATCH : "未知";
        addRow(info, "安全补丁", "Android 安全补丁级别。", patch, null);
        addRow(info, "系统构建号", "用于售后核对固件批次。", ItvRuntime.systemProp("ro.itv.build",
                ItvRuntime.systemProp("ro.build.display.id", "未知")), null);
        page.add(info);
    }

    private String currentSystemVersion() {
        String v = ItvRuntime.systemProp("ro.itv.version", "");
        if (v.length() > 0) {
            return v;
        }
        return Build.VERSION.RELEASE;
    }

    private void openExplicit(String pkg, String cls) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setClassName(pkg, cls);
            startActivity(i);
        } catch (Throwable t) {
            osd.toast("组件不可用：" + pkg);
        }
    }

    // ---------------- remote ----------------
    private void buildRemote() {
        VendorHooks.Hook h = ItvRuntime.get().hook();
        Map<Integer, String> km = ItvRuntime.get().keymap();
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> e : km.entrySet()) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(e.getKey()).append("→").append(e.getValue());
        }
        SettingsGroup group = new SettingsGroup(this, "遥控器");
        addRow(group, "键位配置文件", "来自 vendor_hooks。", h.keylayout(), null);
        addRow(group, "红外配置路径", "各家 IR 原始码由原厂提供。",
                h.remoteCfg().isEmpty() ? "内置 / 由系统加载" : h.remoteCfg(), null);
        addRow(group, "当前按键映射", "系统应用内生效。", sb.toString(), null);
        SettingRow remap = addRow(group, "按键重映射", "按下遥控键绑定到指定动作。", "",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SectionActivity.this, RemapActivity.class));
                    }
                });
        remap.setTag("remap");
        remap.setChevron(true);
        page.add(group);
    }

    // ---------------- developer ----------------
    private void buildDeveloper() {
        SettingsGroup group = new SettingsGroup(this, "调试");
        SettingRow diag = addRow(group, "诊断与日志导出", "硬件能力快照、帧耗时统计与脱敏诊断包。", "",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openExplicit("org.itv.diag", "org.itv.diag.DiagActivity");
                    }
                });
        diag.setTag("row-dev-diag");
        diag.setChevron(true);
        String adb = "未知";
        try {
            int v = Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, -1);
            adb = v == 1 ? "已开启" : (v == 0 ? "关闭" : "未知");
        } catch (Throwable ignored) {
            // not readable
        }
        addRow(group, "ADB 调试", "系统设置值。", adb, null);
        addRow(group, "ro.debuggable", "user 版为 0。", ItvRuntime.systemProp("ro.debuggable", "未知"), null);
        addRow(group, "实验版", "仅 userdebug 显示。",
                "userdebug".equals(Build.TYPE) ? "实验版（允许调试）" : "正式版", null);
        page.add(group);

        SettingsGroup limit = new SettingsGroup(this, "受限项");
        addRow(limit, "系统级操作", "分区写入 / 静默安装 / CEC 开关。", "需刷机解锁", null);
        if (DegradationMatrix.isSettingVisible("settings.dev.ota_ab", ItvRuntime.get().probe())) {
            addRow(limit, "OTA A/B", "AVB 可用且 verity 可关闭。", "支持", null);
        }
        page.add(limit);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (org.itv.ui.ItvKeys.handleMappedKey(this, event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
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
