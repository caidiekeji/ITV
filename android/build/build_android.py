#!/usr/bin/env python3
"""ITV OS APK builder — zero Gradle, zero third-party dependency.

Pipeline per app: aapt2 compile/link -> javac --release 8 -> d8 -> zip -> zipalign -> apksigner.
Environment:
  ANDROID_SDK_ROOT (or ANDROID_HOME) pointing at an SDK with platforms/android-28 and build-tools/34.0.0
  JAVA_HOME pointing at a JDK 17 (javac must be on PATH or in JAVA_HOME/bin)
Usage:
  python3 android/build/build_android.py [--app ITVLauncher] [--out out] [--keep-temp]
"""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import zipfile
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BUILD_DIR = Path(__file__).resolve().parent
APPS_ROOT = ROOT / "android" / "packages" / "apps" / "ITV"
BUILD_TOOLS_VERSION = "34.0.0"
PLATFORM = "android-28"


def run(cmd, cwd=None, env=None, capture=True):
    p = subprocess.run(
        cmd, cwd=cwd, env=env, text=True,
        stdout=subprocess.PIPE if capture else None,
        stderr=subprocess.STDOUT if capture else None,
    )
    if p.returncode != 0:
        raise RuntimeError("command failed (%d): %s\n%s" % (p.returncode, " ".join(map(str, cmd)), p.stdout or ""))
    return (p.stdout or "").strip()


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def find_sdk():
    sdk = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    if not sdk:
        for cand in (Path.home() / "Android" / "Sdk", Path.home() / "toolchain" / "sdk"):
            if (cand / "platforms" / PLATFORM).is_dir():
                sdk = str(cand)
                break
    if not sdk:
        raise SystemExit("ANDROID_SDK_ROOT not set and no default SDK found")
    sdk = Path(sdk)
    bt = sdk / "build-tools" / BUILD_TOOLS_VERSION
    platform = sdk / "platforms" / PLATFORM / "android.jar"
    if not bt.is_dir() or not platform.is_file():
        raise SystemExit("SDK incomplete: need build-tools/%s and platforms/%s/android.jar" % (BUILD_TOOLS_VERSION, PLATFORM))
    return bt, platform


def find_jdk():
    jh = os.environ.get("JAVA_HOME")
    if jh and (Path(jh) / "bin" / "javac").is_file():
        return Path(jh) / "bin"
    javac = shutil.which("javac")
    if javac:
        return Path(javac).parent
    for cand in Path("/home/user/toolchain").glob("jdk-*"):
        if (cand / "bin" / "javac").is_file():
            return cand / "bin"
    raise SystemExit("javac not found; set JAVA_HOME to a JDK 17")


def collect_res_dirs(app_module):
    """Return list of res dirs: the app's own res plus every shared module's res."""
    dirs = []
    if (app_module / "res").is_dir():
        dirs.append(app_module / "res")
    return dirs


def collect_sources(app_module, shared_modules):
    src_dirs = []
    if (app_module / "src").is_dir():
        src_dirs.append(app_module / "src")
    for m in shared_modules:
        if (m / "src").is_dir():
            src_dirs.append(m / "src")
    return src_dirs


def collect_assets_dirs(app_module, shared_modules):
    dirs = []
    if (app_module / "assets").is_dir():
        dirs.append(app_module / "assets")
    for m in shared_modules:
        if (m / "assets").is_dir():
            dirs.append(m / "assets")
    return dirs


# Fixed timestamp for every archive entry: same commit + same toolchain -> byte-identical APKs.
# aapt2 honours SOURCE_DATE_EPOCH natively; jar takes entry times from file mtimes, so we pin both.
FIXED_EPOCH = 1704067200  # 2024-01-01T00:00:00Z


def pin_mtimes(path, epoch=FIXED_EPOCH):
    """Set mtime of a file or every file under a directory to a fixed epoch."""
    p = Path(path)
    targets = [p] if p.is_file() else [f for f in p.rglob("*") if f.is_file()]
    for f in targets:
        os.utime(str(f), (epoch, epoch))


