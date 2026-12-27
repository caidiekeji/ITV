package org.itv.settings;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.SettingRow;
import org.itv.ui.SettingsGroup;
import org.itv.ui.SettingsPage;

/**
 * Settings hub (FR-09): 网络 / 显示 / 声音 / 存储 / 应用 / 系统 / 遥控 / 开发者.
 *
 * <p>tvOS Settings language: a large app squircle on the left pane and a flat column of frosted
 * pill rows on the right, every row = coloured glyph tile + label + chevron. The focused row turns
 * into a white plate and its description moves into the left pane (no inline prose in the rows).
 */
public final class SettingsActivity extends Activity {
    /** key, title, glyph (design/icons/ui/*.svg). */
    static final String[][] SECTIONS = {
            {"network", "网络", "network"},
            {"display", "显示", "display"},
            {"sound", "声音", "sound"},
            {"storage", "存储", "storage"},
            {"apps", "应用", "apps"},
            {"system", "系统", "system"},
            {"remote", "遥控", "remote"},
            {"developer", "开发者", "developer"}
    };

    /** One tone per section so the glyph tiles stay in the same colour family as the rest of ITV. */
    static final int[] SECTION_TONES = {
            Itv.TONE_BLUE, Itv.TONE_INDIGO, Itv.TONE_PINK, Itv.TONE_TEAL,
            Itv.TONE_ORANGE, Itv.TONE_GRAPHITE, Itv.TONE_PURPLE, Itv.TONE_GREEN
    };

    private SettingsPage page;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);

        page = new SettingsPage(this, "gear", "设置", Itv.TONE_GRAPHITE,
                "选择一个分类查看其中的具体设置。");
        SettingsGroup group = new SettingsGroup(this, null);
        for (int i = 0; i < SECTIONS.length; i++) {
            final String[] s = SECTIONS[i];
            SettingRow row = new SettingRow(this, SECTION_TONES[i], s[2], s[1], hintFor(s[0]));
            row.setChevron(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i2 = new Intent(SettingsActivity.this, SectionActivity.class);
                    i2.putExtra("section", s[0]);
                    startActivity(i2);
                }
            });
            group.add(row);
        }
        page.add(group);
        SettingsPage.install(this, page);
        focusFirst();

        String deep = getIntent().getStringExtra("open_section");
        if (deep != null && deep.length() > 0) {
            for (String[] item : SECTIONS) {
                if (item[0].equals(deep)) {
                    Intent si = new Intent(this, SectionActivity.class);
                    si.putExtra("section", deep);
                    startActivity(si);
                    break;
                }
            }
        }
    }

    private void focusFirst() {
        if (page == null) {
            return;
        }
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

    /** Short description of a section, shown in the left pane while the row is focused. */
    static String hintFor(String key) {
        if ("network".equals(key)) {
            return "无线网络、以太网与当前连接状态。";
        }
        if ("display".equals(key)) {
            return "显示模式、HDR 与界面安全边距。";
        }
        if ("sound".equals(key)) {
            return "媒体音量、静音与 HDMI 音频编码偏好。";
        }
        if ("storage".equals(key)) {
            return "内部存储容量与 U 盘挂载状态。";
        }
        if ("apps".equals(key)) {
            return "已安装应用的启动入口与详情。";
        }
        if ("system".equals(key)) {
            return "系统更新、维护、版本与安全补丁信息。";
        }
        if ("remote".equals(key)) {
            return "键位配置、当前按键映射与重映射。";
        }
        if ("developer".equals(key)) {
            return "诊断导出、调试开关与受限项说明。";
        }
        return "";
    }

    static int toneFor(String key) {
        for (int i = 0; i < SECTIONS.length; i++) {
            if (SECTIONS[i][0].equals(key)) {
                return SECTION_TONES[i];
            }
        }
        return Itv.TONE_GRAPHITE;
    }

    static String glyphFor(String key) {
        for (String[] s : SECTIONS) {
            if (s[0].equals(key)) {
                return s[2];
            }
        }
        return "gear";
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (org.itv.ui.ItvKeys.handleMappedKey(this, event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}
