package org.itv.capability.android;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * Silent install for source builds where ITV owns the platform signature / system partition.
 * Uses the hidden PackageManager.installPackage; when the platform refuses (regular app on a
 * retail ROM) the result is ERROR and the registry falls through to the user-confirm provider.
 */
public final class PackageInstallerSystemProvider implements Provider {
    @Override
    public String id() {
        return "PackageInstallerSystem";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        if (Build.VERSION.SDK_INT < 21) {
            return false;
        }
        try {
            Context ctx = ItvRuntime.get().context();
            ApplicationInfo ai = ctx.getApplicationInfo();
            return (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public Result invoke(Capability capability, String action, Map<String, Object> args,
                         Probe probe, VendorHooks.Hook hook) {
        if (!"install".equals(action)) {
            return Result.unsupported(id(), "unknown action " + action);
        }
        String path = args == null ? null : String.valueOf(args.get("path"));
        if (path == null || path.isEmpty()) {
            return Result.error(id(), "path arg missing");
        }
        try {
            Context ctx = ItvRuntime.get().context();
            PackageManager pm = ctx.getPackageManager();
            Method m = PackageManager.class.getMethod("installPackage",
                    String.class, Class.forName("android.content.pm.IPackageInstallObserver"), int.class, String.class);
            m.invoke(pm, path, null, Integer.valueOf(0x00000002 /* INSTALL_REPLACE_EXISTING */), null);
            return Result.ok(id(), "installPackage invoked", null);
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            return Result.error(id(), cause.getClass().getSimpleName() + ": " + cause.getMessage());
        }
    }
}