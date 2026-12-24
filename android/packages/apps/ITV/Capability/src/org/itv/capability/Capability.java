package org.itv.capability;

/** Hardware-backed capabilities resolved through a provider chain. */
public enum Capability {
    DISPLAY_MODE("display.mode"),
    HDR("display.hdr"),
    AUDIO_PASSTHROUGH("audio.passthrough"),
    INPUT_SOURCE("input.source"),
    CEC("input.cec"),
    SILENT_INSTALL("pkg.silent_install"),
    OVERSCAN("display.overscan"),
    SCREENSAVER("display.screensaver"),
    BLUETOOTH("net.bluetooth"),
    WIFI("net.wifi"),
    ETHERNET("net.ethernet"),
    USB_STORAGE("storage.usb"),
    DECODER_AV1("decoder.av1"),
    SECBOOT_AVB("secboot.avb"),
    OTA_AB("ota.ab");

    private final String key;

    Capability(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public static Capability byKey(String key) {
        for (Capability c : values()) {
            if (c.key.equals(key)) {
                return c;
            }
        }
        return null;
    }
}