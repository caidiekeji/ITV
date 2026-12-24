package org.itv.capability;

import java.util.Map;

/** Chain terminator: always present, never succeeds, never throws. */
public final class NullProvider implements Provider {
    public static final NullProvider INSTANCE = new NullProvider();

    private NullProvider() {
    }

    @Override
    public String id() {
        return "NullProvider";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        return true;
    }

    @Override
    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        return Result.unsupported(id(), "no provider for " + capability.key() + "/" + action);
    }
}