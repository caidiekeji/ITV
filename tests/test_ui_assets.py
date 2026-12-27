#!/usr/bin/env python3
"""UI asset tests: SVG icon system (design/icons -> PathIcons + PNG mipmaps) and boot animation.

Covers:
  - design/icons/ui/*.svg == PathIcons.java table, and every icon name used in app code exists
  - every app in apps.json has a distinct launcher SVG and 5 density PNGs of the right size
  - bootanimation.zip is a valid AOSP boot animation: STORED entries, fixed timestamps,
    1920x1080@30fps, 54 frames, total duration <= 2s (PRD FR-14)
"""
import hashlib
import json
import re
import struct
import unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APPS_ROOT = ROOT / "android" / "packages" / "apps" / "ITV"
UI_SVG = ROOT / "design" / "icons" / "ui"
APP_SVG = ROOT / "design" / "icons" / "app"
PATH_ICONS = APPS_ROOT / "ITVUi" / "src" / "org" / "itv" / "ui" / "PathIcons.java"
BOOTANIM = ROOT / "android" / "device" / "itv" / "common" / "bootanimation" / "bootanimation.zip"
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
MAIN_APPS = ["ITVLauncher", "ITVSettings", "ITVStore", "ITVMaintainer", "ITVOta", "ITVDiag", "ITVSetup"]


def png_size(path):
    data = Path(path).read_bytes()
    assert data[:8] == b"\x89PNG\r\n\x1a\n", "not a PNG: %s" % path
    w, h = struct.unpack(">II", data[16:24])
    return w, h


class IconSystemTest(unittest.TestCase):
    def test_path_icons_table_matches_svg_sources(self):
        stems = sorted(p.stem for p in UI_SVG.glob("*.svg"))
        self.assertGreaterEqual(len(stems), 20)
        src = PATH_ICONS.read_text(encoding="utf-8")
        block = src[src.index("NAMES = {"):src.index("DATA = {")]
        names = sorted(re.findall(r'"([a-z0-9-]+)"', block))
        self.assertEqual(stems, names)
        data_block = src[src.index("DATA = {"):]
        datas = re.findall(r'^\s+"([^"]+)",\s*$', data_block, re.M)
        self.assertEqual(len(datas), len(names))
        for name, d in zip(names, datas):
            self.assertRegex(d, r"^M[-0-9. ]", "%s path must start with an absolute move" % name)

    def test_icon_names_used_in_code_exist(self):
        names = set(re.findall(r'"([a-z0-9-]+)"', PATH_ICONS.read_text()[PATH_ICONS.read_text().index("NAMES = {"):PATH_ICONS.read_text().index("DATA = {")]))
        patterns = [
            re.compile(r'PathIcons\.view\([^,]+,\s*"([a-z0-9-]+)"'),
            re.compile(r'Itv\.titleRow\([^,]+,\s*"([a-z0-9-]+)"'),
            re.compile(r'new SettingsPage\([^,]+,\s*"([a-z0-9-]+)"'),
            re.compile(r'new SettingRow\([^,]+,\s*Itv\.TONE_[A-Z_]+,\s*"([a-z0-9-]+)"'),
            re.compile(r'Itv\.glyphTile\([^,]+,\s*"([a-z0-9-]+)"'),
            re.compile(r'new IconView\([^,]+,\s*"([a-z0-9-]+)"'),
            re.compile(r'case "org\.itv\.[a-z]+": return "([a-z0-9-]+)"'),
            re.compile(r'\{"[a-z0-9-]+",\s*"[^"]*",\s*"([a-z0-9-]+)"\}'),
        ]
        used = set()
        for jf in APPS_ROOT.rglob("*.java"):
            text = jf.read_text(encoding="utf-8", errors="replace")
            for pat in patterns:
                for m in pat.finditer(text):
                    used.add((m.group(1), jf.name))
        missing = sorted({n for n, _ in used if n not in names})
        self.assertEqual([], missing)
        self.assertGreaterEqual(len(used), 15, "expected icon usage across the UI")

    def test_launcher_icons_are_distinct_and_sized(self):
        cfg = json.loads((ROOT / "android" / "build" / "apps.json").read_text(encoding="utf-8"))
        digests = {}
        for app in cfg["apps"]:
            self.assertIn("icon", app, app["id"])
            self.assertTrue((APP_SVG / (app["icon"] + ".svg")).is_file(), app["icon"])
            module = APPS_ROOT / app["module"]
            for density, size in DENSITIES.items():
                png = module / "res" / ("mipmap-" + density) / "ic_launcher.png"
                self.assertTrue(png.is_file(), str(png))
                self.assertEqual((size, size), png_size(png), str(png))
            digests[app["id"]] = hashlib.sha256(
                (module / "res" / "mipmap-xxxhdpi" / "ic_launcher.png").read_bytes()).hexdigest()
        main_hashes = {digests[a] for a in MAIN_APPS}
        self.assertEqual(len(MAIN_APPS), len(main_hashes), "the 7 main apps must have 7 distinct icons")

    def test_legacy_apps_reuse_function_glyphs(self):
        cfg = {a["id"]: a for a in json.loads((ROOT / "android" / "build" / "apps.json").read_text())["apps"]}
        self.assertEqual(cfg["ITVLauncher4"]["icon"], cfg["ITVLauncher"]["icon"])
        self.assertEqual(cfg["ITVStoreLegacy"]["icon"], cfg["ITVStore"]["icon"])
        self.assertEqual(cfg["ITVMaintainerLegacy"]["icon"], cfg["ITVMaintainer"]["icon"])
        self.assertEqual(cfg["ITVDiagLegacy"]["icon"], cfg["ITVDiag"]["icon"])


