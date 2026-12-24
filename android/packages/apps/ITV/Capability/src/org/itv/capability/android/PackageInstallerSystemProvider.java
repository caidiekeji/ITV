package org.itv.capability.android;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

/**
 * Silent install using public PackageInstaller sessions (API 21+). Requires both system app
 * flag and the granted privileged INSTALL_PACKAGES permission; otherwise AdapterRegistry falls
 * through to PackageInstallerUserConfirmProvider which uses the standard system confirm UI.
 */
public final class PackageInstallerSystemProvider implements Provider {
    @Override
    public String id() {
        return "PackageInstallerSystem";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        try {
            Context ctx = ItvRuntime.get().context();
            ApplicationInfo ai = ctx.getApplicationInfo();
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                return false;
            }
            return ctx.getPackageManager().checkPermission("android.permission.INSTALL_PACKAGES",
                    ctx.getPackageName()) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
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
        return PackageInstallEngine.install(ItvRuntime.get().context(), path, id(), true);
    }
}
