package org.itv.capability.android;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/** Small reflection/file helpers shared by providers. Everything swallows failures by contract. */
final class Sys {
    private Sys() {
    }

    static String prop(String key, String def) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Method m = c.getMethod("get", String.class, String.class);
            Object v = m.invoke(null, key, def);
            return v == null ? def : String.valueOf(v);
        } catch (Throwable t) {
            return def;
        }
    }

    static String readFile(String path, String def) {
        if (path == null || path.isEmpty()) {
            return def;
        }
        FileInputStream in = null;
        try {
            in = new FileInputStream(path);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), "UTF-8").trim();
        } catch (Throwable t) {
            return def;
        } finally {
            close(in);
        }
    }

    static boolean writeFile(String path, String data) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(path);
            out.write(data.getBytes("UTF-8"));
            out.flush();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            close(out);
        }
    }

    static boolean exists(String path) {
        try {
            return path != null && !path.isEmpty() && new File(path).exists();
        } catch (Throwable t) {
            return false;
        }
    }

    static void close(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Throwable ignored) {
                // best effort
            }
        }
    }
}