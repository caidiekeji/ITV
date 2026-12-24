#!/usr/bin/env python3
"""itv-ota-pack: build a signed OTA package consumed by ITVOta (OtaRules.java).

Package layout (zip, stored entries, fixed timestamps for reproducibility):
  manifest.json   {"kind","version_name","version_code","rollback_index","patch_date","notes","payload":[{file,sha256,size}]}
  manifest.sig    raw RSA-SHA256 signature over the exact manifest.json bytes (PKCS#1 v1.5)
  payload/<file>  payload files, names unique, no path components

Device verification order: payload SHA-256 -> signature -> rollback_index -> patch_date.

Usage:
  itv_ota_pack.py --kind app --version-name 5.0.1 --version-code 50001 --rollback-index 1 \
      --patch-date 2026-12-01 --key keys/itv_ota_private.pem --payload out/apk/*.apk \
      --out out/ota/itv_ota_5.0.1.zip
  itv_ota_pack.py --verify out/ota/itv_ota_5.0.1.zip --pubkey keys/itv_ota_public.pem
"""
import argparse
import datetime
import hashlib
import json
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import dump_json, sha256_file  # noqa: E402

FIXED_ZIP_TIME = (2020, 1, 1, 0, 0, 0)


def sha256_bytes(b):
    return hashlib.sha256(b).hexdigest()


def validate_manifest_fields(kind, version_name, version_code, rollback_index, patch_date, payload):
    if kind not in ("app", "system"):
        raise ValueError("kind must be app or system")
    if not version_name:
        raise ValueError("version_name required")
    if not isinstance(version_code, int) or version_code <= 0:
        raise ValueError("version_code must be a positive integer")
    if not isinstance(rollback_index, int) or rollback_index < 0:
        raise ValueError("rollback_index must be a non-negative integer")
    if not re.match(r"^\d{4}-\d{2}-\d{2}$", patch_date or ""):
        raise ValueError("patch_date must be YYYY-MM-DD")
    datetime.date.fromisoformat(patch_date)  # raises on impossible dates
    if not payload:
        raise ValueError("at least one payload file required")
    names = [p["file"] for p in payload]
    if len(set(names)) != len(names):
        raise ValueError("duplicate payload file names")


def sign_manifest(manifest_bytes, key_path):
    with tempfile.TemporaryDirectory() as td:
        mf = Path(td) / "manifest.json"
        sf = Path(td) / "manifest.sig"
        mf.write_bytes(manifest_bytes)
        subprocess.run(["openssl", "dgst", "-sha256", "-sign", str(key_path), "-out", str(sf), str(mf)],
                       check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        return sf.read_bytes()


def manifest_bytes_of(manifest):
    # sorted keys + fixed separators: signature is over these exact bytes
    return (json.dumps(manifest, ensure_ascii=False, sort_keys=True, indent=1) + "\n").encode("utf-8")


def pack(kind, version_name, version_code, rollback_index, patch_date, notes, key_path, payload_paths, out_path):
    payload = []
    seen = set()
    for p in payload_paths:
        p = Path(p)
        if not p.is_file():
            raise ValueError("payload file not found: %s" % p)
        if p.name in seen:
            raise ValueError("duplicate payload basename: " + p.name)
        seen.add(p.name)
        payload.append({"file": p.name, "sha256": sha256_file(p), "size": p.stat().st_size})
    payload.sort(key=lambda x: x["file"])
    validate_manifest_fields(kind, version_name, version_code, rollback_index, patch_date, payload)
    manifest = {
        "kind": kind,
        "version_name": version_name,
        "version_code": version_code,
        "rollback_index": rollback_index,
        "patch_date": patch_date,
        "notes": notes or "",
        "payload": payload,
    }
    mbytes = manifest_bytes_of(manifest)
    sig = sign_manifest(mbytes, key_path)
    out_path = Path(out_path)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out_path, "w", compression=zipfile.ZIP_STORED) as z:
        for name, data in (("manifest.json", mbytes), ("manifest.sig", sig)):
            zi = zipfile.ZipInfo(name, FIXED_ZIP_TIME)
            zi.external_attr = 0o644 << 16
            z.writestr(zi, data)
        for item in payload:
            src = next(p for p in payload_paths if Path(p).name == item["file"])
            zi = zipfile.ZipInfo("payload/" + item["file"], FIXED_ZIP_TIME)
            zi.external_attr = 0o644 << 16
            z.writestr(zi, Path(src).read_bytes())
    return {
        "path": str(out_path),
        "sha256": sha256_file(out_path),
        "size": out_path.stat().st_size,
        "kind": kind,
        "version_name": version_name,
        "version_code": version_code,
        "rollback_index": rollback_index,
        "patch_date": patch_date,
        "payload": payload,
    }


