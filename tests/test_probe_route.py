#!/usr/bin/env python3
"""Host-tool tests: probe -> route -> compat -> diag -> flash, and bringup scaffolding."""
import json
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / "android" / "tools" / "itv"
for p in ("common", "probe", "route", "compat", "diag", "flash", "bringup"):
    sys.path.insert(0, str(TOOLS / p))

import itv_bringup  # noqa: E402
import itv_compat  # noqa: E402
import itv_diag  # noqa: E402
import itv_flash  # noqa: E402
import itv_probe  # noqa: E402
import itv_route  # noqa: E402
from itv_common import tier_for  # noqa: E402


def make_dump(root, props, meminfo=None, display_mode=None, drm_modes=None):
    d = Path(root)
    d.mkdir(parents=True, exist_ok=True)
    (d / "build.prop").write_text("\n".join("%s=%s" % kv for kv in props.items()) + "\n", encoding="utf-8")
    if meminfo is not None:
        (d / "proc").mkdir(parents=True, exist_ok=True)
        (d / "proc" / "meminfo").write_text("MemTotal: %d kB\n" % (meminfo * 1024), encoding="utf-8")
    if display_mode:
        (d / "sys" / "class" / "display").mkdir(parents=True, exist_ok=True)
        (d / "sys" / "class" / "display" / "mode").write_text(display_mode + "\n", encoding="utf-8")
    if drm_modes:
        p = d / "sys" / "class" / "drm" / "card0-HDMI-A-1"
        p.mkdir(parents=True, exist_ok=True)
        (p / "modes").write_text("\n".join(drm_modes) + "\n", encoding="utf-8")
    return d


class ProbeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp(prefix="itv_probe_test_"))

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_vendor_from_hardware_prefix_amlogic(self):
        d = make_dump(self.tmp / "amlogic", {"ro.build.version.sdk": "30", "ro.hardware": "amlogic",
                                             "ro.product.board": "sc2"}, meminfo=2048, display_mode="1080p60hz")
        p = itv_probe.build_probe(dump_dir=d)
        self.assertEqual(p["soc"]["vendor"], "Amlogic")
        self.assertEqual(p["api"], 30)
        self.assertEqual(p["ram_mb"], 2048)
        self.assertEqual(p["perf"]["tier"], 1)
        self.assertEqual(p["display"]["modes"], ["1080p60"])

    def test_vendor_rockchip_and_drm_modes(self):
        d = make_dump(self.tmp / "rk", {"ro.build.version.sdk": "28", "ro.hardware": "rk3568"},
                      meminfo=1024, drm_modes=["1920x1080p60", "1280x720p60"])
        p = itv_probe.build_probe(dump_dir=d)
        self.assertEqual(p["soc"]["vendor"], "Rockchip")
        self.assertEqual(p["display"]["modes"], ["1080p60", "720p60"])
        self.assertEqual(p["perf"]["tier"], 2)

    def test_allwinner_hisilicon(self):
        for hw, vendor in (("sun50iw9", "Allwinner"), ("hi3798mv300", "HiSilicon")):
            d = make_dump(self.tmp / vendor, {"ro.build.version.sdk": "23", "ro.hardware": hw}, meminfo=1024)
            self.assertEqual(itv_probe.build_probe(dump_dir=d)["soc"]["vendor"], vendor)

    def test_unknown_does_not_crash(self):
        p = itv_probe.build_probe(unknown=True)
        self.assertEqual(p["soc"]["vendor"], "Unknown")
        p2 = itv_probe.build_probe(dump_dir=self.tmp / "nonexistent")
        self.assertEqual(p2["soc"]["vendor"], "Unknown")

    def test_fact_overrides_and_bad_input_is_ignored(self):
        d = make_dump(self.tmp / "f", {"ro.build.version.sdk": "28", "ro.hardware": "amlogic"}, meminfo=512)
        p = itv_probe.build_probe(dump_dir=d, facts={"perf.tier_override": 2, "storage.sd_boot": True})
        self.assertEqual(p["perf"]["tier"], 2)
        self.assertTrue(p["storage"]["sd_boot"])
        p3 = itv_probe.build_probe(dump_dir=d, facts={"api": "not-a-number"})
        self.assertEqual(p3["api"], 28)

    def test_cli_writes_json(self):
        out = self.tmp / "probe.json"
        r = subprocess.run([sys.executable, str(TOOLS / "probe" / "itv_probe.py"), "--unknown", "-o", str(out)],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        self.assertEqual(r.returncode, 0, r.stdout)
        self.assertEqual(json.loads(out.read_text())["soc"]["vendor"], "Unknown")


class TierTest(unittest.TestCase):
    def test_boundaries(self):
        cases = [(30, 2048, 1), (30, 1024, 2), (28, 2048, 2), (27, 1024, 2), (28, 512, 3), (23, 512, 3),
                 (22, 1024, 4), (19, 512, 4)]
        for api, ram, want in cases:
            self.assertEqual(tier_for(api, ram), want, (api, ram))
        self.assertEqual(tier_for(30, 4096, override=4), 4)
        self.assertEqual(tier_for(19, 256, override=9), 4)  # invalid override ignored


class RouteTest(unittest.TestCase):
    def probe(self, vendor="Amlogic", api=30, sd=False, usb=False, avb=False, verity=False):
        return {"soc": {"vendor": vendor}, "api": api, "perf": {"tier": 3},
                "storage": {"sd_boot": sd, "usb_boot": usb}, "secboot": {"avb": avb, "verity_disablable": verity}}

    def test_orders_and_e_always(self):
        r = itv_route.route(self.probe(sd=True))
        self.assertEqual(r["available_lanes"], ["A", "B", "D", "E"])
        self.assertEqual(r["recommended_safety"], "A")
        self.assertEqual(r["recommended_fidelity"], "D")
        self.assertIn("E", r["lanes"])

    def test_avb_blocks_repack(self):
        r = itv_route.route(self.probe(sd=True, avb=True, verity=False))
        self.assertFalse(r["lanes"]["B"]["available"])
        self.assertTrue(r["repack_recommended"] is False)
        r2 = itv_route.route(self.probe(sd=True, avb=True, verity=True))
        self.assertTrue(r2["lanes"]["B"]["available"])

    def test_overlay_needs_api26(self):
        self.assertFalse(itv_route.route(self.probe(vendor="Rockchip", api=23))["lanes"]["C"]["available"])
        self.assertTrue(itv_route.route(self.probe(vendor="Rockchip", api=26))["lanes"]["C"]["available"])
        self.assertFalse(itv_route.route(self.probe(vendor="Amlogic", api=30))["lanes"]["C"]["available"])

    def test_hisilicon_and_unknown(self):
        hi = itv_route.route(self.probe(vendor="HiSilicon", api=23, sd=True))
        self.assertEqual(hi["available_lanes"], ["B", "E"])
        unk = itv_route.route({"soc": {"vendor": "Unknown"}, "api": 0})
        self.assertEqual(unk["available_lanes"], ["E"])
        self.assertEqual(unk["recommended_safety"], "E")

    def test_source_build_without_bsp(self):
        r = itv_route.route(self.probe(sd=True), {"has_bsp": False})
        self.assertFalse(r["lanes"]["D"]["available"])

    def test_external_boot_flag_from_probe(self):
        r = itv_route.route(self.probe(sd=False, usb=False))
        self.assertFalse(r["lanes"]["A"]["available"])
        r2 = itv_route.route(self.probe(sd=False, usb=True))
        self.assertTrue(r2["lanes"]["A"]["available"])

    def test_channel_file_drives_vendor_list(self):
        facts = itv_route.load_channel_facts()
        self.assertIn("Amlogic", facts["vendors"])
        self.assertEqual(sorted(facts["vendors"])[:4], sorted(["Amlogic", "Rockchip", "Allwinner", "HiSilicon"]))
