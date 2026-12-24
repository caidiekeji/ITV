package org.itv.capability.android;

import android.content.Context;
import android.os.Build;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * CEC status via the hidden hdmi_control system service (reflection: the class is @SystemApi).
 * Toggling CEC is privileged, so this provider reports presence read-only.
 */
public final class HdmiCecProvider implements Provider {
    @Override
    public String id() {
        return "CecHal";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        return probe != null && Build.VERSION.SDK_INT >= 21 && probe.cec();
    }

    @Override
    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        if (!"info".equals(action) && !"list".equals(action)) {
            return Result.unsupported(id(), "cec toggle is privileged");
        }
        try {
            Context ctx = ItvRuntime.get().context();
            Object hm = ctx.getSystemService("hdmi_control");
            if (hm == null) {
                return Result.unsupported(id(), "hdmi_control service unavailable");
            }
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("available", Boolean.TRUE);
            try {
                Method m = hm.getClass().getMethod("getTvDevice");
                Object tvDevice = m.invoke(hm);
                data.put("tvDevice", String.valueOf(tvDevice != null));
            } catch (Throwable ignored) {
                data.put("tvDevice", "unknown");
            }
            return Result.ok(id(), data);
        } catch (Throwable t) {
            return Result.error(id(), t.getClass().getSimpleName());
        }
    }
}