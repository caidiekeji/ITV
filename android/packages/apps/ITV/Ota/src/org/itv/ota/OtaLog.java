package org.itv.ota;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Append-only OTA log for error-code export (FR-11). */
final class OtaLog {
    private OtaLog() {
    }

    static File file(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "ota");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return new File(dir, "ota_log.txt");
    }

    static void append(Context ctx, String line) {
        try {
            File f = file(ctx);
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            FileOutputStream out = new FileOutputStream(f, true);
            try {
                out.write((ts + " " + line + "\n").getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
            // logging must never crash the flow
        }
    }
}