package org.itv.capability;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hardware capability snapshot produced by itv-probe (host) or CapabilityProbe (on device).
 * This class is plain Java so it can be unit-tested on a host JVM.
 */
public final class Probe {
    private final Map<String, Object> raw;

    private Probe(Map<String, Object> raw) {
        this.raw = raw;
    }

    public static Probe fromJson(String json) {
        return new Probe(Json.parseObject(json));
    }

    public static Probe fromMap(Map<String, Object> map) {
        return new Probe(map == null ? new LinkedHashMap<String, Object>() : map);
    }

    /** A probe describing nothing but the runtime: every capability is false/empty. */
    public static Probe minimal(int api, int ramMb, String androidRelease, String kernel) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        Map<String, Object> soc = new LinkedHashMap<String, Object>();
        soc.put("vendor", "Unknown");
        soc.put("model", "Unknown");
        soc.put("kernel", kernel == null ? "unknown" : kernel);
        m.put("soc", soc);
        m.put("android", androidRelease == null ? "unknown" : androidRelease);
        m.put("api", Long.valueOf(api));
        m.put("ram_mb", Long.valueOf(ramMb));
        m.put("decoder", new LinkedHashMap<String, Object>());
        m.put("audio", new LinkedHashMap<String, Object>());
        m.put("display", new LinkedHashMap<String, Object>());
        m.put("input", new LinkedHashMap<String, Object>());
        m.put("storage", new LinkedHashMap<String, Object>());
        m.put("secboot", new LinkedHashMap<String, Object>());
        m.put("perf", new LinkedHashMap<String, Object>());
        return new Probe(m);
    }

    public Map<String, Object> raw() {
        return raw;
    }

    public String toJson() {
        return Json.stringify(raw);
    }

    public String socVendor() {
        return Json.str(Json.map(raw, "soc"), "vendor", "Unknown");
    }

    public String socModel() {
        return Json.str(Json.map(raw, "soc"), "model", "Unknown");
    }

    public String kernel() {
        return Json.str(Json.map(raw, "soc"), "kernel", "unknown");
    }

    public String androidRelease() {
        return Json.str(raw, "android", "unknown");
    }

    public int api() {
        return Json.integer(raw, "api", 0);
    }

    public int ramMb() {
        return Json.integer(raw, "ram_mb", 0);
    }

    public boolean decoder(String codec) {
        return Json.bool(Json.map(raw, "decoder"), codec, false);
    }

    public List<String> audioPassthrough() {
        return Json.strList(Json.map(raw, "audio"), "hdmi_passthrough");
    }

    public int pcmChannels() {
        return Json.integer(Json.map(raw, "audio"), "pcm_channels", 2);
    }

    public List<String> displayModes() {
        return Json.strList(Json.map(raw, "display"), "modes");
    }

    public List<String> hdrModes() {
        return Json.strList(Json.map(raw, "display"), "hdr");
    }

    public boolean tif() {
        return Json.bool(Json.map(raw, "input"), "tif", false);
    }

    public boolean cec() {
        return Json.bool(Json.map(raw, "input"), "cec", false);
    }

    public int hdmiPorts() {
        return Json.integer(Json.map(raw, "input"), "hdmi_ports", 0);
    }

    public boolean sdBoot() {
        return Json.bool(Json.map(raw, "storage"), "sd_boot", false);
    }

    public boolean usbBoot() {
        return Json.bool(Json.map(raw, "storage"), "usb_boot", false);
    }

    public boolean emmc() {
        return Json.bool(Json.map(raw, "storage"), "emmc", true);
    }

    public boolean avb() {
        return Json.bool(Json.map(raw, "secboot"), "avb", false);
    }

    public boolean verityDisablable() {
        return Json.bool(Json.map(raw, "secboot"), "verity_disablable", false);
    }

    public int tierOverride() {
        return Json.integer(Json.map(raw, "perf"), "tier_override", 0);
    }

    public int tier() {
        return TierCalculator.tier(this);
    }

    public List<String> keys() {
        return new ArrayList<String>(raw.keySet());
    }
}