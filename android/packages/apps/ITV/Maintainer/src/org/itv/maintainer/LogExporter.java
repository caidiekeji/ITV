package org.itv.maintainer;

import android.content.Context;

import org.itv.capability.Sanitize;
import org.itv.capability.android.ItvRuntime;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Exports diagnostics (probe + own logcat) to a zip; target <=3s (FR-10/FR-21). */
final class LogExporter {
    static final class ExportResult {
        final File file;
        final long durationMs;
        final String error;

        ExportResult(File file, long durationMs, String error) {
            this.file = file;
            this.durationMs = durationMs;
            this.error = error;
        }
    }

    private LogExporter() {
    }

    static ExportResult export(Context ctx) {
        long start = System.nanoTime();
        try {
            File ext = ctx.getExternalFilesDir("maintainer");
            File dir = ext != null ? ext : new File(ctx.getFilesDir(), "maintainer");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
            File out = new File(dir, "itv_diag_" + fmt.format(new Date()) + ".zip");
            ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out));
            try {
                writeEntry(zos, "itv_probe.json", ItvRuntime.get().probe().toJson().getBytes("UTF-8"));
                writeEntry(zos, "logs.txt", collectOwnLogs().getBytes("UTF-8"));
                StringBuilder info = new StringBuilder();
                info.append("android_id_hashed=").append(Sanitize.hashId(android.provider.Settings.Secure.getString(
                        ctx.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID))).append('\n');
                info.append("kernel=").append(System.getProperty("os.version", "unknown")).append('\n');
                info.append("uptime_ms=").append(android.os.SystemClock.elapsedRealtime()).append('\n');
                writeEntry(zos, "info.txt", info.toString().getBytes("UTF-8"));
            } finally {
                zos.close();
            }
            long ms = (System.nanoTime() - start) / 1000000L;
            return new ExportResult(out, ms, null);
        } catch (Throwable t) {
            long ms = (System.nanoTime() - start) / 1000000L;
            return new ExportResult(null, ms, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void writeEntry(ZipOutputStream zos, String name, byte[] data) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
        zos.closeEntry();
    }

    /** logcat -d returns only this app's own records for non-system apps on modern Android. */
    static String collectOwnLogs() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-t", "500"});
            InputStream in = p.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0 && total < 200000) {
                bos.write(buf, 0, Math.min(n, 200000 - total));
                total += n;
            }
            in.close();
            p.waitFor();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return "(logcat unavailable: " + t.getClass().getSimpleName() + ")";
        }
    }

    static byte[] readFile(File f) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        FileInputStream in = new FileInputStream(f);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        in.close();
        return bos.toByteArray();
    }
}