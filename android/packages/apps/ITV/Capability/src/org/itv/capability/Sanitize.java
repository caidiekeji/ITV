package org.itv.capability;

import java.nio.charset.Charset;
import java.security.MessageDigest;

/** Privacy helpers shared by diagnostics: identifiers are hashed, never exported raw (FR-21). */
public final class Sanitize {
    private Sanitize() {
    }

    public static String hashPrefix(String value, int chars) {
        if (value == null || value.isEmpty()) {
            return "unknown";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(value.trim().getBytes(Charset.forName("UTF-8")));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.substring(0, Math.max(1, Math.min(chars, sb.length())));
        } catch (Exception e) {
            return "hashed";
        }
    }

    public static String hashId(String id) {
        return hashPrefix(id, 8);
    }

    /** Hide the middle of a MAC: AA:BB:CC:DD:EE:FF -> AA:BB:**:**:EE:FF */
    public static String maskMac(String mac) {
        if (mac == null) {
            return "unknown";
        }
        String[] p = mac.split(":");
        if (p.length != 6) {
            return hashId(mac);
        }
        return p[0] + ":" + p[1] + ":**:**:" + p[4] + ":" + p[5];
    }

    public static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (byte b : data) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    public static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }
}