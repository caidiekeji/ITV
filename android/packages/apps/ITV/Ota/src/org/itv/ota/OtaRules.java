package org.itv.ota;

import org.itv.capability.Json;

import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java OTA package verification rules (no Android imports) so the exact logic that runs on
 * device can be verified on a host JVM against packages produced by tools/itv/ota/itv_ota_pack.py.
 *
 * Order required by PRD FR-11: SHA-256 -> signature -> rollback_index -> patch date.
 * verifyManifest covers signature -> rollback_index -> patch date; the caller must run
 * verifyPayloadHashes first (payload files are streamed on device, so hashes are computed there).
 */
public final class OtaRules {
    public static final String E_PARSE = "E_PARSE";
    public static final String E_IO = "E_IO";
    public static final String E_SHA256 = "E_SHA256";
    public static final String E_SIGNATURE = "E_SIGNATURE";
    public static final String E_ROLLBACK = "E_ROLLBACK_INDEX_TOO_LOW";
    public static final String E_PATCH_DATE = "E_PATCH_DATE_TOO_OLD";

    private OtaRules() {
    }

    public static final class PayloadFile {
        public final String file;
        public final String sha256;
        public final long size;

        PayloadFile(String file, String sha256, long size) {
            this.file = file;
            this.sha256 = sha256;
            this.size = size;
        }
    }

    public static final class Manifest {
        public String kind = "app";
        public String versionName = "";
        public int versionCode = 0;
        public int rollbackIndex = 0;
        public String patchDate = "";
        public String notes = "";
        public final List<PayloadFile> payload = new ArrayList<PayloadFile>();
    }

    public static final class VerifyOutcome {
        public final String code;
        public final String message;
        public final Manifest manifest;

        VerifyOutcome(String code, String message, Manifest manifest) {
            this.code = code;
            this.message = message;
            this.manifest = manifest;
        }

        public boolean ok() {
            return code == null;
        }
    }

    public static Manifest parseManifest(byte[] manifestBytes) {
        Map<String, Object> root = Json.parseObject(new String(manifestBytes, java.nio.charset.Charset.forName("UTF-8")));
        Manifest m = new Manifest();
        m.kind = Json.str(root, "kind", "app");
        m.versionName = Json.str(root, "version_name", "");
        m.versionCode = Json.integer(root, "version_code", 0);
        m.rollbackIndex = Json.integer(root, "rollback_index", -1);
        m.patchDate = Json.str(root, "patch_date", "");
        m.notes = Json.str(root, "notes", "");
        Object raw = root.get("payload");
        if (raw instanceof List) {
            for (Object o : (List<?>) raw) {
                Map<String, Object> pm = Json.asMap(o);
                if (pm != null) {
                    m.payload.add(new PayloadFile(Json.str(pm, "file", ""), Json.str(pm, "sha256", ""),
                            Json.integer(pm, "size", 0)));
                }
            }
        }
        return m;
    }

    /** Compare computed SHA-256 of each payload file with the manifest entries. */
    public static String verifyPayloadHashes(Manifest m, Map<String, String> actualHashes) {
        if (m.payload.isEmpty()) {
            return E_PARSE + ": payload empty";
        }
        for (PayloadFile p : m.payload) {
            String actual = actualHashes.get(p.file);
            if (actual == null || !isHex64(p.sha256) || !actual.equalsIgnoreCase(p.sha256)) {
                return E_SHA256 + ": " + p.file;
            }
        }
        return null;
    }

    /** Payload filename must be a flat file name of the expected kind (no directories, no zip-slip). */
    public static boolean isSafePayloadName(String name, String kind) {
        if (name == null || name.isEmpty() || name.contains("/") || name.contains("\\")
                || name.startsWith(".")) {
            return false;
        }
        if ("app".equals(kind)) {
            return name.toLowerCase(java.util.Locale.ROOT).endsWith(".apk");
        }
        if ("system".equals(kind)) {
            return name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip");
        }
        return false;
    }

