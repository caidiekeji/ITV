#!/usr/bin/env python3
"""Tests for the lane-B repack engine and the signed OTA packer (synthetic fixtures only)."""
import json
import os
import shutil
import struct
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "android" / "tools" / "itv"
for p in ("common", "repack", "ota"):
    sys.path.insert(0, str(TOOLS / p))

import itv_ota_pack  # noqa: E402
import itv_repack  # noqa: E402
from itv_common import sha256_file  # noqa: E402

HAVE_MKE2FS = shutil.which("mke2fs") is not None and shutil.which("debugfs") is not None
APK_DIR = ROOT / "out" / "apk"


def build_fixture(root, size_mb=14, tree=None):
    root = Path(root)
    sysroot = root / "root" / "system"
    for d in ("priv-app/Launcher3", "priv-app/AdSdk", "app/KeepApp", "etc/permissions", "usr/keylayout",
              "etc/init"):
        (sysroot / d).mkdir(parents=True, exist_ok=True)
    (sysroot / "build.prop").write_text("ro.build.version.sdk=28\nro.product.model=StockBox\n", encoding="utf-8")
    (sysroot / "priv-app/Launcher3/Launcher3.apk").write_bytes(b"launcher3")
    (sysroot / "priv-app/AdSdk/AdSdk.apk").write_bytes(b"ads")
    (sysroot / "app/KeepApp/KeepApp.apk").write_bytes(b"keep")
    (sysroot / "etc/permissions/old.xml").write_text("<permissions/>", encoding="utf-8")
    if tree:
        tree(sysroot)
    img = root / "stock_raw.img"
    with open(img, "wb") as f:
        f.truncate(size_mb * 1024 * 1024)
    rc = os.system("mke2fs -q -t ext4 -d %s %s >/dev/null 2>&1" % (root / "root", img))
    if rc != 0:
        raise RuntimeError("mke2fs failed")
    return img


def base_recipe(tmp, img):
    perms = Path(tmp) / "perms.xml"
    perms.write_text('<permissions><privapp-permissions package="org.itv.launcher">'
                     '<permission name="android.permission.INSTALL_PACKAGES"/></privapp-permissions></permissions>\n')
    kl = Path(tmp) / "Vendor_0001_Product_0001.kl"
    kl.write_text("key 103 DPAD_CENTER\n")
    return {
        "soc": "s905x4", "input": str(img), "verity": "keep",
        "remove": ["com.*.adsdk", "AdSdk"],
        "disable_launcher": ["com.android.launcher3", "Launcher3"],
        "inject": {"priv_app": [], "permissions_xml": str(perms)},
        "keylayout": str(kl),
        "prop_overrides": {"ro.build.version.sdk": "28", "ro.itv.os": "5.0"},
        "init_delay": ["vendor.adsdk"],
    }


class SparseCodecTest(unittest.TestCase):
    def test_roundtrip_mixed_blocks(self):
        blk = b"\x00" * 4096
        raw = blk * 3 + b"A" * 4096 + blk + b"B" * 4096 + blk * 2
        sparse = itv_repack.raw_to_sparse(raw, 4096)
        self.assertTrue(itv_repack.is_sparse(sparse))
        back, blk_sz = itv_repack.sparse_to_raw(sparse)
        self.assertEqual(blk_sz, 4096)
        self.assertEqual(back, raw)

    def test_roundtrip_random(self):
        raw = os.urandom(4096 * 5) + b"\x00" * 4096 * 4 + os.urandom(4096)
        self.assertEqual(itv_repack.sparse_to_raw(itv_repack.raw_to_sparse(raw))[0], raw)

    def test_bad_sparse_rejected(self):
        with self.assertRaises(itv_repack.RepackError):
            itv_repack.sparse_to_raw(b"\x00" * 28)

    def test_not_ext4_rejected(self):
        with tempfile.TemporaryDirectory() as td:
            bad = Path(td) / "x.img"
            bad.write_bytes(b"\x00" * 8192)
            rec = base_recipe(td, bad)
            with self.assertRaises(itv_repack.RepackError) as cm:
                itv_repack.repack(rec, {}, Path(td) / "out")
            self.assertEqual(cm.exception.code, "E_NOT_EXT4")
            self.assertFalse((Path(td) / "out").exists())


