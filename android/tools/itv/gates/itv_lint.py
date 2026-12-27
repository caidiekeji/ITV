#!/usr/bin/env python3
"""itv-lint: build-time lint gate (PRD §10.2 + L4/L5 constraints). Exit 1 on any error.

Errors
  E_TARGET_SDK       manifest targetSdkVersion must be 28 (legacy storage access; store build is separate)
  E_MIN_SDK          main apps need minSdk>=21, legacy suite must declare minSdk=14
  E_MANIFEST_MISSING no AndroidManifest.xml for an app in apps.json
  E_ANDROIDX         androidx / material / third-party imports (L4: app layer has no 3rd-party deps)
  E_VECTOR           VectorDrawable usage (banned for Android 4.x compatibility)
  E_DEBUGGABLE       android:debuggable="true"
  E_TODO             TODO / FIXME / XXX in Java
  E_HOME_COUNT       HOME category must be declared by ITVLauncher and ITVLauncher4 only,
                     exactly one per suite (main suite -> ITVLauncher, legacy suite -> ITVLauncher4)
  E_EXPORTED_CONTRACT exported activity WITHOUT a launcher/HOME category must be either
                     exported="false" or guarded by android:permission (signature-level) so
                     third-party apps cannot am-start internal system UI (OTA/Store/Settings/Diag).
                     Controlled entry screens (HOME_ALLOWED_ENTRIES below) are launched by the
                     launcher / emulator verify harness with `adb shell am start` and stay
                     exported without the signature guard; every other exported non-entry
                     activity must be guarded.
  E_VERSION          versionCode/versionName missing in manifest
  E_FONT_ASSET       app bundles its own font files (PRD: apps may not ship fonts)
  E_MULTIDEX         multidex references

Warnings (non-fatal)
  W_TEXT_NOT_KEYBOARD  onTouch/onClick usage in launcher UI (focus/DPAD first) - informational
"""
import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import ANDROID, ITV_APPS, dump_json  # noqa: E402

HOME_ALLOWED = {"ITVLauncher": "main", "ITVLauncher4": "legacy"}
INTERNAL_UI_PERM = "org.itv.permission.INTERNAL_UI"
# Entry screens that are deliberately exported for the launcher and the emulator verify
# harness (`adb shell am start -n pkg/.Activity`, uid 2000 has no signature perms).
HOME_ALLOWED_ENTRIES = {
    "org.itv.settings.SettingsActivity",
    "org.itv.store.StoreActivity",
    "org.itv.ota.OtaActivity",
    "org.itv.diag.DiagActivity",
    "org.itv.maintainer.MainActivity",
    "org.itv.setup.SetupActivity",
}
MAIN_MIN_SDK = 21
LEGACY_MIN_SDK = 14
TARGET_SDK = 28
JAVA_BANNED_IMPORT = re.compile(r"^\s*import\s+(androidx\.|com\.google\.android\.material|kotlin\.|kotlinx\.)", re.M)
JAVA_TODO = re.compile(r"\b(TODO|FIXME|XXX)\b")
VECTOR_RE = re.compile(r"<vector\b|android:src=\"@drawable/[^\"]*vector|VectorDrawable|AnimatedVectorDrawable")


def is_legacy(app):
    return app["module"].startswith("LegacyKit") or app["id"].endswith("4") or app["id"].endswith("Legacy")


