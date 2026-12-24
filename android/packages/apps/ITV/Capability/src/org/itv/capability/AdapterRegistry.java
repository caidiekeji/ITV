package org.itv.capability;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Ordered provider chains per capability (PRD §5.2).
 * Semantics: try providers in registration order; skip unavailable ones; OK wins;
 * UNSUPPORTED/ERROR fall through; if everything fails the result is UNSUPPORTED.
 * No exception ever escapes this class.
 */
public final class AdapterRegistry {
    private final EnumMap<Capability, List<Provider>> chains = new EnumMap<Capability, List<Provider>>(Capability.class);

    public AdapterRegistry register(Capability capability, Provider provider) {
        List<Provider> list = chains.get(capability);
        if (list == null) {
            list = new ArrayList<Provider>();
            chains.put(capability, list);
        }
        list.add(provider);
        return this;
    }

    public List<Provider> chain(Capability capability) {
        List<Provider> list = chains.get(capability);
        if (list == null) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(list);
    }

    /** First provider whose isAvailable() returns true, or NullProvider. */
    public Provider resolve(Capability capability, Probe probe, VendorHooks.Hook hook) {
        for (Provider p : chain(capability)) {
            try {
                if (p.isAvailable(probe, hook)) {
                    return p;
                }
            } catch (Throwable ignored) {
                // a broken provider must not break resolution
            }
        }
        return NullProvider.INSTANCE;
    }

    public boolean isSupported(Capability capability, Probe probe, VendorHooks.Hook hook) {
        return !(resolve(capability, probe, hook) instanceof NullProvider);
    }

    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        if (capability == null) {
            return Result.unsupported("registry", "capability is null");
        }
        VendorHooks.Hook h = hook == null ? VendorHooks.Hook.EMPTY : hook;
        StringBuilder errors = new StringBuilder();
        for (Provider p : chain(capability)) {
            String pid = safeId(p);
            try {
                if (!p.isAvailable(probe, h)) {
                    continue;
                }
            } catch (Throwable t) {
                errors.append(pid).append(":isAvailable:").append(t.getClass().getSimpleName()).append(';');
                continue;
            }
            try {
                Result r = p.invoke(capability, action, args, probe, h);
                if (r == null) {
                    errors.append(pid).append(":null-result;");
                    continue;
                }
                if (r.status == Result.Status.OK) {
                    return r.withProvider(pid);
                }
                if (r.status == Result.Status.ERROR) {
                    errors.append(pid).append(':').append(r.message).append(';');
                }
            } catch (Throwable t) {
                errors.append(pid).append(':').append(t.getClass().getSimpleName()).append(':')
                        .append(String.valueOf(t.getMessage())).append(';');
            }
        }
        return Result.unsupported("registry", "unsupported " + capability.key() + "/" + action
                + (errors.length() > 0 ? " (" + errors + ")" : ""));
    }

    private static String safeId(Provider p) {
        try {
            String id = p.id();
            return id == null ? p.getClass().getSimpleName() : id;
        } catch (Throwable t) {
            return p.getClass().getSimpleName();
        }
    }
}