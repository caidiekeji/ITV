package org.itv.capability.android;

import android.app.Activity;
import android.os.Build;
import android.view.Display;
import android.view.WindowManager;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Display mode via public API 23 surface: Display.getSupportedModes + WindowManager.LayoutParams
 * .preferredDisplayModeId. Works on any Android 6+ device without system privileges.
 */
public final class DisplayModeApi23Provider implements Provider {
    @Override
    public String id() {
        return "DisplayModeApi23";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        return probe != null && Build.VERSION.SDK_INT >= 23 && !probe.displayModes().isEmpty();
    }

    @Override
    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        if ("list".equals(action)) {
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("modes", probe.displayModes());
            return Result.ok(id(), data);
        }
        if ("apply".equals(action)) {
            String mode = args == null ? null : String.valueOf(args.get("mode"));
            if (mode == null || mode.isEmpty()) {
                return Result.error(id(), "mode arg missing");
            }
            if (Build.VERSION.SDK_INT < 23) {
                return Result.unsupported(id(), "api<23");
            }
            Activity a = ItvRuntime.get().activity();
            if (a != null) {
                try {
                    Display d = a.getWindowManager().getDefaultDisplay();
                    for (Display.Mode m : d.getSupportedModes()) {
                        String s = CapabilityProbe.shortMode(m.getPhysicalWidth(), m.getPhysicalHeight(), m.getRefreshRate());
                        if (s.equals(mode)) {
                            WindowManager.LayoutParams lp = a.getWindow().getAttributes();
                            lp.preferredDisplayModeId = m.getModeId();
                            a.getWindow().setAttributes(lp);
                            ItvRuntime.get().prefs().edit().putString(ItvRuntime.KEY_DISPLAY_MODE, mode).apply();
                            Map<String, Object> data = new LinkedHashMap<String, Object>();
                            data.put("mode", mode);
                            data.put("modeId", Long.valueOf(m.getModeId()));
                            return Result.ok(id(), data);
                        }
                    }
                    return Result.unsupported(id(), "mode not reported by display: " + mode);
                } catch (Throwable t) {
                    return Result.error(id(), t.getClass().getSimpleName());
                }
            }
            // No foreground activity: persist; window attaches will apply it.
            ItvRuntime.get().prefs().edit().putString(ItvRuntime.KEY_DISPLAY_MODE, mode).apply();
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("mode", mode);
            data.put("deferred", Boolean.TRUE);
            return Result.ok(id(), data);
        }
        return Result.unsupported(id(), "unknown action " + action);
    }
}