package org.itv.capability;

import java.util.Map;

/** One adapter in a capability chain. Implementations must be safe to call on any device. */
public interface Provider {
    /** Stable id shown in diagnostics, e.g. "DisplayModeApi23". */
    String id();

    /** Cheap check: can this provider possibly work here? Must never throw. */
    boolean isAvailable(Probe probe, VendorHooks.Hook hook);

    /**
     * Perform an action. Returning UNSUPPORTED lets the registry try the next provider.
     * Throwing is allowed; the registry converts it to ERROR and continues down the chain.
     */
    Result invoke(Capability capability, String action, Map<String, Object> args,
                  Probe probe, VendorHooks.Hook hook) throws Exception;
}