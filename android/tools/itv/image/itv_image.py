#!/usr/bin/env python3
"""itv-image: build a complete, bootable ITV OS system image (.img) from an AOSP base image.

Unlike itv-repack (lane B, rewrites a vendor stock image), this tool assembles the ITV OS
system partition on top of a clean AOSP Android 9 (API 28) base system image and emits a
single image file that keeps the base container format so it boots/flashes the same way:

  * raw ext4          — what `make systemimage` (lane D, AOSP source build) produces
  * GPT disk + ext4   — what the Android emulator SDK system image ships (partition "system")

What gets built into the image (the complete ITV main suite, PRD FR-01..FR-14):
  * 7 main APKs          -> /system/priv-app/<Id>/<Id>.apk
  * bootanimation.zip    -> /system/media/bootanimation.zip
  * init.itv.rc          -> /system/etc/init/init.itv.rc
  * keylayout (*.kl)     -> /system/usr/keylayout/
  * privapp-permissions-itv.xml -> /system/etc/permissions/ (generated from the APK manifests)
  * ro.itv.* props       -> appended to /system/build.prop (existing props are kept)
  * stock launcher       -> removed (single-HOME rule); provisioning / fallback HOME apps are kept
                            so the AOSP first-boot provisioning still completes before ITVLauncher.

Safety rules (same discipline as itv-repack):
  * container size, GPT table and every partition other than "system" are never touched;
  * free-space is checked before writing; no resize, no silent truncation (E_NO_SPACE);
  * every injected dir/file gets the same SELinux label as the stock files it replaces
    (security.selinux = u:object_r:system_file:s0, NUL terminated) — debugfs writes bare
    inodes without xattrs, and an enforcing Android labels them "unlabeled", which blocks
    priv_app from opening the APK ("Failed to open APK ... I/O error", Resources == null);
    each label is read back and compared (E_LABEL);
  * every injected file is read back and compared by size + sha256; removed dirs must be gone;
  * e2fsck -fn must be clean; any failure removes partial artifacts and exits non-zero.

Outputs in --out:
  itv-<ver>-<target>-user-system.img   the image
  manifest.json                        base/output hashes, injections, removals, props, checks
  CHANGELOG.md                         human readable change list (PRD: 变更清单)
  FLASH.txt                            how to run/flash and how to restore (PRD: 救砖说明 link)
  profiles/<vendor>_<soc>.json         per-SoC channel-D build profile (from device/itv configs)

Usage:
  itv_image.py build --base system.img --apks out/apk --out out/image --version 5.0.0
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

_HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(_HERE.parent / "common"))
sys.path.insert(0, str(_HERE.parent / "repack"))
from itv_common import ROOT, dump_json, find_build_tools, sha256_file  # noqa: E402
from itv_repack import Ext4, patch_build_prop, remove_tree  # noqa: E402

MAIN_SUITE = ["ITVLauncher", "ITVSettings", "ITVStore", "ITVMaintainer", "ITVOta", "ITVDiag", "ITVSetup"]
EXT4_MAGIC_OFFSET = 0x438
# every stock file/dir under /system carries this label (verified on the base image); new inodes need it too
SELINUX_LABEL = "u:object_r:system_file:s0"
SELINUX_XATTR = "security.selinux"


class ImageError(Exception):
    def __init__(self, code, message):
        super().__init__("[%s] %s" % (code, message))
        self.code = code
        self.message = message


# ------------------------------------------------------------------ container handling

def detect_container(path):
    """Return {"kind": "raw_ext4"|"gpt", "size": n, "offset": n, "length": n}."""
    path = Path(path)
    size = path.stat().st_size
    with open(path, "rb") as f:
        head = f.read(4096)
    if head[EXT4_MAGIC_OFFSET:EXT4_MAGIC_OFFSET + 2] == b"\x53\xef":
        return {"kind": "raw_ext4", "size": size, "offset": 0, "length": size}
    if head[512:520] == b"EFI PART":
        entries_lba = struct.unpack_from("<Q", head, 512 + 72)[0]
        count = struct.unpack_from("<I", head, 512 + 80)[0]
        esize = struct.unpack_from("<I", head, 512 + 84)[0]
        with open(path, "rb") as f:
            f.seek(entries_lba * 512)
            entries = f.read(count * esize)
        for i in range(count):
            e = entries[i * esize:(i + 1) * esize]
            if len(e) < 128 or e[:16] == b"\x00" * 16:
                continue
            first, last = struct.unpack_from("<QQ", e, 32)
            name = e[56:128].decode("utf-16-le").split("\x00")[0]
            if name != "system":
                continue
            offset = first * 512
            length = (last - first + 1) * 512
            with open(path, "rb") as f:
                f.seek(offset + EXT4_MAGIC_OFFSET)
                magic = f.read(2)
            if magic != b"\x53\xef":
                raise ImageError("E_NOT_EXT4", "GPT partition 'system' is not ext4")
            return {"kind": "gpt", "size": size, "offset": offset, "length": length,
                    "partition": {"name": "system", "offset": offset, "length": length}}
        raise ImageError("E_GPT", "GPT image has no partition named 'system'")
    raise ImageError("E_NOT_EXT4", "input is neither a raw ext4 image nor a GPT disk image with a system partition")


def copy_range(src, dst, offset, length, chunk=8 << 20):
    with open(src, "rb") as fi, open(dst, "wb") as fo:
        fi.seek(offset)
        left = length
        while left > 0:
            b = fi.read(min(chunk, left))
            if not b:
                raise ImageError("E_IO", "short read while extracting partition")
            fo.write(b)
            left -= len(b)


def write_range(part, dst, offset, size, chunk=8 << 20):
    with open(part, "rb") as fi, open(dst, "r+b") as fo:
        fo.seek(offset)
        written = 0
        while True:
            b = fi.read(chunk)
            if not b:
                break
            fo.write(b)
            written += len(b)
        if written != size:
            raise ImageError("E_IO", "partition size changed (%d != %d)" % (written, size))


# ------------------------------------------------------------------ ext4 / APK inspection

def ext4_space(image):
    p = subprocess.run(["dumpe2fs", "-h", str(image)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    def num(key):
        m = re.search(r"^%s:\s+(\d+)" % key, p.stdout, re.M)
        if not m:
            raise ImageError("E_ENV", "dumpe2fs missing field: " + key)
        return int(m.group(1))
    bs = num("Block size")
    return {"block_size": bs, "blocks": num("Block count"), "free_blocks": num("Free blocks"),
            "free_bytes": num("Free blocks") * bs}


def xattr_bytes(ext4, path, name=SELINUX_XATTR):
    """Raw value of an inode's extended attribute (None when absent)."""
    out = ext4.query("ea_get -x %s %s" % (path, name))
    m = re.search(r"\(\d+\)\s*=\s*([0-9a-fA-F ]+)", out)
    return bytes.fromhex(m.group(1).replace(" ", "")) if m else None