def build_app(app, cfg, sdk_tools, out_dir, keep_temp=False):
    bt, android_jar = sdk_tools
    jdk_bin = find_jdk()
    tool_env = dict(os.environ)
    tool_env["PATH"] = str(jdk_bin) + os.pathsep + tool_env.get("PATH", "")
    tool_env["SOURCE_DATE_EPOCH"] = str(FIXED_EPOCH)
    tool_env["ITV_FIXED_MTIME"] = str(FIXED_EPOCH)
    tool_env["TZ"] = "UTC"  # zip timestamps are local-time fields; pin TZ so hosts in any zone match

    app_id = app["id"]
    module = APPS_ROOT / app["module"]
    shared = [APPS_ROOT / s for s in app.get("shared", [])]
    if not (module / "AndroidManifest.xml").is_file():
        raise RuntimeError("%s: AndroidManifest.xml missing in %s" % (app_id, module))

    min_sdk = int(app.get("minSdk", cfg["targetSdk"]))
    target_sdk = int(app.get("targetSdk", cfg["targetSdk"]))
    version_code = int(app.get("versionCode", cfg["versionCode"]))
    version_name = str(app.get("versionName", cfg["versionName"]))

    work = Path(tempfile.mkdtemp(prefix="itv_%s_" % app_id, dir=out_dir / "build"))
    try:
        # 1. aapt2 compile all res dirs
        flats = []
        for rd in collect_res_dirs(module) + [m / "res" for m in shared if (m / "res").is_dir()]:
            flat_dir = work / ("flat_" + rd.parts[-3] + "_" + rd.parts[-2])
            flat_dir.mkdir(parents=True, exist_ok=True)
            run([str(bt / "aapt2"), "compile", "--dir", str(rd), "-o", str(flat_dir)], env=tool_env)
            flats += sorted(str(p) for p in flat_dir.glob("*.flat"))

        # 2. aapt2 link -> resource apk + R.java
        gen = work / "gen"
        gen.mkdir()
        res_apk = work / "res.apk"
        link_cmd = [
            str(bt / "aapt2"), "link", "-o", str(res_apk),
            "-I", str(android_jar),
            "--manifest", str(module / "AndroidManifest.xml"),
            "--java", str(gen),
            "--min-sdk-version", str(min_sdk),
            "--target-sdk-version", str(target_sdk),
            "--version-code", str(version_code),
            "--version-name", version_name,
            "--auto-add-overlay",
        ]
        assets_dirs = collect_assets_dirs(module, shared)
        extra_assets = app.get("extraAssets", [])
        if extra_assets or len(assets_dirs) > 1:
            merged = work / "assets_merged"
            merged.mkdir(parents=True, exist_ok=True)
            for src_dir in assets_dirs:
                for f in src_dir.rglob("*"):
                    if f.is_file():
                        dst = merged / f.relative_to(src_dir)
                        dst.parent.mkdir(parents=True, exist_ok=True)
                        shutil.copyfile(f, dst)
            for e in extra_assets:
                src = ROOT / e["from"]
                dst = merged / e["as"]
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(src, dst)
            assets_dirs = [merged]
        for ad in assets_dirs:
            link_cmd += ["-A", str(ad)]
        link_cmd += flats
        run(link_cmd, env=tool_env)

        # 3. javac
        classes = work / "classes"
        classes.mkdir()
        java_files = []
        for sd in collect_sources(module, shared) + [gen]:
            java_files += sorted(str(p) for p in sd.rglob("*.java"))
        if java_files:
            argfile = work / "sources.txt"
            argfile.write_text("\n".join(java_files), encoding="utf-8")
            run([
                str(jdk_bin / "javac"), "--release", "8", "-encoding", "UTF-8", "-nowarn",
                "-classpath", str(android_jar), "-d", str(classes), "@" + str(argfile),
            ], env=tool_env)

            # 4. d8 (pin class-file mtimes first so the jar entries are reproducible)
            pin_mtimes(classes)
            classes_jar = work / "classes.jar"
            run([str(jdk_bin / "jar"), "cf", str(classes_jar), "-C", str(classes), "."], env=tool_env)
            dex_out = work / "dex"
            dex_out.mkdir()
            run([
                str(bt / "d8"), "--release", "--lib", str(android_jar),
                "--min-api", str(min_sdk), "--output", str(dex_out), str(classes_jar),
            ], env=tool_env)
            dex_files = sorted(dex_out.glob("*.dex"))
            if not dex_files:
                raise RuntimeError("%s: d8 produced no dex" % app_id)
        else:
            dex_files = []

        # 5. assemble unsigned apk: aapt2 output + dex, rewritten with fixed entry timestamps and
        # STORED compression. aapt2's own zip timestamps are local-time dependent and deflate output
        # can vary across zlib builds, so rewriting here is what makes an APK byte-identical on any host.
        unsigned = work / "unsigned.apk"
        with zipfile.ZipFile(res_apk) as zin, zipfile.ZipFile(unsigned, "w", zipfile.ZIP_STORED) as zout:
            for info in zin.infolist():
                zi = zipfile.ZipInfo(info.filename, (1980, 1, 1, 0, 0, 0))
                zi.compress_type = zipfile.ZIP_STORED
                zi.external_attr = 0o644 << 16
                zout.writestr(zi, zin.read(info.filename))
            for dex in dex_files:
                zi = zipfile.ZipInfo(dex.name, (1980, 1, 1, 0, 0, 0))
                zi.compress_type = zipfile.ZIP_STORED
                zi.external_attr = 0o644 << 16
                zout.writestr(zi, dex.read_bytes())

        # 6. zipalign
        aligned = work / "aligned.apk"
        run([str(bt / "zipalign"), "-p", "-f", "4", str(unsigned), str(aligned)], env=tool_env)

        # 7. sign
        keystore = Path(app.get("keystore", os.environ.get("ITV_KEYSTORE", str(ROOT / cfg["signingKey"]))))
        ks_pass = os.environ.get("ITV_KEYSTORE_PASS", "android")
        key_alias = os.environ.get("ITV_KEY_ALIAS", "itv")
        final_apk = out_dir / "apk" / (app_id + ".apk")
        final_apk.parent.mkdir(parents=True, exist_ok=True)
        run([
            str(bt / "apksigner"), "sign",
            "--ks", str(keystore), "--ks-pass", "pass:" + ks_pass,
            "--key-pass", "pass:" + ks_pass, "--ks-key-alias", key_alias,
            "--v1-signing-enabled", "true", "--v2-signing-enabled", "true", "--v3-signing-enabled", "false",
            "--v4-signing-enabled", "false",
            "--out", str(final_apk), str(aligned),
        ], env=tool_env)
        verify = run([str(bt / "apksigner"), "verify", "--verbose", "--print-certs", str(final_apk)], env=tool_env)
        signer = ""
        for line in verify.splitlines():
            if "SHA-256 digest" in line:
                signer = line.split(":", 1)[1].strip()
                break

        meta = {
            "id": app_id,
            "package": app["package"],
            "versionName": version_name,
            "versionCode": version_code,
            "minSdk": min_sdk,
            "targetSdk": target_sdk,
            "size": final_apk.stat().st_size,
            "sha256": sha256_file(final_apk),
            "signerSha256": signer,
            "file": final_apk.name,
        }
        return meta
    finally:
        if not keep_temp:
            shutil.rmtree(work, ignore_errors=True)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--app", action="append", help="app id to build (repeatable); default all")
    ap.add_argument("--out", default=str(ROOT / "out"))
    ap.add_argument("--keep-temp", action="store_true")
    args = ap.parse_args()

    cfg = json.loads((BUILD_DIR / "apps.json").read_text(encoding="utf-8"))
    sdk_tools = find_sdk()
    out_dir = Path(args.out).resolve()
    (out_dir / "build").mkdir(parents=True, exist_ok=True)
    wanted = set(args.app) if args.app else None
    results = []
    for app in cfg["apps"]:
        if wanted and app["id"] not in wanted:
            continue
        meta = build_app(app, cfg, sdk_tools, out_dir, args.keep_temp)
        results.append(meta)
        print("built %-22s %8d bytes  sha256=%s" % (meta["id"], meta["size"], meta["sha256"][:16]))
    index_path = out_dir / "apk" / "index.json"
    old = {}
    if index_path.is_file():
        try:
            old = {m["id"]: m for m in json.loads(index_path.read_text(encoding="utf-8"))}
        except Exception:
            old = {}
    for m in results:
        old[m["id"]] = m
    index_path.write_text(json.dumps(sorted(old.values(), key=lambda m: m["id"]), indent=2) + "\n", encoding="utf-8")
    print("APK index: %s (%d apps)" % (index_path, len(old)))


if __name__ == "__main__":
    main()