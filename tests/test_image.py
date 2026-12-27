#!/usr/bin/env python3
"""Tests for the itv-image system image builder (synthetic ext4 / GPT fixtures only)."""
import json
import os
import shutil
import struct
import sys
import tempfile
import unittest
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "android" / "tools" / "itv"
for p in ("common", "repack", "image"):
    sys.path.insert(0, str(TOOLS / p))

import itv_emu_verify  # noqa: E402
import itv_image  # noqa: E402
import itv_repack  # noqa: E402
from itv_common import sha256_file  # noqa: E402

HAVE_MKE2FS = all(shutil.which(t) for t in ("mke2fs", "debugfs", "e2fsck", "dumpe2fs"))


def build_ext4_fixture(root, size_mb=24, launcher=True):
    """Minimal AOSP-like system ext4: /system/<app,priv-app,etc,media,build.prop>."""
    root = Path(root)
    sysroot = root / "root" / "system"
    for d in ("priv-app/StockLauncher", "priv-app/FallbackHome", "priv-app/KeepApp", "app/Browser",
              "etc/init", "etc/permissions", "media", "usr/keylayout"):
        (sysroot / d).mkdir(parents=True, exist_ok=True)
    (sysroot / "build.prop").write_text(
        "ro.build.version.sdk=28\nro.build.fingerprint=AOSP/test/fixture:9/OPEN/1:userdebug/test-keys\n", encoding="utf-8")
    if launcher:
        (sysroot / "priv-app/StockLauncher/StockLauncher.apk").write_bytes(b"stock-launcher")
    (sysroot / "priv-app/FallbackHome/FallbackHome.apk").write_bytes(b"fallback-home")
    (sysroot / "priv-app/KeepApp/KeepApp.apk").write_bytes(b"keep")
    (sysroot / "app/Browser/Browser.apk").write_bytes(b"browser")
    (sysroot / "media/bootanimation.zip").write_text("stock-bootanim", encoding="utf-8")
    img = root / "base.img"
    with open(img, "wb") as f:
        f.truncate(size_mb * 1024 * 1024)
    rc = os.system("mke2fs -q -t ext4 -d %s %s >/dev/null 2>&1" % (root / "root", img))
    if rc != 0:
        raise RuntimeError("mke2fs failed")
    return img


def wrap_gpt(ext4_path, out_path, pre_bytes=1024 * 1024):
    """Wrap an ext4 file into a minimal GPT disk image with one partition named 'system'."""
    data = Path(ext4_path).read_bytes()
    first_lba = pre_bytes // 512
    last_lba = first_lba + len(data) // 512 - 1
    total = pre_bytes + len(data)
    with open(out_path, "wb") as f:
        f.truncate(total)
        f.seek(0)
        mbr = bytearray(512)
        mbr[510:512] = b"\x55\xaa"
        f.write(mbr)
        hdr = bytearray(512)
        hdr[0:8] = b"EFI PART"
        struct.pack_into("<Q", hdr, 72, 2)      # entries_lba
        struct.pack_into("<I", hdr, 80, 128)    # entry count
        struct.pack_into("<I", hdr, 84, 128)    # entry size
        f.write(hdr)
        entries = bytearray(128 * 128)
        e = bytearray(128)
        e[0:16] = b"\x01" * 16
        struct.pack_into("<QQ", e, 32, first_lba, last_lba)
        e[56:56 + 12] = "system".encode("utf-16-le")
        entries[0:128] = e
        f.write(entries)
        f.seek(pre_bytes)
        f.write(data)
    return out_path


