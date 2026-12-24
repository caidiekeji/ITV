package org.itv.capability;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * App-level remote key mapping (FR-06): built-in defaults overlaid by user remaps stored as
 * "keycode=action;keycode=action". Actions are generic ("source", "apps", "settings").
 * itv_keymap.xml uses the same schema: <key code="KEYCODE_TV_INPUT" action="source"/>.
 */
public final class Keymap {
    public static final String ACTION_SOURCE = "source";
    public static final String ACTION_APPS = "apps";
    public static final String ACTION_SETTINGS = "settings";
    public static final String ACTION_NONE = "none";

    private Keymap() {
    }

    public static Map<Integer, String> defaults() {
        Map<Integer, String> m = new LinkedHashMap<Integer, String>();
        m.put(Integer.valueOf(androidKey("KEYCODE_TV_INPUT")), ACTION_SOURCE);
        m.put(Integer.valueOf(androidKey("KEYCODE_TV")), ACTION_SOURCE);
        m.put(Integer.valueOf(androidKey("KEYCODE_MENU")), ACTION_APPS);
        m.put(Integer.valueOf(androidKey("KEYCODE_INFO")), ACTION_SETTINGS);
        return m;
    }

    private static int androidKey(String name) {
        // Values from android.view.KeyEvent, kept as constants so this class stays host-testable.
        if ("KEYCODE_TV_INPUT".equals(name)) {
            return 178;
        }
        if ("KEYCODE_TV".equals(name)) {
            return 170;
        }
        if ("KEYCODE_MENU".equals(name)) {
            return 82;
        }
        if ("KEYCODE_INFO".equals(name)) {
            return 165;
        }
        return -1;
    }

    public static String actionFor(Map<Integer, String> map, int keyCode) {
        return map == null ? null : map.get(Integer.valueOf(keyCode));
    }

    /** Parse a persisted remap string ("178=source;82=apps"). Malformed pairs are ignored. */
    public static Map<Integer, String> parseRemaps(String serialized) {
        Map<Integer, String> out = new LinkedHashMap<Integer, String>();
        if (serialized == null || serialized.isEmpty()) {
            return out;
        }
        for (String pair : serialized.split(";")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            try {
                int code = Integer.parseInt(pair.substring(0, eq).trim());
                String action = pair.substring(eq + 1).trim();
                if (isValidAction(action) && code > 0) {
                    out.put(Integer.valueOf(code), action);
                }
            } catch (NumberFormatException ignored) {
                // skip malformed entry
            }
        }
        return out;
    }

    public static String serialize(Map<Integer, String> map) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, String> e : map.entrySet()) {
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** Defaults overlaid with remaps; a remap with action "none" disables the default. */
    public static Map<Integer, String> effective(Map<Integer, String> remaps) {
        Map<Integer, String> m = defaults();
        if (remaps != null) {
            m.putAll(remaps);
        }
        return m;
    }

    public static boolean isValidAction(String action) {
        return ACTION_SOURCE.equals(action) || ACTION_APPS.equals(action)
                || ACTION_SETTINGS.equals(action) || ACTION_NONE.equals(action);
    }

    /** Parse itv_keymap.xml text into keycode -> action using only indexOf (no XML parser dependency). */
    public static Map<Integer, String> parseKeymapXml(String xml) {
        Map<Integer, String> out = new LinkedHashMap<Integer, String>();
        if (xml == null) {
            return out;
        }
        int pos = 0;
        while (true) {
            int start = xml.indexOf("<key", pos);
            if (start < 0) {
                break;
            }
            char after = start + 4 < xml.length() ? xml.charAt(start + 4) : '\0';
            if (after != ' ' && after != '\t' && after != '\n' && after != '>') {
                pos = start + 4; // skip <keyboard ...> and similar tags
                continue;
            }
            int end = xml.indexOf(">", start);
            if (end < 0) {
                break;
            }
            String tag = xml.substring(start, end);
            pos = end + 1;
            String code = attr(tag, "code");
            String action = attr(tag, "action");
            Integer kc = keyCodeOf(code);
            if (kc != null && action != null && isValidAction(action)) {
                out.put(kc, action);
            }
        }
        return out;
    }

    private static String attr(String tag, String name) {
        int i = tag.indexOf(name + "=\"");
        if (i < 0) {
            return null;
        }
        int v0 = i + name.length() + 2;
        int v1 = tag.indexOf('"', v0);
        return v1 < 0 ? null : tag.substring(v0, v1);
    }

    private static Integer keyCodeOf(String name) {
        if (name == null) {
            return null;
        }
        String n = name.trim();
        try {
            int v = Integer.parseInt(n);
            return v > 0 ? Integer.valueOf(v) : null;
        } catch (NumberFormatException ignored) {
            // symbolic name
        }
        for (String k : new String[]{"KEYCODE_TV_INPUT", "KEYCODE_TV", "KEYCODE_MENU", "KEYCODE_INFO",
                "KEYCODE_GUIDE", "KEYCODE_SEARCH", "KEYCODE_TV_INPUT_HDMI_1", "KEYCODE_TV_INPUT_HDMI_2",
                "KEYCODE_TV_INPUT_HDMI_3"}) {
            if (k.equals(n)) {
                return Integer.valueOf(symbolicKey(k));
            }
        }
        return null;
    }

    private static int symbolicKey(String k) {
        if (k.startsWith("KEYCODE_TV_INPUT_HDMI_")) {
            return 243 + (k.charAt(k.length() - 1) - '1');
        }
        if ("KEYCODE_GUIDE".equals(k)) return 172;
        if ("KEYCODE_SEARCH".equals(k)) return 84;
        return androidKey(k);
    }
}