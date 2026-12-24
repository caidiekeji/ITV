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
import org.itv.ui.SettingTile;

/**
 * Settings hub (FR-09): 网络 / 显示 / 声音 / 存储 / 应用 / 系统 / 遥控 / 开发者.
 * Presented as a 2-column icon tile grid (4 rows fit one TV screen, 5% overscan safe),
 * so each section is scannable by icon + title instead of eight equal-weight text rows.
 */
public final class SettingsActivity extends Activity {
    /** key, title, subtitle, icon (design/icons/ui/*.svg) */
    static final String[][] SECTIONS = {
            {"network", "网络", "Wi-Fi / 以太网 / 蓝牙", "network"},
            {"display", "显示", "模式 / HDR / 过扫描 / 屏保", "display"},
            {"sound", "声音", "输出音量 / 直通 / 音画同步", "sound"},
            {"storage", "存储", "内部存储空间", "storage"},
            {"apps", "应用", "已安装应用与权限", "apps"},
            {"system", "系统", "SoC / 内核 / 通道 / Tier", "system"},
            {"remote", "遥控", "键位配置与重映射", "remote"},
            {"developer", "开发者", "ADB / 构建类型 / 权限说明", "developer"}
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Itv.COLOR_BG);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        LinearLayout col = SettingRow.container(this);
        col.setClipChildren(false);
        col.setPadding(Itv.dp(this, 48), Itv.dp(this, 32), Itv.dp(this, 48), Itv.dp(this, 32));

        LinearLayout title = Itv.titleRow(this, "gear", "设置");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = Itv.dp(this, 20);
        col.addView(title, tlp);

        LinearLayout row = null;
        SettingTile focus = null;
        for (int i = 0; i < SECTIONS.length; i++) {
            final String[] s = SECTIONS[i];
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = Itv.dp(this, 16);
                col.addView(row, rlp);
            }
            SettingTile tile = new SettingTile(this, s[3], s[1], s[2]);
            tile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(SettingsActivity.this, SectionActivity.class);
                    i.putExtra("section", s[0]);
                    startActivity(i);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i % 2 == 0) {
                lp.rightMargin = Itv.dp(this, 10);
            } else {
                lp.leftMargin = Itv.dp(this, 10);
            }
            row.addView(tile, lp);
            if (focus == null) {
                focus = tile;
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