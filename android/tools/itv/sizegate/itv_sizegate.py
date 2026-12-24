#!/usr/bin/env python3
"""itv-sizegate: PRD §10.2 budget gate. Over budget => exit code 1 (CI fails).

Checks
  apk mode     ITV APK total against the tier budget (T1/T3 <=20MB, T4 <=12MB); per-APK listing;
               optional baseline growth guard ("APK 增量 <=40KB" per change, override with --shave-note).
  image mode   system/vendor/product image sizes read from raw or Android sparse files against the
               tier budget table; preinstalled app dirs counted inside system.img; service count read
               from rc files inside system/vendor image (or --rc-dir); patch file count in patches/.
  code mode    ITV Java line count <= 35k.

Usage:
  itv_sizegate.py --tier T1 --apks out/apk --patches android/patches
  itv_sizegate.py --tier T3 --target-dir out/target/product/itv_s905x4 [--rc-dir dir]
"""
import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "repack"))
from itv_common import ROOT, dump_json  # noqa: E402

MB = 1024 * 1024
BUDGETS = {
    "T1": {"system_mb": 900, "vendor_mb": 300, "product_mb": 120, "preinstall": 8, "services": 25,
           "patch_files": 40, "itv_apk_mb": 20, "code_lines": 35000},
    "T2": {"system_mb": 900, "vendor_mb": 300, "product_mb": 120, "preinstall": 8, "services": 25,
           "patch_files": 40, "itv_apk_mb": 20, "code_lines": 35000},
    "T3": {"system_mb": 600, "vendor_mb": 200, "product_mb": 60, "preinstall": 8, "services": 25,
           "patch_files": 40, "itv_apk_mb": 20, "code_lines": 35000},
    "T4": {"system_mb": 500, "vendor_mb": None, "product_mb": 40, "preinstall": 12, "services": 25,
           "patch_files": 40, "itv_apk_mb": 12, "code_lines": 35000},
}
SPARSE_MAGIC = 0xED26FF3A
APK_GROWTH_LIMIT = 40 * 1024


def image_raw_size(path):
    """Raw (unsparsed) size of an image file, without materialising it."""
    with open(path, "rb") as f:
        head = f.read(28)
    if len(head) == 28:
        magic, _maj, _min, _fhs, _chs, blk_sz, total_blks = __import__("struct").unpack_from("<IHHHHII", head, 0)
        if magic == SPARSE_MAGIC:
            return total_blks * blk_sz
    return Path(path).stat().st_size


def find_images(target_dir):
    """Locate system/vendor/product images under a target dir (or a single dir holding them)."""
    files = [p for p in Path(target_dir).rglob("*") if p.is_file() and p.suffix == ".img"]
    out = {"system": None, "vendor": None, "product": None}
    for p in files:
        n = p.name.lower()
        for key in ("system", "vendor", "product"):
            if n == key + ".img" or n.startswith(key + ".") or n == "itv_" + key + ".img" or n.startswith("itv_" + key + "_"):
                if out[key] is None or p.stat().st_size > out[key].stat().st_size:
                    out[key] = p
    return out


def count_preinstall(system_img, tmpdir):
    """Count app directories under /system/priv-app and /system/app inside system.img."""
    from itv_repack import Ext4, is_sparse, sparse_to_raw
    system_img = Path(system_img)
    work = Path(tmpdir) / "system_for_gate.img"
    data = system_img.read_bytes()
    if is_sparse(data):
        raw, _ = sparse_to_raw(data)
        work.write_bytes(raw)
    else:
        work = system_img
    e = Ext4(work)
    count = 0
    names = []
    for base in ("/system/priv-app", "/system/app"):
        for name, mode, _ in e.ls(base):
            if mode.startswith("04"):
                count += 1
                names.append(base + "/" + name)
    return count, names


def count_services_from_rc(rc_files):
    names = set()
    pat = re.compile(r"^\s*service\s+([A-Za-z0-9_.\-]+)")
    for f in rc_files:
        try:
            for line in Path(f).read_text(encoding="utf-8", errors="replace").splitlines():
                m = pat.match(line)
                if m:
                    names.add(m.group(1))
        except OSError:
            continue
    return sorted(names)


def count_services_in_images(images, tmpdir):
    from itv_repack import Ext4, is_sparse, sparse_to_raw
    rc_host = []
    work = Path(tmpdir)
    for key in ("system", "vendor"):
        img = images.get(key)
        if not img:
            continue
        data = Path(img).read_bytes()
        raw_img = work / (key + "_for_gate.img")
        if is_sparse(data):
            raw, _ = sparse_to_raw(data)
            raw_img.write_bytes(raw)
        else:
            raw_img = Path(img)
        e = Ext4(raw_img)
        dirs = ["/system/etc/init"] if key == "system" else ["/vendor/etc/init", "/vendor/etc/init/hw"]
        for d in dirs:
            for name, mode, _ in e.ls(d):
                if not mode.startswith("10") or not name.endswith(".rc"):
                    continue
                out = work / (key + "_" + name)
                if e.dump(d + "/" + name, str(out)):
                    rc_host.append(out)
    return rc_host


def count_patch_files(patches_dir):
    p = Path(patches_dir)
    if not p.is_dir():
        return 0, []
    files = [f for f in p.rglob("*") if f.is_file() and f.name not in ("README.md", ".gitkeep")]
    return len(files), [str(f.relative_to(p)) for f in sorted(files)]


