package org.itv.store;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class StorePolicyTest {
    private static final String H64 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final List<String> HOSTS = Arrays.asList("github.com", "*.githubusercontent.com", "mirror.karneval.cz");

    @Test
    public void admissibleRequiresSignerHttpsSizeAndAbi() {
        List<String> devAbis = Arrays.asList("x86_64", "x86");
        assertTrue(StorePolicy.admissible("org.xbmc.kodi", "https://mirror.karneval.cz/kodi.apk", 1000,
                H64, H64, 2103000, 21, 28, Arrays.asList("x86"), devAbis));
        // empty signer certificate must never pass
        assertFalse(StorePolicy.admissible("org.xbmc.kodi", "https://mirror.karneval.cz/kodi.apk", 1000,
                H64, "", 2103000, 21, 28, Arrays.asList("x86"), devAbis));
        assertFalse(StorePolicy.admissible("org.xbmc.kodi", "http://mirror.karneval.cz/kodi.apk", 1000,
                H64, H64, 2103000, 21, 28, Arrays.asList("x86"), devAbis));
        assertFalse(StorePolicy.admissible("org.xbmc.kodi", "https://mirror.karneval.cz/kodi.apk", 0,
                H64, H64, 2103000, 21, 28, Arrays.asList("x86"), devAbis));
        assertFalse(StorePolicy.admissible("org.xbmc.kodi", "https://mirror.karneval.cz/kodi.apk", 1000,
                "zz", H64, 2103000, 21, 28, Arrays.asList("x86"), devAbis));
        assertFalse(StorePolicy.admissible("org.xbmc.kodi", "https://mirror.karneval.cz/kodi.apk", 1000,
                H64, H64, 0, 21, 28, Arrays.asList("x86"), devAbis));
        assertFalse(StorePolicy.admissible("org.xbmc.kodi", "https://mirror.karneval.cz/kodi.apk", 1000,
                H64, H64, 1, 29, 28, Arrays.asList("x86"), devAbis));
        // incompatible ABI hidden
        assertFalse(StorePolicy.admissible("p", "https://github.com/a.apk", 10, H64, H64, 1, 21, 28,
                Arrays.asList("arm64-v8a"), devAbis));
        // universal package with empty abis list works
        assertTrue(StorePolicy.admissible("p", "https://github.com/a.apk", 10, H64, H64, 1, 21, 28,
                null, devAbis));
    }

    @Test
    public void hex64Strict() {
        assertTrue(StorePolicy.isHex64(H64));
        assertTrue(StorePolicy.isHex64(H64.toUpperCase()));
        assertFalse(StorePolicy.isHex64(H64.substring(1)));
        assertFalse(StorePolicy.isHex64(null));
    }

    @Test
    public void hostWhitelistAndRedirectsAreStrict() {
        assertTrue(StorePolicy.hostAllowed("objects.githubusercontent.com", HOSTS));
        assertFalse(StorePolicy.hostAllowed("evilgithubusercontent.com", HOSTS));
        assertFalse(StorePolicy.hostAllowed("github.com.evil.com", HOSTS));
        assertFalse(StorePolicy.hostAllowed("github.com", null));
        assertFalse(StorePolicy.hostAllowed("mirror.karneval.cz", Arrays.asList("")));

        // relative redirect resolved against current https URL
        assertEquals("https://github.com/repo/releases/download/a.apk",
                StorePolicy.safeRedirectTarget("https://github.com/repo/releases/v1/", "/repo/releases/download/a.apk", HOSTS));
        assertEquals("https://release-assets.githubusercontent.com/x.apk",
                StorePolicy.safeRedirectTarget("https://github.com/a", "https://release-assets.githubusercontent.com/x.apk", HOSTS));
        // http downgrade, non-whitelisted host, null location rejected
        assertNull(StorePolicy.safeRedirectTarget("https://github.com/a", "http://github.com/b.apk", HOSTS));
        assertNull(StorePolicy.safeRedirectTarget("https://github.com/a", "https://evil.example/x.apk", HOSTS));
        assertNull(StorePolicy.safeRedirectTarget("https://github.com/a", null, HOSTS));
        assertNull(StorePolicy.safeRedirectTarget("https://github.com/a", "ht tp://bad", HOSTS));
    }
}
