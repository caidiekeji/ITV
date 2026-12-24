package org.itv.store;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import org.itv.capability.Json;
import org.itv.capability.Probe;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Store catalog model + compatibility filter (PRD §7). */
final class StoreCatalog {
    static final class App {
        final String id;
        final String name;
        final String pkg;
        final String category;
        final String versionName;
        final int versionCode;
        final int minSdk;
        final List<String> abis;
        final List<String> requiredFeatures;
        final long size;
        final String sha256;
        final String url;
        final String signerSha256;
        final boolean verified;

        App(Map<String, Object> m) {
            id = Json.str(m, "id", "");
            name = Json.str(m, "name", id);
            pkg = Json.str(m, "package", "");
            category = Json.str(m, "category", "other");
            versionName = Json.str(m, "version_name", "");
            versionCode = Json.integer(m, "version_code", 0);
            minSdk = Json.integer(m, "min_sdk", 14);
            abis = Json.strList(m, "abis");
            requiredFeatures = Json.strList(m, "required_features");
            size = Json.integer(m, "size", 0);
            sha256 = Json.str(m, "sha256", "");
            url = Json.str(m, "url", "");
            signerSha256 = Json.str(m, "signer_sha256", "");
            verified = Json.bool(m, "verified", false);
        }
    }

    static final class Catalog {
        final String generatedAt;
        final List<String> cdnHosts;
        final String tlsPinSha256;
        final List<App> apps;

        Catalog(Map<String, Object> root) {
            generatedAt = Json.str(root, "generated_at", "");
            cdnHosts = Json.strList(root, "cdn_hosts");
            tlsPinSha256 = Json.str(root, "tls_pin_sha256", "");
            apps = new ArrayList<App>();
            Object raw = root.get("apps");
            if (raw instanceof List) {
                for (Object o : (List<?>) raw) {
                    Map<String, Object> m = Json.asMap(o);
                    if (m != null) {
                        apps.add(new App(m));
                    }
                }
            }
        }
    }

    private StoreCatalog() {
    }

    static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        in.close();
        return bos.toByteArray();
    }

    static byte[] readAsset(Context ctx, String name) throws Exception {
        return readAll(ctx.getAssets().open(name));
    }

    static Probe probeOrMinimal(Context ctx) {
        try {
            if (org.itv.capability.android.ItvRuntime.isReady()) {
                return org.itv.capability.android.ItvRuntime.get().probe();
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return Probe.minimal(Build.VERSION.SDK_INT, 1024, Build.VERSION.RELEASE, "unknown");
    }

    /** Only apps that are verified, compatible with this device, and downloadable are shown. */
    static List<App> visible(Catalog c, Probe p, Context ctx) {
        List<App> out = new ArrayList<App>();
        for (App a : c.apps) {
            if (!a.verified || a.url.isEmpty() || a.sha256.length() != 64 || a.pkg.isEmpty()) {
                continue;
            }
            if (a.minSdk > Build.VERSION.SDK_INT) {
                continue;
            }
            if (!abiCompatible(a.abis)) {
                continue;
            }
            if (!featuresAvailable(a.requiredFeatures, p, ctx)) {
                continue;
            }
            out.add(a);
        }
        return out;
    }

    private static boolean abiCompatible(List<String> abis) {
        if (abis.isEmpty()) {
            return true;
        }
        List<String> device = Arrays.asList(Build.SUPPORTED_ABIS);
        for (String a : abis) {
            if (device.contains(a)) {
                return true;
            }
        }
        return false;
    }

    private static boolean featuresAvailable(List<String> required, Probe p, Context ctx) {
        for (String f : required) {
            boolean ok;
            if ("tif".equals(f)) {
                ok = p.tif();
            } else if ("cec".equals(f)) {
                ok = p.cec();
            } else if ("av1".equals(f)) {
                ok = p.decoder("av1");
            } else if ("4k60".equals(f)) {
                ok = p.decoder("max_4k60");
            } else if ("leanback".equals(f)) {
                ok = ctx.getPackageManager().hasSystemFeature("android.software.leanback");
            } else {
                ok = ctx.getPackageManager().hasSystemFeature(f);
            }
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    static Map<String, List<App>> byCategory(List<App> apps) {
        Map<String, List<App>> m = new LinkedHashMap<String, List<App>>();
        for (App a : apps) {
            List<App> l = m.get(a.category);
            if (l == null) {
                l = new ArrayList<App>();
                m.put(a.category, l);
            }
            l.add(a);
        }
        return m;
    }

    static int installedVersion(Context ctx, String pkg) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            return pi.versionCode;
        } catch (Throwable t) {
            return -1;
        }
    }
}