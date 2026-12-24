#!/usr/bin/env python3
"""itv-route: pick delivery lanes for a device from its probe (PRD §4).

Fixed rules:
  safety order   A > C > B > D > E
  fidelity order D > A > C > B > E
  E is always in the list.
  secboot.avb && !verity_disablable -> lane B (repack) not recommended.
  Unknown SoC -> only E (application overlay), never crashes.

Vendor channel facts come from device/itv/channels.json (generated with the device tree), so
adding a vendor never requires editing this tool.

Usage: itv_route.py --probe out/itv_probe.json [--check '{"bsp": false}'] [-o out/route.json]
"""
import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import DEVICE, dump_json  # noqa: E402

SAFETY_ORDER = ["A", "C", "B", "D", "E"]
FIDELITY_ORDER = ["D", "A", "C", "B", "E"]
LANE_NAMES = {
    "A": "外置启动 SD/USB",
    "B": "原厂固件重打包",
    "C": "Vendor Overlay",
    "D": "源码构建",
    "E": "应用覆盖",
}
LANE_FIDELITY = {"A": 95, "B": 85, "C": 90, "D": 100, "E": 55}


def load_channel_facts():
    p = DEVICE / "channels.json"
    if p.is_file():
        data = json.loads(p.read_text(encoding="utf-8"))
        # generated file groups per-vendor facts under "channels"; older/hand-written files use "vendors"
        if "vendors" not in data and "channels" in data:
            data["vendors"] = data["channels"]
        return data
    # Built-in mirror of PRD §4 matrix used when the generated file is absent.
    return {
        "vendors": {
            "Amlogic": {"channels": ["A", "B", "D", "E"], "source_build": True, "vendor_overlay": False},
            "Rockchip": {"channels": ["A", "B", "C", "D", "E"], "source_build": True, "vendor_overlay": True},
            "Allwinner": {"channels": ["A", "B", "C", "D", "E"], "source_build": True, "vendor_overlay": True},
            "HiSilicon": {"channels": ["B", "E"], "source_build": False, "vendor_overlay": False},
        },
        "unknown": {"channels": ["E"], "source_build": False, "vendor_overlay": False},
    }


def route(probe, checks=None):
    checks = checks or {}
    facts = load_channel_facts()
    vendor = (probe.get("soc") or {}).get("vendor", "Unknown")
    vcfg = facts.get("vendors", {}).get(vendor) or facts.get("unknown", {"channels": ["E"]})
    api = int(probe.get("api", 0) or 0)
    storage = probe.get("storage") or {}
    secboot = probe.get("secboot") or {}
    avb = bool(secboot.get("avb"))
    verity_disablable = bool(secboot.get("verity_disablable"))
    external_boot = bool(storage.get("sd_boot") or storage.get("usb_boot"))

    declared = set(vcfg.get("channels", ["E"]))
    lanes = {}

    def put(lane, available, reason):
        lanes[lane] = {"lane": lane, "name": LANE_NAMES[lane], "available": available, "reason": reason,
                       "fidelity": LANE_FIDELITY[lane]}

    # A: external boot needs bootloader support (declared by vendor) + probe storage flags
    if "A" in declared:
        if external_boot:
            put("A", True, "设备上报 sd_boot/usb_boot 为真")
        else:
            put("A", False, "probe.storage.sd_boot/usb_boot 均为 false（引导是否支持外置启动需真机确认）")
    else:
        put("A", False, "该厂商通道矩阵未包含外置启动")

    # C: vendor overlay needs Android 8+ (Treble) and vendor coverage
    if "C" in declared and vcfg.get("vendor_overlay"):
        if api >= 26:
            put("C", True, "Android 8+（API %d）可使用 Vendor Overlay" % api)
        else:
            put("C", False, "Vendor Overlay 需要 Android 8+（当前 API %d）" % api)
    else:
        put("C", False, "该厂商未提供 Vendor Overlay 通道")

    # B: repack, blocked when AVB enforced and verity cannot be disabled (PRD §5.2)
    if avb and not verity_disablable:
        put("B", False, "secboot.avb=true 且 verity_disablable=false：重打包后无法通过校验，不推荐 B")
    elif "B" in declared:
        put("B", True, "可对原厂固件重打包（保留 boot/recovery/vendor）")
    else:
        put("B", False, "无原厂固件/分区信息可用于重打包")

    # D: source build needs BSP availability (vendor fact + optional build host check)
    if vcfg.get("source_build") and "D" in declared:
        if checks.get("has_bsp", True) is False:
            put("D", False, "构建主机未提供 BSP/kernel 源码（--check '{\"has_bsp\": false}'）")
        else:
            put("D", True, "厂商有 BSP/社区内核；需在 AOSP+BSP 构建主机执行完整镜像构建")
    else:
        put("D", False, "该厂商 BSP 不公开，不做源码构建")

    # E: always in the list; requires Android 4.0+ (API 14). Unknown API is kept available with a caveat.
    if api == 0:
        put("E", True, "应用覆盖通道（minSdk 14）；API 未探测到，按 Android 4.0+ 计入并需真机确认")
    elif api >= 14:
        put("E", True, "应用覆盖通道（minSdk 14），任何 Android 4.0+ 设备可用")
    else:
        put("E", False, "API %d 低于 Android 4.0（API 14）" % api)

    available = [l for l in SAFETY_ORDER if lanes.get(l, {}).get("available")]
    safety_pick = next((l for l in SAFETY_ORDER if l in available), None)
    fidelity_pick = next((l for l in FIDELITY_ORDER if l in available), None)
    return {
        "vendor": vendor,
        "api": api,
        "tier": (probe.get("perf") or {}).get("tier"),
        "available_lanes": available,
        "recommended_safety": safety_pick,
        "recommended_fidelity": fidelity_pick,
        "always_in_list": "E",
        "repack_recommended": not (avb and not verity_disablable),
        "unknown_soc": vendor in ("Unknown", "", None),
        "lanes": lanes,
        "notes": [
            "安全优先 A > C > B > D > E；保真优先 D > A > C > B > E；E 永远在列表中",
            "通道 D 的真实镜像构建需要 AOSP + BSP 源码，本仓库 CI 只构建应用层套件",
        ],
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--probe", required=True)
    ap.add_argument("--check", default="{}", help="JSON object of build-host facts, e.g. '{\"has_bsp\": false}'")
    ap.add_argument("-o", "--output")
    args = ap.parse_args()
    probe = json.loads(Path(args.probe).read_text(encoding="utf-8"))
    out = route(probe, json.loads(args.check))
    text = dump_json(out, args.output)
    if not args.output:
        print(text, end="")
    else:
        print("route: vendor=%s safety=%s fidelity=%s lanes=%s" % (
            out["vendor"], out["recommended_safety"], out["recommended_fidelity"], ",".join(out["available_lanes"])))


if __name__ == "__main__":
    main()