@unittest.skipUnless(HAVE_MKE2FS, "e2fsprogs not installed")
class RepackTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="itv_repack_test_"))

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_full_repack_sparse_output(self):
        img = build_fixture(self.tmp / "fixture")
        rec = base_recipe(self.tmp, img)
        launcher = APK_DIR / "ITVLauncher.apk"
        if launcher.is_file():
            rec["inject"]["priv_app"] = [str(launcher)]
        out = self.tmp / "out"
        manifest = itv_repack.repack(rec, {}, out)
        self.assertEqual(manifest["output_format"], "sparse")
        self.assertTrue((out / "itv_s905x4_system.img").is_file())
        self.assertTrue((out / "restore_stock.json").is_file())
        self.assertTrue((out / "FLASH.txt").is_file())
        removed_dirs = [r["dir"] for r in manifest["removed"]]
        self.assertIn("/system/priv-app/AdSdk", removed_dirs)
        self.assertIn("/system/priv-app/Launcher3", removed_dirs)
        kept = [a["dir"] for a in manifest["analysis"] if a["action"] == "keep"]
        self.assertIn("/system/app/KeepApp", kept)
        self.assertEqual(manifest["input_sha256"], sha256_file(img))
        self.assertEqual(manifest["output_sha256"], sha256_file(out / "itv_s905x4_system.img"))
        # inspect the produced image independently
        raw, _ = itv_repack.sparse_to_raw((out / "itv_s905x4_system.img").read_bytes())
        check = self.tmp / "check.raw"
        check.write_bytes(raw)
        e = itv_repack.Ext4(check)
        names = [n for n, _, _ in e.ls("/system/priv-app")]
        self.assertNotIn("AdSdk", names)
        self.assertNotIn("Launcher3", names)
        self.assertIn("KeepApp", [n for n, _, _ in e.ls("/system/app")])
        prop = e.cat("/system/build.prop").decode()
        self.assertIn("ro.itv.os=5.0", prop)
        self.assertIn("ro.product.model=StockBox", prop)
        self.assertTrue(e.exists("/system/usr/keylayout/Vendor_0001_Product_0001.kl"))
        self.assertTrue(e.exists("/system/etc/permissions/privapp-permissions-itv.xml"))
        self.assertTrue(e.exists("/system/etc/init/itv_delay.rc"))
        self.assertEqual(e.fsck()[0], 0)
        if launcher.is_file():
            data = e.cat("/system/priv-app/ITVLauncher/ITVLauncher.apk")
            self.assertEqual(len(data), launcher.stat().st_size)
            self.assertEqual(data, launcher.read_bytes())

    def test_aapt2_package_name_match(self):
        """Removal by package name requires reading real APK metadata (no dir-name hint)."""
        launcher = APK_DIR / "ITVLauncher.apk"
        if not launcher.is_file():
            self.skipTest("APK not built")
        def tree(sysroot):
            d = sysroot / "priv-app/VendorHome"
            d.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(launcher, d / "VendorHome.apk")
        img = build_fixture(self.tmp / "fixture2", tree=tree)
        rec = base_recipe(self.tmp, img)
        rec["remove"] = ["org.itv.launcher"]  # package name only; directory name is VendorHome
        rec["disable_launcher"] = []
        m = itv_repack.repack(rec, {}, self.tmp / "out2")
        removed = [r for r in m["removed"] if r["dir"] == "/system/priv-app/VendorHome"]
        self.assertEqual(len(removed), 1, m["analysis"])
        self.assertEqual(removed[0]["package"], "org.itv.launcher")
        self.assertIn("org.itv.launcher", [a["package"] for a in m["analysis"]])

    def test_verity_locked_leaves_no_artifacts(self):
        img = build_fixture(self.tmp / "fixture3")
        rec = base_recipe(self.tmp, img)
        rec["verity"] = "disable_if_possible"
        out = self.tmp / "out3"
        with self.assertRaises(itv_repack.RepackError) as cm:
            itv_repack.repack(rec, {"verity_mode": "enforcing"}, out)
        self.assertEqual(cm.exception.code, "E_VERITY_LOCKED")
        self.assertFalse(out.exists())

    def test_output_size_preserved_and_raw_output(self):
        img = build_fixture(self.tmp / "fixture4")
        rec = base_recipe(self.tmp, img)
        out = self.tmp / "out4"
        m = itv_repack.repack(rec, {}, out, image_format="raw")
        self.assertEqual(m["output_format"], "raw")
        self.assertEqual((out / "itv_s905x4_system.img").stat().st_size, img.stat().st_size)

    def test_injection_too_large_fails_cleanly(self):
        img = build_fixture(self.tmp / "fixture5", size_mb=12)
        rec = base_recipe(self.tmp, img)
        big = self.tmp / "Big.apk"
        big.write_bytes(os.urandom(20 * 1024 * 1024))
        rec["inject"]["priv_app"] = [str(big)]
        out = self.tmp / "out5"
        with self.assertRaises(itv_repack.RepackError) as cm:
            itv_repack.repack(rec, {}, out)
        self.assertIn(cm.exception.code, ("E_WRITE", "E_VERIFY"))
        self.assertFalse((out / "itv_s905x4_system.img").exists())


class OtaPackTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="itv_ota_test_"))
        self.key = ROOT / "keys" / "itv_ota_private.pem"
        self.pub = ROOT / "keys" / "itv_ota_public.pem"
        self.payloads = []
        for name, data in (("a.apk", b"apk-a" * 100), ("b.apk", b"apk-b" * 100)):
            p = self.tmp / name
            p.write_bytes(data)
            self.payloads.append(p)

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def pack(self, out_name="ota.zip", **kw):
        args = dict(kind="app", version_name="5.0.1", version_code=50001, rollback_index=2,
                    patch_date="2026-12-01", notes="test", key_path=str(self.key),
                    payload_paths=[str(p) for p in self.payloads], out_path=str(self.tmp / out_name))
        args.update(kw)
        return itv_ota_pack.pack(**args)

    def test_pack_and_verify(self):
        info = self.pack()
        res = itv_ota_pack.verify(info["path"], str(self.pub))
        self.assertTrue(res["ok"], res)
        m = res["manifest"]
        self.assertEqual(m["kind"], "app")
        self.assertEqual(m["version_code"], 50001)
        self.assertEqual(m["rollback_index"], 2)
        self.assertEqual(m["patch_date"], "2026-12-01")
        self.assertEqual([p["file"] for p in m["payload"]], ["a.apk", "b.apk"])
        with zipfile.ZipFile(info["path"]) as z:
            self.assertEqual(sorted(z.namelist()),
                             ["manifest.json", "manifest.sig", "payload/a.apk", "payload/b.apk"])

    def test_deterministic_zip_bytes(self):
        a = self.pack("one.zip")
        b = self.pack("two.zip")
        self.assertEqual(a["sha256"], b["sha256"])

    def test_tampered_payload_rejected(self):
        info = self.pack()
        p = Path(info["path"])
        data = p.read_bytes()
        # rebuild zip swapping payload bytes, keeping manifest+signature identical
        tampered = self.tmp / "tampered.zip"
        with zipfile.ZipFile(p) as zin, zipfile.ZipFile(tampered, "w") as zout:
            for n in zin.namelist():
                body = zin.read(n)
                if n == "payload/a.apk":
                    body = body + b"X"
                zout.writestr(n, body)
        res = itv_ota_pack.verify(str(tampered), str(self.pub))
        self.assertFalse(res["ok"])
        self.assertEqual(res["code"], "E_SHA256")

    def test_tampered_manifest_rejected(self):
        info = self.pack()
        p = Path(info["path"])
        tampered = self.tmp / "tampered_mf.zip"
        with zipfile.ZipFile(p) as zin, zipfile.ZipFile(tampered, "w") as zout:
            for n in zin.namelist():
                body = zin.read(n)
                if n == "manifest.json":
                    m = json.loads(body)
                    m["rollback_index"] = 99
                    body = json.dumps(m, sort_keys=True, indent=1).encode() + b"\n"
                zout.writestr(n, body)
        res = itv_ota_pack.verify(str(tampered), str(self.pub))
        self.assertFalse(res["ok"])
        self.assertEqual(res["code"], "E_SIGNATURE")

    def test_wrong_public_key_rejected(self):
        info = self.pack()
        res = itv_ota_pack.verify(info["path"], str(ROOT / "keys" / "itv_store_public.pem"))
        self.assertFalse(res["ok"])
        self.assertEqual(res["code"], "E_SIGNATURE")

    def test_validation_errors(self):
        with self.assertRaises(ValueError):
            self.pack(patch_date="2026/12/01")
        with self.assertRaises(ValueError):
            self.pack(patch_date="2026-02-31")
        with self.assertRaises(ValueError):
            self.pack(rollback_index=-1)
        with self.assertRaises(ValueError):
            self.pack(version_code=0)
        with self.assertRaises(ValueError):
            self.pack(payload_paths=[])
        with self.assertRaises(ValueError):
            self.pack(kind="other")
        dup = self.tmp / "dup"
        dup.mkdir()
        (dup / "a.apk").write_bytes(b"x")
        with self.assertRaises(ValueError):
            self.pack(payload_paths=[str(self.payloads[0]), str(dup / "a.apk")])

    def test_real_apks_if_built(self):
        apks = sorted(APK_DIR.glob("*.apk"))
        if not apks:
            self.skipTest("APKs not built")
        info = self.pack(payload_paths=[str(p) for p in apks])
        res = itv_ota_pack.verify(info["path"], str(self.pub))
        self.assertTrue(res["ok"], res)
        self.assertEqual(len(res["manifest"]["payload"]), len(apks))


