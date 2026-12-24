package org.itv.store;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.List;

/**
 * Pure-Java store admission, download size and redirect rules (no Android imports) so the
 * exact security policy running in StoreCrypto/StoreCatalog is unit-tested on a host JVM.
 */
public final class StorePolicy {
    public static final int MAX_REDIRECTS = 5;
    public static final int MAX_CATALOG_BYTES = 2 * 1024 * 1024;

    private StorePolicy() {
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

    /** True only when the entry can be shown and downloaded safely on this device. */
    public static boolean admissible(String pkg, String url, long size, String sha256, String signerSha256,
                                     int versionCode, int minSdk, int sdkInt,
                                     List<String> abis, List<String> deviceAbis) {
        if (pkg == null || pkg.length() == 0 || !url.startsWith("https://")) {
            return false;
        }
        if (size <= 0 || versionCode <= 0 || minSdk > sdkInt) {
            return false;
        }
        if (!isHex64(sha256) || !isHex64(signerSha256)) {
            return false; // never allow an entry without a pinned APK signer certificate
        }
        if (abis != null && !abis.isEmpty()) {
            if (deviceAbis == null) {
                return false;
            }
            for (String a : abis) {
                if (deviceAbis.contains(a)) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    public static boolean hostAllowed(String host, List<String> allowed) {
        if (host == null || allowed == null || allowed.isEmpty()) {
            return false;
        }
        String h = host.toLowerCase();
        for (String a : allowed) {
            if (a == null) {
                continue;
            }
            String rule = a.toLowerCase().trim();
            if (rule.isEmpty()) {
                continue;
            }
            if (rule.startsWith("*.")) {
                String suffix = rule.substring(1);
                if (h.endsWith(suffix) && h.length() > suffix.length()) {
                    return true;
                }
            } else if (h.equals(rule)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolve an HTTP redirect Location (absolute or relative like "/a.apk") against currentUrl
     * and verify scheme=HTTPS and host in allowedHosts. Returns null when the target is forbidden.
     */
    public static String safeRedirectTarget(String currentUrl, String location, List<String> allowedHosts) {
        if (location == null || location.trim().length() == 0 || location.matches(".*\\s.*")) {
            return null;
        }
        try {
            URL next = new URL(new URL(currentUrl), location.trim());
            if (!"https".equalsIgnoreCase(next.getProtocol()) || !hostAllowed(next.getHost(), allowedHosts)) {
                return null;
            }
            return next.toExternalForm();
        } catch (MalformedURLException e) {
            return null;
        }
    }
}
