#!/usr/bin/env python3
"""Pack and sign the ITV Store catalog.

Reads store/apps/*.json and store/cdn.json, writes store/catalog.json (sorted, deterministic),
signs it with an RSA-SHA256 (PKCS#1 v1.5) key supplied via --key, writes store/catalog.sig
and out/store/catalog_bundle.zip (USB import format: catalog.json + catalog.sig).

The signing key must live outside the repository (release keys never ship in the tree).

Usage: python3 android/tools/itv/store/itv_store_pack.py --key /secure/itv_store_private.pem
       [--pub keys/itv_store_public.pem] [--out out/store]
"""
import argparse
import base64
import hashlib
import json
import subprocess
import sys
import zipfile
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]
STORE = ROOT / "store"

FIELDS = ["id", "name", "package", "category", "version_name", "version_code", "min_sdk", "abis",
          "required_features", "size", "sha256", "url", "signer_sha256", "official_page", "verified", "note"]


def load_apps():
    apps = []
    for p in sorted((STORE / "apps").glob("*.json")):
        d = json.loads(p.read_text(encoding="utf-8"))
        entry = {k: d.get(k) for k in FIELDS if k in d}
        entry.setdefault("verified", False)
        apps.append(entry)
    apps.sort(key=lambda a: a["id"])
    return apps


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--key", required=True, help="store-signing private key outside the repo")
    ap.add_argument("--pub", default=str(ROOT / "keys" / "itv_store_public.pem"))
    ap.add_argument("--out", default=str(ROOT / "out" / "store"))
    args = ap.parse_args()

    root_resolved = ROOT.resolve()
    key_path = Path(args.key).resolve()
    in_repo = (key_path == root_resolved or root_resolved in key_path.parents)
    if in_repo:
        print("refusing to sign the store catalog with an in-repo key: %s (pass --key /secure/out/of/repo.pem)" % key_path,
              file=sys.stderr)
        sys.exit(1)
    if not key_path.is_file():
        print("store-signing key not found: %s (release keys never live in the repo)" % key_path, file=sys.stderr)
        sys.exit(1)

    cdn = json.loads((STORE / "cdn.json").read_text(encoding="utf-8")) if (STORE / "cdn.json").exists() else {}
    apps = load_apps()
    pins = cdn.get("tls_pin_sha256", "")
    if pins and not (isinstance(pins, str) and pins.strip() and cdn.get("tls_pin_attested") is True):
        print("tls_pin_sha256 requires tls_pin_attested=true (verified against the real CDN certificate); "
              "refusing to sign an unverified pin", file=sys.stderr)
        sys.exit(1)
    catalog = {
        "schema": 1,
        "key_id": cdn.get("key_id", "itv-store-test-1"),
        "generated_at": cdn.get("generated_at") or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "cdn_hosts": cdn.get("cdn_hosts", []),
        "tls_pin_sha256": pins,
        "apps": apps,
    }
    raw = (json.dumps(catalog, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    (STORE / "catalog.json").write_bytes(raw)

    sig = subprocess.run(["openssl", "dgst", "-sha256", "-sign", args.key], input=raw,
                         stdout=subprocess.PIPE, check=True).stdout
    (STORE / "catalog.sig").write_bytes(sig)

    # verify with the public key so a broken key pairing fails the build instead of shipping
    v = subprocess.run(["openssl", "dgst", "-sha256", "-verify", args.pub, "-signature", str(STORE / "catalog.sig")],
                       input=raw, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if v.returncode != 0:
        print("catalog signature self-check failed:", v.stdout.decode(), file=sys.stderr)
        sys.exit(1)

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    bundle = out / "catalog_bundle.zip"
    with zipfile.ZipFile(bundle, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("catalog.json", raw)
        z.writestr("catalog.sig", sig)
    verified = sum(1 for a in apps if a.get("verified"))
    print("catalog: %d apps (%d verified, %d pending), %d bytes, sha256=%s"
          % (len(apps), verified, len(apps) - verified, len(raw), hashlib.sha256(raw).hexdigest()[:16]))
    print("bundle:", bundle)


if __name__ == "__main__":
    main()