package org.itv.diag;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;

import org.itv.capability.Sanitize;
import org.itv.capability.android.CapabilityProbe;
import org.itv.capability.android.ItvRuntime;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.NetworkInterface;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Diagnostics exporter (FR-21): probe + own logs + perf sample in one zip, target <=3s.
 * Raw device identifiers never leave the device: Android ID / MAC / serial are SHA-256 hashed
 * to their first 8 hex characters.
 */
final class DiagExporter {
    static final class Result {
        final File file;
        final long durationMs;
        final String error;

        Result(File file, long durationMs, String error) {
            this.file = file;
            this.durationMs = durationMs;
            this.error = error;
        }
    }

    private DiagExporter() {
    }

    static Result export(Context ctx, long frameP50, long frameP95, int frames) {
        long start = System.nanoTime();
        try {
            File extDir = ctx.getExternalFilesDir("diag");
            File dir = extDir != null ? extDir : new File(ctx.getFilesDir(), "diag");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File out = new File(dir, "itv_diag_" + ts + ".zip");
            ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out));
            try {
                put(zos, "itv_probe.json", ItvRuntime.get().probe().toJson().getBytes("UTF-8"));
                put(zos, "logs.txt", ownLogs().getBytes("UTF-8"));
                String perf = "{\"frames\":" + frames + ",\"frame_p50_ms\":" + frameP50
                        + ",\"frame_p95_ms\":" + frameP95 + "}";
                put(zos, "perf.json", perf.getBytes("UTF-8"));
                put(zos, "info.txt", deviceInfo(ctx).getBytes("UTF-8"));
                put(zos, "README.txt",
                        ("ITV Diag bundle\nContains: itv_probe.json (capabilities), logs.txt (this app only), "
                                + "perf.json (frame timing sample), info.txt (hashed identifiers).\n"
                                + "Attach itv_probe.json to issues per docs/community.md.\n").getBytes("UTF-8"));
            } finally {
                zos.close();
            }
            long ms = (System.nanoTime() - start) / 1000000L;
            return new Result(out, ms, null);
        } catch (Throwable t) {
            long ms = (System.nanoTime() - start) / 1000000L;
            return new Result(null, ms, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void put(ZipOutputStream zos, String name, byte[] data) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
        zos.closeEntry();
    }

    private static String ownLogs() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-t", "800"});
            InputStream in = p.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0 && total < 300000) {
                bos.write(buf, 0, Math.min(n, 300000 - total));
                total += n;
            }
            in.close();
            p.waitFor();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return "(logcat unavailable: " + t.getClass().getSimpleName() + ")";
        }
    }

    private static String deviceInfo(Context ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("tier=T").append(ItvRuntime.get().probe().tier()).append('\n');
        sb.append("android=").append(Build.VERSION.RELEASE).append(" api=").append(Build.VERSION.SDK_INT).append('\n');
        sb.append("build_type=").append(Build.TYPE).append('\n');
        sb.append("kernel=").append(System.getProperty("os.version", "unknown")).append('\n');
        sb.append("android_id_hash8=").append(Sanitize.hashId(Settings.Secure.getString(
                ctx.getContentResolver(), Settings.Secure.ANDROID_ID))).append('\n');
        sb.append("mac_hash8=").append(Sanitize.hashId(primaryMac())).append('\n');
        sb.append("serial_hash8=").append(Sanitize.hashId(serial())).append('\n');
        sb.append("probe_source=").append(CapabilityProbe.externalHooksFile() == null ? "live" : "mixed").append('\n');
        return sb.toString();
    }

    private static String primaryMac() {
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            while (nis != null && nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                byte[] mac = ni.getHardwareAddress();
                if (mac != null && mac.length == 6 && !ni.isLoopback()) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < mac.length; i++) {
                        if (i > 0) {
                            sb.append(':');
                        }
                        sb.append(String.format("%02X", mac[i] & 0xff));
                    }
                    return sb.toString();
                }
            }
        } catch (Throwable ignored) {
            // no permission / no interface
        }
        return "";
    }

    @SuppressWarnings("deprecation")
    private static String serial() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                return String.valueOf(Build.getSerial());
            }
            return String.valueOf(Build.SERIAL);
        } catch (Throwable t) {
            return "";
        }
    }
}