package org.itv.setup;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * First-boot wizard, <=5 steps (FR-17): welcome -> network -> remote key test -> display/overscan -> done.
 * Works on any Android 5.0+ device (app coverage lane); privileged steps are not part of the wizard.
 */
public final class SetupActivity extends Activity {
    private static final int STEPS = 5;
    private int step = 1;
    private FrameLayout root;
    private Osd osd;
    private String lastKey = "尚未检测到按键";
    private TextView lastKeyView;
    private String lastCaptured = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        root = new FrameLayout(this);
        Itv.ambient(root);
        setContentView(root);
        Itv.applyOverscan(this, root);
        osd = Osd.attach(this);
        render();
    }

    private void render() {
        root.removeAllViews();
        LinearLayout col = SettingRow.container(this);
        col.setPadding(Itv.dp(this, 56), Itv.dp(this, 36), Itv.dp(this, 56), Itv.dp(this, 36));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT);
        root.addView(col, clp);

        col.addView(Itv.text(this, "首启向导 · 步骤 " + step + " / " + STEPS,
                Itv.SP_BODY, Itv.COLOR_ACCENT, true));
        SettingRow.addSpaced(col, Itv.spacer(this, 10), 0);

        View focusTarget = null;
        switch (step) {
            case 1:
                focusTarget = stepWelcome(col);
                break;
            case 2:
                focusTarget = stepNetwork(col);
                break;
            case 3:
                focusTarget = stepRemote(col);
                break;
            case 4:
                focusTarget = stepDisplay(col);
                break;
            default:
                focusTarget = stepDone(col);
                break;
        }
        if (focusTarget != null) {
            focusTarget.requestFocus();
        }
    }

    private SettingRow actionRow(LinearLayout col, String title, String subtitle, View.OnClickListener click) {
        SettingRow row = new SettingRow(this, title, subtitle);
        row.setValue("");
        row.setOnClickListener(click);
        SettingRow.addSpaced(col, row, 10);
        return row;
    }

    private View stepWelcome(LinearLayout col) {
        col.addView(Itv.text(this, "欢迎使用 ITV OS", Itv.SP_TITLE, Itv.COLOR_TEXT, true));
        SettingRow.addSpaced(col, Itv.text(this, "5 步完成，约 1 分钟。",
                Itv.SP_SUBTITLE, Itv.COLOR_TEXT2, false), 18);
        return actionRow(col, "开始设置", "下一步：网络", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                next();
            }
        });
    }

    private View stepNetwork(LinearLayout col) {
        col.addView(Itv.text(this, "连接网络", Itv.SP_TITLE, Itv.COLOR_TEXT, true));
        boolean online = online();
        SettingRow.addSpaced(col, Itv.text(this,
                online ? "网络已连接。可以继续，也可以先打开系统 Wi-Fi 设置。" : "当前未联网。可以打开 Wi-Fi 设置，或跳过（桌面在离线状态仍可使用）。",
                Itv.SP_SUBTITLE, online ? Itv.COLOR_TEXT2 : Itv.COLOR_ERROR, false), 16);
        actionRow(col, "打开 Wi-Fi 设置", "进入系统网络设置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent wi = new Intent(Intent.ACTION_MAIN);
                    wi.setClassName("org.itv.settings", "org.itv.settings.SettingsActivity");
                    wi.putExtra("open_section", "network");
                    startActivity(wi);
                } catch (Throwable t) {
                    osd.toast("无法打开 Wi-Fi 设置");
                }
            }
        });
        return actionRow(col, online ? "继续" : "跳过（离线可用）", "下一步：遥控器测试", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                next();
            }
        });
    }

    private View stepRemote(LinearLayout col) {
        col.addView(Itv.text(this, "遥控器测试", Itv.SP_TITLE, Itv.COLOR_TEXT, true));
        SettingRow.addSpaced(col, Itv.text(this, "请按任意方向键 / 音量键 / 主页键，下面会显示检测到的键码。未知遥控自动回退 Generic.kl。",
                Itv.SP_SUBTITLE, Itv.COLOR_TEXT2, false), 16);
        lastKeyView = Itv.text(this, lastKey, Itv.SP_SUBTITLE, Itv.COLOR_ACCENT, true);
        SettingRow.addSpaced(col, lastKeyView, 16);
        return actionRow(col, "继续", "下一步：显示校正", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                next();
            }
        });
    }

    private View stepDisplay(LinearLayout col) {
        col.addView(Itv.text(this, "显示校正", Itv.SP_TITLE, Itv.COLOR_TEXT, true));
        SettingRow.addSpaced(col, Itv.text(this, "如果屏幕四周被裁切，按 OK 切换过扫描比例（0 / 3 / 5 / 8%），预览即时生效。",
                Itv.SP_SUBTITLE, Itv.COLOR_TEXT2, false), 16);
        final TextView preview = Itv.text(this, "⑤ 边框预览 ⑤", Itv.SP_TITLE, Itv.COLOR_TEXT, true);
        preview.setGravity(Gravity.CENTER);
        preview.setPadding(Itv.dp(this, 16), Itv.dp(this, 16), Itv.dp(this, 16), Itv.dp(this, 16));
        preview.setBackground(Itv.glass(this, 16, false));
        SettingRow.addSpaced(col, preview, 16);

        final SettingRow overscan = new SettingRow(this, "过扫描校正",
                "当前 " + ItvRuntime.get().overscanPercent() + "%");
        overscan.setValue(ItvRuntime.get().overscanPercent() + "%");
        overscan.setOnClickListener(new View.OnClickListener() {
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
                org.itv.capability.Result r = ItvRuntime.get().invoke(
                        org.itv.capability.Capability.OVERSCAN, "apply", args);
                if (r.isOk()) {
                    overscan.setValue(next + "%");
                    overscan.setSubtitle("当前 " + next + "%");
                    Itv.applyOverscan(SetupActivity.this, root);
                } else {
                    osd.toast(r.message);
                }
            }
        });
        SettingRow.addSpaced(col, overscan, 12);
        SettingRow next = actionRow(col, "继续", "下一步：完成", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                next();
            }
        });
        focusNext = next;
        return next;
    }

    private View focusNext;

    private View stepDone(LinearLayout col) {
        col.addView(Itv.text(this, "准备就绪", Itv.SP_TITLE, Itv.COLOR_TEXT, true));
        SettingRow.addSpaced(col, Itv.text(this,
                "桌面、应用商店、网络与系统设置已就绪。按 OK 进入桌面。",
                Itv.SP_SUBTITLE, Itv.COLOR_TEXT2, false), 18);
        return actionRow(col, "进入桌面", "完成首启向导", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ItvRuntime.get().prefs().edit().putInt(ItvRuntime.KEY_SETUP_DONE, 1).apply();
                try {
                    android.provider.Settings.Global.putString(getContentResolver(), ItvRuntime.KEY_SETUP_DONE, "1");
                    // ITV SetupWizard replaces stock SetupWizard: complete AOSP user provisioning
                    // so WindowManager no longer blocks HOME launches ("user setup is in progress").
                    android.provider.Settings.Global.putInt(getContentResolver(), "device_provisioned", 1);
                    android.provider.Settings.Secure.putInt(getContentResolver(), "user_setup_complete", 1);
                } catch (Throwable ignored) {
                    // GlobalSettingsPrefs already persisted via global or fallback
                }
                Intent home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(home);
                } catch (Throwable ignored) {
                    // no launcher installed
                }
                finish();
            }
        });
    }

    private void next() {
        if (step < STEPS) {
            step++;
            render();
        }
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

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (step == 3 && event.getAction() == KeyEvent.ACTION_DOWN) {
            int kc = event.getKeyCode();
            String name;
            try {
                name = KeyEvent.keyCodeToString(kc);
            } catch (Throwable t) {
                name = "KEYCODE_" + kc;
            }
            String captured = "键码 " + kc + " · " + name;
            if (!captured.equals(lastCaptured)) {
                lastCaptured = captured;
                lastKey = captured;
                if (lastKeyView != null) {
                    lastKeyView.setText(lastKey);
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (step > 1) {
            step--;
            render();
        }
    }
}