    /**
     * Exact-set integrity rule: the archive payload/ entries must equal the signed manifest's
     * declared payload files (no undeclared extra APK injected into the zip, none missing, no
     * duplicates, byte sizes equal). Must run BEFORE any staged file is installed or handed to Recovery.
     */
    public static String verifyPayloadSet(Manifest m, Map<String, String> actualHashes,
                                          Map<String, Long> actualSizes, java.util.Set<String> archiveNames) {
        if (!"app".equals(m.kind) && !"system".equals(m.kind)) {
            return E_PARSE + ": invalid kind " + m.kind;
        }
        if (m.payload.isEmpty()) {
            return E_PARSE + ": payload empty";
        }
        java.util.Set<String> declared = new java.util.HashSet<String>();
        for (PayloadFile p : m.payload) {
            if (!isSafePayloadName(p.file, m.kind)) {
                return E_PARSE + ": unsafe or wrong-type payload name " + p.file;
            }
            if (!declared.add(p.file)) {
                return E_PARSE + ": duplicate manifest payload " + p.file;
            }
            if (p.size <= 0) {
                return E_PARSE + ": invalid payload size " + p.file;
            }
        }
        if (!archiveNames.equals(declared)) {
            return E_PARSE + ": zip payload files do not match signed manifest";
        }
        for (PayloadFile p : m.payload) {
            Long sz = actualSizes.get(p.file);
            if (sz == null || sz.longValue() != p.size) {
                return E_SHA256 + ": size mismatch " + p.file;
            }
        }
        return verifyPayloadHashes(m, actualHashes);
    }

    public static boolean isHex64(String s) {
        if (s == null || s.length() != 64) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            if (Character.digit(s.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /** Steps 2-4 of the verification order. Returns outcome with code==null on success. */
    public static VerifyOutcome verifyManifest(byte[] manifestBytes, byte[] signature, String publicPem,
                                               int currentRollbackIndex, String currentPatchDate) {
        Manifest m;
        try {
            m = parseManifest(manifestBytes);
        } catch (Throwable t) {
            return new VerifyOutcome(E_PARSE, "manifest unreadable: " + t.getMessage(), null);
        }
        if (!verifyRsaSha256(manifestBytes, signature, publicPem)) {
            return new VerifyOutcome(E_SIGNATURE, "manifest signature invalid", m);
        }
        if (m.rollbackIndex < 0) {
            return new VerifyOutcome(E_PARSE, "rollback_index missing", m);
        }
        if (m.rollbackIndex < currentRollbackIndex) {
            return new VerifyOutcome(E_ROLLBACK, "rollback_index " + m.rollbackIndex
                    + " < current " + currentRollbackIndex, m);
        }
        if (m.patchDate == null || m.patchDate.isEmpty()) {
            return new VerifyOutcome(E_PARSE, "patch_date missing", m);
        }
        if (currentPatchDate != null && !currentPatchDate.isEmpty() && m.patchDate.compareTo(currentPatchDate) < 0) {
            return new VerifyOutcome(E_PATCH_DATE, "patch_date " + m.patchDate
                    + " older than installed security patch " + currentPatchDate, m);
        }
        return new VerifyOutcome(null, "ok", m);
    }

    public static boolean verifyRsaSha256(byte[] data, byte[] signature, String pem) {
        try {
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(publicKey(pem));
            s.update(data);
            return s.verify(signature);
        } catch (Throwable t) {
            return false;
        }
    }

    public static PublicKey publicKey(String pem) throws Exception {
        StringBuilder b = new StringBuilder();
        for (String line : pem.split("\\r?\\n")) {
            if (!line.startsWith("-----")) {
                b.append(line.trim());
            }
        }
        byte[] der = base64Decode(b.toString());
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    public static String sha256Hex(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte x : d) {
                sb.append(String.format("%02x", x & 0xff));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Minimal Base64 decoder: java.util.Base64 needs API 26, android.util.Base64 breaks host tests. */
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

    /** Convenience for callers that want the full check from raw bytes. */
    public static Map<String, String> hashes(Map<String, byte[]> payloads) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, byte[]> e : payloads.entrySet()) {
            out.put(e.getKey(), sha256Hex(e.getValue()));
        }
        return out;
    }
}