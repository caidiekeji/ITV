package org.itv.settings;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import org.itv.capability.Keymap;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;
import org.itv.ui.SettingsGroup;
import org.itv.ui.SettingsPage;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remote key remap (FR-06): pick an action, press a remote key, mapping is persisted.
 *
 * <p>tvOS Settings page; the capture hint is rendered as a page-level banner so the rows stay
 * clean (tvOS never puts prose inside a list row).
 */
public final class RemapActivity extends Activity {
    private static final String[] ACTIONS = {Keymap.ACTION_SOURCE, Keymap.ACTION_APPS, Keymap.ACTION_SETTINGS, Keymap.ACTION_NONE};
    private static final String[] LABELS = {"信号源", "全部应用", "设置", "无动作（禁用按键）"};

    private SettingsPage page;
    private Osd osd;
    private String capturing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        page = new SettingsPage(this, "remote", "按键重映射", Itv.TONE_PURPLE,
                "选择动作后按下遥控键完成绑定；映射在系统应用内生效。");
        SettingsPage.install(this, page);
        osd = Osd.attach(this);
        render();
    }

    private void render() {
        page.content().removeAllViews();

        TextView hint = Itv.text(this,
                capturing == null ? "选择动作后按下遥控键完成绑定；映射在系统应用内生效。"
                        : "请按下要绑定的遥控键…（按返回取消）",
                Itv.SP_CAPTION, capturing == null ? Itv.COLOR_TEXT2 : Itv.COLOR_ACCENT, false);
        page.addBlock(hint, 18);

        Map<Integer, String> current = ItvRuntime.get().keymap();
        SettingsGroup group = new SettingsGroup(this, "遥控键动作");
        for (int i = 0; i < ACTIONS.length; i++) {
            final String action = ACTIONS[i];
            final SettingRow row = new SettingRow(this, LABELS[i], "按 OK 进入捕获，再按下要绑定的遥控键。");
            row.setValue(boundKeys(current, action));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    capturing = action;
                    render();
                }
            });
            group.add(row);
            if (i == 0) {
                row.post(new Runnable() {
                    @Override
                    public void run() {
                        row.requestFocus();
                    }
                });
            }
        }
        page.add(group);

        SettingsGroup resetGroup = new SettingsGroup(this, "重置");
        SettingRow reset = new SettingRow(this, "恢复默认映射", "清除全部自定义按键。");
        reset.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ItvRuntime.get().prefs().edit().putString(ItvRuntime.KEY_KEYMAP, "").apply();
                        capturing = null;
                        osd.toast("已恢复默认映射");
                        render();
                    }
                });
        resetGroup.add(reset);
        page.add(resetGroup);
    }

    private static String boundKeys(Map<Integer, String> map, String action) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> e : map.entrySet()) {
            if (action.equals(e.getValue())) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(e.getKey());
            }
        }
        return sb.length() == 0 ? "未绑定" : sb.toString();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (capturing != null && event.getAction() == KeyEvent.ACTION_DOWN) {
            int kc = event.getKeyCode();
            if (kc == KeyEvent.KEYCODE_BACK) {
                capturing = null;
                render();
                return true;
            }
            if (kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER || kc == KeyEvent.KEYCODE_VOLUME_UP
                    || kc == KeyEvent.KEYCODE_VOLUME_DOWN || kc == KeyEvent.KEYCODE_HOME || kc == KeyEvent.KEYCODE_MENU) {
                osd.toast("该按键保留给系统，请换一个键");
                return true;
            }
            Map<Integer, String> remaps = Keymap.parseRemaps(ItvRuntime.get().prefs().getString(ItvRuntime.KEY_KEYMAP, ""));
            // Remove other bindings on the same key so one key maps to one action.
            remaps.put(Integer.valueOf(kc), capturing);
            ItvRuntime.get().prefs().edit().putString(ItvRuntime.KEY_KEYMAP, Keymap.serialize(remaps)).apply();
            osd.toast("已绑定键码 " + kc + " → " + capturing);
            capturing = null;
            render();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }
}
