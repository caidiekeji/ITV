package org.itv.capability;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Vendor hooks are the only place SoC-specific facts live: keylayout, remote config path,
 * quirks and sysfs node paths. Registry logic never branches on vendor names (PRD L2/L4).
 */
public final class VendorHooks {
    private final Map<String, Object> root;

    private VendorHooks(Map<String, Object> root) {
        this.root = root == null ? Json.parseObject("{}") : root;
    }

    public static VendorHooks fromJson(String json) {
        return new VendorHooks(Json.parseObject(json));
    }

    public static VendorHooks fromMap(Map<String, Object> map) {
        return new VendorHooks(map);
    }

    public static VendorHooks empty() {
        return new VendorHooks(null);
    }

    public Map<String, Object> raw() {
        return root;
    }

    /** Find the hook entry whose match.vendor equals the probe vendor (case-insensitive). */
    public Hook find(String vendor) {
        if (vendor == null) {
            return Hook.EMPTY;
        }
        for (Map.Entry<String, Object> e : root.entrySet()) {
            Map<String, Object> v = Json.asMap(e.getValue());
            if (v == null) {
                continue;
            }
            Map<String, Object> match = Json.map(v, "match");
            String mv = Json.str(match, "vendor", e.getKey());
            if (vendor.equalsIgnoreCase(mv)) {
                return new Hook(e.getKey(), v);
            }
        }
        return Hook.EMPTY;
    }

    /**
     * Resolve a hook from raw hardware identifiers when the probe vendor is still "Unknown".
     * Entries opt in via match.hardware: ["prefix", ...]; the first entry whose prefix appears in
     * hardware/board wins. This keeps vendor identification data-driven (no SoC branches in code).
     */
    public Hook findByHardware(String hardware, String board) {
        String hay = ((hardware == null ? "" : hardware) + " " + (board == null ? "" : board)).toLowerCase();
        for (Map.Entry<String, Object> e : root.entrySet()) {
            Map<String, Object> v = Json.asMap(e.getValue());
            if (v == null) {
                continue;
            }
            Map<String, Object> match = Json.map(v, "match");
            for (String prefix : Json.strList(match, "hardware")) {
                if (!prefix.isEmpty() && hay.contains(prefix.toLowerCase())) {
                    return new Hook(e.getKey(), v);
                }
            }
        }
        return Hook.EMPTY;
    }

    public List<String> vendors() {
        List<String> out = new ArrayList<String>();
        for (Map.Entry<String, Object> e : root.entrySet()) {
            if (e.getValue() instanceof Map) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    public static final class Hook {
        public static final Hook EMPTY = new Hook("", Collections.<String, Object>emptyMap());

        private final String key;
        private final Map<String, Object> data;

        Hook(String key, Map<String, Object> data) {
            this.key = key;
            this.data = data;
        }

        public boolean isEmpty() {
            return key.isEmpty();
        }

        public String key() {
            return key;
        }

        public String keylayout() {
            return Json.str(data, "keylayout", "Generic.kl");
        }

        public String remoteCfg() {
            return Json.str(data, "remote_cfg", "");
        }

        public List<String> quirks() {
            return Json.strList(data, "quirks");
        }

        public boolean hasQuirk(String q) {
            return quirks().contains(q);
        }

        /** Free-form node paths, e.g. {"display_mode": "/sys/class/display/mode"}. */
        public String path(String name) {
            return Json.str(Json.map(data, "paths"), name, "");
        }

        public String path(String name, String def) {
            String v = path(name);
            return v.isEmpty() ? def : v;
        }
    }
}