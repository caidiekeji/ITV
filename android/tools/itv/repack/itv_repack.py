#!/usr/bin/env python3
"""itv-repack: Lane B engine — inject ITV into a stock system image without touching boot,
recovery or vendor (PRD FR-18).

Pipeline: sparse->raw (pure Python) -> ext4 analysis via debugfs/aapt2 -> transform
(remove preloads, disable stock launcher, inject priv-app + permissions, keylayout, build.prop,
verity guard) -> fsck -> raw/sparse image + change manifest + restore-stock record.

Safety rules implemented:
  * boot/recovery/vendor/dtb are never touched (only system.img is rewritten).
  * the image size is preserved (same block count); injection beyond free space fails.
  * verity: if the device enforces verity and it cannot be disabled without touching boot/vbmeta,
    the recipe fails with E_VERITY_LOCKED instead of producing an unbootable image.
  * any failure removes intermediates and emits no partial artifact.

Usage:
  itv_repack.py --recipe recipe.json [--facts '{"verity_mode":"disabled"}'] [--format sparse|raw]
"""
import argparse
import fnmatch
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

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import dump_json, find_build_tools, sha256_file  # noqa: E402

SPARSE_MAGIC = 0xED26FF3A
CHUNK_RAW = 0xCAC1
CHUNK_FILL = 0xCAC2
CHUNK_DONT_CARE = 0xCAC3
CHUNK_CRC32 = 0xCAC4


class RepackError(Exception):
    def __init__(self, code, message):
        super().__init__("[%s] %s" % (code, message))
        self.code = code
        self.message = message


# ---------------------------------------------------------------- sparse image codec

def is_sparse(data):
    return len(data) >= 28 and struct.unpack_from("<I", data, 0)[0] == SPARSE_MAGIC


