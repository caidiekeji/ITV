package org.itv.capability.android;

import android.content.Context;
import android.media.AudioManager;
import android.os.Build;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Audio volume + passthrough reporting through AudioManager. Passthrough codecs are reported
 * strictly from the probe list; switching the HAL route needs vendor/system rights, so only the
 * persisted selection is exposed here (settings are applied by the media pipeline that owns it).
 */
public final class AudioPolicyApiProvider implements Provider {
    @Override
    public String id() {
        return "AudioPolicyApi";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        return Build.VERSION.SDK_INT >= 21;
    }

    @Override
    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        if ("list".equals(action)) {
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("passthrough", probe.audioPassthrough());
            data.put("pcm_channels", Long.valueOf(probe.pcmChannels()));
            return Result.ok(id(), data);
        }
        if ("get_volume".equals(action)) {
            try {
                AudioManager am = (AudioManager) ItvRuntime.get().context()
                        .getSystemService(Context.AUDIO_SERVICE);
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                int pct = max > 0 ? Math.round(cur * 100.0f / max) : 0;
                Map<String, Object> data = new LinkedHashMap<String, Object>();
                data.put("percent", Long.valueOf(pct));
                return Result.ok(id(), data);
            } catch (Throwable t) {
                return Result.error(id(), t.getClass().getSimpleName());
            }
        }
        if ("set_volume".equals(action)) {
            Object v = args == null ? null : args.get("percent");
            if (!(v instanceof Number)) {
                return Result.error(id(), "percent arg missing");
            }
            int percent = Math.max(0, Math.min(100, ((Number) v).intValue()));
            try {
                Context ctx = ItvRuntime.get().context();
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                int idx = Math.round(percent * max / 100.0f);
                am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0);
                ItvRuntime.get().prefs().edit().putInt(ItvRuntime.KEY_VOLUME, percent).apply();
                Map<String, Object> data = new LinkedHashMap<String, Object>();
                data.put("percent", Long.valueOf(percent));
                data.put("streamIndex", Long.valueOf(idx));
                return Result.ok(id(), data);
            } catch (Throwable t) {
                return Result.error(id(), t.getClass().getSimpleName());
            }
        }
        if ("set_passthrough".equals(action)) {
            String codec = args == null ? null : String.valueOf(args.get("codec"));
            if (codec == null || !probe.audioPassthrough().contains(codec)) {
                return Result.unsupported(id(), "codec not in probe.audio.hdmi_passthrough: " + codec);
            }
            // Persisting the user's choice is all an app can do; route switch is vendor-side.
            ItvRuntime.get().prefs().edit().putString(ItvRuntime.KEY_PASSTHROUGH, codec).apply();
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("codec", codec);
            data.put("routeApplied", Boolean.FALSE);
            return Result.ok(id(), data);
        }
        return Result.unsupported(id(), "unknown action " + action);
    }
}