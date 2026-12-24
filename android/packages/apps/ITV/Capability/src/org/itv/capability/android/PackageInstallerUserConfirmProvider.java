package org.itv.capability.android;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

/** Standard user-confirm install through PackageInstaller sessions (API 21+, no privileges). */
public final class PackageInstallerUserConfirmProvider implements Provider {
    @Override
    public String id() {
        return "PackageInstallerUserConfirm";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        return ItvRuntime.isReady();
    }

    @Override
    public Result invoke(Capability capability, String action, java.util.Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        if (!"install".equals(action)) {
            return Result.unsupported(id(), "unknown action " + action);
        }
        String path = args == null ? null : String.valueOf(args.get("path"));
        if (path == null || path.isEmpty()) {
            return Result.error(id(), "path arg missing");
        }
        return PackageInstallEngine.install(ItvRuntime.get().context(), path, id(), false);
    }
}
