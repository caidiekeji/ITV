package org.itv.capability.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** Receives the PackageInstaller session result broadcast and records it for the UI. */
public final class InstallResultReceiver extends BroadcastReceiver {
    public static final String KEY_LAST_STATUS = "itv_last_install_status";
    public static final String KEY_LAST_MESSAGE = "itv_last_install_message";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        final int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        final String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        context.getSharedPreferences(ItvRuntime.PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_LAST_STATUS, status)
                .putString(KEY_LAST_MESSAGE, message == null ? "" : message)
                .apply();
        final String text = status == PackageInstaller.STATUS_SUCCESS
                ? "安装成功" : (status == PackageInstaller.STATUS_PENDING_USER_ACTION ? "等待用户确认" : "安装失败(" + status + ")");
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(context.getApplicationContext(), text, Toast.LENGTH_SHORT).show();
            }
        });
    }
}