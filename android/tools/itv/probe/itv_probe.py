#!/usr/bin/env python3
"""itv-probe: build itv_probe.json from a device dump (or explicit facts).

Source of truth for *values* is always the device: this tool parses a dump directory laid out
like a device filesystem (build.prop, proc/meminfo, sys/class/display/mode, sys/class/drm/...)
plus optional probe.facts.json overrides for facts that cannot be read from files (decoder
capabilities, HDMI passthrough codecs). Anything not found stays false/empty - never invented.

Unknown hardware is a first-class outcome (AS-3): vendor=Unknown, no capabilities, exit 0.

Usage:
  itv_probe.py --dump fixtures/amlogic_s905x4 -o out/itv_probe.json
  itv_probe.py --unknown --api 19 --ram-mb 1024 -o out/itv_probe.json
"""
import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import ITV_APPS, ROOT, dump_json, tier_for  # noqa: E402

HOOKS_FILE = ITV_APPS / "Capability" / "assets" / "itv_fallback_hooks.json"


def load_hooks():
    return json.loads(HOOKS_FILE.read_text(encoding="utf-8"))


def match_vendor(hooks, hardware, board):
    hay = ((hardware or "") + " " + (board or "")).lower()
    for vendor, cfg in hooks.items():
        for prefix in cfg.get("match", {}).get("hardware", []):
            if prefix and prefix.lower() in hay:
                return vendor, prefix
    return "Unknown", ""


def read_text(path, default=""):
    try:
        return Path(path).read_text(encoding="utf-8", errors="replace").strip()
    except Exception:
        return default


def parse_build_prop(text):
    props = {}
    for line in text.splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        props[k.strip()] = v.strip()
    return props


def parse_meminfo_mb(text):
    m = re.search(r"MemTotal:\s+(\d+)\s+kB", text)
    return int(m.group(1)) // 1024 if m else 0


def short_mode_from_sysfs(value):
    v = value.strip().lower()
    for suffix in ("hz",):
        if v.endswith(suffix):
            v = v[: -len(suffix)]
    return v


def normalize_drm_mode(line):
    """DRM modes lines come as '1920x1080', '1920x1080p60' or '1920x1080i50' depending on kernel."""
    line = line.strip()
    m = re.match(r"^(\d+)x(\d+)([ip]?)(\d{0,3})$", line)
    if not m:
        return ""
    h = int(m.group(2))
    interlace = m.group(3)
    rate = m.group(4) or "60"
    hh = {2160: "2160", 1080: "1080", 720: "720"}.get(h, str(h))
    return "%s%s%s" % (hh, interlace, rate)