if __name__ == "__main__":
    unittest.main()

class OtaExactSetTest(unittest.TestCase):
    def test_verify_rejects_undeclared_extra_payload(self):
        import sys
        sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "android/tools/itv/ota"))
        import itv_ota_pack
        with tempfile.TemporaryDirectory() as td:
            d = Path(td)
            apk = d / "a.apk"
            apk.write_bytes(b"fake-apk-bytes")
            pkg = d / "ota.zip"
            key = Path(__file__).resolve().parents[1] / "keys/itv_ota_private.pem"
            pub = Path(__file__).resolve().parents[1] / "keys/itv_ota_public.pem"
            if not key.exists():
                self.skipTest("keys not decoded; run scripts/load_keys.sh")
            r = itv_ota_pack.pack("app", "1.0", 1, 1, "2026-12-01", "", str(key), [str(apk)], str(pkg))
            self.assertTrue(itv_ota_pack.verify(str(pkg), str(pub))["ok"])
            # inject undeclared payload/evil.apk into the zip -> must be rejected as E_PARSE
            with zipfile.ZipFile(pkg, "a", zipfile.ZIP_STORED) as z:
                z.writestr("payload/evil.apk", b"evil-unsigned-apk")
            res = itv_ota_pack.verify(str(pkg), str(pub))
            self.assertFalse(res["ok"])
            self.assertEqual(res["code"], "E_PARSE")