def apk_info(apk, bt_dir):
    """Return {"package": str|None, "permissions": [str]} from aapt2 badging."""
    if not bt_dir:
        return {"package": None, "permissions": []}
    aapt2 = bt_dir / "aapt2"
    if not aapt2.exists():
        return {"package": None, "permissions": []}
    p = subprocess.run([str(aapt2), "dump", "badging", str(apk)],
                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if p.returncode != 0:
        return {"package": None, "permissions": []}
    pkg = re.search(r"package: name='([^']+)'", p.stdout)
    perms = re.findall(r"uses-permission: name='([^']+)'", p.stdout)
    return {"package": pkg.group(1) if pkg else None, "permissions": sorted(set(perms))}


def find_home_apps(ext4, workdir, bt_dir):
    """Every app dir (priv-app/app) that declares CATEGORY_HOME. aapt2 first, dir-name fallback."""
    aapt2 = (bt_dir / "aapt2") if bt_dir else None
    found = []
    for base in ("/system/priv-app", "/system/app"):
        for name, mode, _ in ext4.ls(base):
            if not mode.startswith("04"):
                continue
            d = base + "/" + name
            apks = []
            for sub, smode, _ in ext4.ls(d):
                if smode.startswith("04"):
                    apks += [d + "/" + sub + "/" + f for f, fm, _ in ext4.ls(d + "/" + sub)
                             if fm.startswith("10") and f.endswith(".apk")]
                elif smode.startswith("10") and sub.endswith(".apk"):
                    apks.append(d + "/" + sub)
            if not apks:
                continue
            is_home, pkg, method = False, None, "name-fallback"
            if aapt2 and aapt2.exists():
                host = os.path.join(workdir, "probe_%s.apk" % hashlib.md5(d.encode()).hexdigest()[:8])
                if ext4.dump(apks[0], host):
                    p = subprocess.run([str(aapt2), "dump", "xmltree", "--file", "AndroidManifest.xml", host],
                                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
                    try:
                        os.unlink(host)
                    except OSError:
                        pass
                    if p.returncode == 0 and "E: manifest" in p.stdout:
                        m = re.search(r'package="([^"]+)"', p.stdout)
                        pkg = m.group(1) if m else None
                        is_home = "android.intent.category.HOME" in p.stdout
                        method = "aapt2"
            if method == "name-fallback":
                # no aapt2, or the apk is not readable (e.g. synthetic test fixture)
                is_home = "launcher" in name.lower() or "home" in name.lower()
            if is_home:
                found.append({"dir": d, "name": name, "package": pkg or "", "method": method})
    return found


def is_launcher(app):
    hay = (app["name"] + " " + (app.get("package") or "")).lower()
    return "launcher" in hay


# PRD FR-13: phone-only AOSP apps and first-boot stubs that do not belong on a TV image.
# Never listed here: Settings (used for App Details), Provision (sets device_provisioned),
# PackageInstaller, *Provider packages, SystemUI, SettingsProvider.
FR13_REMOVE_PKGS = {
    "com.android.calculator", "com.android.calculator2", "com.android.calendar",
    "com.android.email", "com.android.browser", "com.android.printspooler",
    "com.svox.pico", "com.android.camera", "com.android.camera2", "com.android.gallery",
    "com.android.gallery3d", "com.android.music", "com.android.soundrecorder",
    "com.android.deskclock", "com.android.contacts", "com.android.dialer",
    "com.android.managedprovisioning",
}
# SdkSetup is the AOSP first-boot provisioner (writes device_provisioned/user_setup_complete);
# deleting it leaves HOME intercepted by "user setup is in progress" (see docs/image.md).

FR13_REMOVE_DIRS = {
    "Calculator", "Calculator2", "Calendar", "Email", "Browser", "PrintSpooler", "PicoTts",
    "Camera", "Camera2", "Gallery", "Gallery2", "Gallery3D", "Music", "SoundRecorder",
    "DeskClock", "Contacts", "Dialer", "ManagedProvisioning",
}

# Signature|privileged permissions on API 28 that ITV privileged APKs are allowed to hold.
# Ordinary normal/runtime permissions (INTERNET, WAKE_LOCK, ACCESS_NETWORK_STATE, ...) must
# never be written into privapp-permissions (that would trip API 28 priv-app permission audits).
PRIVAPP_ALLOWED = {
    "android.permission.INSTALL_PACKAGES", "android.permission.DELETE_PACKAGES",
    "android.permission.WRITE_SECURE_SETTINGS", "android.permission.REBOOT",
    "android.permission.RECOVERY", "android.permission.CHANGE_CONFIGURATION",
    # Launcher's 常用应用 ranking (UsageStatsManager); signature|privileged, so API 28 audits
    # reject the install unless it is allowlisted here.
    "android.permission.PACKAGE_USAGE_STATS",
}


# Runtime (dangerous) permissions that preinstalled ITV apps may hold by default on first boot.
DEFAULT_RUNTIME_ALLOWED = {
    "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE",
}


def build_default_permissions_xml(apk_meta):
    entries = []
    for a in apk_meta:
        perms = sorted(p for p in (a.get("permissions") or []) if p in DEFAULT_RUNTIME_ALLOWED)
        if a.get("package") and perms:
            entries.append((a["package"], perms))
    if not entries:
        return None
    lines = ["<?xml version=\"1.0\" encoding=\"utf-8\"?>",
             "<!-- Preinstalled ITV app default runtime grants (AOSP DefaultPermissionGrantPolicy). -->",
             "<exceptions>"]
    for pkg, perms in entries:
        lines.append("  <exception package=\"%s\">" % pkg)
        for p in perms:
            lines.append("    <permission name=\"%s\" fixed=\"false\" />" % p)
        lines.append("  </exception>")
    lines.append("</exceptions>")
    return "\n".join(lines) + "\n"


def filter_privapp_permissions(perms):
    return sorted(p for p in (perms or []) if p in PRIVAPP_ALLOWED)


def find_fr13_dirs(ext4, workdir=None, bt_dir=None):
    """FR-13 phone app removal: primary match by real APK package name (aapt2), dir-name fallback.

    SDK images do not always name Calculator directories "Calculator"/"Calculator2", so pure
    directory-name matching misses installed phone apps. Package-name matching is exact.
    """
    removed = []
    for base in ("/system/priv-app", "/system/app"):
        for name, mode, _ in ext4.ls(base):
            if not mode.startswith("04"):
                continue
            d = base + "/" + name
            apks = []
            for sub, smode, _ in ext4.ls(d):
                if smode.startswith("04"):
                    apks += [d + "/" + sub + "/" + f for f, fm, _ in ext4.ls(d + "/" + sub)
                             if fm.startswith("10") and f.endswith(".apk")]
                elif smode.startswith("10") and sub.endswith(".apk"):
                    apks.append(d + "/" + sub)
            pkg = None
            if apks and workdir is not None and bt_dir is not None:
                host = os.path.join(workdir, "fr13_%s.apk" % hashlib.md5(d.encode()).hexdigest()[:8])
                try:
                    if ext4.dump(apks[0], host):
                        pkg = apk_info(Path(host), bt_dir)["package"]
                finally:
                    try:
                        os.unlink(host)
                    except OSError:
                        pass
            if pkg in FR13_REMOVE_PKGS or (pkg is None and name in FR13_REMOVE_DIRS):
                removed.append({"dir": d, "name": name, "package": pkg or "",
                                "method": "fr13-pkg" if pkg in FR13_REMOVE_PKGS else "fr13-dir"})
    return removed


# ------------------------------------------------------------------ per-SoC profiles

def build_profiles(channels_json, device_root):
    """One channel-D build profile per SoC, derived from device/itv/<vendor>/<soc>/itv_<soc>.mk."""
    channels = json.loads(Path(channels_json).read_text(encoding="utf-8"))
    profiles = []
    for s in channels.get("socs", []):
        soc = s["soc"]
        mk = Path(device_root) / s["vendor"].lower() / soc / ("itv_%s.mk" % soc)
        props, packages = {}, []
        if mk.is_file():
            text = mk.read_text(encoding="utf-8")
            props = dict(re.findall(r"PRODUCT_PROPERTY_OVERRIDES\s*\+=\s*([A-Za-z0-9_.]+)=(\S+)", text))
            for line in re.findall(r"^PRODUCT_PACKAGES\s*\+=\s*(.+)$", text, re.M):
                packages += line.split()
        profiles.append({
            "vendor": s["vendor"], "soc": soc, "api": s["api"], "tier": s["tier"],
            "channels": s["channels"], "device_dir": s["dir"], "device_mk": str(mk.relative_to(ROOT)) if mk.is_file() else None,
            "aosp_lunch": "itv_%s-user" % soc, "props": props, "packages": packages,
            "image_status": "requires_vendor_bsp",
            "note": "整机镜像（bootloader/dtb/kernel + system）需厂商 BSP 源码树在通道 D 构建（scripts/aosp_build.sh）；"
                    "CI 产出的是架构无关的参考系统镜像（ITV 全部组件 + 同一套 ro.itv.* 属性契约），"
                    "本 profile 是该 SoC 的产物契约（属性/包/目录）。",
        })
    return profiles


# ------------------------------------------------------------------ build

def build(base, apks_dir, out_dir, version, target="x86_64", bootanimation=None, init_rc=None,
          keylayout=None, soc_props=None, base_url=None, base_name=None, work_root=None):
    base = Path(base)
    apks_dir = Path(apks_dir)
    out_dir = Path(out_dir)
    if not base.is_file():
        raise ImageError("E_INPUT", "base image not found: %s" % base)
    apks = []
    for app_id in MAIN_SUITE:
        apk = apks_dir / (app_id + ".apk")
        if not apk.is_file():
            raise ImageError("E_INPUT", "APK missing: %s" % apk)
        apks.append(apk)
    bt_dir = find_build_tools()
    work = Path(tempfile.mkdtemp(prefix="itv_image_", dir=work_root))
    part = work / "system.ext4"
    out_img = out_dir / ("itv-%s-%s-user-system.img" % (version, target))
    produced = []
    try:
        container = detect_container(base)
        base_sha = sha256_file(base)
        copy_range(base, part, container["offset"], container["length"])

        ext4 = Ext4(part)
        before = ext4_space(part)
        build_prop = (ext4.cat("/system/build.prop") or b"").decode("utf-8", "replace")
        base_sdk = re.search(r"^ro\.build\.version\.sdk=(\d+)", build_prop, re.M)
        base_fp = re.search(r"^ro\.build\.fingerprint=(.+)$", build_prop, re.M)

        # 1) single-HOME rule: remove the stock launcher(s); keep provisioning/fallback HOME apps
        home_apps = find_home_apps(ext4, str(work), bt_dir)
        removed = [a for a in home_apps if is_launcher(a)]
        kept_home = [a for a in home_apps if not is_launcher(a)]
        if not removed:
            raise ImageError("E_NO_LAUNCHER", "no stock launcher found to replace (HOME apps: %s)" % home_apps)

        cmds = []
        for app in removed:
            cmds += remove_tree(ext4, app["dir"])

        # 1b) PRD FR-13 phone bloat removal (matches package name via aapt2 and exact dir name)
        fr13 = find_fr13_dirs(ext4, str(work), bt_dir)
        extra_removed = []
        for item in fr13:
            removed.append(item)
            extra_removed.append(item)
            cmds += remove_tree(ext4, item["dir"])

        # debugfs creates inodes without xattrs -> label every new dir/file like the stock /system tree
        label_file = work / "selinux.label"
        label_file.write_bytes((SELINUX_LABEL + "\0").encode())
        labeled, made_dirs = [], set()

        def relabel(path):
            cmds.append("ea_set -f %s %s %s" % (label_file, path, SELINUX_XATTR))
            labeled.append(path)

        # 2) inject the ITV suite + assets, collect expected checksums
        injected = []
        def put(target, src, kind):
            src = Path(src)
            if not src.is_file():
                raise ImageError("E_INPUT", "%s missing: %s" % (kind, src))
            parent = target.rsplit("/", 1)[0]
            if parent not in made_dirs and not ext4.exists(parent):
                cmds.append("mkdir " + parent)
                made_dirs.add(parent)
                relabel(parent)
            if ext4.exists(target):
                cmds.append("rm " + target)
            cmds.append("write %s %s" % (src, target))
            relabel(target)
            injected.append({"target": target.lstrip("/"), "kind": kind, "source": src.name,
                             "size": src.stat().st_size, "sha256": sha256_file(src)})

        apk_meta = []
        for apk in apks:
            info = apk_info(apk, bt_dir)
            apk_meta.append(dict(id=apk.stem, file=apk.name, size=apk.stat().st_size,
                                 sha256=sha256_file(apk), package=info["package"], permissions=info["permissions"]))
            put("/system/priv-app/%s/%s.apk" % (apk.stem, apk.stem), apk, "priv-app")

        # privapp whitelist generated from the APK manifests (required by API 28 priv-app scanning)
        priv_items = []
        for a in apk_meta:
            pperms = filter_privapp_permissions(a["permissions"])
            if a["package"] and pperms:
                priv_items.append((a["package"], pperms))
        if priv_items:
            xml = ["<?xml version=\"1.0\" encoding=\"utf-8\"?>",
                   "<!-- Generated by itv-image: only signature|privileged permissions are allowlisted. -->", "<permissions>"]
            for pkg, pperms in priv_items:
                xml.append("    <privapp-permissions package=\"%s\">" % pkg)
                xml += ["        <permission name=\"%s\" />" % p for p in pperms]
                xml.append("    </privapp-permissions>")
            xml.append("</permissions>")
            tmp_xml = work / "privapp-permissions-itv.xml"
            tmp_xml.write_text("\n".join(xml) + "\n", encoding="utf-8")
            put("/system/etc/permissions/privapp-permissions-itv.xml", tmp_xml, "permissions")
        def_xml = build_default_permissions_xml(apk_meta)
        if def_xml is not None:
            tmp_def = work / "default-permissions-itv.xml"
            tmp_def.write_text(def_xml, encoding="utf-8")
            put("/system/etc/default-permissions/default-permissions-itv.xml", tmp_def, "permissions")

        if bootanimation:
            put("/system/media/bootanimation.zip", bootanimation, "bootanimation")
        if init_rc:
            put("/system/etc/init/init.itv.rc", init_rc, "init")
        if keylayout:
            for kl in sorted(Path(keylayout).glob("*.kl")):
                put("/system/usr/keylayout/" + kl.name, kl, "keylayout")

        # 3) build.prop: append ITV props, keep every base prop untouched
        props = {
            "ro.itv.version": version,
            "ro.itv.image": "itv-%s-%s-user" % (version, target),
            "ro.itv.soc": target,
            "ro.itv.channel": "D",
            "ro.itv.rollback_index": "0",
            "ro.itv.build_commit": _git_commit(),
        }
        props.update(soc_props or {})
        new_prop = patch_build_prop(build_prop, props)
        tmp_prop = work / "build.prop.new"
        tmp_prop.write_text(new_prop, encoding="utf-8")
        cmds.append("rm /system/build.prop")
        cmds.append("write %s /system/build.prop" % tmp_prop)
        relabel("/system/build.prop")
        injected.append({"target": "system/build.prop", "kind": "props", "source": "build.prop",
                         "size": tmp_prop.stat().st_size, "sha256": sha256_file(tmp_prop)})

        # 4) free space guard (no resize: the container keeps its exact size / GPT layout)
        need = sum(i["size"] for i in injected) + 2 * 1024 * 1024
        if before["free_bytes"] < need:
            raise ImageError("E_NO_SPACE", "base image has %d free bytes, need %d" % (before["free_bytes"], need))

        # 5) execute in one debugfs session
        code, out = ext4.run(cmds, write=True)
        bad = [l for l in out.splitlines() if "error" in l.lower() or "no free space" in l.lower()
               or "could not allocate" in l.lower()]
        if bad:
            raise ImageError("E_WRITE", "; ".join(bad[:5]))

        # 6) verify: read back every injected file, confirm removed dirs are gone, fsck clean
        for item in injected:
            data = ext4.cat("/" + item["target"])
            if data is None or len(data) != item["size"] or hashlib.sha256(data).hexdigest() != item["sha256"]:
                raise ImageError("E_VERIFY", "injected file mismatch: " + item["target"])
        want_label = (SELINUX_LABEL + "\0").encode()
        for path in labeled:
            got_label = xattr_bytes(ext4, path)
            if got_label != want_label:
                raise ImageError("E_LABEL", "SELinux label not set on %s (got %r)" % (path, got_label))
        for app in removed:
            if ext4.exists(app["dir"]):
                raise ImageError("E_VERIFY", "failed to remove stock launcher dir: " + app["dir"])
        fsck_code, fsck_out = ext4.fsck()
        if fsck_code != 0:
            raise ImageError("E_FSCK", "e2fsck -fn reported problems (code %d): %s" % (fsck_code, fsck_out[-300:]))
        after = ext4_space(part)

        # 7) write the modified partition back into a copy of the base container
        out_dir.mkdir(parents=True, exist_ok=True)
        produced.append(out_img)
        shutil.copyfile(base, out_img)
        if container["offset"] == 0:
            os.replace(part, out_img)
        else:
            write_range(part, out_img, container["offset"], container["length"])
        if out_img.stat().st_size != container["size"]:
            raise ImageError("E_SIZE", "container size changed (%d -> %d)" % (container["size"], out_img.stat().st_size))
        out_sha = sha256_file(out_img)

        manifest = {
            "tool": "itv-image",
            "name": "ITV OS %s (%s)" % (version, target),
            "version": version,
            "target": target,
            "image": out_img.name,
            "image_sha256": out_sha,
            "image_size": out_img.stat().st_size,
            "container": container,
            "base": {
                "name": base_name or base.name, "sha256": base_sha, "size": base.stat().st_size,
                "url": base_url, "android_sdk": int(base_sdk.group(1)) if base_sdk else None,
                "fingerprint": base_fp.group(1).strip() if base_fp else None,
            },
            "apks": apk_meta,
            "props": props,
            "removed": removed,
            "home_apps_kept": kept_home,
            "injected": injected,
            "space": {"free_bytes_before": before["free_bytes"], "free_bytes_after": after["free_bytes"],
                      "used_bytes_after": after["blocks"] * after["block_size"] - after["free_bytes"]},
            "verification": {"e2fsck": "clean", "injected_verified": len(injected),
                             "selinux_label": SELINUX_LABEL, "selinux_labels_verified": len(labeled),
                             "labeled_paths": labeled,
                             "removed_verified": len(removed), "container_size_unchanged": True},
        }
        manifest_path = out_dir / "manifest.json"
        produced.append(manifest_path)
        dump_json(manifest, manifest_path)
        _write_changelog(manifest, out_dir / "CHANGELOG.md")
        _write_flash(manifest, out_dir / "FLASH.txt")
        produced += [out_dir / "CHANGELOG.md", out_dir / "FLASH.txt"]
        print("image ok: %s (%d bytes, sha256=%s) removed=%d injected=%d free=%dMB" % (
            out_img, out_img.stat().st_size, out_sha[:16], len(removed), len(injected),
            after["free_bytes"] // (1024 * 1024)))
        return manifest
    except Exception:
        for p in produced:
            try:
                p.unlink()
            except OSError:
                pass
        raise
    finally:
        shutil.rmtree(work, ignore_errors=True)


def _git_commit():
    try:
        p = subprocess.run(["git", "rev-parse", "--short", "HEAD"], cwd=str(ROOT),
                           stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True)
        return p.stdout.strip() or "unknown"
    except OSError:
        return "unknown"


def _write_changelog(m, path):
    lines = ["# ITV OS %s 系统镜像变更清单" % m["version"], "",
             "- 目标: `%s`（容器: %s，Android SDK %s）" % (m["target"], m["container"]["kind"],
                                                m["base"].get("android_sdk")),
             "- 基底: `%s` sha256=`%s`" % (m["base"]["name"], m["base"]["sha256"]),
             "- 产物: `%s` sha256=`%s`（%d 字节）" % (m["image"], m["image_sha256"], m["image_size"]),
             "- 校验: e2fsck 干净；%d 个注入文件逐一回读 sha256 一致；%d 个新建目录/文件回读 SELinux 标签 `%s`；"
             "%d 个原厂桌面目录已删除；容器尺寸未变" % (
                 m["verification"]["injected_verified"], m["verification"]["selinux_labels_verified"],
                 m["verification"]["selinux_label"], m["verification"]["removed_verified"]), "",
             "## 删除（单一 HOME）", ""]
    for a in m["removed"]:
        lines.append("- `%s`（%s，匹配方式 %s）" % (a["dir"], a["package"] or a["name"], a["method"]))
    if m["home_apps_kept"]:
        lines += ["", "## 保留的 AOSP 置备/回退 HOME（不参与桌面竞争）", ""]
        for a in m["home_apps_kept"]:
            lines.append("- `%s`（%s）" % (a["dir"], a["package"] or a["name"]))
    lines += ["", "## 注入", "", "| 目标 | 类型 | 大小 | sha256 |", "|---|---|---|---|"]
    for i in m["injected"]:
        lines.append("| `/%s` | %s | %d | `%s` |" % (i["target"], i["kind"], i["size"], i["sha256"][:16]))
    lines += ["", "## build.prop 新增属性", ""]
    for k, v in m["props"].items():
        lines.append("- `%s=%s`" % (k, v))
    lines += ["", "## 磁盘空间", "",
              "- 写入前空闲 %d MB，写入后空闲 %d MB" % (m["space"]["free_bytes_before"] // (1 << 20),
                                          m["space"]["free_bytes_after"] // (1 << 20)),
              "- 镜像内实际已用数据 %d MB（容器固定大小为 SDK 镜像规格，非有效系统占用）" % (
                  m["space"].get("used_bytes_after", 0) // (1 << 20)), ""]
    Path(path).write_text("\n".join(lines), encoding="utf-8")


def _write_flash(m, path):
    text = """ITV OS %s 系统镜像（target=%s，容器=%s）
文件: %s
sha256: %s

一、模拟器启动（CI 用同一路径验证：scripts/verify_image.sh / itv_emu_verify.py）
  # 把本镜像替换 SDK 系统镜像目录里的 system.img（或直接覆盖）
  cp %s $ANDROID_SDK_ROOT/system-images/android-28/default/x86_64/system.img
  emulator -avd <avd> -no-window -no-audio -gpu swiftshader_indirect -no-snapshot -wipe-data

二、fastboot 刷写（兼容 Treble / GSI 布局的 x86_64 设备或虚拟机；整盘镜像直接 flash system 不可用时用 simg2img 后的分区）
  fastboot flash system %s
  说明：这是 x86_64 参考完整系统镜像（AOSP API 28 底座 + ITV 全套件），用于验证 ITV OS 系统层可启动；
  Amlogic / Rockchip / Allwinner / HiSilicon 的真机整机镜像需要厂商 BSP（bootloader/dtb/kernel）走通道 D，
  设备树与构建入口见 android/device/itv/ 与 docs/build.md。

三、还原
  闪回原厂 system 镜像即可（原基底 sha256 记录在 manifest.json 的 base.sha256）。
  救砖流程见仓库 docs/brick-recovery.md。
""" % (m["version"], m["target"], m["container"]["kind"], m["image"], m["image_sha256"],
       m["image"], m["image"])
    Path(path).write_text(text, encoding="utf-8")


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd")
    b = sub.add_parser("build")
    b.add_argument("--base", required=True, help="AOSP base system image (raw ext4 or emulator GPT disk)")
    b.add_argument("--apks", default=str(ROOT / "out" / "apk"))
    b.add_argument("--out", default=str(ROOT / "out" / "image"))
    b.add_argument("--version", default=(ROOT / "VERSION").read_text(encoding="utf-8").strip())
    b.add_argument("--target", default="x86_64")
    b.add_argument("--bootanimation", default=str(ROOT / "android/device/itv/common/bootanimation/bootanimation.zip"))
    b.add_argument("--init-rc", default=str(ROOT / "android/device/itv/common/init.itv.rc"))
    b.add_argument("--keylayout", default=str(ROOT / "android/device/itv/template/keylayout"))
    b.add_argument("--base-url", default="")
    b.add_argument("--base-name", default="")
    b.add_argument("--channels", default=str(ROOT / "android/device/itv/channels.json"))
    b.add_argument("--device-root", default=str(ROOT / "android/device/itv"))
    args = ap.parse_args()
    if args.cmd != "build":
        ap.print_help()
        sys.exit(2)
    try:
        build(args.base, args.apks, args.out, args.version, args.target, args.bootanimation, args.init_rc,
              args.keylayout, None, args.base_url or None, args.base_name or None)
        profiles = build_profiles(args.channels, args.device_root)
        prof_dir = Path(args.out) / "profiles"
        for p in profiles:
            dump_json(p, prof_dir / ("%s_%s.json" % (p["vendor"].lower(), p["soc"])))
        print("profiles: %d SoC channel-D profiles -> %s" % (len(profiles), prof_dir))
    except ImageError as e:
        print("image failed: %s" % e, file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()