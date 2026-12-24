package org.itv.maintainer;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import org.itv.capability.android.ItvRuntime;

/**
 * Resident watchdog (FR-10): START_STICKY, heartbeat every 30s, boot-failure accounting.
 * 3 consecutive boot failures within the success window -> rollback attempt to recovery.
 * If the platform refuses the reboot (regular app / no REBOOT permission) the attempt is
 * recorded and surfaced in the UI instead of pretending it happened.
 */
public final class MaintainerService extends Service {
    private static final String TAG = "ItvMaintainer";
    public static final String KEY_HEARTBEAT = "itv_heartbeat";
    public static final String KEY_BOOT_ATTEMPTS = "itv_boot_attempts";
    public static final String KEY_LAST_HEAL = "itv_last_heal";
    public static final String ACTION_BOOT = "org.itv.maintainer.BOOT";
    private static final long HEARTBEAT_MS = 30000L;
    private static final long BOOT_SUCCESS_MS = 60000L;
    private static final int MAX_BOOT_FAILURES = 3;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable heartbeat = new Runnable() {
        @Override
        public void run() {
            ItvRuntime.get().prefs().edit()
                    .putLong(KEY_HEARTBEAT, System.currentTimeMillis())
                    .putLong("itv_heartbeat_count", ItvRuntime.get().prefs().getLong("itv_heartbeat_count", 0) + 1)
                    .apply();
            handler.postDelayed(this, HEARTBEAT_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        ItvRuntime.init(this);
        handler.post(heartbeat);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ItvRuntime.init(this);
        boolean fromBoot = intent != null && ACTION_BOOT.equals(intent.getAction());
        if (fromBoot) {
            int attempts = ItvRuntime.get().prefs().getInt(KEY_BOOT_ATTEMPTS, 0) + 1;
            ItvRuntime.get().prefs().edit().putInt(KEY_BOOT_ATTEMPTS, attempts).apply();
            if (attempts >= MAX_BOOT_FAILURES) {
                selfHeal(attempts);
            }
            // Boot counts as successful once the system stays alive for 60 seconds.
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    ItvRuntime.get().prefs().edit().putInt(KEY_BOOT_ATTEMPTS, 0).apply();
                }
            }, BOOT_SUCCESS_MS);
        }
        return START_STICKY;
    }

    private void selfHeal(int attempts) {
        Log.w(TAG, "boot failure threshold reached: " + attempts);
        StringBuilder log = new StringBuilder();
        log.append("self-heal at ").append(System.currentTimeMillis())
                .append(" attempts=").append(attempts)
                .append(" tier=T").append(ItvRuntime.get().probe().tier()).append("\n");
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            pm.reboot("recovery");
            log.append("reboot(recovery) issued\n");
        } catch (Throwable t) {
            log.append("reboot(recovery) refused: ").append(t.getClass().getSimpleName()).append(": ")
                    .append(t.getMessage()).append("\n");
        }
        ItvRuntime.get().prefs().edit()
                .putString(KEY_LAST_HEAL, log.toString())
                .putLong("itv_last_heal_at", System.currentTimeMillis())
                .apply();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}