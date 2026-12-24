#!/usr/bin/env python3
"""Copy runtime assets (store catalog + public keys) into module asset dirs for AOSP builds.

The host APK build reads these files directly from store/ and keys/ (see android/build/apps.json),
so the copies are gitignored and only exist for Soong (lane D). Run before `m ITVStore ITVOta`.
"""
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ITV = ROOT / "android" / "packages" / "apps" / "ITV"
COPIES = [
    ("store/catalog.json", "Store/assets/catalog.json"),
    ("store/catalog.sig", "Store/assets/catalog.sig"),
    ("keys/itv_store_public.pem", "Store/assets/store_public.pem"),
    ("keys/itv_ota_public.pem", "Ota/assets/ota_public.pem"),
]


def main():
    for src, dst in COPIES:
        s = ROOT / src
        d = ITV / dst
        if not s.is_file():
            raise SystemExit("missing asset source: %s" % s)
        d.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(s, d)
        print("synced %s -> %s" % (src, dst))


if __name__ == "__main__":
    main()
