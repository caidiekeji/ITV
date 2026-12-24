package org.itv.capability;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.Test;

/** Host-JVM tests for the pure-Java Capability core (PRD D1: 单测 >=70%；随机 probe 不崩). */
public class CapabilityCoreTest {

    private static String repoRoot() {
        String r = System.getProperty("itv.root");
        return r == null ? "." : r;
    }

    private static String read(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }

    private static String hooksJson() throws Exception {
        return read(new File(repoRoot(),
                "android/packages/apps/ITV/Capability/assets/itv_fallback_hooks.json"));
    }

    // ---------------- Json ----------------

    @Test
    public void jsonParsesAndAccessorsDefaultSafely() {
        Map<String, Object> m = Json.parseObject("{\"a\":\"x\",\"b\":true,\"c\":12,\"d\":{\"k\":1},\"e\":[\"p\",\"q\",3]}");
        assertEquals("x", Json.str(m, "a", "def"));
        assertEquals("def", Json.str(m, "missing", "def"));
        assertEquals("def", Json.str(m, "c", "def"));
        assertTrue(Json.bool(m, "b", false));
        assertFalse(Json.bool(m, "a", false));
        assertEquals(12, Json.integer(m, "c", 0));
        assertEquals(0, Json.integer(m, "a", 0));
        assertEquals(1, Json.integer(Json.map(m, "d"), "k", 0));
        assertEquals(Arrays.asList("p", "q"), Json.strList(m, "e"));
        assertNull(Json.map(m, "a"));
        assertNull(Json.map(null, "d"));
        assertEquals("def", Json.str(null, "a", "def"));
        assertFalse(Json.bool(null, "a", false));
        assertEquals(7, Json.integer(null, "a", 7));
        assertTrue(Json.strList(null, "e").isEmpty());
        assertNull(Json.asMap("not a map"));
    }

    @Test
    public void jsonStringifyRoundTrips() {
        String src = "{\"s\":\"hi \\\"quoted\\\"\\n\",\"n\":-3.5,\"b\":false,\"z\":null,\"arr\":[1,true,\"x\"],\"o\":{}}";
        String out = Json.stringify(Json.parse(src));
        assertNotNull(out);
        // re-parse must produce an equal map (stringification is canonical, not necessarily byte-identical)
        assertEquals(Json.parse(src), Json.parse(out));
        assertEquals("null", Json.stringify(null));
        assertEquals("true", Json.stringify(Boolean.TRUE));
    }