def count_code_lines(root=ROOT):
    total = 0
    per = {}
    for f in (Path(root) / "android" / "packages" / "apps" / "ITV").rglob("*.java"):
        n = sum(1 for _ in f.open(encoding="utf-8", errors="replace"))
        per[str(f.relative_to(root))] = n
        total += n
    return total, per


def run_gate(tier="T1", apks_dir=None, target_dir=None, rc_dir=None, patches_dir=None,
             baseline=None, shave_note=None, tmpdir=None, check_code=True):
    import tempfile
    budget = BUDGETS[tier]
    checks = []

    def add(name, value, limit, unit, ok, detail=""):
        checks.append({"check": name, "value": value, "limit": limit, "unit": unit, "ok": ok, "detail": detail})

    if apks_dir:
        apks = sorted(p for p in Path(apks_dir).glob("*.apk"))
        if not apks:
            add("itv_apk_total", 0, budget["itv_apk_mb"], "MB", False, "no APK found in %s" % apks_dir)
        total = sum(p.stat().st_size for p in apks)
        per = {p.name: p.stat().st_size for p in apks}
        add("itv_apk_total", round(total / MB, 3), budget["itv_apk_mb"], "MB",
            total <= budget["itv_apk_mb"] * MB, "%d apks" % len(apks))
        add("itv_apk_count", len(apks), 16, "files", len(apks) <= 16, "main 7 + legacy 4 = 11 expected")
        if baseline:
            b = json.loads(Path(baseline).read_text(encoding="utf-8"))
            base_total = b.get("total_size") or sum(x.get("size", 0) for x in b.get("apps", []))
            growth = total - base_total
            ok = growth <= APK_GROWTH_LIMIT or bool(shave_note)
            add("itv_apk_growth", growth, APK_GROWTH_LIMIT, "bytes", ok,
                "shave note: %s" % shave_note if shave_note else "vs baseline %d" % base_total)

    if target_dir:
        images = find_images(target_dir)
        for key in ("system", "vendor", "product"):
            img = images.get(key)
            lim = budget.get(key + "_mb")
            if img is None:
                # system.img is mandatory; vendor/product may be absent (stock vendor kept, no product partition)
                add(key + "_image", None, lim, "MB", key != "system",
                    "not present (optional)" if key != "system" else "system.img not found under %s" % target_dir)
                continue
            size = image_raw_size(img)
            if lim is None:
                add(key + "_image", round(size / MB, 2), None, "MB", True, "%s kept stock (no budget)" % img.name)
            else:
                add(key + "_image", round(size / MB, 2), lim, "MB", size <= lim * MB, img.name)

        own_tmp = tmpdir is None
        if own_tmp:
            tmpdir = tempfile.mkdtemp(prefix="itv_sizegate_")
        try:
            if images.get("system"):
                try:
                    n, names = count_preinstall(images["system"], tmpdir)
                    add("preinstall_apps", n, budget["preinstall"], "dirs", n <= budget["preinstall"],
                        ",".join(names)[:400])
                except Exception as ex:  # noqa: BLE001 - reported as failed check
                    add("preinstall_apps", None, budget["preinstall"], "dirs", False,
                        "cannot inspect system.img: %s" % ex)
            rc_files = []
            if rc_dir:
                rc_files = [p for p in Path(rc_dir).rglob("*.rc")]
            elif images.get("system") or images.get("vendor"):
                try:
                    rc_files = count_services_in_images(images, tmpdir)
                except Exception as ex:  # noqa: BLE001
                    add("services", None, budget["services"], "services", False, "cannot read rc: %s" % ex)
            if rc_files:
                names = count_services_from_rc(rc_files)
                add("services", len(names), budget["services"], "services", len(names) <= budget["services"],
                    ",".join(names)[:400])
            elif not any(c["check"] == "services" for c in checks):
                add("services", None, budget["services"], "services", False,
                    "no rc files available (pass --rc-dir or images)")
        finally:
            if own_tmp:
                __import__("shutil").rmtree(tmpdir, ignore_errors=True)

    if patches_dir:
        n, files = count_patch_files(patches_dir)
        add("patch_files", n, budget["patch_files"], "files", n <= budget["patch_files"],
            ",".join(files[:10]) + ("..." if len(files) > 10 else ""))

    if check_code:
        lines, per = count_code_lines()
        add("itv_code_lines", lines, budget["code_lines"], "lines", lines <= budget["code_lines"],
            "%d java files" % len(per))

    ok = all(c["ok"] for c in checks)
    return {"tier": tier, "ok": ok, "budget": budget, "checks": checks}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tier", choices=sorted(BUDGETS), default="T1")
    ap.add_argument("--apks", default=str(ROOT / "out" / "apk"))
    ap.add_argument("--target-dir", default="")
    ap.add_argument("--rc-dir", default="")
    ap.add_argument("--patches", default=str(ROOT / "android" / "patches"))
    ap.add_argument("--baseline", default="")
    ap.add_argument("--shave-note", default="")
    ap.add_argument("--no-code", action="store_true")
    ap.add_argument("-o", "--output", default="")
    args = ap.parse_args()
    res = run_gate(args.tier, args.apks, args.target_dir or None, args.rc_dir or None,
                   args.patches or None, args.baseline or None, args.shave_note or None,
                   check_code=not args.no_code)
    text = dump_json(res, args.output or None)
    if not args.output:
        print(text)
    else:
        print("sizegate %s: %s" % ("PASS" if res["ok"] else "FAIL",
                                   ", ".join("%s=%s/%s" % (c["check"], c["value"], c["limit"]) for c in res["checks"])))
    sys.exit(0 if res["ok"] else 1)


if __name__ == "__main__":
    main()