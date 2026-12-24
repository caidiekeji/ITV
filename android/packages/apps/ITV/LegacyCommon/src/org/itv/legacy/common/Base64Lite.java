package org.itv.legacy.common;

/** Tiny Base64 decoder so Legacy Kit verification does not rely on android.util.Base64 quirks. */
public final class Base64Lite {
    private Base64Lite() {
    }

    public static byte[] decode(String s) {
        String table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (table.indexOf(c) >= 0) {
                clean.append(c);
            }
        }
        int n = clean.length();
        int outLen = n / 4 * 3;
        int rem = n % 4;
        if (rem == 2) {
            outLen += 1;
        } else if (rem == 3) {
            outLen += 2;
        }
        byte[] out = new byte[outLen];
        int oi = 0;
        for (int i = 0; i < n; i += 4) {
            int a = table.indexOf(clean.charAt(i));
            int b = i + 1 < n ? table.indexOf(clean.charAt(i + 1)) : 0;
            int c = i + 2 < n ? table.indexOf(clean.charAt(i + 2)) : 0;
            int d = i + 3 < n ? table.indexOf(clean.charAt(i + 3)) : 0;
            int triple = (a << 18) | (b << 12) | (c << 6) | d;
            if (oi < outLen) {
                out[oi++] = (byte) ((triple >> 16) & 0xFF);
            }
            if (oi < outLen) {
                out[oi++] = (byte) ((triple >> 8) & 0xFF);
            }
            if (oi < outLen) {
                out[oi++] = (byte) (triple & 0xFF);
            }
        }
        return out;
    }
}