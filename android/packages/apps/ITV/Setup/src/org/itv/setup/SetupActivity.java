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
import org.itv.ui.SettingsGroup;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * First-boot wizard, &lt;=5 steps (FR-17): welcome -&gt; network -&gt; remote key test -&gt;
 * display/overscan -&gt; done.
 *
 * <p>Works on any Android 5.0+ device (app coverage lane); privileged steps are not part of the
 * wizard. The wizard uses the same pill rows as the rest of ITV, but keeps a single centred
 * column: a wizard is a conversation, not a settings list.
 */
public final class SetupActivity extends Activity {
    private static final int STEPS = 5;
    private static final int COLUMN_MAX_DP = 720;

    private int step = 1;
    private FrameLayout root;
    private LinearLayout col;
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

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setGravity(Gravity.CENTER);
        Itv.allowOverflow(outer);
        root.addView(outer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        col = Itv.column(this);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Itv.dp(this, 28), Itv.dp(this, 36), Itv.dp(this, 28), Itv.dp(this, 36));
        int avail = getResources().getDisplayMetrics().widthPixels - Itv.dp(this, 56);
        int width = Math.min(Itv.dp(this, COLUMN_MAX_DP), Math.max(Itv.dp(this, 240), avail));
        outer.addView(col, new LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.MATCH_PARENT));

        TextView badge = Itv.mediumText(this, "首启向导 · 步骤 " + step + " / " + STEPS,
                Itv.SP_GROUP, Itv.COLOR_TEXT3);
        badge.setGravity(Gravity.CENTER);
        badge.setLetterSpacing(0.04f);
        badge.setIncludeFontPadding(false);
        col.addView(badge, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View focusTarget;
        switch (step) {
            case 1:
                focusTarget = stepWelcome();
                break;
            case 2:
                focusTarget = stepNetwork();
                break;
            case 3:
                focusTarget = stepRemote();
                break;
            case 4:
                focusTarget = stepDisplay();
                break;
            default:
                focusTarget = stepDone();
                break;
        }
        if (focusTarget != null) {
            focusTarget.post(new Runnable() {
                @Override
                public void run() {
                    focusTarget.requestFocus();
                }
            });
        }
    }

    /** Step heading (large, centred). */
    private void heading(String title) {
        TextView t = Itv.text(this, title, Itv.SP_PAGE, Itv.COLOR_TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Itv.dp(this, 12);
        lp.bottomMargin = Itv.dp(this, 10);
        col.addView(t, lp);
    }

    /** Step body copy. */
    private void body(String text, int color) {
        TextView t = Itv.text(this, text, Itv.SP_BODY, color, false);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(0, 1.3f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Itv.dp(this, 20);
        col.addView(t, lp);
    }

    private SettingRow actionRow(String title, String hint, View.OnClickListener click) {
        SettingRow row = new SettingRow(this, title, hint);
        row.setOnClickListener(click);
        SettingsGroup group = new SettingsGroup(this, null);
        group.add(row);
        col.addView(group, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private View stepWelcome() {
        heading("欢迎使用 ITV OS");
        body("5 步完成，约 1 分钟。", Itv.COLOR_TEXT2);
        return actionRow("开始设置", "下一步：网络", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                next();
            }
        });
    }

    private View stepNetwork() {
        heading("连接网络");
        boolean online = online();
        body(online ? "网络已连接。可以继续，也可以先打开系统 Wi-Fi 设置。"
                        : "当前未联网。可以打开 Wi-Fi 设置，或跳过（桌面在离线状态仍可使用）。",
                online ? Itv.COLOR_TEXT2 : Itv.COLOR_ERROR);
        actionRow("打开 Wi-Fi 设置", "进入系统网络设置", new View.OnClickListener() {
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
        return actionRow(online ? "继续" : "跳过（离线可用）", "下一步：遥控器测试", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                next();
            }
        });
    }

    private View stepRemote() {
        heading("遥控器测试");
        body("请按任意方向键 / 音量键 / 主页键，下面会显示检测到的键码。未知遥控自动回退 Generic.kl。",
                Itv.COLOR_TEXT2);
        lastKeyView = Itv.mediumText(this, lastKey, Itv.SP_HERO, Itv.COLOR_ACCENT);
        lastKeyView.setGravity(Gravity.CENTER);
        lastKeyView.setIncludeFontPadding(false);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        klp.bottomMargin = Itv.dp(this, 24);
        col.addView(lastKeyView, klp);
        return actionRow("继续", "下一步：显示校正", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                next();
            }
        });
    }

    private View stepDisplay() {
        heading("显示校正");
        body("如果屏幕四周被裁切，按 OK 切换过扫描比例（0 / 3 / 5 / 8%），预览即时生效。", Itv.COLOR_TEXT2);

        final TextView preview = Itv.text(this, "⑤ 边框预览 ⑤", Itv.SP_HERO, Itv.COLOR_TEXT, true);
        preview.setGravity(Gravity.CENTER);
        preview.setPadding(Itv.dp(this, 16), Itv.dp(this, 24), Itv.dp(this, 16), Itv.dp(this, 24));
        android.graphics.drawable.GradientDrawable frame = Itv.surface(this, 16);
        frame.setStroke(Math.max(1, Itv.dp(this, 1)), Itv.COLOR_SEPARATOR);
        preview.setBackground(frame);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.bottomMargin = Itv.dp(this, 24);
        col.addView(preview, plp);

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
                    overscan.setHint("当前 " + next + "%");
                    Itv.applyOverscan(SetupActivity.this, root);
                } else {
                    osd.toast(r.message);
                }
            }
        });
        SettingsGroup group = new SettingsGroup(this, null);
        group.add(overscan);
        col.addView(group, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        SettingRow next = actionRow("继续", "下一步：完成", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                next();
            }
        });
        return next;
    }

    private View stepDone() {
        heading("准备就绪");
        body("桌面、应用商店、网络与系统设置已就绪。按 OK 进入桌面。", Itv.COLOR_TEXT2);
        return actionRow("进入桌面", "完成首启向导", new View.OnClickListener() {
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
