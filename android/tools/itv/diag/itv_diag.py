#!/usr/bin/env python3
"""itv-diag: host-side diagnostics bundle (support workflow, PRD FR-16/FR-17).

Collects probe/route/compat JSON, logs and build info into a zip with a manifest, and redacts
device identifiers (MAC / serial / android_id) to an 8-hex-char salted-or-plain hash prefix —
same rule as the on-device DiagExporter: identifiers never leave the device in clear text.
Privacy default (PRD FR-12): zero upload; this tool only writes a local zip.

Usage:
  itv_diag.py --probe out/itv_probe.json [--route out/route.json] [--compat out/compat.json]
              [--logs DIR] [--note "text"] [--out out/diag/itv_diag_<ts>.zip]
"""
import argparse
import hashlib
import json
import re
import sys
import time
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import ROOT, dump_json, sha256_file  # noqa: E402

MAC_RE = re.compile(r"\b([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})\b")
IDENTIFIER_KEYS = {"mac", "mac_address", "wifi_mac", "bt_mac", "serial", "serial_no", "serialno",
                   "android_id", "androidid", "device_id", "imei", "ssid"}
HEX64_RE = re.compile(r"\b[0-9a-fA-F]{16,}\b")


def h8(value, salt=""):
    return hashlib.sha256((salt + value).encode("utf-8")).hexdigest()[:8]


def redact_text(text, salt=""):
    """Hash MAC addresses and long hex identifiers found in free text."""
    def mac_sub(m):
        return "mac-" + h8(m.group(1).lower(), salt)
    text = MAC_RE.sub(mac_sub, text)
    return HEX64_RE.sub(lambda m: "h-" + h8(m.group(0).lower(), salt), text)


def redact_obj(obj, salt=""):
    if isinstance(obj, dict):
        out = {}
        for k, v in obj.items():
            if k.lower() in IDENTIFIER_KEYS and isinstance(v, (str, int)) and str(v):
                out[k] = "h-" + h8(str(v), salt)
            else:
                out[k] = redact_obj(v, salt)
        return out
    if isinstance(obj, list):
        return [redact_obj(x, salt) for x in obj]
    if isinstance(obj, str):
        return redact_text(obj, salt)
    return obj


def collect(probe=None, route=None, compat=None, logs_dir=None, note="", out_path=None, salt=""):
    files = {}
    if probe:
        p = Path(probe)
        files["probe.json"] = json.dumps(redact_obj(json.loads(p.read_text(encoding="utf-8")), salt),
                                         ensure_ascii=False, indent=1)
    if route:
        files["route.json"] = json.dumps(redact_obj(json.loads(Path(route).read_text(encoding="utf-8")), salt),
                                         ensure_ascii=False, indent=1)
    if compat:
        files["compat.json"] = json.dumps(redact_obj(json.loads(Path(compat).read_text(encoding="utf-8")), salt),
                                          ensure_ascii=False, indent=1)
    if logs_dir:
        for f in sorted(Path(logs_dir).rglob("*")):
            if f.is_file():
                rel = "logs/" + str(f.relative_to(logs_dir)).replace("\\", "/")
                files[rel] = redact_text(f.read_text(encoding="utf-8", errors="replace"), salt)
    info = {
        "tool": "itv-diag",
        "created_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "note": redact_text(note, salt),
        "repo_version": (ROOT / "VERSION").read_text(encoding="utf-8").strip()
        if (ROOT / "VERSION").is_file() else "unknown",
        "redaction": "MAC/serial/android_id hashed to 8 hex chars; no upload performed",
        "files": sorted(files.keys()),
    }
    files["info.json"] = json.dumps(info, ensure_ascii=False, indent=1)
    manifest = {"files": [{"name": n, "size": len(c.encode("utf-8")),
                           "sha256": hashlib.sha256(c.encode("utf-8")).hexdigest()}
                          for n, c in sorted(files.items())]}
    files["manifest.json"] = json.dumps(manifest, ensure_ascii=False, indent=1)
    out = Path(out_path or (ROOT / "out" / "diag" / ("itv_diag_%s.zip" % time.strftime("%Y%m%d_%H%M%S", time.gmtime()))))
    out.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out, "w", compression=zipfile.ZIP_DEFLATED) as z:
        for n, c in sorted(files.items()):
            z.writestr(n, c)
    return {"path": str(out), "sha256": sha256_file(out), "size": out.stat().st_size,
            "files": sorted(files.keys())}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--probe", default="")
    ap.add_argument("--route", default="")
    ap.add_argument("--compat", default="")
    ap.add_argument("--logs", default="")
    ap.add_argument("--note", default="")
    ap.add_argument("--salt", default="", help="optional salt for identifier hashing (not stored)")
    ap.add_argument("-o", "--output", default="")
    args = ap.parse_args()
    if not (args.probe or args.route or args.compat or args.logs):
        ap.error("at least one of --probe/--route/--compat/--logs is required")
    res = collect(args.probe, args.route, args.compat, args.logs, args.note, args.output, args.salt)
    print(json.dumps(res, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()