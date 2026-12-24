package org.itv.capability.android;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import org.itv.capability.Result;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Single PackageInstaller Session implementation shared by silent and user-confirm providers.
 * Commit is asynchronous: we wait on the real STATUS_SUCCESS broadcast instead of reporting
 * "invoked" as success. STATUS_PENDING_USER_ACTION immediately brings up the system confirm UI.
 */
public final class PackageInstallEngine {
    private static final Map<Integer, ResultHolder> ACTIVE = new HashMap<Integer, ResultHolder>();

    private static final class ResultHolder {
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        volatile int status = PackageInstaller.STATUS_FAILURE;
        volatile String message = "安装超时或被系统取消";
        volatile boolean pendingUserAction;
    }

    private PackageInstallEngine() {
    }

    /** Called on a worker thread only (never UI thread). */
    public static Result install(Context ctx, String path, String providerId, boolean silent) {
        File apk = new File(path);
        if (!apk.isFile()) {
            return Result.error(providerId, "APK 文件不存在：" + path);
        }
        PackageInstaller.Session session = null;
        int sessionId = -1;
        ResultHolder holder = new ResultHolder();
        try {
            PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setSize(apk.length());
            sessionId = installer.createSession(params);
            synchronized (ACTIVE) {
                ACTIVE.put(Integer.valueOf(sessionId), holder);
            }
            session = installer.openSession(sessionId);
            InputStream in = new FileInputStream(apk);
            OutputStream out = session.openWrite("base.apk", 0, apk.length());
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                session.fsync(out);
            } finally {
                try { out.close(); } catch (Exception ignored) { }
                try { in.close(); } catch (Exception ignored) { }
            }

            Intent intent = new Intent(ctx, InstallResultReceiver.class);
            PendingIntent pending = PendingIntent.getBroadcast(ctx, sessionId, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT);
            session.commit(pending.getIntentSender());
            session.close();
            session = null;

            boolean finished = holder.latch.await(silent ? 30 : 120, java.util.concurrent.TimeUnit.SECONDS);
            synchronized (ACTIVE) {
                ACTIVE.remove(Integer.valueOf(sessionId));
            }
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("sessionId", Long.valueOf(sessionId));
            data.put("path", path);
            data.put("status", Integer.valueOf(holder.status));
            if (finished && holder.status == PackageInstaller.STATUS_SUCCESS) {
                data.put("installed", Boolean.TRUE);
                return Result.ok(providerId, data);
            }
            if (holder.pendingUserAction && silent) {
                // User still sees the confirmation dialog on TV; be honest that install is NOT done yet.
                data.put("installed", Boolean.FALSE);
                data.put("pendingUserAction", Boolean.TRUE);
                return Result.ok(providerId, data);
            }
            String msg = finished ? holder.message
                    : (holder.pendingUserAction ? "等待用户在系统弹窗中确认超时（未完成安装）" : "安装超时未完成");
            data.put("installed", Boolean.FALSE);
            return Result.error(providerId, msg + " (status=" + holder.status + ")");
        } catch (Throwable t) {
            if (sessionId >= 0) {
                synchronized (ACTIVE) {
                    ACTIVE.remove(Integer.valueOf(sessionId));
                }
            }
            if (session != null) {
                try { session.abandon(); } catch (Throwable ignored) { }
            }
            return Result.error(providerId, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** Returns true if a live waiter consumed the result and no broadcast-driven UI prompt is needed. */
    public static boolean onResult(Context ctx, int sessionId, int status, String message, Intent confirmIntent) {
        ResultHolder holder;
        synchronized (ACTIVE) {
            holder = ACTIVE.get(Integer.valueOf(sessionId));
        }
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            if (confirmIntent != null) {
                try {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(confirmIntent);
                } catch (Throwable t) {
                    if (holder != null) {
                        holder.message = "无法打开系统安装确认弹窗：" + t.getMessage();
                        holder.latch.countDown();
                    }
                    return false;
                }
                if (holder != null) {
                    holder.pendingUserAction = true;
                    holder.status = status;
                    holder.message = "等待用户在系统弹窗中确认";
                    holder.latch.countDown();
                }
                return true;
            }
            if (holder != null) {
                holder.message = "系统要求用户确认但未提供确认界面";
                holder.latch.countDown();
            }
            return false;
        }
        if (holder != null) {
            holder.status = status;
            holder.message = message == null ? "" : message;
            holder.latch.countDown();
            return true;
        }
        return false;
    }
}
