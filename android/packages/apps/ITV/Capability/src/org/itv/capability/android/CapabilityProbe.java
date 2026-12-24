package org.itv.capability.android;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.view.Display;

import org.itv.capability.Json;
import org.itv.capability.Probe;
import org.itv.capability.VendorHooks;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * On-device capability probe. An external itv_probe.json (written by the host tool or an OEM
 * image) always wins over live detection; live detection fills the rest and never fabricates a
 * capability it cannot verify (PRD FR-16 / L3).
 */
public final class CapabilityProbe {
    private static final String[] EXTERNAL_PROBE_PATHS = {
            "/vendor/etc/itv/itv_probe.json",
            "/system/etc/itv/itv_probe.json"
    };

    private CapabilityProbe() {
    }

    public static Probe probe(Context ctx, VendorHooks hooks) {
        Map<String, Object> live = detect(ctx);
        Map<String, Object> ext = readExternal();
        Map<String, Object> merged = ext == null ? live : deepMerge(ext, live);
        // Resolve canonical vendor from raw hardware ids through config-driven matching.
        Map<String, Object> soc = Json.map(merged, "soc");
        if (soc == null) {
            soc = new LinkedHashMap<String, Object>();
            merged.put("soc", soc);
        }
        String vendor = Json.str(soc, "vendor", "Unknown");
        if ("Unknown".equals(vendor) || vendor.isEmpty()) {
            VendorHooks.Hook h = hooks == null ? VendorHooks.Hook.EMPTY
                    : hooks.findByHardware(Json.str(soc, "hardware", ""), Json.str(soc, "board", ""));
            if (!h.isEmpty()) {
                soc.put("vendor", h.key());
            }
        }
        return Probe.fromMap(merged);
    }

    private static Map<String, Object> detect(Context ctx) {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        Map<String, Object> soc = new LinkedHashMap<String, Object>();
        soc.put("vendor", "Unknown");
        String socModel = reflectBuildField("SOC_MODEL");
        String socMan = reflectBuildField("SOC_MANUFACTURER");
        soc.put("model", socModel.isEmpty() ? Build.HARDWARE : socModel);
        soc.put("kernel", System.getProperty("os.version", "unknown"));
        soc.put("hardware", Build.HARDWARE);
        soc.put("board", Build.BOARD);
        soc.put("manufacturer", socMan);
        root.put("soc", soc);

        root.put("android", Build.VERSION.RELEASE);
        root.put("api", Long.valueOf(Build.VERSION.SDK_INT));

        int ramMb = 0;
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            ramMb = (int) (mi.totalMem / (1024L * 1024L));
        } catch (Throwable ignored) {
            // leave 0 -> tier T4
        }
        root.put("ram_mb", Long.valueOf(ramMb));

        Map<String, Object> decoder = new LinkedHashMap<String, Object>();
        decoder.put("h264", hasCodec("video/avc"));
        decoder.put("hevc", hasCodec("video/hevc"));
        decoder.put("av1", hasCodec("video/av01"));
        decoder.put("max_4k60", supportsUhd60());
        root.put("decoder", decoder);

        Map<String, Object> audio = new LinkedHashMap<String, Object>();
        audio.put("hdmi_passthrough", new ArrayList<String>());
        audio.put("pcm_channels", Long.valueOf(2));
        root.put("audio", audio);

