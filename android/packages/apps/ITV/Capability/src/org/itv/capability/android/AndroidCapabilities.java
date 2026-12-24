package org.itv.capability.android;

import org.itv.capability.AdapterRegistry;
import org.itv.capability.Capability;
import org.itv.capability.NullProvider;

/** Wires the ordered provider chains from PRD §5.2. */
public final class AndroidCapabilities {
    private AndroidCapabilities() {
    }

    public static AdapterRegistry createRegistry() {
        AdapterRegistry r = new AdapterRegistry();
        // Display mode: public API first, then hook-configured sysfs node, then Null.
        r.register(Capability.DISPLAY_MODE, new DisplayModeApi23Provider());
        r.register(Capability.DISPLAY_MODE, new SysfsDisplayModeProvider());
        r.register(Capability.DISPLAY_MODE, NullProvider.INSTANCE);

        r.register(Capability.HDR, new DisplayHdrApi24Provider());
        r.register(Capability.HDR, NullProvider.INSTANCE);

        r.register(Capability.AUDIO_PASSTHROUGH, new AudioPolicyApiProvider());
        r.register(Capability.AUDIO_PASSTHROUGH, NullProvider.INSTANCE);

        r.register(Capability.INPUT_SOURCE, new TifInputProvider());
        r.register(Capability.INPUT_SOURCE, NullProvider.INSTANCE);

        r.register(Capability.CEC, new HdmiCecProvider());
        r.register(Capability.CEC, NullProvider.INSTANCE);

        r.register(Capability.SILENT_INSTALL, new PackageInstallerSystemProvider());
        r.register(Capability.SILENT_INSTALL, new PackageInstallerUserConfirmProvider());
        r.register(Capability.SILENT_INSTALL, NullProvider.INSTANCE);

        r.register(Capability.OVERSCAN, new ActivityOverscanProvider());
        r.register(Capability.OVERSCAN, NullProvider.INSTANCE);
        return r;
    }
}