    @Test
    public void jsonRejectsMalformedInput() {
        for (String bad : new String[]{"", "{", "{\"a\":}", "[1,]", "nope", "{\"a\":1} trailing"}) {
            try {
                Json.parse(bad);
                fail("expected parse failure for: " + bad);
            } catch (IllegalArgumentException expected) {
                // ok
            }
        }
        try {
            Json.parse(null);
            fail("null must throw");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    // ---------------- Probe / Tier ----------------

    @Test
    public void probeReadsNestedFieldsAndDefaults() {
        String json = "{\"soc\":{\"vendor\":\"Amlogic\",\"model\":\"S905X4\"},\"api\":30,\"ram_mb\":2048,"
                + "\"decoder\":{\"h264\":true,\"hevc\":true,\"av1\":false},\"audio\":{\"hdmi_passthrough\":[\"ac3\",\"dts\"],\"pcm_channels\":2},"
                + "\"display\":{\"modes\":[\"1080p60\"],\"hdr\":[\"hdr10\"]},\"input\":{\"tif\":true,\"cec\":true,\"hdmi_ports\":3},"
                + "\"storage\":{\"sd_boot\":true,\"usb_boot\":false,\"emmc\":true},\"secboot\":{\"avb\":true,\"verity_disablable\":false},"
                + "\"perf\":{\"tier\":1,\"tier_override\":0},\"features\":{\"wifi\":true}}";
        Probe p = Probe.fromJson(json);
        assertEquals("Amlogic", p.socVendor());
        assertEquals("S905X4", p.socModel());
        assertEquals(30, p.api());
        assertEquals(2048, p.ramMb());
        assertTrue(p.decoder("h264"));
        assertFalse(p.decoder("av1"));
        assertFalse(p.decoder("unknown-codec"));
        assertEquals(Arrays.asList("ac3", "dts"), p.audioPassthrough());
        assertEquals(2, p.pcmChannels());
        assertEquals(Arrays.asList("1080p60"), p.displayModes());
        assertEquals(Arrays.asList("hdr10"), p.hdrModes());
        assertTrue(p.tif());
        assertTrue(p.cec());
        assertEquals(3, p.hdmiPorts());
        assertTrue(p.sdBoot());
        assertFalse(p.usbBoot());
        assertTrue(p.emmc());
        assertTrue(p.avb());
        assertFalse(p.verityDisablable());
        assertEquals(1, p.tier());
        assertTrue(p.keys().contains("soc"));
        // round trip through toJson
        Probe again = Probe.fromJson(p.toJson());
        assertEquals("Amlogic", again.socVendor());
        assertEquals(p.api(), again.api());
    }

    @Test
    public void probeMinimalAndEmptyAreSafe() {
        Probe p = Probe.minimal(19, 512, "4.4", "3.10");
        assertEquals("Unknown", p.socVendor());
        assertEquals(19, p.api());
        assertEquals(4, p.tier());
        assertFalse(p.tif());
        assertFalse(p.cec());
        assertTrue(p.displayModes().isEmpty());
        assertTrue(p.audioPassthrough().isEmpty());
        assertEquals(0, p.hdmiPorts());
        assertFalse(p.avb());
        assertEquals(0, p.tierOverride());
        Probe empty = Probe.fromMap(null);
        assertEquals("Unknown", empty.socVendor());
        assertEquals(0, empty.api());
        assertEquals(4, empty.tier());
        assertEquals("unknown", empty.androidRelease());
        assertEquals("unknown", empty.kernel());
        assertFalse(empty.decoder("h264"));
        assertEquals(0, empty.ramMb());
    }

    @Test
    public void tierBoundariesAndBudgets() {
        assertEquals(1, TierCalculator.tier(Probe.minimal(30, 2048, "11", "k")));
        assertEquals(2, TierCalculator.tier(Probe.minimal(30, 2047, "11", "k")));
        assertEquals(2, TierCalculator.tier(Probe.minimal(27, 1024, "8.1", "k")));
        assertEquals(3, TierCalculator.tier(Probe.minimal(27, 512, "8.1", "k")));
        assertEquals(3, TierCalculator.tier(Probe.minimal(23, 512, "6", "k")));
        assertEquals(4, TierCalculator.tier(Probe.minimal(22, 4096, "5.1", "k")));
        assertEquals(12, TierCalculator.bootBudgetSec(1));
        assertEquals(20, TierCalculator.bootBudgetSec(2));
        assertEquals(30, TierCalculator.bootBudgetSec(3));
        assertEquals(40, TierCalculator.bootBudgetSec(4));
        assertEquals(700, TierCalculator.idleRssBudgetMb(1));
        assertEquals(350, TierCalculator.idleRssBudgetMb(4));
        assertEquals(350, TierCalculator.idleRssBudgetMb(99));
        assertFalse(TierCalculator.isLowRamTier(1));
        assertFalse(TierCalculator.isLowRamTier(2));
        assertTrue(TierCalculator.isLowRamTier(3));
        assertTrue(TierCalculator.isLowRamTier(4));
        assertEquals(Arrays.asList("T1", "T2", "T3", "T4"), TierCalculator.labels());
    }

    @Test
    public void tierOverrideWins() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("api", Long.valueOf(30));
        m.put("ram_mb", Long.valueOf(4096));
        Map<String, Object> perf = new LinkedHashMap<String, Object>();
        perf.put("tier_override", Long.valueOf(4));
        m.put("perf", perf);
        Probe p = Probe.fromMap(m);
        assertEquals(4, p.tierOverride());
        assertEquals(4, p.tier());
        perf.put("tier_override", Long.valueOf(9)); // out of range -> ignored
        assertEquals(1, Probe.fromMap(m).tier());
    }

    // ---------------- VendorHooks ----------------

    @Test
    public void vendorHooksLoadRealAsset() throws Exception {
        VendorHooks h = VendorHooks.fromJson(hooksJson());
        assertEquals(4, h.vendors().size());
        VendorHooks.Hook aml = h.find("amlogic");
        assertFalse(aml.isEmpty());
        assertEquals("Amlogic", aml.key());
        assertEquals("amlogic_remote.kl", aml.keylayout());
        assertEquals("/vendor/etc/remote.cfg", aml.remoteCfg());
        assertTrue(aml.hasQuirk("delay_bt_init"));
        assertFalse(aml.hasQuirk("nope"));
        assertEquals("/sys/class/display/mode", aml.path("display_mode"));
        assertEquals("fallback", aml.path("missing", "fallback"));
        assertEquals("{mode}hz", aml.path("display_mode_format"));
        assertTrue(h.find("NoSuchVendor").isEmpty());
        assertTrue(h.find(null).isEmpty());
        assertTrue(VendorHooks.empty().vendors().isEmpty());
        assertTrue(VendorHooks.empty().find("Amlogic").isEmpty());
        assertEquals(VendorHooks.Hook.EMPTY, VendorHooks.empty().findByHardware("x", "y"));
    }

    @Test
    public void vendorHooksByHardwarePrefix() throws Exception {
        VendorHooks h = VendorHooks.fromJson(hooksJson());
        assertEquals("Amlogic", h.findByHardware("meson8b", "").key());
        assertEquals("Amlogic", h.findByHardware(null, "g12a").key());
        assertEquals("Rockchip", h.findByHardware("rk3568", "").key());
        assertEquals("Allwinner", h.findByHardware("sun50iw9", "").key());
        assertEquals("HiSilicon", h.findByHardware("hi3798mv300", "").key());
        assertTrue(h.findByHardware("totally-unknown", "board-x").isEmpty());
        assertTrue(h.findByHardware(null, null).isEmpty());
    }

    // ---------------- Registry / Providers / Result ----------------

    private static final class FakeProvider implements Provider {
        final String id;
        final boolean available;
        final Result.Status status;
        final boolean throwOnAvailable;
        final boolean throwOnInvoke;
        int invocations;

        FakeProvider(String id, boolean available, Result.Status status) {
            this(id, available, status, false, false);
        }

        FakeProvider(String id, boolean available, Result.Status status, boolean throwOnAvailable, boolean throwOnInvoke) {
            this.id = id;
            this.available = available;
            this.status = status;
            this.throwOnAvailable = throwOnAvailable;
            this.throwOnInvoke = throwOnInvoke;
        }

        public String id() {
            return id;
        }

        public boolean isAvailable(Probe p, VendorHooks.Hook h) {
            if (throwOnAvailable) {
                throw new IllegalStateException("boom");
            }
            return available;
        }

        public Result invoke(Capability c, String action, Map<String, Object> args, Probe p, VendorHooks.Hook h) throws Exception {
            invocations++;
            if (throwOnInvoke) {
                throw new Exception("invoke-boom");
            }
            if (status == Result.Status.OK) {
                return Result.ok(id, "ok", args);
            }
            if (status == Result.Status.ERROR) {
                return Result.error(id, "err");
            }
            return Result.unsupported(id, "no");
        }
    }

    @Test
    public void registryFallsThroughChainInOrder() {
        AdapterRegistry reg = new AdapterRegistry();
        FakeProvider p1 = new FakeProvider("p1", false, Result.Status.OK);
        FakeProvider p2 = new FakeProvider("p2", true, Result.Status.UNSUPPORTED);
        FakeProvider p3 = new FakeProvider("p3", true, Result.Status.OK);
        FakeProvider p4 = new FakeProvider("p4", true, Result.Status.OK);
        reg.register(Capability.DISPLAY_MODE, p1).register(Capability.DISPLAY_MODE, p2)
                .register(Capability.DISPLAY_MODE, p3).register(Capability.DISPLAY_MODE, p4);
        assertEquals(4, reg.chain(Capability.DISPLAY_MODE).size());
        // resolve picks the first *available* provider; invoke picks the first that succeeds
        assertEquals("p2", reg.resolve(Capability.DISPLAY_MODE, Probe.minimal(28, 1024, "9", "k"), null).id());
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("k", "v");
        Result r = reg.invoke(Capability.DISPLAY_MODE, "set", args, Probe.minimal(28, 1024, "9", "k"), null);
        assertTrue(r.isOk());
        assertEquals("p3", r.provider);
        assertEquals(0, p1.invocations);
        assertEquals(1, p2.invocations);
        assertEquals(1, p3.invocations);
        assertEquals(0, p4.invocations);
    }

    @Test
    public void registryIsolatesBrokenProviders() {
        AdapterRegistry reg = new AdapterRegistry();
        reg.register(Capability.CEC, new FakeProvider("bad-avail", true, Result.Status.OK, true, false));
        reg.register(Capability.CEC, new FakeProvider("throws", true, Result.Status.OK, false, true));
        reg.register(Capability.CEC, new FakeProvider("err", true, Result.Status.ERROR));
        FakeProvider ok = new FakeProvider("ok", true, Result.Status.OK);
        reg.register(Capability.CEC, ok);
        Result r = reg.invoke(Capability.CEC, "on", null, Probe.minimal(28, 1024, "9", "k"), null);
        assertTrue(r.isOk());
        assertEquals("ok", r.provider);
        assertTrue(reg.isSupported(Capability.CEC, null, null));
        AdapterRegistry nullOnly = new AdapterRegistry();
        nullOnly.register(Capability.CEC, NullProvider.INSTANCE);
        assertFalse(nullOnly.isSupported(Capability.CEC, null, null));
    }

    @Test
    public void registryUnspportedWhenAllFail() {
        AdapterRegistry reg = new AdapterRegistry();
        Result none = reg.invoke(Capability.HDR, "get", null, null, null);
        assertEquals(Result.Status.UNSUPPORTED, none.status);
        assertEquals("registry", none.provider);
        assertEquals(NullProvider.INSTANCE, reg.resolve(Capability.HDR, null, null));
        assertFalse(reg.isSupported(Capability.HDR, null, null));
        assertTrue(reg.chain(Capability.HDR).isEmpty());
        reg.register(Capability.HDR, new FakeProvider("err", true, Result.Status.ERROR));
        Result r = reg.invoke(Capability.HDR, "get", null, null, null);
        assertEquals(Result.Status.UNSUPPORTED, r.status);
        assertTrue(r.message.contains("err"));
        Result nullCap = reg.invoke(null, "x", null, null, null);
        assertEquals(Result.Status.UNSUPPORTED, nullCap.status);
        Result np = NullProvider.INSTANCE.invoke(Capability.HDR, "x", null, null, null);
        assertEquals(Result.Status.UNSUPPORTED, np.status);
        assertEquals("NullProvider", NullProvider.INSTANCE.id());
        assertTrue(NullProvider.INSTANCE.isAvailable(null, null));
    }

    @Test
    public void registryChainIsUnmodifiable() {
        AdapterRegistry reg = new AdapterRegistry();
        reg.register(Capability.WIFI, NullProvider.INSTANCE);
        try {
            reg.chain(Capability.WIFI).clear();
            fail("chain must be unmodifiable");
        } catch (UnsupportedOperationException expected) {
            // ok
        }
    }

    @Test
    public void resultStatusesAndCapabilityEnum() {
        Result ok = Result.ok("p", "m", null);
        assertTrue(ok.isOk());
        assertEquals("p", ok.provider);
        assertEquals("m", ok.message);
        Result ok2 = Result.ok("p", null);
        assertTrue(ok2.isOk());
        assertEquals(Result.Status.ERROR, Result.error("p", "e").status);
        assertEquals(Result.Status.UNSUPPORTED, Result.unsupported("p", "u").status);
        assertEquals("other", Result.error("p", "e").withProvider("other").provider);
        assertTrue(Result.error("p", "e").toString().contains("ERROR"));
        assertEquals(15, Capability.values().length);
        for (Capability c : Capability.values()) {
            assertEquals(c, Capability.byKey(c.key()));
            assertNotNull(c.key());
        }
        assertNull(Capability.byKey("no.such"));
    }

    // ---------------- DegradationMatrix ----------------

    @Test
    public void degradationMatrixHidesMissingCapabilities() {
        Probe bare = Probe.minimal(28, 1024, "9", "k");
        assertFalse(DegradationMatrix.isSettingVisible("settings.display.mode", bare));
        assertFalse(DegradationMatrix.isSettingVisible("settings.display.hdr", bare));
        assertFalse(DegradationMatrix.isSettingVisible("settings.input.cec", bare));
        assertFalse(DegradationMatrix.isSettingVisible("settings.net.wifi", bare));
        assertTrue(DegradationMatrix.isSettingVisible("settings.display.overscan", bare));
        assertTrue(DegradationMatrix.isSettingVisible("settings.display.screensaver", bare));
        assertTrue(DegradationMatrix.isSettingVisible("unknown.key", bare));
        assertTrue(DegradationMatrix.isSettingVisible("unknown.key", null));
        assertFalse(DegradationMatrix.isSettingVisible("settings.display.mode", null));
        assertFalse(DegradationMatrix.isAvailable(null, bare));

        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("api", Long.valueOf(30));
        m.put("ram_mb", Long.valueOf(2048));
        Map<String, Object> display = new LinkedHashMap<String, Object>();
        display.put("modes", new ArrayList<Object>(Arrays.<Object>asList("1080p60")));
        display.put("hdr", new ArrayList<Object>(Arrays.<Object>asList("hdr10")));
        m.put("display", display);
        Map<String, Object> audio = new LinkedHashMap<String, Object>();
        audio.put("hdmi_passthrough", new ArrayList<Object>(Arrays.<Object>asList("ac3")));
        m.put("audio", audio);
        Map<String, Object> input = new LinkedHashMap<String, Object>();
        input.put("tif", Boolean.TRUE);
        input.put("cec", Boolean.TRUE);
        input.put("hdmi_ports", Long.valueOf(2));
        m.put("input", input);
        Map<String, Object> features = new LinkedHashMap<String, Object>();
        features.put("wifi", Boolean.TRUE);
        features.put("ethernet", Boolean.TRUE);
        m.put("features", features);
        Map<String, Object> sec = new LinkedHashMap<String, Object>();
        sec.put("avb", Boolean.TRUE);
        sec.put("verity_disablable", Boolean.TRUE);
        m.put("secboot", sec);
        Map<String, Object> dec = new LinkedHashMap<String, Object>();
        dec.put("av1", Boolean.TRUE);
        m.put("decoder", dec);
        Probe rich = Probe.fromMap(m);
        for (Capability c : Capability.values()) {
            boolean expected;
            switch (c) {
                case BLUETOOTH: expected = false; break;
                case USB_STORAGE: expected = true; break;
                case SILENT_INSTALL: case OVERSCAN: case SCREENSAVER: expected = true; break;
                default: expected = true;
            }
            assertEquals("capability " + c, expected, DegradationMatrix.isAvailable(c, rich));
        }
        assertTrue(DegradationMatrix.isSettingVisible("settings.display.mode", rich));
        assertTrue(DegradationMatrix.isSettingVisible("settings.net.bluetooth", rich) == false);
        assertTrue(DegradationMatrix.isSettingVisible("settings.dev.ota_ab", rich));
        assertTrue(DegradationMatrix.showBanner(rich));
        assertFalse(DegradationMatrix.compactHome(rich));
    }

    @Test
    public void repackRecommendationFollowsAvbRule() {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        Probe bare = Probe.fromMap(m);
        assertTrue(DegradationMatrix.repackRecommended(bare));
        assertFalse(DegradationMatrix.repackRecommended(null));
        Map<String, Object> sec = new LinkedHashMap<String, Object>();
        sec.put("avb", Boolean.TRUE);
        sec.put("verity_disablable", Boolean.FALSE);
        m.put("secboot", sec);
        assertFalse(DegradationMatrix.repackRecommended(Probe.fromMap(m)));
        sec.put("verity_disablable", Boolean.TRUE);
        assertTrue(DegradationMatrix.repackRecommended(Probe.fromMap(m)));
    }

    // ---------------- Keymap ----------------

    @Test
    public void keymapDefaultsRemapsAndXml() {
        Map<Integer, String> def = Keymap.defaults();
        assertEquals(Keymap.ACTION_SOURCE, Keymap.actionFor(def, 178));
        assertEquals(Keymap.ACTION_SOURCE, Keymap.actionFor(def, 170));
        assertEquals(Keymap.ACTION_APPS, Keymap.actionFor(def, 82));
        assertEquals(Keymap.ACTION_SETTINGS, Keymap.actionFor(def, 165));
        assertNull(Keymap.actionFor(def, 3));
        assertNull(Keymap.actionFor(null, 178));

        Map<Integer, String> remaps = Keymap.parseRemaps("178=none;82=settings;bad;=x;55=");
        assertEquals(2, remaps.size());
        assertEquals("none", remaps.get(Integer.valueOf(178)));
        assertEquals("settings", remaps.get(Integer.valueOf(82)));
        assertTrue(Keymap.parseRemaps(null).isEmpty());
        assertTrue(Keymap.parseRemaps("").isEmpty());
        String ser = Keymap.serialize(remaps);
        assertEquals(remaps, Keymap.parseRemaps(ser));
        Map<Integer, String> eff = Keymap.effective(remaps);
        assertEquals("none", eff.get(Integer.valueOf(178)));
        assertEquals("settings", eff.get(Integer.valueOf(82)));
        assertEquals(Keymap.ACTION_SETTINGS, eff.get(Integer.valueOf(165)));
        assertEquals(Keymap.defaults(), Keymap.effective(null));

        String xml = "<keylayout><key code=\"KEYCODE_TV_INPUT\" action=\"source\"/>"
                + "<key code=\"KEYCODE_INFO\" action=\"settings\"/>"
                + "<key code=\"KEYCODE_UNKNOWN\" action=\"x\"/>"
                + "<key code=\"KEYCODE_MENU\"/></keylayout>";
        Map<Integer, String> fromXml = Keymap.parseKeymapXml(xml);
        assertEquals(2, fromXml.size());
        assertEquals("source", fromXml.get(Integer.valueOf(178)));
        assertEquals("settings", fromXml.get(Integer.valueOf(165)));
        assertTrue(Keymap.parseKeymapXml(null).isEmpty());
        assertTrue(Keymap.parseKeymapXml("<key").isEmpty());
    }

    // ---------------- Sanitize ----------------

    @Test
    public void sanitizeHashesAndMasks() throws Exception {
        String h1 = Sanitize.hashId("aa:bb:cc:dd:ee:ff");
        String h2 = Sanitize.hashId("aa:bb:cc:dd:ee:ff");
        assertEquals(h1, h2);
        assertEquals(8, h1.length());
        assertTrue(h1.matches("[0-9a-f]{8}"));
        assertEquals(4, Sanitize.hashPrefix("x", 4).length());
        assertEquals("unknown", Sanitize.hashId(null));
        assertEquals("unknown", Sanitize.hashId(""));
        assertEquals("AA:BB:**:**:EE:FF", Sanitize.maskMac("AA:BB:CC:DD:EE:FF"));
        assertEquals(Sanitize.hashId("weird"), Sanitize.maskMac("weird"));
        assertEquals("unknown", Sanitize.maskMac(null));
        assertEquals("616263", Sanitize.hex("abc".getBytes("UTF-8")));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Sanitize.hex(Sanitize.sha256("abc".getBytes("UTF-8"))));
    }

