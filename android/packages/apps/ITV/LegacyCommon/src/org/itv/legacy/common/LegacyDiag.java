package org.itv.legacy.common;

import android.content.Context;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Diagnostics for API 14+ devices: build facts + own logcat + hashed identifiers, zipped. */
public final class LegacyDiag {
    private LegacyDiag() {
    }

    public static String hash8(String value) {
        if (value == null || value.length() == 0) {
            return "unknown";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(value.trim().getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.substring(0, 8);
        } catch (Throwable t) {
            return "hashed";
        }
    }

    public static String probeJson(Context ctx) {
        String ram = "0";
        try {
            BufferedReader0 br = new BufferedReader0("/proc/meminfo");
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("MemTotal:")) {
                    String[] parts = line.trim().split("\\s+");
                    ram = String.valueOf(Long.parseLong(parts[1]) / 1024L);
                    break;
                }
            }
            br.close();
        } catch (Throwable ignored) {
            // keep 0
        }
        String abi = Build.CPU_ABI == null ? "unknown" : Build.CPU_ABI;
        return "{\"soc\":{\"vendor\":\"Unknown\",\"model\":\"" + esc(Build.MODEL) + "\",\"board\":\""
                + esc(Build.BOARD) + "\",\"hardware\":\"" + esc(Build.HARDWARE) + "\",\"kernel\":\""
                + esc(System.getProperty("os.version", "unknown")) + "\"},"
                + "\"android\":\"" + esc(Build.VERSION.RELEASE) + "\",\"api\":" + Build.VERSION.SDK_INT
                + ",\"ram_mb\":" + ram + ",\"abi\":\"" + esc(abi) + "\","
                + "\"legacy\":true,\"probe_source\":\"legacy-kit\"}";
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public static String deviceInfo(Context ctx) {
        String androidId;
        try {
            androidId = hash8(android.provider.Settings.Secure.getString(ctx.getContentResolver(),
                    android.provider.Settings.Secure.ANDROID_ID));
        } catch (Throwable t) {
            androidId = "hashed";
        }
        return "api=" + Build.VERSION.SDK_INT + "\nrelease=" + Build.VERSION.RELEASE + "\nmodel=" + Build.MODEL
                + "\nboard=" + Build.BOARD + "\nfingerprint=" + Build.FINGERPRINT + "\nandroid_id_hash8=" + androidId + "\n";
    }

    public static String ownLogs() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-t", "400"});
            InputStream in = p.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0 && total < 150000) {
                bos.write(buf, 0, Math.min(n, 150000 - total));
                total += n;
            }
            in.close();
            p.waitFor();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return "(logcat unavailable)";
        }
    }

    public static File exportZip(Context ctx) throws Exception {
        File dir = new File(ctx.getFilesDir(), "diag");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File out = new File(dir, "itv_diag_legacy_" + ts + ".zip");
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out));
        try {
            put(zos, "itv_probe.json", probeJson(ctx).getBytes("UTF-8"));
            put(zos, "logs.txt", ownLogs().getBytes("UTF-8"));
            put(zos, "info.txt", deviceInfo(ctx).getBytes("UTF-8"));
            put(zos, "README.txt", ("ITV Legacy Kit diagnostics. Restricted features require flashing: "
                    + "TvView source switching needs Android 5.0+ (API 21+).\n").getBytes("UTF-8"));
        } finally {
            zos.close();
        }
        return out;
    }

    private static void put(ZipOutputStream zos, String name, byte[] data) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(data);
        zos.closeEntry();
    }

    private static final class BufferedReader0 {
        private final InputStream in;
        private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

        BufferedReader0(String path) throws Exception {
            in = new FileInputStream(path);
        }

        String readLine() throws Exception {
            int b;
            boolean any = false;
            while ((b = in.read()) != -1) {
                any = true;
                if (b == '\n') {
                    String s = new String(buf.toByteArray(), "UTF-8");
                    buf.reset();
                    return s;
                }
                buf.write(b);
            }
            if (any) {
                String s = new String(buf.toByteArray(), "UTF-8");
                buf.reset();
                return s;
            }
            return null;
        }

        void close() throws Exception {
            in.close();
        }
    }
}