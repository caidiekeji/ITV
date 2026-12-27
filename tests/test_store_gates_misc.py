#!/usr/bin/env python3
"""Tests for store catalog, quality gates, compat/diag/flash, bringup and packaging."""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "android" / "tools" / "itv"
for p in ("common", "store", "gates", "sizegate", "compat", "diag", "flash", "bringup", "packaging"):
    sys.path.insert(0, str(TOOLS / p))

import itv_bringup  # noqa: E402
import itv_compat  # noqa: E402
import itv_diag  # noqa: E402
import itv_flash  # noqa: E402
import itv_lint  # noqa: E402
import itv_packaging  # noqa: E402
import itv_soc_purity  # noqa: E402
import itv_sizegate  # noqa: E402
import itv_store_verify  # noqa: E402
from itv_common import sha256_file  # noqa: E402

KEYS = ROOT / "keys"
STORE = ROOT / "store"
APK_DIR = ROOT / "out" / "apk"


class StoreTest(unittest.TestCase):
    def test_seed_and_catalog_consistency(self):
        seeds = sorted((STORE / "apps").glob("*.json"))
        self.assertEqual(len(seeds), 24)
        catalog = json.loads((STORE / "catalog.json").read_text(encoding="utf-8"))
        self.assertEqual(len(catalog["apps"]), 24)
        self.assertEqual(len({a["id"] for a in catalog["apps"]}), 24)
        for a in catalog["apps"]:
            if a["verified"]:
                self.assertEqual(len(a["sha256"]), 64)
                self.assertEqual(len(a["signer_sha256"]), 64)
                self.assertGreater(a["size"], 0)
                self.assertTrue(a["url"].startswith("https://"))
            else:
                self.assertEqual(a["size"], 0)
            self.assertIsInstance(a["min_sdk"], int)
            self.assertTrue(a["official_page"].startswith("https://") or a["official_page"] == "in-repo")
        self.assertEqual(catalog["schema"], 1)
        names = {a["name"].lower() for a in catalog["apps"]}
        for expected in ("kodi", "vlc", "mpv-android", "retroarch", "ppsspp"):
            self.assertIn(expected, names)

    def test_catalog_signature_valid(self):
        r = subprocess.run(["openssl", "dgst", "-sha256", "-verify", str(KEYS / "itv_store_public.pem"),
                            "-signature", str(STORE / "catalog.sig"), str(STORE / "catalog.json")],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        self.assertEqual(r.returncode, 0, r.stdout)

    def test_catalog_signature_detects_tamper(self):
        tmp = Path(tempfile.mkdtemp(prefix="itv_store_test_"))
        try:
            bad = tmp / "catalog.json"
            bad.write_text((STORE / "catalog.json").read_text(encoding="utf-8").replace(
                '"verified": false', '"verified": true', 1), encoding="utf-8")
            r = subprocess.run(["openssl", "dgst", "-sha256", "-verify", str(KEYS / "itv_store_public.pem"),
                                "-signature", str(STORE / "catalog.sig"), str(bad)],
                               stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
            self.assertNotEqual(r.returncode, 0)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)

    def test_host_allowlist(self):
        hosts = ["github.com", "*.f-droid.org"]
        self.assertTrue(itv_store_verify.host_allowed("github.com", hosts))
        self.assertTrue(itv_store_verify.host_allowed("f-droid.org", [] ) is False)
        self.assertTrue(itv_store_verify.host_allowed("repo.f-droid.org", hosts))
        self.assertFalse(itv_store_verify.host_allowed("evil-f-droid.org", hosts))
        self.assertFalse(itv_store_verify.host_allowed("f-droid.org.evil.com", hosts))
        self.assertFalse(itv_store_verify.host_allowed("example.com", hosts))

    def test_cdn_rules_have_no_bare_duplicate_of_wildcard(self):
        cdn = json.loads((STORE / "cdn.json").read_text(encoding="utf-8"))
        rules = cdn["cdn_hosts"]
        for r in rules:
            if r.startswith("*."):
                self.assertNotIn(r[2:], rules,
                                 "cdn.json must not list both a bare host and its *. wildcard: %s" % r)

    def test_store_pack_refuses_in_repo_key(self):
        r = subprocess.run([sys.executable, str(TOOLS / "store" / "itv_store_pack.py"),
                            "--key", str(KEYS / "itv_store_private.pem")],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("in-repo", r.stdout)

    def test_verify_cli_marks_entry(self):
        launcher = APK_DIR / "ITVLauncher.apk"
        if not launcher.is_file():
            self.skipTest("APK not built")
        seed = STORE / "apps" / "zzselftest.json"
        seed.write_text(json.dumps({"id": "zzselftest", "name": "SelfTest", "package": "", "category": "tool",
                                    "verified": False}, ensure_ascii=False), encoding="utf-8")
        try:
            r = subprocess.run([sys.executable, str(TOOLS / "store" / "itv_store_verify.py"),
                                "--id", "zzselftest", "--apk", str(launcher),
                                "--url", "https://github.com/itv/selftest.apk"],
                               stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
            self.assertEqual(r.returncode, 0, r.stdout)
            entry = json.loads(seed.read_text(encoding="utf-8"))
            self.assertTrue(entry["verified"])
            self.assertEqual(entry["sha256"], sha256_file(launcher))
            self.assertEqual(entry["package"], "org.itv.launcher")
            self.assertEqual(entry["version_code"], 50000)
            self.assertEqual(len(entry["signer_sha256"]), 64)
            # host not in cdn_hosts is refused
            r2 = subprocess.run([sys.executable, str(TOOLS / "store" / "itv_store_verify.py"),
                                 "--id", "zzselftest", "--apk", str(launcher),
                                 "--url", "https://example.com/x.apk"],
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
            self.assertNotEqual(r2.returncode, 0)
        finally:
            if seed.exists():
                seed.unlink()


class GateTest(unittest.TestCase):
    def test_lint_passes_on_repo(self):
        res = itv_lint.lint(ROOT)
        self.assertTrue(res["ok"], res["errors"][:5])
        self.assertEqual(res["checked"], 11)

    def test_lint_detects_unguarded_exported_activity(self):
        tmp = Path(tempfile.mkdtemp(prefix="itv_lint_exp_"))
        try:
            root = tmp / "repo"
            shutil.copytree(ROOT / "android" / "build", root / "android" / "build")
            shutil.copytree(ROOT / "android" / "packages" / "apps" / "ITV", root / "android" / "packages" / "apps" / "ITV")
            # non-entry, non-whitelisted activity: SectionActivity is an internal page guarded by
            # INTERNAL_UI; force it exported and strip the guard -> must trip E_EXPORTED_CONTRACT.
            m = root / "android/packages/apps/ITV/Settings/AndroidManifest.xml"
            txt = m.read_text(encoding="utf-8")
            txt = txt.replace('android:name=".SectionActivity"', 'android:name=".SectionActivity"', 1)
            idx = txt.index('android:name=".SectionActivity"')
            tail = txt[idx:]
            tail = tail.replace('android:permission="org.itv.permission.INTERNAL_UI"', '', 1)
            txt = txt[:idx] + tail
            m.write_text(txt, encoding="utf-8")
            res = itv_lint.lint(root)
            codes = {e["code"] for e in res["errors"]}
            self.assertFalse(res["ok"])
            self.assertIn("E_EXPORTED_CONTRACT", codes)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)

    def test_lint_detects_violations(self):
        tmp = Path(tempfile.mkdtemp(prefix="itv_lint_test_"))
        try:
            root = tmp / "repo"
            shutil.copytree(ROOT / "android" / "build", root / "android" / "build")
            shutil.copytree(ROOT / "android" / "packages" / "apps" / "ITV", root / "android" / "packages" / "apps" / "ITV")
            m = root / "android/packages/apps/ITV/Settings/AndroidManifest.xml"
            m.write_text(m.read_text().replace('android:targetSdkVersion="28"', 'android:targetSdkVersion="30"'))
            j = root / "android/packages/apps/ITV/Settings/src/org/itv/settings/SettingsActivity.java"
            j.write_text("// TODO fix\nimport androidx.annotation.NonNull;\n" + j.read_text())
            v = root / "android/packages/apps/ITV/Settings/res/drawable/ic_vector.xml"
            v.parent.mkdir(parents=True, exist_ok=True)
            v.write_text("<vector xmlns:android='http://schemas.android.com/apk/res/android'/>")
            res = itv_lint.lint(root)
            codes = {e["code"] for e in res["errors"]}
            self.assertFalse(res["ok"])
            self.assertTrue({"E_TARGET_SDK", "E_TODO", "E_ANDROIDX", "E_VECTOR"} <= codes, codes)
        finally:
            shutil.rmtree(tmp, ignore_errors=True)

    def test_purity_passes_on_repo(self):
        res = itv_soc_purity.run(ROOT)
        self.assertTrue(res["ok"], res["violations"][:3])
        self.assertEqual(res["device_over_cap"], {})
        self.assertEqual(len(res["device_lines"]), 21)

    def test_purity_detects_soc_string(self):
        tmp = Path(tempfile.mkdtemp(prefix="itv_purity_test_"))
        try:
            f = tmp / "android" / "packages" / "apps" / "ITV" / "Launcher" / "src" / "org" / "itv" / "launcher" / "Bad.java"
            f.parent.mkdir(parents=True, exist_ok=True)
            f.write_text('package x;\nclass Bad { String s = "rk3568"; }\n')
            wl = tmp / "android" / "packages" / "apps" / "ITV" / "Capability" / "assets" / "itv_fallback_hooks.json"
            wl.parent.mkdir(parents=True, exist_ok=True)
            wl.write_text('{"Amlogic": {"match": {"hardware": ["amlogic"]}}}')
            res = itv_soc_purity.run(tmp)
            self.assertFalse(res["ok"])
            self.assertEqual(len(res["violations"]), 1)
            self.assertEqual(res["violations"][0]["match"], "rk3568")
        finally:
            shutil.rmtree(tmp, ignore_errors=True)

    def test_sizegate_apk_budgets(self):
        if not list(APK_DIR.glob("*.apk")):
            self.skipTest("APKs not built")
        for tier in ("T1", "T3", "T4"):
            res = itv_sizegate.run_gate(tier, str(APK_DIR), None, None, str(ROOT / "android" / "patches"), None)
            self.assertTrue(res["ok"], [c for c in res["checks"] if not c["ok"]])
        self.assertEqual(itv_sizegate.BUDGETS["T4"]["itv_apk_mb"], 12)
        self.assertEqual(itv_sizegate.BUDGETS["T3"]["system_mb"], 600)

    def test_sizegate_baseline_growth_guard(self):
        if not list(APK_DIR.glob("*.apk")):
            self.skipTest("APKs not built")
        tmp = Path(tempfile.mkdtemp(prefix="itv_sizegate_test_"))
        try:
            total = sum(p.stat().st_size for p in APK_DIR.glob("*.apk"))
            base = tmp / "baseline.json"
            base.write_text(json.dumps({"total_size": total - 100 * 1024}))
            res = itv_sizegate.run_gate("T1", str(APK_DIR), None, None, None, str(base), None, check_code=False)
            growth = [c for c in res["checks"] if c["check"] == "itv_apk_growth"][0]
            self.assertFalse(growth["ok"])
            self.assertFalse(res["ok"])
            res2 = itv_sizegate.run_gate("T1", str(APK_DIR), None, None, None, str(base), "removed unused fonts", check_code=False)
            self.assertTrue(res2["ok"])
        finally:
            shutil.rmtree(tmp, ignore_errors=True)

    def test_sizegate_image_mode_counts(self):
        if shutil.which("mke2fs") is None:
            self.skipTest("e2fsprogs not installed")
        tmp = Path(tempfile.mkdtemp(prefix="itv_sizegate_img_"))
        try:
            sr = tmp / "root" / "system"
            for d in ("priv-app/A", "priv-app/B", "etc/init"):
                (sr / d).mkdir(parents=True, exist_ok=True)
            (sr / "priv-app/A/A.apk").write_bytes(b"a")
            (sr / "priv-app/B/B.apk").write_bytes(b"b")
            (sr / "etc/init/x.rc").write_text("service svcA /system/bin/a\nservice svcB /system/bin/b\n")
            img = tmp / "system.img"
            with open(img, "wb") as f:
                f.truncate(2 * 1024 * 1024)
            self.assertEqual(os.system("mke2fs -q -t ext4 -d %s %s >/dev/null 2>&1" % (tmp / "root", img)), 0)
            res = itv_sizegate.run_gate("T1", None, str(tmp), None, None, None, None, check_code=False)
            self.assertTrue(res["ok"], res["checks"])
            by = {c["check"]: c for c in res["checks"]}
            self.assertEqual(by["preinstall_apps"]["value"], 2)
            self.assertEqual(by["services"]["value"], 2)
            self.assertTrue(by["vendor_image"]["ok"])
            self.assertIn("not present", by["vendor_image"]["detail"])
            self.assertTrue(by["product_image"]["ok"])
        finally:
            shutil.rmtree(tmp, ignore_errors=True)

    def test_sizegate_cli_wrapper(self):
        if not list(APK_DIR.glob("*.apk")):
            self.skipTest("APKs not built")
        r = subprocess.run([sys.executable, str(TOOLS / "sizegate" / "itv_sizegate.py"), "--tier", "T1"],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        self.assertEqual(r.returncode, 0, r.stdout[-500:])


class MiscToolsTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="itv_misc_test_"))

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_compat(self):
        probe = {"soc": {"vendor": "Amlogic"}, "api": 19, "perf": {"tier": 4},
                 "decoder": {"h264": True}, "input": {}, "features": {}, "audio": {}}
        catalog = {"apps": [
            {"id": "old", "name": "Old", "package": "a", "min_sdk": 14, "required_features": [], "abis": [], "verified": True},
            {"id": "new", "name": "New", "package": "b", "min_sdk": 21, "required_features": [], "abis": [], "verified": True},
            {"id": "feat", "name": "Feat", "package": "c", "min_sdk": 14, "required_features": ["input.cec"], "abis": [], "verified": True},
            {"id": "pending", "name": "P", "package": "d", "min_sdk": 14, "required_features": [], "abis": [], "verified": False},
        ]}
        res = itv_compat.compat(probe, {"available_lanes": ["E"]}, catalog)
        by = {a["id"]: a for a in res["apps"]}
        self.assertTrue(by["old"]["compatible"])
        self.assertTrue(by["old"]["installable"])
        self.assertFalse(by["new"]["compatible"])
        self.assertFalse(by["feat"]["compatible"])
        self.assertTrue(by["pending"]["compatible"])
        self.assertFalse(by["pending"]["installable"])
        self.assertEqual(res["ui"]["home"], "clock+4col_grid")
        self.assertFalse(res["ui"]["animations"])

    def test_diag_redaction(self):
        probe = self.tmp / "probe.json"
        probe.write_text(json.dumps({"mac": "aa:bb:cc:dd:ee:ff", "soc": {"vendor": "Amlogic"},
                                     "note": "seen AA:BB:CC:DD:EE:FF and serial 0123456789abcdef0123"}))
        logs = self.tmp / "logs"
        logs.mkdir()
        (logs / "logcat.txt").write_text("wifi mac aa:bb:cc:dd:ee:ff\n")
        res = itv_diag.collect(str(probe), None, None, str(logs), "ticket 1", str(self.tmp / "diag.zip"))
        with zipfile.ZipFile(res["path"]) as z:
            names = set(z.namelist())
            self.assertIn("probe.json", names)
            self.assertIn("logs/logcat.txt", names)
            body = z.read("probe.json").decode() + z.read("logs/logcat.txt").decode()
            self.assertNotIn("aa:bb:cc:dd:ee:ff", body.lower())
            self.assertNotIn("0123456789abcdef0123", body)
            self.assertIn("mac-", body)

    def test_flash_refusals_and_plan(self):
        img = self.tmp / "sys.img"
        img.write_bytes(b"x" * 100)
        route = {"vendor": "Amlogic", "lanes": {"B": {"available": True}, "A": {"available": False}}}
        plan = itv_flash.plan(route, "B", str(img), "system", "s905x4")
        self.assertEqual(plan["lane"], "B")
        self.assertFalse(plan["executed"])
        self.assertTrue(any(s["step"] == "backup" for s in plan["steps"]))
        self.assertTrue(any("fastboot flash system" in s["cmd"] for s in plan["steps"]))
        with self.assertRaises(ValueError):
            itv_flash.plan(route, "B", str(img), "boot")
        with self.assertRaises(ValueError):
            itv_flash.plan(route, "A", str(img))
        with self.assertRaises(ValueError):
            itv_flash.plan(route, "B", str(self.tmp / "missing.img"))
        # command fragmentation in generated adb/fastboot steps is refused
        with self.assertRaises(ValueError):
            itv_flash.plan(route, "B", str(img), "system", "a;curl x")
        with self.assertRaises(ValueError):
            itv_flash.plan(route, "B", str(img) + "`id`", "system", "s905x4")
        with self.assertRaises(ValueError):
            itv_flash.plan(route, "B", str(img), "system;id", "s905x4")
        # normal paths (with spaces in the image path) still produce a plan
        spaced = self.tmp / "itv s905x4 system.img"
        spaced.write_bytes(b"x" * 10)
        ok = itv_flash.plan(route, "B", str(spaced), "system", "s905x4")
        self.assertIn("fastboot flash system ", ok["steps"][2]["cmd"])

    def test_bringup_unknown_soc_skeleton(self):
        root = self.tmp / "repo"
        target = itv_bringup.write_soc(root, "NewVendor", "x1000", 30, "T2", "/sys/class/display/mode", [])
        for rel in ("BoardConfig.mk", "device.mk", "init.itv.rc", "itv_x1000.mk", "vendor_hooks.json",
                    "README.md", "keylayout/Vendor_0001_Product_0001.kl",
                    "overlays/frameworks/base/core/res/res/values/config.xml"):
            self.assertTrue((target / rel).is_file(), rel)
        import re as _re
        readme = (target / "README.md").read_text()
        human_items = _re.findall(r"^\| (\d) \|", readme, _re.M)
        self.assertEqual(human_items, ["1", "2", "3", "4", "5"])
        hooks = json.loads((target / "vendor_hooks.json").read_text())
        self.assertEqual(hooks["vendor"], "NewVendor")
        # refusal to overwrite without force
        with self.assertRaises(SystemExit):
            itv_bringup.write_soc(root, "NewVendor", "x1000", 30, "T2", "", [])
        target2 = itv_bringup.write_soc(root, "NewVendor", "x1000", 30, "T2", "", [], force=True)
        self.assertTrue((target2 / "device.mk").is_file())

    def test_bringup_template_keeps_placeholders(self):
        root = self.tmp / "repo"
        t = itv_bringup.write_soc(root, "x", "y", 0, "T3", "", [], template=True)
        self.assertIn("{{VENDOR}}", (t / "BoardConfig.mk").read_text())
        self.assertTrue((t / "itv_<soc>.mk").is_file())

    def test_matrix_matches_generated_tree_and_purity_cap(self):
        total = sum(len(v) for v in itv_bringup.REFERENCE_MATRIX.values())
        self.assertEqual(total, 21)
        res = itv_soc_purity.run(ROOT)
        for vendor, items in itv_bringup.REFERENCE_MATRIX.items():
            for soc, _api, _tier, _node, _q in items:
                key = "%s/%s" % (vendor.lower(), soc)
                self.assertIn(key, res["device_lines"])
                self.assertLessEqual(res["device_lines"][key], 300)

    def test_packaging_release(self):
        if not list(APK_DIR.glob("*.apk")):
            self.skipTest("APKs not built")
        out = self.tmp / "rel"
        res = itv_packaging.package("9.9.9", 50000, 1, "2026-12-01", out, "test notes")
        self.assertTrue(res["ok"], res["gates"])
        m = json.loads((out / "manifest.json").read_text(encoding="utf-8"))
        self.assertFalse(m["aosp_image"]["built"])
        self.assertFalse(m["device_test"]["tested"])
        self.assertEqual(m["store"]["verified_apps"], 2)
        self.assertTrue((out / "itv-9.9.9-apps.zip").is_file())
        self.assertTrue((out / "itv-9.9.9-ota.zip").is_file())
        self.assertTrue((out / "SHA256SUMS.txt").is_file())
        sums = (out / "SHA256SUMS.txt").read_text().splitlines()
        for line in sums:
            digest, name = line.split("  ", 1)
            self.assertEqual(digest, sha256_file(out / name))
        with zipfile.ZipFile(out / "itv-9.9.9-apps.zip") as z:
            self.assertEqual(len([n for n in z.namelist() if n.endswith(".apk")]), 11)
            self.assertIn("SHA256SUMS", z.namelist())
            self.assertIn("INSTALL.txt", z.namelist())


if __name__ == "__main__":
    unittest.main()