package org.itv.capability.android;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.itv.capability.Capability;
import org.itv.capability.Probe;
import org.itv.capability.Provider;
import org.itv.capability.Result;
import org.itv.capability.VendorHooks;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/** Standard user-confirm install through PackageInstaller sessions (API 21+, no privileges). */
public final class PackageInstallerUserConfirmProvider implements Provider {
    public static final String ACTION_RESULT = "org.itv.capability.INSTALL_RESULT";

    @Override
    public String id() {
        return "PackageInstallerUserConfirm";
    }

    @Override
    public boolean isAvailable(Probe probe, VendorHooks.Hook hook) {
        return Build.VERSION.SDK_INT >= 21;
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
        File apk = new File(path);
        if (!apk.isFile()) {
            return Result.error(id(), "apk not found: " + path);
        }
        InputStream in = null;
        OutputStream out = null;
        PackageInstaller.Session session = null;
        try {
            Context ctx = ItvRuntime.get().context();
            PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setSize(apk.length());
            int sessionId = installer.createSession(params);
            session = installer.openSession(sessionId);
            in = new FileInputStream(apk);
            out = session.openWrite("base.apk", 0, apk.length());
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            session.fsync(out);
            out.close();
            out = null;
            in.close();
            in = null;
            Intent intent = new Intent(ACTION_RESULT);
            intent.setPackage(ctx.getPackageName());
            PendingIntent pending = PendingIntent.getBroadcast(ctx, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT);
            session.commit(pending.getIntentSender());
            session = null;
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("sessionId", Long.valueOf(sessionId));
            data.put("path", path);
            return Result.ok(id(), data);
        } catch (Throwable t) {
            return Result.error(id(), t.getClass().getSimpleName() + ": " + t.getMessage());
        } finally {
            Sys.close(out);
            Sys.close(in);
            if (session != null) {
                try {
                    session.abandon();
                } catch (Throwable ignored) {
                    // session already closed
                }
            }
        }
    }
}