def make_apks(dir_path, names=None, size=4096):
    d = Path(dir_path)
    d.mkdir(parents=True, exist_ok=True)
    for n in (names or itv_image.MAIN_SUITE):
        (d / (n + ".apk")).write_bytes((n.encode() * (size // len(n) + 1))[:size])
    return d


@unittest.skipUnless(HAVE_MKE2FS, "e2fsprogs not installed")
class ContainerTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="itv_image_test_"))

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_detect_raw_ext4(self):
        img = build_ext4_fixture(self.tmp / "f")
        c = itv_image.detect_container(img)
        self.assertEqual(c["kind"], "raw_ext4")
        self.assertEqual(c["offset"], 0)
        self.assertEqual(c["length"], img.stat().st_size)

    def test_detect_gpt_system_partition(self):
        img = build_ext4_fixture(self.tmp / "f")
        disk = wrap_gpt(img, self.tmp / "disk.img")
        c = itv_image.detect_container(disk)
        self.assertEqual(c["kind"], "gpt")
        self.assertEqual(c["offset"], 1024 * 1024)
        self.assertEqual(c["length"], img.stat().st_size)
        self.assertEqual(c["partition"]["name"], "system")

    def test_privapp_filter_and_fr13_constants(self):
        filtered = itv_image.filter_privapp_permissions([
            "android.permission.INTERNET", "android.permission.WRITE_SECURE_SETTINGS",
            "android.permission.INSTALL_PACKAGES", "android.permission.REBOOT",
            "android.permission.WAKE_LOCK", "android.permission.PACKAGE_USAGE_STATS"])
        self.assertEqual(filtered, ["android.permission.INSTALL_PACKAGES",
                                    "android.permission.REBOOT",
                                    "android.permission.PACKAGE_USAGE_STATS",
                                    "android.permission.WRITE_SECURE_SETTINGS"])
        self.assertIn("com.android.calculator2", itv_image.FR13_REMOVE_PKGS)
        self.assertNotIn("com.android.settings", itv_image.FR13_REMOVE_PKGS)
        self.assertNotIn("com.android.providers.contacts", itv_image.FR13_REMOVE_PKGS)
        # docs/image.md promises SdkSetup stays on the image for first-boot provisioning
        self.assertNotIn("com.android.sdksetup", itv_image.FR13_REMOVE_PKGS)
        self.assertNotIn("SdkSetup", itv_image.FR13_REMOVE_DIRS)
        xml = itv_image.build_default_permissions_xml([
            {"package": "org.itv.ota", "permissions": ["android.permission.READ_EXTERNAL_STORAGE",
                                                        "android.permission.INTERNET"]}])
        self.assertIn('package="org.itv.ota"', xml)
        self.assertIn("READ_EXTERNAL_STORAGE", xml)
        self.assertNotIn("INTERNET", xml)
        self.assertIsNone(itv_image.build_default_permissions_xml(
            [{"package": "org.itv.store", "permissions": ["android.permission.INTERNET"]}]))

    def test_reject_unknown_container(self):
        bad = self.tmp / "bad.img"
        bad.write_bytes(b"\x00" * 8192)
        with self.assertRaises(itv_image.ImageError) as cm:
            itv_image.detect_container(bad)
        self.assertEqual(cm.exception.code, "E_NOT_EXT4")


@unittest.skipUnless(HAVE_MKE2FS, "e2fsprogs not installed")
class BuildTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="itv_image_build_"))
        self.apks = make_apks(self.tmp / "apks")
        self.bootanim = self.tmp / "bootanimation.zip"
        self.bootanim.write_bytes(b"PK\x03\x04itv-boot-animation")
        self.init_rc = self.tmp / "init.itv.rc"
        self.init_rc.write_text("on post-fs-data\n    mkdir /data/itv 0770 system system\n", encoding="utf-8")
        self.kl_dir = self.tmp / "keylayout"
        self.kl_dir.mkdir()
        (self.kl_dir / "Vendor_0001_Product_0001.kl").write_text("key 103 DPAD_CENTER\n", encoding="utf-8")

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def _build(self, base, out="out", **kw):
        return itv_image.build(base, self.apks, self.tmp / out, "5.0.0", "x86_64", self.bootanim,
                               self.init_rc, self.kl_dir, **kw)

    def test_raw_ext4_image_complete(self):
        base = build_ext4_fixture(self.tmp / "f")
        m = self._build(base)
        out_img = self.tmp / "out" / "itv-5.0.0-x86_64-user-system.img"
        self.assertTrue(out_img.is_file())
        self.assertEqual(out_img.stat().st_size, base.stat().st_size)
        self.assertEqual(m["container"]["kind"], "raw_ext4")
        self.assertEqual(m["image_sha256"], sha256_file(out_img))
        self.assertEqual(sorted(r["dir"] for r in m["removed"]),
                         ["/system/app/Browser", "/system/priv-app/StockLauncher"])
        self.assertIn("/system/priv-app/FallbackHome", [k["dir"] for k in m["home_apps_kept"]])
        self.assertEqual(m["verification"]["e2fsck"], "clean")
        self.assertEqual(m["verification"]["injected_verified"], len(m["injected"]))
        # kinds injected: 7 apks + bootanim + init + keylayout + build.prop
        kinds = sorted(i["kind"] for i in m["injected"])
        self.assertEqual(kinds, sorted(["priv-app"] * 7 + ["bootanimation", "init", "keylayout", "props"]))

        # independently inspect the produced image
        e = itv_repack.Ext4(out_img)
        priv = [n for n, _, _ in e.ls("/system/priv-app")]
        self.assertNotIn("StockLauncher", priv)
        self.assertIn("FallbackHome", priv)
        self.assertIn("KeepApp", priv)
        self.assertNotIn("Browser", [n for n, _, _ in e.ls("/system/app")])
        for app_id in itv_image.MAIN_SUITE:
            data = e.cat("/system/priv-app/%s/%s.apk" % (app_id, app_id))
            self.assertEqual(data, (self.apks / (app_id + ".apk")).read_bytes())
        self.assertEqual(e.cat("/system/media/bootanimation.zip"), self.bootanim.read_bytes())
        self.assertEqual(e.cat("/system/etc/init/init.itv.rc"), self.init_rc.read_bytes())
        self.assertTrue(e.exists("/system/usr/keylayout/Vendor_0001_Product_0001.kl"))
        prop = e.cat("/system/build.prop").decode()
        for k, v in m["props"].items():
            self.assertIn("%s=%s" % (k, v), prop)
        self.assertIn("ro.build.fingerprint=AOSP/test/fixture:9/OPEN/1:userdebug/test-keys", prop)
        self.assertEqual(e.fsck()[0], 0)
        # every new dir/file must carry the stock SELinux label (enforcing Android denies priv_app unlabeled files)
        want = (itv_image.SELINUX_LABEL + "\0").encode()
        self.assertEqual(m["verification"]["selinux_label"], itv_image.SELINUX_LABEL)
        self.assertEqual(m["verification"]["selinux_labels_verified"], len(m["verification"]["labeled_paths"]))
        # 7 dirs + 7 apks + bootanimation/init/keylayout + build.prop (fixture APKs are not real APKs -> no permissions xml)
        self.assertEqual(len(m["verification"]["labeled_paths"]), 7 * 2 + 4)
        for path in m["verification"]["labeled_paths"]:
            self.assertEqual(itv_image.xattr_bytes(e, path), want, path)
        self.assertEqual(itv_image.xattr_bytes(e, "/system/build.prop"), want)
        self.assertTrue((self.tmp / "out" / "CHANGELOG.md").is_file())
        self.assertTrue((self.tmp / "out" / "FLASH.txt").is_file())
        cm = (self.tmp / "out" / "CHANGELOG.md").read_text(encoding="utf-8")
        self.assertIn("StockLauncher", cm)
        self.assertIn("ro.itv.version=5.0.0", cm)
        self.assertIn("fastboot flash system", (self.tmp / "out" / "FLASH.txt").read_text(encoding="utf-8"))

    def test_gpt_container_keeps_outer_bytes(self):
        base = build_ext4_fixture(self.tmp / "f")
        disk = wrap_gpt(base, self.tmp / "disk.img")
        m = self._build(disk, out="out_gpt")
        out_img = self.tmp / "out_gpt" / "itv-5.0.0-x86_64-user-system.img"
        self.assertEqual(m["container"]["kind"], "gpt")
        self.assertEqual(out_img.stat().st_size, disk.stat().st_size)
        a = disk.read_bytes()
        b = out_img.read_bytes()
        self.assertEqual(a[:1024 * 1024], b[:1024 * 1024])            # GPT + headers untouched
        self.assertEqual(a[-4096:], b[-4096:])
        part = self.tmp / "part.ext4"
        itv_image.copy_range(out_img, part, 1024 * 1024, m["container"]["length"])
        e = itv_repack.Ext4(part)
        self.assertIn("ITVLauncher", [n for n, _, _ in e.ls("/system/priv-app")])
        self.assertEqual(e.fsck()[0], 0)

    def test_missing_apk_rejected(self):
        base = build_ext4_fixture(self.tmp / "f")
        (self.apks / "ITVOta.apk").unlink()
        with self.assertRaises(itv_image.ImageError) as cm:
            self._build(base)
        self.assertEqual(cm.exception.code, "E_INPUT")

    def test_not_ext4_rejected(self):
        bad = self.tmp / "bad.img"
        bad.write_bytes(b"\x00" * 8192)
        with self.assertRaises(itv_image.ImageError) as cm:
            self._build(bad)
        self.assertEqual(cm.exception.code, "E_NOT_EXT4")

    def test_no_launcher_rejected(self):
        base = build_ext4_fixture(self.tmp / "f", launcher=False)
        with self.assertRaises(itv_image.ImageError) as cm:
            self._build(base)
        self.assertEqual(cm.exception.code, "E_NO_LAUNCHER")

    def test_no_space_rejected(self):
        base = build_ext4_fixture(self.tmp / "small", size_mb=8)
        big = make_apks(self.tmp / "big_apks", size=10 * 1024 * 1024)
        with self.assertRaises(itv_image.ImageError) as cm:
            itv_image.build(base, big, self.tmp / "out_small", "5.0.0", "x86_64", self.bootanim,
                            self.init_rc, self.kl_dir)
        self.assertEqual(cm.exception.code, "E_NO_SPACE")
        self.assertFalse((self.tmp / "out_small" / "itv-5.0.0-x86_64-user-system.img").exists())


