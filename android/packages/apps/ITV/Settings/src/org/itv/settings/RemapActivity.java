package org.itv.settings;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.itv.capability.Keymap;
import org.itv.capability.android.ItvRuntime;
import org.itv.ui.Itv;
import org.itv.ui.Osd;
import org.itv.ui.SettingRow;

import java.util.LinkedHashMap;
import java.util.Map;

/** Remote key remap (FR-06): pick an action, press a remote key, mapping is persisted. */
public final class RemapActivity extends Activity {
    private static final String[] ACTIONS = {Keymap.ACTION_SOURCE, Keymap.ACTION_APPS, Keymap.ACTION_SETTINGS, Keymap.ACTION_NONE};
    private static final String[] LABELS = {"信号源", "全部应用", "设置", "无动作（禁用按键）"};

    private LinearLayout col;
    private Osd osd;
    private String capturing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ItvRuntime.init(this);
        Itv.setupWindow(this);
        ItvRuntime.get().attach(this);
        ScrollView sv = new ScrollView(this);
        Itv.ambient(sv);
        col = SettingRow.container(this);
        col.setPadding(Itv.dp(this, 48), Itv.dp(this, 28), Itv.dp(this, 48), Itv.dp(this, 36));
        sv.addView(col, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        Itv.applyOverscan(this, sv);
        osd = Osd.attach(this);
        render();
    }

    private void render() {
        col.removeAllViews();
        android.widget.TextView title = Itv.text(this, "按键重映射", Itv.SP_TITLE, Itv.COLOR_TEXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = Itv.dp(this, 16);
        col.addView(title, tlp);

        android.widget.TextView hint = Itv.text(this,
                capturing == null ? "选择动作后按下遥控键完成绑定；映射在系统应用内生效。"
                        : "请按下要绑定的遥控键…（按返回取消）",
                Itv.SP_BODY, capturing == null ? Itv.COLOR_TEXT2 : Itv.COLOR_ACCENT, false);
        SettingRow.addSpaced(col, hint, 16);

        Map<Integer, String> current = ItvRuntime.get().keymap();
        for (int i = 0; i < ACTIONS.length; i++) {
            final String action = ACTIONS[i];
            final SettingRow row = new SettingRow(this, LABELS[i], "动作：" + action);
            row.fullWidth();
            row.setValue(boundKeys(current, action));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    capturing = action;
                    render();
                }
            });
            SettingRow.addSpaced(col, row, 10);
            if (i == 0) {
                row.requestFocus();
            }
        }
        SettingRow reset = new SettingRow(this, "恢复默认映射", "清除全部自定义按键");
        reset.fullWidth();
        reset.setValue("");
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ItvRuntime.get().prefs().edit().putString(ItvRuntime.KEY_KEYMAP, "").apply();
                capturing = null;
                osd.toast("已恢复默认映射");
                render();
            }
        });
        SettingRow.addSpaced(col, reset, 10);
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