package org.itv.capability.android;

import android.content.Context;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Build;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lists TIF inputs (API 21+). Tuning is performed by the UI with TvView; this provider only reports. */
public final class TifInputProvider implements Provider {
    @Override
    public String id() {
        return "TifProvider";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        return probe != null && Build.VERSION.SDK_INT >= 21 && probe.tif();
    }

    @Override
    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        if (!"list".equals(action)) {
            return Result.unsupported(id(), "action " + action + " is performed by TvView in the UI");
        }
        try {
            Context ctx = ItvRuntime.get().context();
            TvInputManager tm = (TvInputManager) ctx.getSystemService(Context.TV_INPUT_SERVICE);
            if (tm == null) {
                return Result.unsupported(id(), "tv_input service unavailable");
            }
            List<Map<String, Object>> inputs = new ArrayList<Map<String, Object>>();
            for (TvInputInfo info : tm.getTvInputList()) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("id", info.getId());
                m.put("label", String.valueOf(info.loadLabel(ctx)));
                m.put("type", Long.valueOf(info.getType()));
                inputs.add(m);
            }
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("inputs", inputs);
            return Result.ok(id(), data);
        } catch (Throwable t) {
            return Result.error(id(), t.getClass().getSimpleName());
        }
    }
}