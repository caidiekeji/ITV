package org.itv.settings;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.SettingRow;

/** Settings hub (FR-09): 网络 / 显示 / 声音 / 存储 / 应用 / 系统 / 遥控 / 开发者. */
public final class SettingsActivity extends Activity {
    static final String[][] SECTIONS = {
            {"network", "网络", "Wi-Fi / 以太网 / 蓝牙"},
            {"display", "显示", "模式 / HDR / 过扫描 / 屏保"},
            {"sound", "声音", "输出音量 / 直通 / 音画同步"},
            {"storage", "存储", "内部存储空间"},
            {"apps", "应用", "已安装应用与权限"},
            {"system", "系统", "SoC / 内核 / 通道 / Tier"},
            {"remote", "遥控", "键位配置与重映射"},
            {"developer", "开发者", "ADB / 构建类型 / 权限说明"}
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Itv.COLOR_BG);
        LinearLayout col = SettingRow.container(this);
        col.setPadding(Itv.dp(this, 48), Itv.dp(this, 32), Itv.dp(this, 48), Itv.dp(this, 32));

        android.widget.TextView title = Itv.text(this, "设置", Itv.SP_TITLE, Itv.COLOR_TEXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = Itv.dp(this, 18);
        col.addView(title, tlp);

        SettingRow focus = null;
        for (String[] s : SECTIONS) {
            SettingRow row = new SettingRow(this, s[1], s[2]);
            row.fullWidth();
            row.setValue("");
            final String key = s[0];
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(SettingsActivity.this, SectionActivity.class);
                    i.putExtra("section", key);
                    startActivity(i);
                }
            });
            SettingRow.addSpaced(col, row, 10);
            if (focus == null) {
                focus = row;
            }
        }
        sv.addView(col, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        Itv.applyOverscan(this, sv);
        if (focus != null) {
            focus.requestFocus();
        }
    }
}