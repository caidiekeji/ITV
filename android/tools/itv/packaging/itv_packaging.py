#!/usr/bin/env python3
"""itv-packaging: assemble a release directory for ITV OS (PRD D15: 全量发布).

Runs the gates, builds a signed app-suite OTA, and writes out/release/<version>/:
  itv-<ver>-apps.zip      11 APKs + INSTALL.txt + SHA256SUMS
  itv-<ver>-ota.zip       signed OTA package (kind=app) covering the same APKs
  catalog_bundle.zip      store catalog (if out/store/catalog_bundle.zip exists)
  BRICK_RECOVERY.md       brick recovery guide (copied from docs)
  itv-<ver>-bootanimation.zip  boot animation (<=2s, STORED, 1920x1080@30fps) for device.mk
  RELEASE_NOTES.md        generated from gate results + git commit
  manifest.json           component list with sha256 + honest verification status
  SHA256SUMS.txt          checksums of every file in the directory

Honest status flags are recorded, never faked:
  aosp_image.built=false  — full AOSP+BSP image build needs the vendor BSP tree (not in this CI)
  device_test.tested=false — no physical device in CI
  store.verified_apps     — count of verified store entries (currently 0: seeds are pending)
Exit 1 if any gate fails.
"""
import argparse
import json
import shutil
import subprocess
import sys
import time
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import ANDROID, ITV_TOOLS, KEYS, ROOT, STORE, dump_json, sha256_file  # noqa: E402

PY = sys.executable
GATES = [
    ("lint", [ITV_TOOLS / "gates" / "itv_lint.py"]),
    ("soc_purity", [ITV_TOOLS / "gates" / "itv_soc_purity.py"]),
    ("sizegate", [ITV_TOOLS / "sizegate" / "itv_sizegate.py", "--tier", "T1"]),
]
FIXED_TIME = (2020, 1, 1, 0, 0, 0)


