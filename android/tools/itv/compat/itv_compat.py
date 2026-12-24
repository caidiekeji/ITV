#!/usr/bin/env python3
"""itv-compat: device vs store catalog compatibility report (PRD FR-16).

Reads itv_probe JSON (+ optional itv_route JSON) and store/catalog.json, and reports for the
device: UI profile, which catalog apps declare a compatible minSdk / features / abi, and which
entries are actually installable (only verified ones are shippable).

Usage: itv_compat.py --probe out/itv_probe.json [--route out/route.json] [--catalog store/catalog.json] [-o out/compat.json]
"""
import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import ROOT, dump_json  # noqa: E402


def ui_profile(tier):
    """Tier -> launcher/UI profile, consistent with PRD FR-02/§9."""
    t = int(tier or 0)
    if t in (1, 2):
        return {"tier": "T%d" % t, "home": "clock+banner+poster_row+app_row", "video_card": True,
                "animations": True, "icons_per_row": 0}
    if t in (3, 4):
        return {"tier": "T%d" % t, "home": "clock+4col_grid", "video_card": False,
                "animations": False, "icons_per_row": 4}
    return {"tier": "unknown", "home": "legacy_grid", "video_card": False, "animations": False, "icons_per_row": 4}


def device_caps(probe):
    dec = probe.get("decoder") or {}
    inp = probe.get("input") or {}
    feat = probe.get("features") or {}
    caps = set()
    for k in ("h264", "hevc", "av1", "max_4k60"):
        if dec.get(k):
            caps.add("decoder." + k)
    if inp.get("tif"):
        caps.add("input.tif")
    if inp.get("cec"):
        caps.add("input.cec")
    for k in ("wifi", "bluetooth", "ethernet"):
        if feat.get(k):
            caps.add("feature." + k)
    for p in (probe.get("audio") or {}).get("hdmi_passthrough", []) or []:
        caps.add("audio.passthrough." + str(p))
    return caps


def compat(probe, route, catalog):
    api = int(probe.get("api") or 0)
    tier = (probe.get("perf") or {}).get("tier")
    caps = device_caps(probe)
    abi = (probe.get("soc") or {}).get("abi") or ""
    apps = []
    for a in catalog.get("apps", []):
        reasons = []
        min_sdk = int(a.get("min_sdk") or 0)
        if api and min_sdk > api:
            reasons.append("min_sdk %d > device api %d" % (min_sdk, api))
        for req in a.get("required_features") or []:
            if req and req not in caps:
                reasons.append("missing feature: " + req)
        abis = a.get("abis") or []
        if abis and abi and abi not in abis:
            reasons.append("abi %s not in %s" % (abi, abis))
        apps.append({
            "id": a.get("id"), "name": a.get("name"), "package": a.get("package"),
            "min_sdk": min_sdk, "compatible": not reasons, "reasons": reasons,
            "verified": bool(a.get("verified")),
            "installable": (not reasons) and bool(a.get("verified")),
        })
    return {
        "vendor": (probe.get("soc") or {}).get("vendor", "Unknown"),
        "api": api,
        "tier": tier,
        "ui": ui_profile(tier),
        "capabilities": sorted(caps),
        "lanes": (route or {}).get("available_lanes") or [],
        "recommended_lane": (route or {}).get("recommended_safety"),
        "catalog_size": len(apps),
        "compatible": [a for a in apps if a["compatible"]],
        "installable": [a for a in apps if a["installable"]],
        "apps": apps,
        "note": "installable 仅统计 verified=true 的条目；当前 catalog 种子全部未校验，故 installable 为空是预期结果",
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--probe", required=True)
    ap.add_argument("--route", default="")
    ap.add_argument("--catalog", default=str(ROOT / "store" / "catalog.json"))
    ap.add_argument("-o", "--output")
    args = ap.parse_args()
    probe = json.loads(Path(args.probe).read_text(encoding="utf-8"))
    route = json.loads(Path(args.route).read_text(encoding="utf-8")) if args.route else None
    catalog = json.loads(Path(args.catalog).read_text(encoding="utf-8"))
    res = compat(probe, route, catalog)
    text = dump_json(res, args.output)
    if not args.output:
        print(text)
    else:
        print("compat: %s api=%s tier=%s catalog=%d compatible=%d installable=%d" % (
            res["vendor"], res["api"], res["tier"], res["catalog_size"],
            len(res["compatible"]), len(res["installable"])))


if __name__ == "__main__":
    main()