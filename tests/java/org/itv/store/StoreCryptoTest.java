package org.itv.store;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

/** Host-JVM tests for StoreCrypto: real catalog signature, tamper detection, host whitelist. */
public class StoreCryptoTest {

    private static String root() {
        String r = System.getProperty("itv.root");
        return r == null ? "." : r;
    }

    private static byte[] readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String readText(File f) throws Exception {
        return new String(readAll(f), "UTF-8");
    }

    private static File storeFile(String name) {
        return new File(root(), "store/" + name);
    }

    private static File keyFile(String name) {
        return new File(root(), "keys/" + name);
    }

    @Test
    public void shippedCatalogSignatureVerifies() throws Exception {
        byte[] catalog = readAll(storeFile("catalog.json"));
        byte[] sig = readAll(storeFile("catalog.sig"));
        String pem = readText(keyFile("itv_store_public.pem"));
        assertTrue(StoreCrypto.verifyRsaSha256(catalog, sig, pem));
        assertNotNull(StoreCrypto.pemPublicKey(pem));
    }

    @Test
    public void tamperedCatalogOrWrongKeyRejected() throws Exception {
        byte[] catalog = readAll(storeFile("catalog.json"));
        byte[] sig = readAll(storeFile("catalog.sig"));
        String pem = readText(keyFile("itv_store_public.pem"));
        String text = new String(catalog, "UTF-8");
        String tampered = text.replace("\"verified\": false", "\"verified\": true");
        assertFalse(tampered.equals(text));
        assertFalse(StoreCrypto.verifyRsaSha256(tampered.getBytes("UTF-8"), sig, pem));
        byte[] badSig = sig.clone();
        badSig[10] ^= 0x7f;
        assertFalse(StoreCrypto.verifyRsaSha256(catalog, badSig, pem));
        assertFalse(StoreCrypto.verifyRsaSha256(catalog, sig, readText(keyFile("itv_ota_public.pem"))));
        assertFalse(StoreCrypto.verifyRsaSha256(catalog, sig, "not a pem"));
    }

    @Test
    public void sha256Helpers() throws Exception {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                StoreCrypto.sha256Hex("abc".getBytes("UTF-8")));
        File cat = storeFile("catalog.json");
        assertEquals(StoreCrypto.sha256Hex(readAll(cat)), StoreCrypto.sha256File(cat));
    }

    @Test
    public void base64DecoderMatchesPemRoundTrip() throws Exception {
        assertEquals("hello", new String(StoreCrypto.base64Decode("aGVsbG8="), "UTF-8"));
        assertEquals("abc", new String(StoreCrypto.base64Decode("YWJj"), "UTF-8"));
        assertEquals("", new String(StoreCrypto.base64Decode(""), "UTF-8"));
        assertNotNull(StoreCrypto.pemPublicKey(readText(keyFile("itv_store_public.pem"))));
        try {
            StoreCrypto.pemPublicKey("-----BEGIN PUBLIC KEY-----\nAAAA\n-----END PUBLIC KEY-----");
            fail("garbage key material must throw");
        } catch (Exception expected) {
            // ok
        }
    }

    @Test
    public void hostAllowlistRules() {
        assertTrue(StoreCrypto.hostAllowed("github.com", Arrays.asList("github.com")));
        assertTrue(StoreCrypto.hostAllowed("GitHub.com", Arrays.asList(" github.com ")));
        assertTrue(StoreCrypto.hostAllowed("repo.f-droid.org", Arrays.asList("*.f-droid.org")));
        assertTrue(StoreCrypto.hostAllowed("f-droid.org", Arrays.asList("f-droid.org", "*.f-droid.org")));
        assertFalse(StoreCrypto.hostAllowed("f-droid.org", Arrays.asList("*.f-droid.org")));
        assertFalse(StoreCrypto.hostAllowed("evil-f-droid.org", Arrays.asList("*.f-droid.org")));
        assertFalse(StoreCrypto.hostAllowed("f-droid.org.evil.com", Arrays.asList("*.f-droid.org")));
        assertFalse(StoreCrypto.hostAllowed("example.com", Arrays.asList("github.com", "")));
        assertFalse(StoreCrypto.hostAllowed("github.com", Collections.<String>emptyList()));
        assertFalse(StoreCrypto.hostAllowed(null, Arrays.asList("github.com")));
        assertFalse(StoreCrypto.hostAllowed("github.com", null));
    }

    @Test
    public void downloadRefusesPlainHttpAndForeignHostsBeforeAnyNetworkIo() throws Exception {
        File target = File.createTempFile("itv_dl_test", ".zip");
        target.deleteOnExit();
        try {
            StoreCrypto.download("http://github.com/x.apk", Arrays.asList("github.com"), "", target);
            fail("http must be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("HTTPS"));
        }
        try {
            StoreCrypto.download("https://evil.example.com/x.apk", Arrays.asList("github.com"), "", target);
            fail("host not in whitelist must be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("白名单"));
        }
        // writing to an unwritable location with an allowed host must fail with IOException, never throw unchecked
        try {
            FileOutputStream fo = new FileOutputStream(target);
            fo.write(1);
            fo.close();
            StoreCrypto.download("https://127.0.0.1:1/x.apk", Arrays.asList("127.0.0.1"), "", target);
            fail("connection to closed port must fail");
        } catch (IOException expected) {
            // ok: either connection error or HTTP error
        }
    }
}