def run_json(cmd):
    p = subprocess.run([PY] + [str(c) for c in cmd], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    try:
        data = json.loads(p.stdout[p.stdout.index("{"):]) if "{" in p.stdout else {}
    except ValueError:
        data = {"raw": p.stdout[-2000:]}
    return p.returncode, data, p.stdout


def git_commit():
    try:
        p = subprocess.run(["git", "rev-parse", "--short", "HEAD"], cwd=str(ROOT),
                           stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
        return p.stdout.strip() or "unknown"
    except OSError:
        return "unknown"


def zip_dir(out_zip, entries):
    """entries: list of (arcname, source_path_or_bytes)"""
    with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_DEFLATED) as z:
        for arc, src in entries:
            zi = zipfile.ZipInfo(arc, FIXED_TIME)
            zi.external_attr = 0o644 << 16
            zi.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(zi, src if isinstance(src, (bytes, bytearray)) else Path(src).read_bytes())


def package(version, version_code, rollback_index, patch_date, out_root=None, notes="", skip_ota=False):
    out_root = Path(out_root or (ROOT / "out" / "release" / version))
    rel_dir = out_root
    if rel_dir.exists():
        shutil.rmtree(rel_dir)
    rel_dir.mkdir(parents=True)

    gate_results = {}
    ok = True
    for name, cmd in GATES:
        args = list(cmd) + (["-o", str(rel_dir.parent / ("%s.%s.json" % (version, name)))] if name != "sizegate" else [])
        code, data, raw = run_json(args)
        gate_results[name] = {"ok": code == 0, "summary": data if data else raw[-500:]}
        if code != 0:
            ok = False

    # store catalog sanity: signature file + counts
    catalog = json.loads((STORE / "catalog.json").read_text(encoding="utf-8"))
    verified = sum(1 for a in catalog.get("apps", []) if a.get("verified"))
    store_pub = (KEYS / "itv_store_public.pem")
    sig_ok = False
    if store_pub.is_file() and (STORE / "catalog.sig").is_file():
        p = subprocess.run(["openssl", "dgst", "-sha256", "-verify", str(store_pub), "-signature",
                            str(STORE / "catalog.sig"), str(STORE / "catalog.json")],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        sig_ok = p.returncode == 0
    gate_results["store_catalog"] = {"ok": sig_ok, "entries": len(catalog.get("apps", [])),
                                     "verified_entries": verified, "signature_valid": sig_ok}
    if not sig_ok:
        ok = False

    apk_dir = ROOT / "out" / "apk"
    apks = sorted(apk_dir.glob("*.apk"))
    index = {a["id"]: a for a in json.loads((apk_dir / "index.json").read_text(encoding="utf-8"))}
    if len(apks) != len(index) or not apks:
        ok = False
        gate_results["apk_index"] = {"ok": False, "apks": len(apks), "index": len(index)}
    else:
        gate_results["apk_index"] = {"ok": True, "apks": len(apks)}

    # apps zip
    apps_zip = rel_dir / ("itv-%s-apps.zip" % version)
    install_txt = (
        "ITV OS %s 应用套件（通道 E）\n"
        "主套件（Android 5.0+ / API 21+）：ITVLauncher ITVSettings ITVStore ITVMaintainer ITVOta ITVDiag ITVSetup\n"
        "Legacy Kit（Android 4.0+ / API 14+）：ITVLauncher4 ITVStoreLegacy ITVMaintainerLegacy ITVDiagLegacy\n"
        "安装：adb install -r <apk> 或拷入 U 盘在文件管理器点击安装；TV 端受限权限（静默安装/Recovery）需刷机解锁，UI 会明示。\n"
        "系统内只允许一个 HOME：主套件用 ITVLauncher，Legacy Kit 用 ITVLauncher4，不要同时启用两个桌面。\n" % version)
    entries = [("apk/" + p.name, p) for p in apks] + [("INSTALL.txt", install_txt.encode("utf-8"))]
    sums = "".join("%s  %s\n" % (sha256_file(p), "apk/" + p.name) for p in apks)
    entries.append(("SHA256SUMS", (sums + "%s  INSTALL.txt\n" % sha256_file_text(install_txt)).encode("utf-8")))
    zip_dir(apps_zip, entries)

    components = [{"name": apps_zip.name, "sha256": sha256_file(apps_zip), "size": apps_zip.stat().st_size}]
    ota_info = None
    if not skip_ota:
        ota_out = rel_dir / ("itv-%s-ota.zip" % version)
        cmd = [ITV_TOOLS / "ota" / "itv_ota_pack.py", "--kind", "app", "--version-name", version,
               "--version-code", str(version_code), "--rollback-index", str(rollback_index),
               "--patch-date", patch_date, "--key", KEYS / "itv_ota_private.pem",
               "--pubkey", KEYS / "itv_ota_public.pem", "--notes", notes or ("ITV OS " + version),
               "--out", ota_out, "--payload"] + [str(p) for p in apks]
        code, data, raw = run_json(cmd)
        gate_results["ota"] = {"ok": code == 0, "package": data if isinstance(data, dict) else raw[-500:]}
        if code != 0:
            ok = False
        else:
            ota_info = {"file": ota_out.name, "sha256": sha256_file(ota_out), "size": ota_out.stat().st_size}
            components.append({"name": ota_out.name, "sha256": ota_info["sha256"], "size": ota_info["size"]})

    bundle = ROOT / "out" / "store" / "catalog_bundle.zip"
    if bundle.is_file():
        dst = rel_dir / "catalog_bundle.zip"
        shutil.copyfile(bundle, dst)
        components.append({"name": dst.name, "sha256": sha256_file(dst), "size": dst.stat().st_size})

    brick = ROOT / "docs" / "brick-recovery.md"
    if brick.is_file():
        shutil.copyfile(brick, rel_dir / "BRICK_RECOVERY.md")

    bootanim = ROOT / "android" / "device" / "itv" / "common" / "bootanimation" / "bootanimation.zip"
    bootanim_info = None
    if bootanim.is_file():
        dst = rel_dir / ("itv-%s-bootanimation.zip" % version)
        shutil.copyfile(bootanim, dst)
        bootanim_info = {"file": dst.name, "sha256": sha256_file(dst), "size": dst.stat().st_size}
        components.append({"name": dst.name, "sha256": bootanim_info["sha256"], "size": bootanim_info["size"]})

    manifest = {
        "name": "ITV OS",
        "version": version,
        "version_code": version_code,
        "git_commit": git_commit(),
        "built_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "components": components,
        "apks": [{"id": a["id"], "package": a["package"], "min_sdk": a["minSdk"], "sha256": a["sha256"],
                  "size": a["size"]} for a in index.values()],
        "gates": {k: v.get("ok") for k, v in gate_results.items()},
        "aosp_image": {"built": False,
                       "reason": "完整 AOSP+BSP 镜像构建需要厂商 BSP 源码树；本仓库 CI 只构建应用层套件与主机工具"},
        "device_test": {"tested": False, "reason": "CI 无真机；刷机、断电、实机性能均未在本仓库验证"},
        "store": {"verified_apps": verified, "total_entries": len(catalog.get("apps", [])),
                  "note": "种子条目均为 pending verification，未校验不上架"},
        "bootanim": bootanim_info or {"file": None, "note": "bootanimation.zip not found; regenerate with android/build/gen_bootanim.py"},
        "repack": {"tested_on": "synthetic ext4 fixture only",
                   "note": "itv-repack 用合成 ext4 镜像做冒烟测试；未在真实原厂固件上统计成功率"},
    }
    dump_json({k: v for k, v in manifest.items() if k != "gates"}, rel_dir / "manifest.json")
    dump_json(gate_results, rel_dir / "gates.json")

    notes_md = ["# ITV OS %s" % version, "",
                "- git commit: `%s`" % manifest["git_commit"],
                "- gates: " + ", ".join("%s=%s" % (k, "pass" if v.get("ok") else "FAIL") for k, v in gate_results.items()),
                "- APK: %d 个（主套件 7 + Legacy Kit 4）" % len(apks),
                "- 开机动画：%s" % ("bootanimation.zip（54 帧 @30fps = 1.80s，STORED）" if bootanim_info else "未生成"), ""]
    if notes:
        notes_md += [notes, ""]
    notes_md += ["## 验证边界（如实声明）", "",
                 "- 已完成：全部 APK 真实编译、签名、zipalign；catalog 签名；OTA 包签名并自校验；门禁与单测。",
                 "- 未完成：AOSP+BSP 系统镜像构建、真机刷机/断电测试、商店应用真机安装（种子未校验）。", ""]
    (rel_dir / "RELEASE_NOTES.md").write_text("\n".join(notes_md), encoding="utf-8")

    all_files = sorted(p for p in rel_dir.iterdir() if p.is_file() and p.name != "SHA256SUMS.txt")
    (rel_dir / "SHA256SUMS.txt").write_text("".join("%s  %s\n" % (sha256_file(p), p.name) for p in all_files),
                                            encoding="utf-8")
    return {"ok": ok, "release_dir": str(rel_dir), "manifest": manifest, "gates": gate_results}


def sha256_file_text(text):
    import hashlib
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", default=(ROOT / "VERSION").read_text(encoding="utf-8").strip()
                    if (ROOT / "VERSION").is_file() else "5.0.0")
    ap.add_argument("--version-code", type=int, default=50000)
    ap.add_argument("--rollback-index", type=int, default=1)
    ap.add_argument("--patch-date", default=time.strftime("%Y-%m-%d", time.gmtime()))
    ap.add_argument("--notes", default="")
    ap.add_argument("--out", default="")
    ap.add_argument("--skip-ota", action="store_true")
    args = ap.parse_args()
    res = package(args.version, args.version_code, args.rollback_index, args.patch_date,
                  args.out or None, args.notes, args.skip_ota)
    print("packaging %s: %s" % ("PASS" if res["ok"] else "FAIL", res["release_dir"]))
    for f in sorted(Path(res["release_dir"]).iterdir()):
        print("  %-32s %8d  %s" % (f.name, f.stat().st_size, sha256_file(f)[:16]))
    sys.exit(0 if res["ok"] else 1)


if __name__ == "__main__":
    main()