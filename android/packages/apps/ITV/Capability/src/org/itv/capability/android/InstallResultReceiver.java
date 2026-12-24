package org.itv.capability.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

/**
 * Receives PackageInstaller session outcomes. Foreground user-confirm sessions are handled by
 * PackageInstallEngine.onResult (which immediately fires STATUS_PENDING_USER_ACTION's EXTRA_INTENT).
 * When the process had no live waiter (e.g. killed in background), still surfaces a clear toast.
 */
public class InstallResultReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        int sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        @SuppressWarnings("deprecation")
        Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
        boolean handled = PackageInstallEngine.onResult(context, sessionId, status, message, confirm);
        if (!handled && status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirm != null) {
            try {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(confirm);
                return;
            } catch (Throwable ignored) {
                // fall through to toast below
            }
        }
        if (!handled) {
            String text = status == PackageInstaller.STATUS_SUCCESS ? "应用安装完成"
                    : (message != null && message.length() > 0 ? "安装未完成：" + message : "安装未完成");
            try {
                Toast.makeText(context.getApplicationContext(), text, Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
                // background toast blocked on newer ROMs; harmless
            }
        }
    }
}
