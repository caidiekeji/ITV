package org.itv.maintainer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the watchdog after boot and feeds the boot attempt accounting (FR-10). */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        try {
            Intent svc = new Intent(context, MaintainerService.class);
            svc.setAction(MaintainerService.ACTION_BOOT);
            context.startService(svc);
        } catch (Throwable ignored) {
            // background start restrictions: next app launch will start it
        }
    }
}