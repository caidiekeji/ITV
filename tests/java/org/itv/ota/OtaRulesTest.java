package org.itv.ota;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Device-side OTA verification rules (OtaRules) tested on the host JVM against packages produced
 * by the Python packer — the cross-language contract that ITVOta relies on.
 * Verification order required by PRD FR-11: SHA-256 -> signature -> rollback_index -> patch_date.
 */
public class OtaRulesTest {

    private static String root;
    private static File work;
    private static String pubPem;

    @BeforeClass
    public static void setUp() throws Exception {
        root = System.getProperty("itv.root");
        if (root == null) {
            root = ".";
        }
        work = new File(System.getProperty("java.io.tmpdir"), "itv_ota_junit_" + System.nanoTime());
        work.mkdirs();
        pubPem = readText(new File(root, "keys/itv_ota_public.pem"));
    }

    private static String readText(File f) throws Exception {
        byte[] b = readAll(f);
        return new String(b, "UTF-8");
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

    /** Build a signed OTA with the Python packer; returns [manifestBytes, sigBytes, payloadName->hash, payloadName->bytes]. */
    private static Object[] packWithPython(String name, int rollback, String patchDate) throws Exception {
        File dir = new File(work, name);
        dir.mkdirs();
        File payload = new File(dir, "ITVLauncher.apk");
        FileOutputStream fo = new FileOutputStream(payload);
        fo.write("payload-bytes-for-junit".getBytes("UTF-8"));
        fo.close();
        File out = new File(dir, "itv_ota_test.zip");
        ProcessBuilder pb = new ProcessBuilder("python3", root + "/android/tools/itv/ota/itv_ota_pack.py",
                "--kind", "app", "--version-name", "5.0.1", "--version-code", "50001",
                "--rollback-index", Integer.toString(rollback), "--patch-date", patchDate,
                "--notes", "junit", "--key", root + "/keys/itv_ota_private.pem",
                "--pubkey", root + "/keys/itv_ota_public.pem", "--out", out.getPath(),
                "--payload", payload.getPath());
        pb.directory(new File(root));
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String log = new String(readStream(p.getInputStream()), "UTF-8");
        int code = p.waitFor();
        assertEquals("itv_ota_pack.py failed: " + log, 0, code);

        byte[] manifest = null;
        byte[] sig = null;
        Map<String, byte[]> payloads = new LinkedHashMap<String, byte[]>();
        Map<String, String> hashes = new LinkedHashMap<String, String>();
        ZipInputStream zis = new ZipInputStream(new FileInputStream(out));
        ZipEntry e;
        while ((e = zis.getNextEntry()) != null) {
            byte[] data = readStream(zis);
            if ("manifest.json".equals(e.getName())) {
                manifest = data;
            } else if ("manifest.sig".equals(e.getName())) {
                sig = data;
            } else if (e.getName().startsWith("payload/")) {
                String base = e.getName().substring("payload/".length());
                payloads.put(base, data);
                hashes.put(base, OtaRules.sha256Hex(data));
            }
        }
        zis.close();
        return new Object[]{manifest, sig, hashes, payloads};
    }

    private static byte[] readStream(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> hashes(Object[] pkg) {
        return (Map<String, String>) pkg[2];
    }

    @Test
    @SuppressWarnings("unchecked")
    public void validPythonPackagePassesOnDeviceRules() throws Exception {
        Object[] pkg = packWithPython("valid", 2, "2026-12-01");
        byte[] manifest = (byte[]) pkg[0];
        byte[] sig = (byte[]) pkg[1];
        Map<String, byte[]> payloads = (Map<String, byte[]>) pkg[3];

        OtaRules.Manifest m = OtaRules.parseManifest(manifest);
        assertEquals("app", m.kind);
        assertEquals("5.0.1", m.versionName);
        assertEquals(50001, m.versionCode);
        assertEquals(2, m.rollbackIndex);
        assertEquals("2026-12-01", m.patchDate);
        assertEquals(1, m.payload.size());
        assertEquals("ITVLauncher.apk", m.payload.get(0).file);
        assertEquals(OtaRules.sha256Hex(payloads.get("ITVLauncher.apk")), m.payload.get(0).sha256);

        assertNull(OtaRules.verifyPayloadHashes(m, hashes(pkg)));
        OtaRules.VerifyOutcome outcome = OtaRules.verifyManifest(manifest, sig, pubPem, 2, "2026-12-01");
        assertTrue(outcome.message, outcome.ok());
        assertNull(outcome.code);
        assertNotNull(outcome.manifest);
    }

    @Test
    public void payloadHashMismatchRejectedBeforeSignature() throws Exception {
        Object[] pkg = packWithPython("hash", 1, "2026-12-01");
        OtaRules.Manifest m = OtaRules.parseManifest((byte[]) pkg[0]);
        Map<String, String> bad = new LinkedHashMap<String, String>(hashes(pkg));
        bad.put("ITVLauncher.apk", OtaRules.sha256Hex("tampered".getBytes("UTF-8")));
        String err = OtaRules.verifyPayloadHashes(m, bad);
        assertNotNull(err);
        assertTrue(err.startsWith(OtaRules.E_SHA256));
        assertTrue(OtaRules.verifyPayloadHashes(m, new LinkedHashMap<String, String>()).startsWith(OtaRules.E_SHA256));
        assertTrue(OtaRules.verifyPayloadHashes(new OtaRules.Manifest(), hashes(pkg)).startsWith(OtaRules.E_PARSE));
    }

    @Test
    public void tamperedManifestFailsSignature() throws Exception {
        Object[] pkg = packWithPython("sig", 1, "2026-12-01");
        byte[] manifest = (byte[]) pkg[0];
        byte[] sig = (byte[]) pkg[1];
        byte[] tampered = new String(manifest, "UTF-8").replace("\"rollback_index\": 1", "\"rollback_index\": 9").getBytes("UTF-8");
        OtaRules.VerifyOutcome out = OtaRules.verifyManifest(tampered, sig, pubPem, 0, "");
        assertEquals(OtaRules.E_SIGNATURE, out.code);
        byte[] badSig = sig.clone();
        badSig[badSig.length / 2] ^= 0x55;
        assertEquals(OtaRules.E_SIGNATURE, OtaRules.verifyManifest(manifest, badSig, pubPem, 0, "").code);
        String otherPub = readText(new File(root, "keys/itv_store_public.pem"));
        assertEquals(OtaRules.E_SIGNATURE, OtaRules.verifyManifest(manifest, sig, otherPub, 0, "").code);
    }

    @Test
    public void rollbackIndexCheckedAfterSignature() throws Exception {
        Object[] pkg = packWithPython("rollback", 3, "2026-12-01");
        byte[] manifest = (byte[]) pkg[0];
        byte[] sig = (byte[]) pkg[1];
        assertTrue(OtaRules.verifyManifest(manifest, sig, pubPem, 3, "2026-12-01").ok());
        assertTrue(OtaRules.verifyManifest(manifest, sig, pubPem, 2, "2026-12-01").ok());
        OtaRules.VerifyOutcome low = OtaRules.verifyManifest(manifest, sig, pubPem, 4, "2026-12-01");
        assertEquals(OtaRules.E_ROLLBACK, low.code);
        // signature failure must win over rollback failure (order: signature first)
        byte[] badSig = sig.clone();
        badSig[0] ^= 0x01;
        assertEquals(OtaRules.E_SIGNATURE, OtaRules.verifyManifest(manifest, badSig, pubPem, 99, "2099-01-01").code);
    }

    @Test
    public void patchDateCheckedLast() throws Exception {
        Object[] pkg = packWithPython("patchdate", 1, "2026-12-01");
        byte[] manifest = (byte[]) pkg[0];
        byte[] sig = (byte[]) pkg[1];
        assertTrue(OtaRules.verifyManifest(manifest, sig, pubPem, 0, null).ok());
        assertTrue(OtaRules.verifyManifest(manifest, sig, pubPem, 0, "").ok());
        assertTrue(OtaRules.verifyManifest(manifest, sig, pubPem, 0, "2026-11-30").ok());
        assertEquals(OtaRules.E_PATCH_DATE,
                OtaRules.verifyManifest(manifest, sig, pubPem, 0, "2026-12-02").code);
        // rollback failure wins over patch date failure (order: rollback before patch date)
        assertEquals(OtaRules.E_ROLLBACK,
                OtaRules.verifyManifest(manifest, sig, pubPem, 5, "2026-12-02").code);
    }

    @Test
    public void malformedInputsReturnParseErrors() {
        byte[] notJson = "not json at all".getBytes();
        OtaRules.VerifyOutcome out = OtaRules.verifyManifest(notJson, new byte[]{1, 2, 3}, pubPem, 0, "");
        assertEquals(OtaRules.E_PARSE, out.code);
        assertNull(out.manifest);
        try {
            OtaRules.parseManifest(notJson);
            fail("parseManifest should throw on invalid json");
        } catch (RuntimeException expected) {
            // ok
        }
        OtaRules.Manifest empty = OtaRules.parseManifest("{}".getBytes());
        assertEquals("app", empty.kind);
        assertEquals(-1, empty.rollbackIndex);
        assertTrue(empty.payload.isEmpty());
        assertEquals("", empty.patchDate);
        assertFalse(OtaRules.verifyRsaSha256("x".getBytes(), new byte[]{1}, "garbage-pem"));
    }

    @Test
    public void hashAndBase64Helpers() throws Exception {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                OtaRules.sha256Hex("abc".getBytes("UTF-8")));
        assertEquals("hello", new String(OtaRules.base64Decode("aGVsbG8="), "UTF-8"));
        assertEquals("Hel", new String(OtaRules.base64Decode("SGVs"), "UTF-8"));
        assertEquals("", new String(OtaRules.base64Decode(""), "UTF-8"));
        assertEquals("abc", new String(OtaRules.base64Decode("YWJj"), "UTF-8"));
        assertEquals("ITVLauncher.apk", OtaRules.parseManifest("{\"payload\":[{\"file\":\"ITVLauncher.apk\"}]}".getBytes())
                .payload.get(0).file);
        byte[] sig = readAll(new File(root, "keys/itv_ota_public.pem"));
        assertNotNull(OtaRules.publicKey(new String(sig, "UTF-8")));
    }

    @Test
    public void payloadSetRejectsUndeclaredExtraApkAndUnsafeNames() throws Exception {
        String h = repeatHex('a');
        String mJson = "{\"kind\":\"app\",\"version_name\":\"1\",\"version_code\":2,\"rollback_index\":1,"
            + "\"patch_date\":\"2026-12-01\",\"payload\":[{\"file\":\"good.apk\",\"sha256\":\"" + h
            + "\",\"size\":10}]}";
        OtaRules.Manifest m = OtaRules.parseManifest(mJson.getBytes("UTF-8"));
        java.util.Map<String, String> hashes = new java.util.HashMap<String, String>();
        hashes.put("good.apk", h);
        java.util.Map<String, Long> sizes = new java.util.HashMap<String, Long>();
        sizes.put("good.apk", 10L);

        org.junit.Assert.assertNull(OtaRules.verifyPayloadSet(m, hashes, sizes,
                new java.util.HashSet<String>(java.util.Arrays.asList("good.apk"))));
        org.junit.Assert.assertNotNull(OtaRules.verifyPayloadSet(m, hashes, sizes,
                new java.util.HashSet<String>(java.util.Arrays.asList("good.apk", "evil.apk"))));
        org.junit.Assert.assertNotNull(OtaRules.verifyPayloadSet(m, hashes, sizes, new java.util.HashSet<String>()));

        sizes.put("good.apk", 11L);
        org.junit.Assert.assertNotNull(OtaRules.verifyPayloadSet(m, hashes, sizes,
                new java.util.HashSet<String>(java.util.Arrays.asList("good.apk"))));
        sizes.put("good.apk", 10L);

        org.junit.Assert.assertFalse(OtaRules.isSafePayloadName("../evil.apk", "app"));
        org.junit.Assert.assertFalse(OtaRules.isSafePayloadName("a/b.apk", "app"));
        org.junit.Assert.assertFalse(OtaRules.isSafePayloadName("x.zip", "app"));
        org.junit.Assert.assertTrue(OtaRules.isSafePayloadName("system-ota.zip", "system"));
        org.junit.Assert.assertFalse(OtaRules.isSafePayloadName("system-ota.apk", "system"));

        m.kind = "bogus";
        org.junit.Assert.assertNotNull(OtaRules.verifyPayloadSet(m, hashes, sizes,
                new java.util.HashSet<String>(java.util.Arrays.asList("good.apk"))));
    }

    private static String repeatHex(char c) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 64; i++) b.append(c);
        return b.toString();
    }
}