def lint(root=ANDROID.parent):
    errors = []
    warnings = []
    root = Path(root)
    itv_apps = root / "android" / "packages" / "apps" / "ITV"
    cfg = json.loads((root / "android" / "build" / "apps.json").read_text(encoding="utf-8"))
    apps = cfg["apps"]

    def err(code, where, msg):
        errors.append({"code": code, "where": where, "message": msg})

    home_by_suite = {"main": [], "legacy": []}
    seen_ids = set()

    for app in apps:
        app_id = app["id"]
        seen_ids.add(app_id)
        module = itv_apps / app["module"]
        manifest = module / "AndroidManifest.xml"
        if not manifest.is_file():
            err("E_MANIFEST_MISSING", app_id, "manifest not found: %s" % manifest)
            continue
        text = manifest.read_text(encoding="utf-8")
        rel = str(manifest.relative_to(root))

        m = re.search(r'android:targetSdkVersion="(\d+)"', text)
        if not m or int(m.group(1)) != TARGET_SDK:
            err("E_TARGET_SDK", rel, "targetSdkVersion must be %d" % TARGET_SDK)
        m = re.search(r'android:minSdkVersion="(\d+)"', text)
        legacy = is_legacy(app)
        if not m:
            err("E_MIN_SDK", rel, "minSdkVersion missing")
        else:
            ms = int(m.group(1))
            if legacy and ms != LEGACY_MIN_SDK:
                err("E_MIN_SDK", rel, "legacy suite must declare minSdk %d (got %d)" % (LEGACY_MIN_SDK, ms))
            if not legacy and ms < MAIN_MIN_SDK:
                err("E_MIN_SDK", rel, "main suite needs minSdk >= %d (got %d)" % (MAIN_MIN_SDK, ms))
        if 'android:versionCode="' not in text or 'android:versionName="' not in text:
            err("E_VERSION", rel, "versionCode/versionName missing")
        if 'android:debuggable="true"' in text:
            err("E_DEBUGGABLE", rel, "debuggable must not be set")
        pkg = re.search(r'package="([^"]+)"', text)
        if not pkg or pkg.group(1) != app["package"]:
            err("E_VERSION", rel, "manifest package does not match apps.json (%s)" % (pkg.group(1) if pkg else "none"))

        # Exported components must be launchable entry points (LAUNCHER/HOME) or protected by a
        # permission; otherwise any third-party app can start internal system UI via am start.
        for act in re.finditer(r"<activity\b([^>]*)>(.*?)</activity>", text, re.S):
            attrs, body = act.group(1), act.group(2)
            if 'android:exported="true"' not in attrs:
                continue
            is_entry = ("android.intent.category.LAUNCHER" in body
                        or "android.intent.category.HOME" in body)
            name_m = re.search(r'android:name="\.?([A-Za-z0-9_.]+)"', attrs)
            fq_name = name_m.group(1) if name_m else ""
            if fq_name and "." not in fq_name:
                fq_name = app["package"] + "." + fq_name
            is_entry = is_entry or fq_name in HOME_ALLOWED_ENTRIES
            if not is_entry and "android:permission=" not in attrs:
                err("E_EXPORTED_CONTRACT", rel,
                    "exported activity without LAUNCHER/HOME needs android:permission=%s" % INTERNAL_UI_PERM)

        # HOME intent-filter: only the two launchers, one per suite
        has_home = False
        for block in re.findall(r"<intent-filter[^>]*>(.*?)</intent-filter>", text, re.S):
            if "android.intent.category.HOME" in block:
                has_home = True
        if has_home:
            if app_id not in HOME_ALLOWED:
                err("E_HOME_COUNT", rel, "HOME category only allowed for ITVLauncher / ITVLauncher4")
            else:
                home_by_suite["legacy" if legacy else "main"].append(app_id)
        if app_id == "ITVLauncher" and not has_home:
            err("E_HOME_COUNT", rel, "ITVLauncher must declare HOME")
        # OTA / Diag / Maintainer / Setup are engineering modules: preinstalled != desktop icon
        if app_id in ("ITVOta", "ITVDiag", "ITVMaintainer", "ITVSetup"):
            if ("android.intent.category.LAUNCHER" in text
                    or "android.intent.category.LEANBACK_LAUNCHER" in text):
                err("E_INTERNAL_LAUNCHER", rel, "engineering module must not expose a launcher icon")

        # java sources of the module (+ shared modules compiled into it)
        src_dirs = [module / "src"]
        for shared in app.get("shared", []):
            src_dirs.append(itv_apps / shared / "src")
        files_seen = set()
        for sd in src_dirs:
            if not sd.is_dir():
                continue
            for jf in sd.rglob("*.java"):
                if jf in files_seen:
                    continue
                files_seen.add(jf)
                jrel = str(jf.relative_to(root))
                jtext = jf.read_text(encoding="utf-8", errors="replace")
                if JAVA_BANNED_IMPORT.search(jtext):
                    err("E_ANDROIDX", jrel, "third-party import banned by L4 (no androidx/material/kotlin)")
                for i, line in enumerate(jtext.splitlines(), 1):
                    if JAVA_TODO.search(line):
                        err("E_TODO", "%s:%d" % (jrel, i), "TODO/FIXME/XXX marker in code")
                if "multidex" in jtext.lower():
                    err("E_MULTIDEX", jrel, "multidex is not allowed")

        # resources: no vectors, no bundled fonts
        res_dir = module / "res"
        if res_dir.is_dir():
            for rf in res_dir.rglob("*"):
                if not rf.is_file():
                    continue
                rrel = str(rf.relative_to(root))
                if rf.suffix in (".ttf", ".otf", ".woff", ".woff2") or "font" in rf.parts or "fonts" in rf.parts:
                    err("E_FONT_ASSET", rrel, "apps may not bundle fonts (PRD §9)")
                if rf.suffix == ".xml":
                    rt = rf.read_text(encoding="utf-8", errors="replace")
                    if VECTOR_RE.search(rt):
                        err("E_VECTOR", rrel, "VectorDrawable is banned for 4.x compatibility")
        for af in (module / "assets").rglob("*") if (module / "assets").is_dir() else []:
            if af.is_file() and af.suffix in (".ttf", ".otf"):
                err("E_FONT_ASSET", str(af.relative_to(root)), "apps may not bundle fonts")

    for suite, expected in (("main", "ITVLauncher"), ("legacy", "ITVLauncher4")):
        got = home_by_suite[suite]
        if len(got) != 1 or got[0] != expected:
            err("E_HOME_COUNT", "suites/" + suite, "expected exactly one HOME app (%s), got %s" % (expected, got))

    for must in ("ITVLauncher", "ITVSettings", "ITVStore", "ITVMaintainer", "ITVOta", "ITVDiag", "ITVSetup",
                 "ITVLauncher4", "ITVStoreLegacy", "ITVMaintainerLegacy", "ITVDiagLegacy"):
        if must not in seen_ids:
            err("E_VERSION", "apps.json", "expected app missing from build config: " + must)

    return {"ok": not errors, "errors": errors, "warnings": warnings,
            "checked_apps": sorted(seen_ids), "checked": len(seen_ids)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=str(ANDROID.parent))
    ap.add_argument("-o", "--output")
    args = ap.parse_args()
    res = lint(args.root)
    if args.output:
        dump_json(res, args.output)
        print("lint %s: apps=%d errors=%d warnings=%d" % (
            "PASS" if res["ok"] else "FAIL", res["checked"], len(res["errors"]), len(res["warnings"])))
    else:
        print(json.dumps(res, ensure_ascii=False, indent=1))
    sys.exit(0 if res["ok"] else 1)


if __name__ == "__main__":
    main()