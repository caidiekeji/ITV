#!/usr/bin/env python3
"""Verify an APK for the ITV Store catalog and mark its entry verified.

Computes SHA-256, APK signer certificate SHA-256 (via apksigner), and package metadata (via aapt2
badging), then writes store/apps/<id>.json with verified=true and url filled. The URL host must be
present in store/cdn.json cdn_hosts (exact or *.suffix wildcard), otherwise the entry is rejected.

Usage:
  python3 android/tools/itv/store/itv_store_verify.py --id vlc --apk /path/vlc.apk --url https://...
"""
import argparse
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]
STORE = ROOT / "store"


def find_build_tools():
    import os
    sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or "/home/user/toolchain/sdk"
    bt = Path(sdk) / "build-tools"
    for cand in sorted(bt.glob("*"), reverse=True):
        if (cand / "apksigner").exists() and (cand / "aapt2").exists():
            return cand
    raise SystemExit("build-tools not found; set ANDROID_SDK_ROOT")


def host_allowed(host, rules):
    h = host.lower()
    for rule in rules:
        r = rule.lower().strip()
        if r.startswith("*."):
            suffix = r[1:]
            if h.endswith(suffix) and len(h) > len(suffix):
                return True
        elif h == r:
            return True
    return False


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--id", required=True)
    ap.add_argument("--apk", required=True)
    ap.add_argument("--url", required=True)
    ap.add_argument("--min-sdk", type=int)
    ap.add_argument("--required-features", default="")
    ap.add_argument("--abis", default="")
    args = ap.parse_args()

    if not re.match(r"^[a-z0-9][a-z0-9_-]*$", args.id):
        raise SystemExit("id must match ^[a-z0-9][a-z0-9_-]*$ (no path separators): " + args.id)
    apk = Path(args.apk)
    if not apk.is_file():
        raise SystemExit("apk not found: " + str(apk))
    url = args.url
    m = re.match(r"^https://([^/]+)/", url)
    if not m:
        raise SystemExit("url must be https://host/...")
    if "@" in m.group(1) or m.group(1) != m.group(1).strip():
        raise SystemExit("url must not carry userinfo or whitespace in the host")
    cdn = json.loads((STORE / "cdn.json").read_text(encoding="utf-8"))
    if not host_allowed(m.group(1), cdn.get("cdn_hosts", [])):
        raise SystemExit("host not in store/cdn.json cdn_hosts: " + m.group(1))

    bt = find_build_tools()
    sha = hashlib.sha256(apk.read_bytes()).hexdigest()
    certs = subprocess.run([str(bt / "apksigner"), "verify", "--print-certs", str(apk)],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if certs.returncode != 0:
        raise SystemExit("apksigner verify failed: " + certs.stdout)
    signer = ""
    for line in certs.stdout.splitlines():
        if "SHA-256 digest" in line:
            signer = line.split(":", 1)[1].strip().replace(":", "").lower()
            break
    badging = subprocess.run([str(bt / "aapt2"), "dump", "badging", str(apk)],
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if badging.returncode != 0:
        raise SystemExit("aapt2 dump badging failed")
    package = re.search(r"package: name='([^']+)'", badging.stdout)
    vc = re.search(r"versionCode='(\d+)'", badging.stdout)
    vn = re.search(r"versionName='([^']*)'", badging.stdout)
    min_sdk = re.search(r"sdkVersion:'(\d+)'", badging.stdout)
    abis = []
    for line in badging.stdout.splitlines():
        if line.startswith("native-code:"):
            abis.extend(re.findall(r"'([^']+)'", line))

    p = STORE / "apps" / (args.id + ".json")
    if not p.exists():
        raise SystemExit("no seed entry for id " + args.id)
    entry = json.loads(p.read_text(encoding="utf-8"))
    entry.update({
        "package": package.group(1) if package else entry.get("package", ""),
        "version_name": vn.group(1) if vn else "",
        "version_code": int(vc.group(1)) if vc else 0,
        "min_sdk": args.min_sdk if args.min_sdk is not None else (int(min_sdk.group(1)) if min_sdk else 14),
        "abis": [a for a in args.abis.split(",") if a] if args.abis else abis,
        "required_features": [f for f in args.required_features.split(",") if f],
        "size": apk.stat().st_size,
        "sha256": sha,
        "url": url,
        "signer_sha256": signer,
        "verified": True,
        "note": "verified from official distribution",
    })
    p.write_text(json.dumps(entry, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("verified %s: %s v%s (%d), sha256=%s signer=%s" %
          (args.id, entry["package"], entry["version_name"], entry["version_code"], sha[:16], signer[:16]))


if __name__ == "__main__":
    main()