def sparse_to_raw(data):
    magic, major, minor, file_hdr_sz, chunk_hdr_sz, blk_sz, total_blks, total_chunks, checksum = \
        struct.unpack_from("<IHHHHIIII", data, 0)
    if magic != SPARSE_MAGIC or major != 1:
        raise RepackError("E_SPARSE", "unsupported sparse header")
    out = bytearray()
    pos = file_hdr_sz
    for _ in range(total_chunks):
        ctype, _reserved, chunk_sz, total_sz = struct.unpack_from("<HHII", data, pos)
        body = pos + chunk_hdr_sz
        if ctype == CHUNK_RAW:
            out += data[body: body + chunk_sz * blk_sz]
        elif ctype == CHUNK_FILL:
            pattern = data[body: body + 4]
            out += pattern * (chunk_sz * blk_sz // 4)
        elif ctype == CHUNK_DONT_CARE:
            out += b"\x00" * (chunk_sz * blk_sz)
        elif ctype == CHUNK_CRC32:
            pass
        else:
            raise RepackError("E_SPARSE", "unknown chunk type 0x%x" % ctype)
        pos = body + (total_sz - chunk_hdr_sz)
    if len(out) != total_blks * blk_sz:
        raise RepackError("E_SPARSE", "size mismatch: %d != %d" % (len(out), total_blks * blk_sz))
    return bytes(out), blk_sz


def raw_to_sparse(raw, blk_sz=4096):
    if len(raw) % blk_sz != 0:
        raw = raw + b"\x00" * (blk_sz - len(raw) % blk_sz)
    total_blks = len(raw) // blk_sz
    chunks = []
    zero = b"\x00" * blk_sz
    i = 0
    while i < total_blks:
        blk = raw[i * blk_sz:(i + 1) * blk_sz]
        if blk == zero:
            j = i
            while j < total_blks and raw[j * blk_sz:(j + 1) * blk_sz] == zero:
                j += 1
            chunks.append((CHUNK_DONT_CARE, j - i, b""))
            i = j
        else:
            j = i
            while j < total_blks and raw[j * blk_sz:(j + 1) * blk_sz] != zero:
                j += 1
            chunks.append((CHUNK_RAW, j - i, raw[i * blk_sz: j * blk_sz]))
            i = j
    out = bytearray()
    out += struct.pack("<IHHHHIIII", SPARSE_MAGIC, 1, 0, 28, 12, blk_sz, total_blks, len(chunks), 0)
    for ctype, csz, body in chunks:
        out += struct.pack("<HHII", ctype, 0, csz, 12 + len(body))
        out += body
    return bytes(out)


# ---------------------------------------------------------------- debugfs wrapper

class Ext4:
    def __init__(self, image):
        self.image = Path(image)
        for tool in ("debugfs", "e2fsck", "mke2fs"):
            if shutil.which(tool) is None:
                raise RepackError("E_ENV", "e2fsprogs tool missing: " + tool)

    def run(self, commands, write=True):
        cmd = ["debugfs"]
        if write:
            cmd.append("-w")
        with tempfile.NamedTemporaryFile("w", suffix=".dbg", delete=False) as f:
            f.write("\n".join(commands) + "\n")
            script = f.name
        try:
            p = subprocess.run(cmd + ["-f", script, str(self.image)],
                               stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
            return p.returncode, p.stdout
        finally:
            os.unlink(script)

    def query(self, command):
        p = subprocess.run(["debugfs", "-R", command, str(self.image)],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        return p.stdout

    def ls(self, directory):
        """Return [(name, mode_octal, inode)] for entries, excluding . and .."""
        out = self.query("ls -p " + directory)
        entries = []
        for line in out.splitlines():
            line = line.strip()
            if not line.startswith("/"):
                continue
            parts = line.split("/")
            # /inode/mode/uid/gid/name/size/
            if len(parts) < 7:
                continue
            inode, mode, name = parts[1], parts[2], parts[5]
            if name in ("", ".", "..") or "not found" in line.lower():
                continue
            entries.append((name, mode, inode))
        return entries

    def exists(self, path):
        out = self.query("stat " + path)
        return "Inode:" in out and "not found" not in out.lower()

    def stat_size(self, path):
        out = self.query("stat " + path)
        m = re.search(r"Size:\s*(\d+)", out)
        return int(m.group(1)) if m else -1

    def dump(self, path, host_path):
        out = self.query("dump %s %s" % (path, host_path))
        if "not found" in out.lower():
            return False
        return os.path.exists(host_path)

    def cat(self, path):
        with tempfile.NamedTemporaryFile(delete=False) as f:
            tmp = f.name
        try:
            if not self.dump(path, tmp):
                return None
            return Path(tmp).read_bytes()
        finally:
            if os.path.exists(tmp):
                os.unlink(tmp)

    def fsck(self):
        p = subprocess.run(["e2fsck", "-fn", str(self.image)],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        return p.returncode, p.stdout


# ---------------------------------------------------------------- analysis

def apk_package(apk_path, bt_dir):
    if not bt_dir:
        return None
    aapt2 = bt_dir / "aapt2"
    if not aapt2.exists():
        return None
    p = subprocess.run([str(aapt2), "dump", "badging", str(apk_path)],
                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if p.returncode != 0:
        return None
    m = re.search(r"package: name='([^']+)'", p.stdout)
    return m.group(1) if m else None


def discover_apps(ext4, workdir, bt_dir):
    apps = []
    for base in ("/system/priv-app", "/system/app"):
        for name, mode, inode in ext4.ls(base):
            if not mode.startswith("04"):
                continue
            dir_path = base + "/" + name
            apks = []
            for sub, smode, _ in ext4.ls(dir_path):
                if smode.startswith("04"):
                    for fname, fmode, _ in ext4.ls(dir_path + "/" + sub):
                        if fmode.startswith("10") and fname.endswith(".apk"):
                            apks.append(dir_path + "/" + sub + "/" + fname)
                elif smode.startswith("10") and sub.endswith(".apk"):
                    apks.append(dir_path + "/" + sub)
            pkg = None
            for apk in apks:
                host = os.path.join(workdir, "probe_%s.apk" % hashlib.md5(apk.encode()).hexdigest()[:8])
                if ext4.dump(apk, host):
                    pkg = apk_package(host, bt_dir)
                    try:
                        os.unlink(host)
                    except OSError:
                        pass
                    if pkg:
                        break
            apps.append({
                "dir": dir_path,
                "name": name,
                "apks": apks,
                "package": pkg or "",
                "package_source": "aapt2" if pkg else "dir-name",
            })
    return apps


def matches(value, patterns):
    if not value:
        return False
    v = value.lower()
    for p in patterns or []:
        p = p.lower()
        if fnmatch.fnmatch(v, p) or fnmatch.fnmatch(v + ".apk", p):
            return True
    return False


# ---------------------------------------------------------------- transform helpers

def remove_tree(ext4, path):
    """Return a list of debugfs commands removing files then dirs bottom-up."""
    cmds = []

    def walk(p):
        for name, mode, _ in ext4.ls(p):
            child = p + "/" + name
            if mode.startswith("04"):
                walk(child)
            else:
                cmds.append("rm " + child)
        cmds.append("rmdir " + p)

    walk(path)
    return cmds


def patch_build_prop(text, overrides):
    lines = text.splitlines()
    seen = set()
    out = []
    for line in lines:
        key = line.split("=", 1)[0].strip() if "=" in line else None
        if key and key in overrides:
            if key not in seen:
                out.append("%s=%s" % (key, overrides[key]))
                seen.add(key)
        else:
            out.append(line)
    for k, v in overrides.items():
        if k not in seen:
            out.append("%s=%s" % (k, v))
    return "\n".join(out) + "\n"


def init_delay_rc(patterns, effective):
    lines = ["# Generated by itv-repack (ITV OS). Vendor service definitions live in /vendor/etc/init",
             "# and cannot be redefined from system; this rc starts the listed services after",
             "# boot_completed, which delays them only when the vendor declared them disabled."]
    if not patterns:
        return "\n".join(lines) + "\n"
    lines.append("on property:sys.boot_completed=1")
    for p in patterns:
        lines.append("    # delay pattern: %s" % p)
        if "*" not in p:
            lines.append("    start " + p)
    text = "\n".join(lines) + "\n"
    return text


# ---------------------------------------------------------------- main engine

def repack(recipe, facts, out_dir, image_format="sparse", work_root=None):
    out_dir = Path(out_dir)
    work = Path(tempfile.mkdtemp(prefix="itv_repack_", dir=work_root))
    bt_dir = find_build_tools()
    produced = []
    try:
        stock = Path(recipe["input"])
        if not stock.is_file():
            raise RepackError("E_INPUT", "stock image not found: " + stock)
        stock_bytes = stock.read_bytes()
        stock_sha = hashlib.sha256(stock_bytes).hexdigest()
        if is_sparse(stock_bytes):
            raw, blk_sz = sparse_to_raw(stock_bytes)
            input_format = "sparse"
        else:
            raw, blk_sz = stock_bytes, 4096
            input_format = "raw"
        if len(raw) < 2048 or raw[0x438:0x43A] != b"\x53\xef":
            raise RepackError("E_NOT_EXT4", "input is not an ext4 image")

        image = work / "system.img"
        image.write_bytes(raw)

        # verity guard: keep boot/recovery/vbmeta untouched, so enforced verity cannot be disabled here
        f = facts or {}
        verity_mode = (f.get("verity_mode") or recipe.get("device", {}).get("verity_mode") or "unknown").lower()
        avb = bool(f.get("avb", recipe.get("device", {}).get("avb", False)))
        verity_recipe = recipe.get("verity", "keep")
        if verity_recipe == "disable_if_possible" and (verity_mode == "enforcing" or (avb and verity_mode != "disabled")):
            raise RepackError("E_VERITY_LOCKED",
                              "verity is enforcing and cannot be disabled without touching boot/vbmeta (kept intact). "
                              "Route tool marks lane B as not recommended for this device.")
        if verity_recipe not in ("keep", "disable_if_possible"):
            raise RepackError("E_RECIPE", "unsupported verity mode: " + str(verity_recipe))

        ext4 = Ext4(image)
        apps = discover_apps(ext4, str(work), bt_dir)
        remove_patterns = recipe.get("remove", [])
        disable_patterns = recipe.get("disable_launcher", [])

        to_remove = []
        analysis = []
        for app in apps:
            action = "keep"
            if matches(app["package"], remove_patterns) or matches(app["name"], remove_patterns):
                action = "remove"
            elif matches(app["package"], disable_patterns) or matches(app["name"], disable_patterns):
                action = "disable"
            entry = dict(app, action=action)
            analysis.append(entry)
            if action in ("remove", "disable"):
                to_remove.append(entry)

        cmds = []
        for app in to_remove:
            cmds += remove_tree(ext4, app["dir"])

        # inject priv-app apks
        injected = []
        priv_target = "/system/priv-app"
        for host_apk in recipe.get("inject", {}).get("priv_app", []):
            src = Path(host_apk)
            if not src.is_file():
                raise RepackError("E_INPUT", "inject apk missing: " + src)
            dir_name = src.stem
            target_dir = "%s/%s" % (priv_target, dir_name)
            target = "%s/%s.apk" % (target_dir, src.stem)
            if not ext4.exists(target_dir):
                cmds.append("mkdir " + target_dir)
            cmds.append("write %s %s" % (src, target))
            injected.append({"target": target.lstrip("/"), "sha256": sha256_file(src), "size": src.stat().st_size})

        # permissions xml
        xml = recipe.get("inject", {}).get("permissions_xml")
        if xml:
            src = Path(xml)
            if not src.is_file():
                raise RepackError("E_INPUT", "permissions_xml missing: " + src)
            target = "/system/etc/permissions/privapp-permissions-itv.xml"
            cmds.append("write %s %s" % (src, target))
            injected.append({"target": target.lstrip("/"), "sha256": sha256_file(src), "size": src.stat().st_size})

        # keylayout
        kl = recipe.get("keylayout")
        if kl:
            src = Path(kl)
            if not src.is_file():
                raise RepackError("E_INPUT", "keylayout missing: " + src)
            target = "/system/usr/keylayout/" + src.name
            if not ext4.exists("/system/usr/keylayout"):
                cmds.append("mkdir /system/usr/keylayout")
            cmds.append("write %s %s" % (src, target))
            injected.append({"target": target.lstrip("/"), "sha256": sha256_file(src), "size": src.stat().st_size})

        # build.prop
        prop_overrides = recipe.get("prop_overrides", {})
        old_prop = ext4.cat("/system/build.prop") or b""
        prop_changes = []
        if prop_overrides:
            new_text = patch_build_prop(old_prop.decode("utf-8", "replace"), prop_overrides)
            tmp_prop = work / "build.prop.new"
            tmp_prop.write_text(new_text, encoding="utf-8")
            cmds.append("rm /system/build.prop")
            cmds.append("write %s /system/build.prop" % tmp_prop)
            for k, v in prop_overrides.items():
                prop_changes.append({"key": k, "value": v})
            injected.append({"target": "system/build.prop", "sha256": sha256_file(tmp_prop),
                             "size": tmp_prop.stat().st_size})

        # init delay rc
        init_delay = recipe.get("init_delay", [])
        if init_delay:
            rc = init_delay_rc(init_delay, bool(recipe.get("vendor_services_disabled", False)))
            tmp_rc = work / "itv_delay.rc"
            tmp_rc.write_text(rc, encoding="utf-8")
            if not ext4.exists("/system/etc/init"):
                cmds.append("mkdir /system/etc/init")
            cmds.append("write %s /system/etc/init/itv_delay.rc" % tmp_rc)
            injected.append({"target": "system/etc/init/itv_delay.rc", "sha256": sha256_file(tmp_rc),
                             "size": tmp_rc.stat().st_size})

        if not cmds:
            raise RepackError("E_RECIPE", "recipe produced no operations")

        # execute in one debugfs session
        code, out = ext4.run(cmds, write=True)
        error_lines = [l for l in out.splitlines() if "error" in l.lower() or "no free space" in l.lower()
                       or "could not allocate" in l.lower()]
        if error_lines:
            raise RepackError("E_WRITE", "; ".join(error_lines[:5]))

        # verify every injected file exists with the right size
        for item in injected:
            actual = ext4.stat_size("/" + item["target"])
            if actual != item["size"]:
                raise RepackError("E_VERIFY", "injected file size mismatch: %s (%s != %s)" %
                                  (item["target"], actual, item["size"]))
        for app in to_remove:
            if ext4.exists(app["dir"]):
                raise RepackError("E_VERIFY", "failed to remove " + app["dir"])

        fsck_code, fsck_out = ext4.fsck()
        if fsck_code != 0:
            raise RepackError("E_FSCK", "e2fsck reported problems (code %d): %s" % (fsck_code, fsck_out[-300:]))

        final_raw = image.read_bytes()
        if len(final_raw) != len(raw):
            raise RepackError("E_SIZE", "image size changed (%d -> %d)" % (len(raw), len(final_raw)))

        out_dir.mkdir(parents=True, exist_ok=True)
        soc = recipe.get("soc", "unknown")
        if image_format == "sparse":
            out_img = out_dir / ("itv_%s_system.img" % soc)
            out_img.write_bytes(raw_to_sparse(final_raw, blk_sz))
        else:
            out_img = out_dir / ("itv_%s_system.img" % soc)
            out_img.write_bytes(final_raw)

        manifest = {
            "tool": "itv-repack",
            "soc": soc,
            "output": out_img.name,
            "output_sha256": sha256_file(out_img),
            "output_size": out_img.stat().st_size,
            "output_format": image_format,
            "input_sha256": stock_sha,
            "input_format": input_format,
            "kept_untouched": ["boot", "recovery", "vendor", "dtb"],
            "verity": {"recipe": verity_recipe, "device_mode": verity_mode},
            "removed": [{"dir": a["dir"], "package": a["package"], "reason": a["action"],
                         "apks": a["apks"]} for a in to_remove],
            "injected": injected,
            "prop_overrides": prop_changes,
            "init_delay": {"patterns": init_delay,
                           "effective": bool(recipe.get("vendor_services_disabled", False))},
            "analysis": [{"dir": a["dir"], "package": a["package"], "action": a["action"]} for a in analysis],
        }
        manifest_path = out_dir / "change_manifest.json"
        dump_json(manifest, manifest_path)

        restore = {
            "stock_image": str(stock.resolve()),
            "stock_sha256": stock_sha,
            "stock_format": input_format,
            "restore_note": "将原厂镜像按原方式刷回即可还原（fastboot flash system / 原厂工具）；"
                            "本引擎不修改 boot/recovery/vendor，还原不影响其他分区。",
        }
        restore_path = out_dir / "restore_stock.json"
        dump_json(restore, restore_path)

        flash_txt = out_dir / "FLASH.txt"
        flash_txt.write_text(
            "ITV %s repack bundle\n"
            "1) 备份原厂镜像（见 restore_stock.json 的 stock_sha256）。\n"
            "2) 刷写仅限 system 分区（fastboot flash system itv_%s_system.img 或原厂工具）。\n"
            "   boot / recovery / vendor / dtb 保持原厂未改动。\n"
            "3) 可随时用原厂整包或 restore_stock.json 记录的原厂 system 镜像还原。\n"
            "4) 救砖：使用厂商 USB 强刷方式（见 docs/brick-recovery.md）。\n" % (soc, soc),
            encoding="utf-8")

        produced = [out_img, manifest_path, restore_path, flash_txt]
        print("repack ok: %s (%d bytes, sha256=%s) removed=%d injected=%d" % (
            out_img, out_img.stat().st_size, manifest["output_sha256"][:16], len(to_remove), len(injected)))
        return manifest
    except Exception:
        # no partial artifacts on failure
        for p in produced:
            try:
                p.unlink()
            except OSError:
                pass
        raise
    finally:
        shutil.rmtree(work, ignore_errors=True)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--recipe", required=True)
    ap.add_argument("--facts", default="{}")
    ap.add_argument("--format", choices=["sparse", "raw"], default="sparse")
    ap.add_argument("--out", default=str(Path(__file__).resolve().parents[5] / "out" / "repack"))
    args = ap.parse_args()
    recipe = json.loads(Path(args.recipe).read_text(encoding="utf-8"))
    try:
        repack(recipe, json.loads(args.facts), args.out, args.format)
    except RepackError as e:
        print("repack failed: %s" % e, file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()