package org.itv.legacy.common;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;

/**
 * Legacy catalog loader (API 14+): verifies the RSA-SHA256 catalog signature against the pinned
 * public key asset, then exposes only verified, compatible entries.
 */
public final class LegacyCatalog {
    public static final class App {
        public String id;
        public String name;
        public String pkg;
        public String category;
        public String versionName;
        public int versionCode;
        public int minSdk;
        public long size;
        public String sha256;
        public String url;
        public String signerSha256;
    }

    private LegacyCatalog() {
    }

    private static byte[] readAsset(Context ctx, String name) throws Exception {
        InputStream in = ctx.getAssets().open(name);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        in.close();
        return bos.toByteArray();
    }

    /** Returns parsed catalog after signature verification; throws if signature is invalid. */
    public static List<App> load(Context ctx) throws Exception {
        byte[] cat = readAsset(ctx, "catalog.json");
        byte[] sig = readAsset(ctx, "catalog.sig");
        String pem = new String(readAsset(ctx, "store_public.pem"), "UTF-8");
        if (!verify(cat, sig, pem)) {
            throw new SecurityException("catalog signature invalid");
        }
        JSONObject root = new JSONObject(new String(cat, "UTF-8"));
        JSONArray arr = root.optJSONArray("apps");
        List<App> out = new ArrayList<App>();
        if (arr == null) {
            return out;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if (!o.optBoolean("verified", false)) {
                continue;
            }
            String url = o.optString("url", "");
            String sha = o.optString("sha256", "");
            if (url.length() == 0 || sha.length() != 64) {
                continue;
            }
            App a = new App();
            a.id = o.optString("id", "");
            a.name = o.optString("name", a.id);
            a.pkg = o.optString("package", "");
            a.category = o.optString("category", "other");
            a.versionName = o.optString("version_name", "");
            a.versionCode = o.optInt("version_code", 0);
            a.minSdk = o.optInt("min_sdk", 14);
            a.size = o.optLong("size", 0);
            a.sha256 = sha;
            a.url = url;
            a.signerSha256 = o.optString("signer_sha256", "");
            if (a.minSdk <= android.os.Build.VERSION.SDK_INT && a.pkg.length() > 0) {
                out.add(a);
            }
        }
        return out;
    }

    private static boolean verify(byte[] data, byte[] sig, String pem) {
        try {
            StringBuilder b = new StringBuilder();
            for (String line : pem.split("\\r?\\n")) {
                if (!line.startsWith("-----")) {
                    b.append(line.trim());
                }
            }
            byte[] der = Base64Lite.decode(b.toString());
            PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(key);
            s.update(data);
            return s.verify(sig);
        } catch (Throwable t) {
            return false;
        }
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
}