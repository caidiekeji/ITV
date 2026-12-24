#!/usr/bin/env python3
"""Shared helpers for the ITV host-side tools (Python 3 stdlib only)."""
import hashlib
import json
import os
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[4]
ANDROID = ROOT / "android"
ITV_APPS = ANDROID / "packages" / "apps" / "ITV"
ITV_TOOLS = ANDROID / "tools" / "itv"
DEVICE = ANDROID / "device" / "itv"
STORE = ROOT / "store"
KEYS = ROOT / "keys"

VENDORS = ["amlogic", "rockchip", "allwinner", "hisilicon"]


def sha256_file(path, chunk=1 << 20):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(chunk), b""):
            h.update(b)
    return h.hexdigest()


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


def dump_json(obj, path=None, indent=2):
    text = json.dumps(obj, ensure_ascii=False, indent=indent, sort_keys=False) + "\n"
    if path:
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        Path(path).write_text(text, encoding="utf-8")
    return text


def run(cmd, cwd=None, input_bytes=None, check=True, timeout=None, env=None):
    p = subprocess.run(
        cmd, cwd=cwd, input=input_bytes,
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        timeout=timeout, env=env,
    )
    out = p.stdout or b""
    if check and p.returncode != 0:
        raise RuntimeError("command failed (%d): %s\n%s" %
                           (p.returncode, " ".join(str(c) for c in cmd),
                            out.decode("utf-8", "replace")[-3000:]))
    return p.returncode, out


def openssl_sign(key_path, data):
    _, out = run(["openssl", "dgst", "-sha256", "-sign", str(key_path)], input_bytes=data)
    return out


def openssl_verify_file(pub_path, sig_path, data_path):
    code, out = run(["openssl", "dgst", "-sha256", "-verify", str(pub_path),
                     "-signature", str(sig_path), str(data_path)], check=False)
    return code == 0


def find_build_tools():
    sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    cands = []
    if sdk:
        cands.append(Path(sdk))
    cands.append(Path("/home/user/toolchain/sdk"))
    for sdk_dir in cands:
        bt = sdk_dir / "build-tools"
        if bt.is_dir():
            for c in sorted(bt.iterdir(), reverse=True):
                if (c / "apksigner").exists() and (c / "aapt2").exists():
                    return c
    return None


def eprint(*a):
    print(*a, file=sys.stderr)


def tier_for(api, ram_mb, override=0):
    if override and 1 <= override <= 4:
        return override
    if api >= 30 and ram_mb >= 2048:
        return 1
    if api >= 27 and ram_mb >= 1024:
        return 2
    if api >= 23:
        return 3
    return 4


def jassert(cond, msg):
    if not cond:
        raise AssertionError(msg)