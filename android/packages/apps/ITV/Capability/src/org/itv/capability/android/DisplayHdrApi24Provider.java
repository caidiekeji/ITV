package org.itv.capability.android;

import android.os.Build;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.util.LinkedHashMap;
import java.util.Map;

/** HDR capability reporting via Display.HdrCapabilities (API 24+). HDR is read-only for apps. */
public final class DisplayHdrApi24Provider implements Provider {
    @Override
    public String id() {
        return "DisplayHdrApi24";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        return probe != null && Build.VERSION.SDK_INT >= 24 && !probe.hdrModes().isEmpty();
    }

    @Override
    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        if ("list".equals(action)) {
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("hdr", probe.hdrModes());
            return Result.ok(id(), data);
        }
        // No public app API to toggle HDR; report UNSUPPORTED instead of faking an apply.
        return Result.unsupported(id(), "hdr is sink/decoder negotiated, not app-toggleable");
    }
}