class BootAnimationTest(unittest.TestCase):
    def test_bootanimation_zip_format_and_budget(self):
        self.assertTrue(BOOTANIM.is_file(), "bootanimation.zip missing; run android/build/gen_bootanim.py")
        with zipfile.ZipFile(BOOTANIM) as z:
            infos = z.infolist()
            self.assertTrue(all(i.compress_type == zipfile.ZIP_STORED for i in infos),
                            "bootanimation entries must be STORED (AOSP reads frames via mmap)")
            self.assertEqual({(1980, 1, 1, 0, 0, 0)}, {i.date_time for i in infos},
                             "timestamps must be pinned for reproducible builds")
            desc = z.read("desc.txt").decode("ascii").splitlines()
            self.assertEqual("1920 1080 30", desc[0])
            self.assertEqual("p 0 0 part0", desc[1])
            w, h, fps = [int(x) for x in desc[0].split()]
            self.assertEqual(30, fps)
            parts = [n for n in z.namelist() if n.startswith("part0/") and n.endswith(".png")]
            self.assertEqual(sorted(parts), ["part0/%04d.png" % i for i in range(len(parts))])
            duration = len(parts) / float(fps)
            self.assertLessEqual(duration, 2.0, "PRD FR-14: boot animation must be <= 2s")
            self.assertGreaterEqual(duration, 1.0, "animation should be at least 1s to read as intentional")
            for name in ("part0/0000.png", parts[len(parts) // 2], parts[-1]):
                data = z.read(name)
                self.assertEqual(b"\x89PNG\r\n\x1a\n", data[:8])
                fw, fh = struct.unpack(">II", data[16:24])
                self.assertEqual((w, h), (fw, fh), name)

    def test_bootanimation_is_installed_by_device_config(self):
        mk = (ROOT / "android" / "device" / "itv" / "common" / "device.mk").read_text(encoding="utf-8")
        self.assertIn("device/itv/common/bootanimation/bootanimation.zip:$(TARGET_COPY_OUT_SYSTEM)/media/bootanimation.zip", mk)


class PrivilegedPermissionTest(unittest.TestCase):
    """itv-image generates privapp-permissions-itv.xml from the manifests; every ITV app that boots
    ItvRuntime (which pre-confirms immersive mode so the AOSP fullscreen cling cannot steal the
    home screen's focus) must declare WRITE_SECURE_SETTINGS."""

    def test_runtime_users_declare_write_secure_settings(self):
        users = []
        for manifest in sorted(APPS_ROOT.glob("*/AndroidManifest.xml")):
            java = "".join(src.read_text(encoding="utf-8", errors="replace")
                           for src in (manifest.parent / "src").rglob("*.java")) if (manifest.parent / "src").exists() else ""
            if "ItvRuntime.init(" in java:
                users.append(manifest)
                self.assertIn("android.permission.WRITE_SECURE_SETTINGS", manifest.read_text(encoding="utf-8"),
                              "%s calls ItvRuntime.init but lacks WRITE_SECURE_SETTINGS" % manifest.parent.name)
        self.assertGreaterEqual(len(users), 7, "expected the 7 main ITV apps to boot ItvRuntime")

    def test_runtime_preconfirms_immersive_mode(self):
        rt = (APPS_ROOT / "Capability" / "src" / "org" / "itv" / "capability" / "android" / "ItvRuntime.java").read_text(encoding="utf-8")
        self.assertIn('"immersive_mode_confirmations"', rt)
        self.assertIn('Settings.Secure.putString(cr, KEY_IMMERSIVE_CONFIRMATIONS, "confirmed")', rt)
        home = (APPS_ROOT / "Launcher" / "src" / "org" / "itv" / "launcher" / "HomeActivity.java").read_text(encoding="utf-8")
        self.assertIn("ItvRuntime.init(this)", home)
        # default focus is only accepted when it landed inside the current home hierarchy
        self.assertIn("isInHome(getCurrentFocus())", home)


if __name__ == "__main__":
    unittest.main()