def build_probe(dump_dir=None, facts=None, unknown=False):
    facts = dict(facts or {})
    dump = Path(dump_dir) if dump_dir else None
    root = dump or Path("/nonexistent")
    facts_file = root / "probe.facts.json"
    if facts_file.is_file():
        try:
            for k, v in json.loads(facts_file.read_text(encoding="utf-8")).items():
                facts.setdefault(k, v)
        except Exception:
            pass

    build_prop = parse_build_prop(read_text(root / "build.prop") or read_text(root / "system" / "build.prop"))
    meminfo = read_text(root / "proc" / "meminfo")
    ram_mb = parse_meminfo_mb(meminfo)
    api = int(build_prop.get("ro.build.version.sdk", facts.get("api", 0)) or 0)
    release = build_prop.get("ro.build.version.release", facts.get("android", "unknown"))
    board = build_prop.get("ro.product.board", facts.get("soc.board", ""))
    hardware = build_prop.get("ro.board.platform", "") or build_prop.get("ro.hardware", "") or facts.get("soc.hardware", "")
    model = build_prop.get("ro.product.model", facts.get("soc.model", "Unknown"))
    kernel = facts.get("soc.kernel", read_text(root / "proc" / "version"))
    if kernel:
        m = re.search(r"Linux version (\S+)", kernel)
        if m:
            kernel = m.group(1)
    kernel = kernel or "unknown"

    hooks = load_hooks()
    vendor = facts.get("soc.vendor")
    if not vendor:
        vendor, matched_prefix = match_vendor(hooks, hardware, board) if not unknown else ("Unknown", "")
    else:
        matched_prefix = "explicit"

    # display
    modes = []
    sysfs_mode = read_text(root / "sys" / "class" / "display" / "mode")
    if not sysfs_mode and dump:
        p = root / "sys" / "class" / "display" / "mode" / "mode"
        sysfs_mode = read_text(p)
    if sysfs_mode and not unknown:
        modes.append(short_mode_from_sysfs(sysfs_mode))
    drm_modes = read_text(root / "sys" / "class" / "drm" / "card0-HDMI-A-1" / "modes")
    if drm_modes and not unknown:
        for line in drm_modes.splitlines():
            t = normalize_drm_mode(line)
            if t and t not in modes:
                modes.append(t)
    hdr = [x for x in facts.get("display.hdr", "").split(",") if x] if not unknown else []

    # probe.facts.json next to the dump was merged at the top
    def fact_list(key):
        v = facts.get(key, [])
        if isinstance(v, str):
            return [x for x in v.split(",") if x]
        return list(v or [])

    def fact_bool(key, default=False):
        v = facts.get(key, default)
        if isinstance(v, str):
            return v.lower() in ("1", "true", "yes")
        return bool(v)

    passthrough = fact_list("audio.hdmi_passthrough")
    secboot_verity = build_prop.get("ro.boot.veritymode", facts.get("secboot.verity_mode", ""))
    avb = secboot_verity.lower() in ("enforcing", "logging") if secboot_verity else fact_bool("secboot.avb")
    build_type = build_prop.get("ro.build.type", "")
    verity_disablable = build_type in ("userdebug", "eng") or fact_bool("secboot.verity_disablable")

    features = {}
    for f in ("wifi", "bluetooth", "ethernet"):
        features[f] = fact_bool("features." + f)

    tier_override = int(facts.get("perf.tier_override", 0) or 0)
    probe = {
        "soc": {"vendor": vendor, "model": model, "kernel": kernel, "hardware": hardware, "board": board},
        "android": release,
        "api": api,
        "ram_mb": ram_mb,
        "decoder": {
            "h264": fact_bool("decoder.h264"),
            "hevc": fact_bool("decoder.hevc"),
            "av1": fact_bool("decoder.av1"),
            "max_4k60": fact_bool("decoder.max_4k60"),
        },
        "audio": {
            "hdmi_passthrough": [] if unknown else passthrough,
            "pcm_channels": int(facts.get("audio.pcm_channels", 2) or 2),
        },
        "display": {"modes": [] if unknown else modes, "hdr": hdr},
        "input": {
            "tif": fact_bool("input.tif"),
            "cec": fact_bool("input.cec"),
            "hdmi_ports": int(facts.get("input.hdmi_ports", 0) or 0),
        },
        "features": features,
        "storage": {"sd_boot": fact_bool("storage.sd_boot"), "usb_boot": fact_bool("storage.usb_boot"), "emmc": True},
        "secboot": {"avb": avb, "verity_disablable": bool(verity_disablable), "verity_mode": secboot_verity},
        "perf": {"tier": tier_for(api, ram_mb, tier_override), "tier_override": tier_override},
        "probe_source": "unknown" if unknown else ("dump:" + str(dump) if dump else "facts"),
    }
    if matched_prefix and matched_prefix != "explicit":
        probe["soc"]["matched_prefix"] = matched_prefix
    return probe


def parse_facts(pairs):
    out = {}
    for p in pairs or []:
        if "=" not in p:
            raise SystemExit("--fact expects key=value, got: " + p)
        k, v = p.split("=", 1)
        out[k.strip()] = v.strip()
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dump", help="device dump directory")
    ap.add_argument("--fact", action="append", default=[], help="key=value override, repeatable")
    ap.add_argument("--unknown", action="store_true", help="emit a minimal unknown-device probe")
    ap.add_argument("-o", "--output")
    args = ap.parse_args()
    probe = build_probe(args.dump, parse_facts(args.fact), unknown=args.unknown)
    text = dump_json(probe, args.output)
    if not args.output:
        print(text, end="")
    else:
        print("probe written: %s (vendor=%s model=%s tier=T%d modes=%d)" % (
            args.output, probe["soc"]["vendor"], probe["soc"]["model"],
            probe["perf"]["tier"], len(probe["display"]["modes"])))


if __name__ == "__main__":
    main()