    // ---------------- Fuzz: random probes never crash ----------------

    private static Object randomValue(Random r, int depth) {
        int k = r.nextInt(depth <= 0 ? 6 : 8);
        switch (k) {
            case 0: return null;
            case 1: return Boolean.valueOf(r.nextBoolean());
            case 2: return Long.valueOf(r.nextInt(5) - 1);
            case 3: return Double.valueOf(r.nextGaussian() * 1000);
            case 4: return randomString(r);
            case 5: return "1080p60";
            case 6: {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                int n = r.nextInt(6);
                for (int i = 0; i < n; i++) {
                    m.put(randomKey(r), randomValue(r, depth - 1));
                }
                return m;
            }
            default: {
                List<Object> l = new ArrayList<Object>();
                int n = r.nextInt(4);
                for (int i = 0; i < n; i++) {
                    l.add(r.nextInt(3) == 0 ? randomString(r) : Boolean.valueOf(r.nextBoolean()));
                }
                return l;
            }
        }
    }

    private static final String[] KEYS = {"soc", "vendor", "model", "api", "ram_mb", "decoder", "audio",
            "hdmi_passthrough", "pcm_channels", "display", "modes", "hdr", "input", "tif", "cec", "hdmi_ports",
            "storage", "sd_boot", "usb_boot", "emmc", "secboot", "avb", "verity_disablable", "perf",
            "tier", "tier_override", "features", "wifi", "bluetooth", "ethernet", "h264", "hevc", "av1",
            "max_4k60", "kernel", "android", "unknown_key"};