        Map<String, Object> display = new LinkedHashMap<String, Object>();
        List<String> modes = new ArrayList<String>();
        List<String> hdr = new ArrayList<String>();
        try {
            android.view.WindowManager wm = (android.view.WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            Display d = wm.getDefaultDisplay();
            if (Build.VERSION.SDK_INT >= 23) {
                for (Display.Mode m : d.getSupportedModes()) {
                    String s = shortMode(m.getPhysicalWidth(), m.getPhysicalHeight(), m.getRefreshRate());
                    if (!modes.contains(s)) {
                        modes.add(s);
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 24) {
                Display.HdrCapabilities hc = d.getHdrCapabilities();
                if (hc != null) {
                    for (int t : hc.getSupportedHdrTypes()) {
                        // 1 HDR10, 2 HDR10+, 3 HLG, 4 Dolby Vision
                        if (t == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                            hdr.add("hdr10");
                        } else if (t == Display.HdrCapabilities.HDR_TYPE_HLG) {
                            hdr.add("hlg");
                        } else if (t == 2) {
                            hdr.add("hdr10plus");
                        } else if (t == Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) {
                            hdr.add("dolby_vision");
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // no display info -> empty lists -> options stay hidden
        }
        display.put("modes", modes);
        display.put("hdr", hdr);
        root.put("display", display);

        PackageManager pm = ctx.getPackageManager();
        Map<String, Object> input = new LinkedHashMap<String, Object>();
        boolean tif = false;
        try {
            tif = Build.VERSION.SDK_INT >= 21 && ctx.getSystemService(Context.TV_INPUT_SERVICE) != null;
        } catch (Throwable ignored) {
            tif = false;
        }
        boolean cec = hasFeature(pm, "android.hardware.hdmi.cec");
        input.put("tif", tif);
        input.put("cec", cec);
        input.put("hdmi_ports", Long.valueOf(cec ? 1 : 0));
        root.put("input", input);

        Map<String, Object> features = new LinkedHashMap<String, Object>();
        features.put("wifi", hasFeatureAny(pm, "android.hardware.wifi", "android.hardware.wifi.direct"));
        features.put("bluetooth", hasFeature(pm, "android.hardware.bluetooth"));
        features.put("ethernet", hasFeature(pm, "android.hardware.ethernet"));
        root.put("features", features);

        Map<String, Object> storage = new LinkedHashMap<String, Object>();
        storage.put("sd_boot", false);
        storage.put("usb_boot", false);
        storage.put("emmc", true);
        root.put("storage", storage);

        Map<String, Object> secboot = new LinkedHashMap<String, Object>();
        String verity = Sys.prop("ro.boot.veritymode", "");
        boolean avb = "enforcing".equalsIgnoreCase(verity) || "logging".equalsIgnoreCase(verity);
        boolean userdebug = "userdebug".equals(Build.TYPE) || "eng".equals(Build.TYPE);
        secboot.put("avb", avb);
        secboot.put("verity_disablable", userdebug);
        secboot.put("verity_mode", verity);
        root.put("secboot", secboot);

        Map<String, Object> perf = new LinkedHashMap<String, Object>();
        perf.put("tier_override", Long.valueOf(0));
        root.put("perf", perf);
        return root;
    }

    private static boolean hasFeatureAny(PackageManager pm, String... features) {
        for (String f : features) {
            if (hasFeature(pm, f)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasFeature(PackageManager pm, String feature) {
        try {
            return pm.hasSystemFeature(feature);
        } catch (Throwable t) {
            return false;
        }
    }

    private static String reflectBuildField(String name) {
        try {
            Field f = Build.class.getField(name);
            Object v = f.get(null);
            return v == null ? "" : String.valueOf(v);
        } catch (Throwable t) {
            return "";
        }
    }

    static String shortMode(int w, int h, float rate) {
        int r = Math.round(rate);
        if (h == 2160) {
            return "2160p" + r;
        }
        if (h == 1080) {
            return "1080p" + r;
        }
        if (h == 720) {
            return "720p" + r;
        }
        return w + "x" + h + "@" + r;
    }

    private static boolean hasCodec(String mime) {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) {
                    continue;
                }
                for (String t : info.getSupportedTypes()) {
                    if (mime.equalsIgnoreCase(t)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
            // API < 21 or vendor media stack missing
        }
        return false;
    }

    private static boolean supportsUhd60() {
        try {
            if (Build.VERSION.SDK_INT < 21) {
                return false;
            }
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) {
                    continue;
                }
                for (String t : info.getSupportedTypes()) {
                    if (Arrays.asList("video/hevc", "video/av01", "video/avc").contains(t.toLowerCase())) {
                        MediaCodecInfo.VideoCapabilities vc = info.getCapabilitiesForType(t).getVideoCapabilities();
                        if (vc != null && vc.areSizeAndRateSupported(3840, 2160, 60.0)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            // treat as unsupported
        }
        return false;
    }

    private static Map<String, Object> readExternal() {
        for (String p : EXTERNAL_PROBE_PATHS) {
            if (!Sys.exists(p)) {
                continue;
            }
            String text = Sys.readFile(p, "");
            if (text.isEmpty()) {
                continue;
            }
            try {
                return Json.parseObject(text);
            } catch (Throwable ignored) {
                // malformed external probe: ignore, fall back to live detection
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> deepMerge(Map<String, Object> base, Map<String, Object> fallback) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : base.entrySet()) {
            Object fv = fallback.get(e.getKey());
            if (e.getValue() instanceof Map && fv instanceof Map) {
                out.put(e.getKey(), deepMerge((Map<String, Object>) e.getValue(), (Map<String, Object>) fv));
            } else {
                out.put(e.getKey(), e.getValue());
            }
        }
        for (Map.Entry<String, Object> e : fallback.entrySet()) {
            if (!out.containsKey(e.getKey())) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    /** Location of the optional external hook file; bundled asset is used as fallback. */
    public static File externalHooksFile() {
        for (String p : new String[]{"/vendor/etc/itv/vendor_hooks.json", "/system/etc/itv/vendor_hooks.json"}) {
            File f = new File(p);
            if (f.isFile()) {
                return f;
            }
        }
        return null;
    }
}