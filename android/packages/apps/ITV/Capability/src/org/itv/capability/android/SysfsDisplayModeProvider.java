package org.itv.capability.android;

import org.itv.capability.Capability;
import org.itv.capability.DegradationMatrix;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Vendor-specific display nodes are handled through hook-configured paths, never vendor branches:
 *  - paths.display_mode: sysfs node holding the current mode string (write to change)
 *  - paths.display_mode_format: optional template, e.g. "{mode}hz"
 *  - paths.drm_modes: optional file listing DRM modes (read-only list source)
 */
public final class SysfsDisplayModeProvider implements Provider {
    @Override
    public String id() {
        return "SysfsDisplayMode";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        if (probe == null || hook == null) {
            return false;
        }
        return Sys.exists(hook.path("display_mode")) || Sys.exists(hook.path("drm_modes"));
    }

    @Override
    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        String modeNode = hook.path("display_mode");
        if ("list".equals(action)) {
            List<String> modes = new ArrayList<String>();
            String current = Sys.readFile(modeNode, "");
            if (!current.isEmpty()) {
                String fmt = hook.path("display_mode_format", "{mode}");
                String suffix = fmt.replace("{mode}", "");
                if (!suffix.isEmpty() && current.endsWith(suffix)) {
                    modes.add(current.substring(0, current.length() - suffix.length()));
                } else {
                    modes.add(current);
                }
            }
            String drm = Sys.readFile(hook.path("drm_modes"), "");
            if (!drm.isEmpty()) {
                for (String line : drm.split("\\n")) {
                    String t = normalizeDrm(line.trim());
                    if (!t.isEmpty() && !modes.contains(t)) {
                        modes.add(t);
                    }
                }
            }
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("modes", modes);
            data.put("node", modeNode);
            return Result.ok(id(), data);
        }
        if ("apply".equals(action)) {
            if (modeNode.isEmpty() || !Sys.exists(modeNode)) {
                return Result.unsupported(id(), "no writable display_mode node configured");
            }
            // Writing sysfs requires system/root; never pretend success when it fails.
            String mode = args == null ? null : String.valueOf(args.get("mode"));
            if (mode == null || mode.isEmpty()) {
                return Result.error(id(), "mode arg missing");
            }
            String out = hook.path("display_mode_format", "{mode}").replace("{mode}", mode);
            if (!Sys.writeFile(modeNode, out)) {
                return Result.error(id(), "write denied: " + modeNode);
            }
            ItvRuntime.get().prefs().edit().putString(ItvRuntime.KEY_DISPLAY_MODE, mode).apply();
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("mode", mode);
            data.put("written", modeNode);
            return Result.ok(id(), data);
        }
        return Result.unsupported(id(), "unknown action " + action);
    }

    private static String normalizeDrm(String drmMode) {
        // "1920x1080" or "1920x1080i" -> "1080p60"/"1080i60" is not knowable from the modes file alone;
        // keep DRM strings untouched so callers see exactly what the kernel reports.
        return drmMode;
    }
}