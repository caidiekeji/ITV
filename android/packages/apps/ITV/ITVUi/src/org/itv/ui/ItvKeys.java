package org.itv.ui;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.view.KeyEvent;
import android.widget.Toast;

import org.itv.capability.Keymap;
import org.itv.capability.android.ItvRuntime;

import java.util.HashMap;
import java.util.Map;

/**
 * Applies the configured TV remote key map consistently across all ITV activities.
 * Honors ACTION_NONE ("禁用" consumes the key without firing any action), ignores key-repeat
 * storms, and never hijacks D-pad/Enter/Back/Home so a bad remap can never lock out navigation.
 */
public final class ItvKeys {
    private static final Map<String, ComponentName> TARGETS = new HashMap<String, ComponentName>();
    static {
        TARGETS.put(Keymap.ACTION_SOURCE, new ComponentName("org.itv.launcher", "org.itv.launcher.SourceActivity"));
        TARGETS.put(Keymap.ACTION_APPS, new ComponentName("org.itv.launcher", "org.itv.launcher.AppsActivity"));
        TARGETS.put(Keymap.ACTION_SETTINGS, new ComponentName("org.itv.settings", "org.itv.settings.SettingsActivity"));
    }

    private ItvKeys() {
    }

    private static boolean isNavigationKey(int code) {
        return code == 19 || code == 20 || code == 21 || code == 22 || code == 23
                || code == 66 || code == 4 || code == 3; // DPAD/Enter/Back/Home must remain usable
    }

    public static boolean handleMappedKey(final Activity act, KeyEvent event) {
        if (event == null || isNavigationKey(event.getKeyCode())) {
            return false;
        }
        Map<Integer, String> map = ItvRuntime.isReady()
                ? ItvRuntime.get().keymap() : Keymap.defaults();
        String action = map.get(Integer.valueOf(event.getKeyCode()));
        if (action == null) {
            return false; // unmapped: default Android behavior
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return true;
        }
        if (Keymap.ACTION_NONE.equals(action)) {
            return true; // explicitly disabled -> swallow
        }
        if (event.getRepeatCount() > 0) {
            return true; // held key: do not spawn repeated screens
        }
        ComponentName target = TARGETS.get(action);
        if (target == null || target.getClassName().equals(act.getClass().getName())) {
            return true;
        }
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setComponent(target);
            act.startActivity(i);
        } catch (Throwable t) {
            Toast.makeText(act, "无法打开该按键对应的功能", Toast.LENGTH_SHORT).show();
        }
        return true;
    }
}