class ProfilesTest(unittest.TestCase):
    def test_all_socs_have_profiles(self):
        profs = itv_image.build_profiles(ROOT / "android/device/itv/channels.json", ROOT / "android/device/itv")
        channels = json.loads((ROOT / "android/device/itv/channels.json").read_text(encoding="utf-8"))
        self.assertEqual(len(profs), len(channels["socs"]))
        by = {(p["vendor"].lower(), p["soc"]): p for p in profs}
        p = by[("amlogic", "s905x4")]
        self.assertEqual(p["props"]["ro.itv.soc"], "s905x4")
        self.assertEqual(p["props"]["ro.itv.vendor"], "Amlogic")
        self.assertEqual(p["props"]["ro.itv.tier"], "T1")
        self.assertEqual(p["aosp_lunch"], "itv_s905x4-user")
        self.assertEqual(p["image_status"], "requires_vendor_bsp")
        self.assertTrue(p["device_mk"].endswith("itv_s905x4.mk"))


class HomeFocusParseTest(unittest.TestCase):
    def test_focused_node_text_from_child_and_none(self):
        xml = ('<?xml version="1.0"?><hierarchy rotation="0">'
               '<node class="android.widget.LinearLayout" focused="true" text="">'
               '<node class="android.widget.TextView" text="升级" focused="false"/></node>'
               '<node class="android.widget.TextView" text="商店" focused="false"/></hierarchy>')
        self.assertEqual(["LinearLayout:升级"], itv_emu_verify.parse_focus_texts(xml))
        self.assertEqual([], itv_emu_verify.parse_focus_texts(
            '<hierarchy><node class="android.view.View" focused="false"/></hierarchy>'))
        self.assertEqual([], itv_emu_verify.parse_focus_texts(""))
        self.assertEqual(["TextView:全部应用"], itv_emu_verify.parse_focus_texts(
            '<hierarchy><node class="android.widget.TextView" text="全部应用" focused="true"/></hierarchy>'))