def verify(pkg_path, pubkey_path):
    """Re-run the device checks on the host: payload hashes -> signature -> fields."""
    with zipfile.ZipFile(pkg_path) as z:
        names = z.namelist()
        if "manifest.json" not in names or "manifest.sig" not in names:
            return {"ok": False, "code": "E_PARSE", "message": "manifest.json / manifest.sig missing"}
        mbytes = z.read("manifest.json")
        sig = z.read("manifest.sig")
        m = json.loads(mbytes.decode("utf-8"))
        hashes = {}
        sizes = {}
        for n in names:
            if n.startswith("payload/") and not n.endswith("/"):
                base = n[len("payload/"):]
                if "/" in base or "\\" in base or base.startswith("."):
                    return {"ok": False, "code": "E_PARSE", "message": "unsafe payload path: " + n}
                hashes[base] = sha256_bytes(z.read(n))
                sizes[base] = z.getinfo(n).file_size
    declared = [item["file"] for item in m.get("payload", [])]
    if not declared or len(declared) != len(set(declared)) or set(declared) != set(hashes.keys()):
        return {"ok": False, "code": "E_PARSE",
                "message": "archive payload set does not match signed manifest"}
    for item in m.get("payload", []):
        if hashes.get(item["file"]) != item["sha256"] or sizes.get(item["file"]) != item.get("size"):
            return {"ok": False, "code": "E_SHA256", "message": "payload hash/size mismatch: " + item["file"]}
    with tempfile.TemporaryDirectory() as td:
        mf = Path(td) / "manifest.json"
        sf = Path(td) / "manifest.sig"
        mf.write_bytes(mbytes)
        sf.write_bytes(sig)
        p = subprocess.run(["openssl", "dgst", "-sha256", "-verify", str(pubkey_path), "-signature", str(sf), str(mf)],
                           stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        if p.returncode != 0:
            return {"ok": False, "code": "E_SIGNATURE", "message": "manifest signature invalid"}
    if len(m.get("payload", [])) == 0:
        return {"ok": False, "code": "E_PARSE", "message": "payload empty"}
    return {"ok": True, "code": None, "message": "ok", "manifest": m,
            "sha256": sha256_file(pkg_path)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--kind", choices=["app", "system"], default="app")
    ap.add_argument("--version-name", default="")
    ap.add_argument("--version-code", type=int, default=0)
    ap.add_argument("--rollback-index", type=int, default=-1)
    ap.add_argument("--patch-date", default="")
    ap.add_argument("--notes", default="")
    ap.add_argument("--key", default="keys/itv_ota_private.pem")
    ap.add_argument("--payload", nargs="*", default=[])
    ap.add_argument("--out", default="")
    ap.add_argument("--verify", default="")
    ap.add_argument("--pubkey", default="keys/itv_ota_public.pem")
    ap.add_argument("--manifest-out", default="")
    args = ap.parse_args()

    if args.verify:
        res = verify(args.verify, args.pubkey)
        print(json.dumps(res, ensure_ascii=False, indent=1))
        sys.exit(0 if res["ok"] else 2)

    out = args.out or ("out/ota/itv_ota_%s.zip" % args.version_name)
    info = pack(args.kind, args.version_name, args.version_code, args.rollback_index, args.patch_date,
                args.notes, args.key, args.payload, out)
    res = verify(out, args.pubkey)
    if not res["ok"]:
        Path(out).unlink(missing_ok=True)
        print("ota pack self-verify failed: %s" % res, file=sys.stderr)
        sys.exit(2)
    info["verified"] = True
    print(json.dumps(info, ensure_ascii=False, indent=1))
    if args.manifest_out:
        dump_json(info, args.manifest_out)


if __name__ == "__main__":
    main()