    private static String randomKey(Random r) {
        return KEYS[r.nextInt(KEYS.length)];
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    private static String randomString(Random r) {
        String[] pool = {"", "Amlogic", "Rockchip", "h264", "ac3", "1080p60", "../../etc/passwd",
                "\u4e2d\u6587", repeat('x', r.nextInt(40)), "null", "123"};
        return pool[r.nextInt(pool.length)];
    }

    @Test
    public void randomProbesNeverCrashAnyCoreApi() throws Exception {
        VendorHooks hooks = VendorHooks.fromJson(hooksJson());
        AdapterRegistry empty = new AdapterRegistry();
        String[] settingKeys = {"settings.display.mode", "settings.display.hdr", "settings.display.overscan",
                "settings.display.screensaver", "settings.audio.passthrough", "settings.input.source",
                "settings.input.cec", "settings.net.wifi", "settings.net.ethernet", "settings.net.bluetooth",
                "settings.storage.usb", "settings.dev.ota_ab", "launcher.banner", "no.such.setting"};
        Random r = new Random(50000L);
        for (int iter = 0; iter < 3000; iter++) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            int fields = 1 + r.nextInt(8);
            for (int i = 0; i < fields; i++) {
                m.put(randomKey(r), randomValue(r, 3));
            }
            Probe p = Probe.fromMap(m);
            String json = p.toJson();
            Probe p2 = Probe.fromJson(json);
            assertEquals("vendor roundtrip", p.socVendor(), p2.socVendor());
            int tier = p.tier();
            assertTrue("tier out of range: " + tier, tier >= 1 && tier <= 4);
            p.keys();
            p.decoder("h264");
            p.audioPassthrough();
            p.displayModes();
            p.hdrModes();
            p.tif();
            p.cec();
            p.hdmiPorts();
            p.sdBoot();
            p.usbBoot();
            p.avb();
            p.verityDisablable();
            p.pcmChannels();
            p.androidRelease();
            p.kernel();
            p.socModel();
            p.ramMb();
            VendorHooks.Hook hook = r.nextBoolean() ? hooks.find(p.socVendor()) : hooks.findByHardware(p.socModel(), p.kernel());
            for (Capability c : Capability.values()) {
                DegradationMatrix.isAvailable(c, p);
                empty.resolve(c, p, hook);
                Result res = empty.invoke(c, "get", null, p, hook);
                assertEquals(Result.Status.UNSUPPORTED, res.status);
            }
            for (String k : settingKeys) {
                DegradationMatrix.isSettingVisible(k, p);
            }
            DegradationMatrix.repackRecommended(p);
            DegradationMatrix.compactHome(p);
            DegradationMatrix.showBanner(p);
            TierCalculator.tier(p);
            Keymap.effective(Keymap.parseRemaps(randomString(r)));
            Keymap.parseKeymapXml("<key code=\"" + randomString(r) + "\" action=\"" + randomString(r) + "\"/>");
            Sanitize.maskMac(randomString(r));
            Sanitize.hashId(randomString(r));
        }
    }

    @Test
    public void enumMapSanityForAllCapabilities() {
        AdapterRegistry reg = new AdapterRegistry();
        for (Capability c : Capability.values()) {
            reg.register(c, NullProvider.INSTANCE);
            // NullProvider terminates the chain: registered but never "supported"
            assertFalse(reg.isSupported(c, Probe.minimal(28, 1024, "9", "k"), null));
        }
        EnumMap<Capability, Integer> counts = new EnumMap<Capability, Integer>(Capability.class);
        for (Capability c : Capability.values()) {
            counts.put(c, Integer.valueOf(reg.chain(c).size()));
            assertEquals(Integer.valueOf(1), counts.get(c));
        }
    }
}