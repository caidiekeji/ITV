package org.itv.capability;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Declarative degradation matrix (PRD §5.2): a capability that is absent hides the option.
 * Settings screens ask this class instead of probing hardware themselves (L3 hardware honesty).
 */
public final class DegradationMatrix {
    private DegradationMatrix() {
    }

    /** Setting keys -> required capability key (or derived probe fact). */
    private static Map<String, String> table() {
        Map<String, String> t = new LinkedHashMap<String, String>();
        t.put("settings.display.mode", "display.mode");
        t.put("settings.display.hdr", "display.hdr");
        t.put("settings.display.overscan", "display.overscan");
        t.put("settings.display.screensaver", "display.screensaver");
        t.put("settings.audio.passthrough", "audio.passthrough");
        t.put("settings.input.source", "input.source");
        t.put("settings.input.cec", "input.cec");
        t.put("settings.net.wifi", "net.wifi");
        t.put("settings.net.ethernet", "net.ethernet");
        t.put("settings.net.bluetooth", "net.bluetooth");
        t.put("settings.storage.usb", "storage.usb");
        t.put("settings.dev.ota_ab", "ota.ab");
        t.put("launcher.banner", "display.mode"); // banner row is a T1/T2 feature; tier decides separately
        return t;
    }

    /** True when the setting row must be shown. Unknown keys are shown (fail-visible, not fail-silent). */
    public static boolean isSettingVisible(String settingKey, Probe probe) {
        String cap = table().get(settingKey);
        if (cap == null) {
            return true;
        }
        Capability c = Capability.byKey(cap);
        if (c == null) {
            return probe != null && probe.decoder(cap);
        }
        return isAvailable(c, probe);
    }

    public static boolean isAvailable(Capability c, Probe probe) {
        if (probe == null || c == null) {
            return false;
        }
        switch (c) {
            case DISPLAY_MODE:
                return !probe.displayModes().isEmpty();
            case HDR:
                return !probe.hdrModes().isEmpty();
            case AUDIO_PASSTHROUGH:
                return !probe.audioPassthrough().isEmpty();
            case INPUT_SOURCE:
                return probe.tif() && probe.hdmiPorts() > 0;
            case CEC:
                return probe.cec();
            case SILENT_INSTALL:
                return true; // availability decided by provider chain (system vs user-confirm)
            case OVERSCAN:
                return true; // app-level overscan works on any Android
            case SCREENSAVER:
                return true;
            case BLUETOOTH:
                return hasFeature(probe, "bluetooth");
            case WIFI:
                return hasFeature(probe, "wifi");
            case ETHERNET:
                return hasFeature(probe, "ethernet");
            case USB_STORAGE:
                return probe != null;
            case DECODER_AV1:
                return probe.decoder("av1");
            case SECBOOT_AVB:
                return probe.avb();
            case OTA_AB:
                return probe.avb() && probe.verityDisablable();
            default:
                return false;
        }
    }

    /** "features" is an optional boolean map in the probe (populated from PackageManager on device). */
    private static boolean hasFeature(Probe probe, String feature) {
        return Json.bool(Json.map(probe.raw(), "features"), feature, false);
    }

    /**
     * PRD §5.2 row: secboot.avb && !verity_disablable -> lane B (repack) is not recommended.
     * Lane B mutates system.img and must handle verity; when verity cannot be disabled the packet
     * will not boot, so route away from B.
     */
    public static boolean repackRecommended(Probe probe) {
        if (probe == null) {
            return false;
        }
        return !(probe.avb() && !probe.verityDisablable());
    }

    /** Whether the home screen uses the compact layout (T3/T4: 4-col grid, no banner). */
    public static boolean compactHome(Probe probe) {
        return TierCalculator.isLowRamTier(probe == null ? 4 : probe.tier());
    }

    public static boolean showBanner(Probe probe) {
        return !compactHome(probe);
    }
}