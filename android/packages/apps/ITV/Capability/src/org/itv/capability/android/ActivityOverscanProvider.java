package org.itv.capability.android;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** App-level overscan compensation: persists the percentage; UI roots are padded by ITVUi. */
public final class ActivityOverscanProvider implements Provider {
    private static final int[] STEPS = {0, 3, 5, 8};

    @Override
    public String id() {
        return "OverscanSetting";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        return true;
    }

    @Override
    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        if ("list".equals(action)) {
            List<Long> steps = new ArrayList<Long>();
            for (int s : STEPS) {
                steps.add(Long.valueOf(s));
            }
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("steps", steps);
            data.put("current", Long.valueOf(ItvRuntime.get().overscanPercent()));
            return Result.ok(id(), data);
        }
        if ("apply".equals(action)) {
            Object v = args == null ? null : args.get("percent");
            if (!(v instanceof Number)) {
                return Result.error(id(), "percent arg missing");
            }
            int p = ((Number) v).intValue();
            boolean valid = false;
            for (int s : STEPS) {
                if (s == p) {
                    valid = true;
                }
            }
            if (!valid) {
                return Result.error(id(), "unsupported overscan percent: " + p);
            }
            ItvRuntime.get().prefs().edit().putInt(ItvRuntime.KEY_OVERSCAN, p).apply();
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("percent", Long.valueOf(p));
            return Result.ok(id(), data);
        }
        return Result.unsupported(id(), "unknown action " + action);
    }
}