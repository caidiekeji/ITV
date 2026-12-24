#!/usr/bin/env python3
"""itv-soc-purity: PRD L2 gate — business code contains zero SoC names/branches.

Scope: everything under android/packages/apps/ITV (Java, manifests, resources, assets).
The only whitelisted file is Capability/assets/itv_fallback_hooks.json, which is pure data
(hardware-prefix match + sysfs path overrides) consumed by VendorHooks. All SoC/vendor specific
facts live in device/itv/** and host tools, which are not scanned as business code.

Also enforces the device layer cap: each SoC config dir under android/device/itv/<vendor>/<soc>/
must stay <= 300 lines (README excluded from the count but present files all count).

Usage: itv_soc_purity.py [-o out/purity.json]
"""
import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import ANDROID, ITV_APPS, VENDORS, dump_json  # noqa: E402

WHITELIST = {"android/packages/apps/ITV/Capability/assets/itv_fallback_hooks.json"}
VENDOR_WORDS = ["amlogic", "rockchip", "allwinner", "hisilicon", "allwinnertech", "friendlyelec"]
SOC_MODELS = [
    "s905x4", "s905x3", "s905x2", "s905x", "s905", "s805",
    "rk3568", "rk3566", "rk3528", "rk3326", "rk3399", "rk3368",
    "h616", "h618", "h313", "a523",
    "hi3798mv300", "hi3798mv200", "hi3798mv100", "hi3798",
]
CODE_SUFFIXES = {".java", ".kt", ".xml", ".json", ".rc", ".prop", ".mk", ".bp", ".gradle", ".sh", ".kl"}
DEVICE_LINE_CAP = 300
TOKEN_RE = re.compile(r"(?<![A-Za-z0-9_])(%s)(?![A-Za-z0-9_])" %
                      "|".join(sorted(VENDOR_WORDS + SOC_MODELS, key=len, reverse=True)), re.IGNORECASE)


def scan_business_code(root):
    violations = []
    scanned = 0
    apps_dir = Path(root) / "android" / "packages" / "apps" / "ITV"
    for f in sorted(apps_dir.rglob("*")):
        if not f.is_file() or f.suffix.lower() not in CODE_SUFFIXES:
            continue
        rel = str(f.relative_to(root)).replace("\\", "/")
        if rel in WHITELIST:
            continue
        scanned += 1
        try:
            text = f.read_text(encoding="utf-8", errors="replace")
        except OSError:
            continue
        for idx, line in enumerate(text.splitlines(), 1):
            for m in TOKEN_RE.finditer(line):
                violations.append({"file": rel, "line": idx, "match": m.group(1), "text": line.strip()[:160]})
    return scanned, violations


def device_layer_lines(root):
    base = Path(root) / "android" / "device" / "itv"
    out = {}
    if not base.is_dir():
        return out
    # only real vendor dirs: common/ and template/ are shared scaffolding, not per-SoC layers
    for vendor in sorted(p for p in base.iterdir() if p.is_dir() and p.name in VENDORS):
        for soc in sorted(p for p in vendor.iterdir() if p.is_dir()):
            n = 0
            for f in soc.rglob("*"):
                if f.is_file() and f.name != "README.md":
                    n += sum(1 for _ in f.open(encoding="utf-8", errors="replace"))
            out["%s/%s" % (vendor.name, soc.name)] = n
    return out


def run(root):
    scanned, violations = scan_business_code(root)
    dev = device_layer_lines(root)
    over_cap = {k: v for k, v in dev.items() if v > DEVICE_LINE_CAP}
    ok = not violations and not over_cap
    return {
        "ok": ok,
        "scanned_files": scanned,
        "whitelist": sorted(WHITELIST),
        "violations": violations,
        "device_lines": dev,
        "device_line_cap": DEVICE_LINE_CAP,
        "device_over_cap": over_cap,
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=str(ANDROID.parent))
    ap.add_argument("-o", "--output")
    args = ap.parse_args()
    res = run(args.root)
    if args.output:
        dump_json(res, args.output)
        print("purity %s: scanned=%d violations=%d over_cap=%d" % (
            "PASS" if res["ok"] else "FAIL", res["scanned_files"], len(res["violations"]), len(res["device_over_cap"])))
    else:
        print(json.dumps(res, ensure_ascii=False, indent=1))
    sys.exit(0 if res["ok"] else 1)


if __name__ == "__main__":
    main()