class Fr13RemovalTest(unittest.TestCase):
    class FakeExt4:
        tree = {
            "/system/app": [("WeirdCalcFolder", "040755", 0), ("Provision", "040755", 0)],
            "/system/app/WeirdCalcFolder": [("calc.apk", "100644", 0)],
            "/system/app/Provision": [("prov.apk", "100644", 0)],
        }

        def ls(self, p):
            return self.tree.get(p, [])

        def dump(self, src, dst):
            Path(dst).write_bytes(b"apk")
            return True

    def test_package_name_match_catches_renamed_dir_and_keeps_system(self):
        orig = itv_image.apk_info
        calls = {"n": 0}

        def info(p, b):
            calls["n"] += 1
            return {"package": "com.android.calculator2" if calls["n"] == 1 else "com.android.provision",
                    "permissions": []}
        tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, tmp, True)
        itv_image.apk_info = info
        try:
            found = itv_image.find_fr13_dirs(self.FakeExt4(), tmp, Path("/bt"))
        finally:
            itv_image.apk_info = orig
        self.assertEqual(["/system/app/WeirdCalcFolder"], [f["dir"] for f in found])
        self.assertEqual("com.android.calculator2", found[0]["package"])


class UiXmlHelpersTest(unittest.TestCase):
    XML = ('<hierarchy><node text="商店" bounds="[10,20][110,120]"/>'
           '<node text="系统更新" bounds="[200,300][400,340]"/>'
           '<node text="按 OK 打开" bounds="[0,0][50,50]"/></hierarchy>')

    def test_exact_and_prefix_matching(self):
        self.assertTrue(itv_emu_verify.xml_has_text(self.XML, "商店", exact=True))
        self.assertFalse(itv_emu_verify.xml_has_text(self.XML, "商", exact=True))
        self.assertTrue(itv_emu_verify.xml_has_text(self.XML, "按 OK", exact=False))
        self.assertEqual([(60, 70)], itv_emu_verify.find_text_centers(self.XML, "商店"))
        self.assertEqual([(300, 320)], itv_emu_verify.find_text_centers(self.XML, "系统", exact=False))
        self.assertEqual([], itv_emu_verify.find_text_centers(self.XML, "不存在"))


class EmuVerifyHelpersTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="itv_emu_helpers_"))

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_component_is_accepts_abbreviated_and_full(self):
        c = itv_emu_verify.component_is
        self.assertTrue(c("org.itv.launcher/.HomeActivity", "org.itv.launcher", "HomeActivity"))
        self.assertTrue(c("org.itv.launcher/org.itv.launcher.HomeActivity", "org.itv.launcher", "HomeActivity"))
        self.assertFalse(c("com.android.settings/.Settings", "org.itv.launcher", "HomeActivity"))
        self.assertFalse(c("", "org.itv.launcher", "HomeActivity"))

    def _png(self, name, w, h, pixel):
        raw = b"".join(b"\x00" + b"".join(pixel(x, y) for x in range(w)) for y in range(h))
        def chunk(t, b):
            return struct.pack(">I", len(b)) + t + b + struct.pack(">I", zlib.crc32(t + b) & 0xffffffff)
        png = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
               + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
        path = self.tmp / name
        path.write_bytes(png)
        return path

    def test_png_stats_separates_blank_screen_from_ui(self):
        black = self._png("black.png", 64, 36, lambda x, y: b"\x00\x00\x00")
        self.assertTrue(itv_emu_verify.is_blank(itv_emu_verify.png_stats(black)))
        navy = self._png("navy.png", 64, 36, lambda x, y: bytes((11, 18, 32)))
        self.assertTrue(itv_emu_verify.is_blank(itv_emu_verify.png_stats(navy)))
        ui = self._png("ui.png", 64, 36, lambda x, y: bytes((240, 244, 248)) if (y % 3 == 0 and x % 2 == 0)
                       else (bytes((32, 160, 140)) if y % 5 == 0 else bytes((11, 18, 32))))
        st = itv_emu_verify.png_stats(ui)
        self.assertGreaterEqual(st["colors"], 3)
        self.assertFalse(itv_emu_verify.is_blank(st))


if __name__ == "__main__":
    unittest.main()