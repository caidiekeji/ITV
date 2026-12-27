package org.itv.store;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;

/** Signature, digest and pinned HTTPS helpers. Uses only JCA + HttpsURLConnection (no libraries). */
final class StoreCrypto {
    private StoreCrypto() {
    }

    static PublicKey pemPublicKey(String pem) throws Exception {
        StringBuilder b = new StringBuilder();
        for (String line : pem.split("\\r?\\n")) {
            if (!line.startsWith("-----")) {
                b.append(line.trim());
            }
        }
        byte[] der = base64Decode(b.toString());
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    /**
     * Minimal Base64 decoder: android.util.Base64 and java.util.Base64 (API 26) would make this class
     * untestable on a host JVM and unavailable on API 21-25, so the store carries its own.
     */
    static byte[] base64Decode(String s) {
        String table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (table.indexOf(c) >= 0) {
                clean.append(c);
            }
        }
        int n = clean.length();
        int outLen = n / 4 * 3 + (n % 4 == 2 ? 1 : n % 4 == 3 ? 2 : 0);
        byte[] out = new byte[outLen];
        int oi = 0;
        for (int i = 0; i < n; i += 4) {
            int a = table.indexOf(clean.charAt(i));
            int b = i + 1 < n ? table.indexOf(clean.charAt(i + 1)) : 0;
            int c = i + 2 < n ? table.indexOf(clean.charAt(i + 2)) : 0;
            int d = i + 3 < n ? table.indexOf(clean.charAt(i + 3)) : 0;
            int triple = (a << 18) | (b << 12) | (c << 6) | d;
            if (oi < outLen) out[oi++] = (byte) ((triple >> 16) & 0xFF);
            if (oi < outLen) out[oi++] = (byte) ((triple >> 8) & 0xFF);
            if (oi < outLen) out[oi++] = (byte) (triple & 0xFF);
        }
        return out;
    }

    static boolean verifyRsaSha256(byte[] data, byte[] signature, String pem) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(pemPublicKey(pem));
            s.update(data);
            return s.verify(signature);
        } catch (Throwable t) {
            return false;
        }
    }

    static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte x : d) {
                sb.append(String.format("%02x", x & 0xff));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    static String sha256File(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte x : md.digest()) {
                sb.append(String.format("%02x", x & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IOException("sha256 failed: " + e.getMessage());
        } finally {
            in.close();
        }
    }

    /**
     * HTTPS-only download with host whitelist and optional public-key pin (SHA-256 of the leaf
     * certificate's SubjectPublicKeyInfo). Redirects to non-whitelisted hosts are rejected.
     */
    static File download(String urlStr, List<String> allowedHosts, String pinSha256, File target) throws IOException {
        return download(urlStr, allowedHosts, pinSha256, target, Long.MAX_VALUE);
    }

    static File download(String urlStr, List<String> allowedHosts, String pinSha256, File target, long maxBytes)
            throws IOException {
        String current = urlStr;
        for (int hop = 0; ; hop++) {
            URL url = new URL(current);
            if (!"https".equalsIgnoreCase(url.getProtocol())) {
                throw new IOException("明文 HTTP 被拒绝：仅允许 HTTPS");
            }
            if (!hostAllowed(url.getHost(), allowedHosts)) {
                throw new IOException("域名不在白名单：" + url.getHost());
            }
            HttpsURLConnection conn = (HttpsURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "ITVStore/5.0");
            try {
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    if (hop >= StorePolicy.MAX_REDIRECTS) {
                        throw new IOException("重定向次数超过上限 (" + StorePolicy.MAX_REDIRECTS + ")");
                    }
                    String next = StorePolicy.safeRedirectTarget(current, conn.getHeaderField("Location"), allowedHosts);
                    if (next == null) {
                        throw new IOException("重定向目标不在白名单或为明文 HTTP");
                    }
                    current = next;
                    continue;
                }
                if (code != 200) {
                    throw new IOException("HTTP " + code);
                }
                long contentLen = conn.getContentLength();
                if (contentLen > 0 && contentLen > maxBytes) {
                    throw new IOException("下载文件超过大小上限");
                }
                // Pin check runs per hop: a redirect that leaves the pinned host must fail before any bytes are read.
                if (!pinMatches(conn, pinSha256)) {
                    throw new IOException("证书固定校验失败");
                }
                File parent = target.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                InputStream in = conn.getInputStream();
                try {
                    FileOutputStream out = new FileOutputStream(target);
                    try {
                        byte[] buf = new byte[65536];
                        int n;
                        long total = 0;
                        while ((n = in.read(buf)) > 0) {
                            total += n;
                            if (total > maxBytes) {
                                throw new IOException("下载文件超过大小上限，已中止");
                            }
                            out.write(buf, 0, n);
                        }
                        out.flush();
                    } finally {
                        out.close();
                    }
                    return target;
                } catch (IOException e) {
                    target.delete();
                    throw e;
                } finally {
                    in.close();
                }
            } finally {
                conn.disconnect();
            }
        }
    }

    static boolean hostAllowed(String host, List<String> allowed) {
        return StorePolicy.hostAllowed(host, allowed);
    }

    /**
     * Pin matches when the leaf SubjectPublicKeyInfo SHA-256 equals one of the comma-separated
     * pins (primary plus an offline backup key, per Android network-security-config guidance).
     * Empty pin list means the signed catalog did not enable pinning; host whitelist still applies.
     */
    static boolean pinMatches(HttpsURLConnection conn, String pinSha256) throws IOException {
        String[] pins = pinSha256 == null ? new String[0] : pinSha256.split(",");
        boolean any = false;
        for (String p : pins) {
            if (p.trim().length() > 0) {
                any = true;
                break;
            }
        }
        if (!any) {
            return true;
        }
        java.security.cert.Certificate[] chain = conn.getServerCertificates();
        if (chain == null || chain.length == 0) {
            return false;
        }
        String leaf = sha256Hex(chain[0].getPublicKey().getEncoded());
        for (String p : pins) {
            String want = p.trim();
            if (want.length() > 0 && want.equalsIgnoreCase(leaf)) {
                return true;
            }
        }
        return false;
    }
}