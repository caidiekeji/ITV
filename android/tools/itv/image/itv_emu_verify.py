#!/usr/bin/env python3
"""itv-emu-verify: boot a built ITV OS system image in the Android Emulator, prove that the
running system really is ITV OS (properties, packages, single HOME, injected file hashes,
no crashes), and capture real screenshots from the booted image.

CI runner requirements: KVM (/dev/kvm), Android SDK with `emulator`, `platform-tools`,
`cmdline-tools` and `system-images;android-28;default;x86_64` installed.

Usage:
  itv_emu_verify.py --image out/image/itv-5.0.0-x86_64-user-system.img --out out/image
"""
import argparse
import json
import os
import re
import shutil
import signal
import struct
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as etree
import zipfile
import zlib
from pathlib import Path

_HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(_HERE.parent / "common"))
from itv_common import ROOT, dump_json, sha256_file  # noqa: E402

SYSTEM_IMAGE_KEY = "system-images;android-28;default;x86_64"
DEFAULT_SYSDIR = "system-images/android-28/default/x86_64"
SELINUX_LABEL = "u:object_r:system_file:s0"
# everything itv-image creates in /system must be readable by priv_app (same label as stock files)
SELINUX_PROBE = ["/system/priv-app/ITV*", "/system/media/bootanimation.zip", "/system/etc/init/init.itv.rc",
                 "/system/etc/permissions/privapp-permissions-itv.xml", "/system/usr/keylayout/*.kl",
                 "/system/build.prop"]
HOME_FOCUS_TEXTS = {"商店", "信号源", "网络", "设置", "全部应用"}
SELINUX_PROBE.append("/system/etc/default-permissions/default-permissions-itv.xml")
EXPECTED_CANONICAL_SHOTS = [
    "real-01-home.png", "real-02-home-focus.png", "real-03-settings.png", "real-04-store.png",
    "real-05-ota.png", "real-06-diag.png", "real-07-maintainer.png", "real-08-setup.png",
    "real-09-home-with-app.png",
]


def parse_focus_texts(xml):
    """Texts of the nodes the accessibility tree reports as focused ("Class:text"); unit-testable."""
    if not xml or "<" not in xml:
        return []
    try:
        root = etree.fromstring(xml[xml.index("<"):])
    except Exception:
        return []
    out = []
    for e in root.iter("node"):
        if e.attrib.get("focused") != "true":
            continue
        text = e.attrib.get("text") or ""
        if not text:
            for d in e.iter("node"):
                if d.attrib.get("text"):
                    text = d.attrib["text"]
                    break
        out.append("%s:%s" % (e.attrib.get("class", "").split(".")[-1], text))
    return out


def ui_focus_texts(emu, attempts=3):
    """Dump the view hierarchy and return (focused_texts, raw_dump_output). uiautomator needs an
    idle frame, so retry a few times while the launcher's reveal animation settles."""
    out = ""
    for i in range(attempts):
        rc, out = emu.adb_sh(["shell", "uiautomator", "dump", "/sdcard/itv_focus.xml"], timeout=60)
        rc, xml = emu.adb_sh(["shell", "cat", "/sdcard/itv_focus.xml"], timeout=30)
        texts = parse_focus_texts(xml)
        if texts:
            return texts, out.strip()[:200]
        time.sleep(2)
    return [], (out or "").strip()[:200]


class EmuError(Exception):
    pass


class Emulator:
    def __init__(self, sdk, sysdir, out_dir, avd_name, timeout, keep):
        self.sdk = Path(sdk)
        self.sysdir = Path(sysdir)
        self.out = Path(out_dir)
        self.avd = avd_name
        self.timeout = timeout
        self.keep = keep
        self.adb = str(self.sdk / "platform-tools" / "adb")
        self.emulator = str(self.sdk / "emulator" / "emulator")
        self.avdmanager = str(self.sdk / "cmdline-tools" / "latest" / "bin" / "avdmanager")
        self.env = dict(os.environ)
        self.env["ANDROID_SDK_ROOT"] = str(self.sdk)
        self.env["ANDROID_HOME"] = str(self.sdk)
        self.env.setdefault("ANDROID_AVD_HOME", str(Path.home() / ".android" / "avd"))
        self.serial = None
        self.proc = None
        self.log_path = self.out / "emulator-log.txt"

    # -- helpers ---------------------------------------------------------
    def sh(self, args, timeout=60, check=False):
        p = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                           timeout=timeout, env=self.env)
        if check and p.returncode != 0:
            raise EmuError("command failed (%d): %s\n%s" % (p.returncode, " ".join(args), p.stdout[-800:]))
        return p.returncode, p.stdout

    def adb_sh(self, args, timeout=60):
        return self.sh([self.adb, "-s", self.serial] + args, timeout=timeout)

    # -- steps -----------------------------------------------------------
    def prepare_sysdir(self, image):
        """Install the ITV image as the SDK's system.img (hardlink when possible, stock kept aside)."""
        target = self.sysdir / "system.img"
        stock = self.sysdir / "system.img.stock"
        if not target.is_file():
            raise EmuError("SDK system image not found: %s" % target)
        if not stock.is_file():
            os.replace(str(target), str(stock))          # keep stock aside for restore
        else:
            target.unlink()
        try:
            os.link(str(image), str(target))             # zero extra disk, same filesystem
        except OSError:
            shutil.copyfile(str(image), str(target))
        return stock

    def restore_sysdir(self, stock):
        target = self.sysdir / "system.img"
        try:
            if target.exists():
                target.unlink()
            if stock.is_file():
                os.replace(str(stock), str(target))
        except OSError:
            pass

    def create_avd(self):
        self.out.mkdir(parents=True, exist_ok=True)
        avd_dir = self.avd_dir()
        avd_dir.parent.mkdir(parents=True, exist_ok=True)
        if avd_dir.exists():
            shutil.rmtree(str(avd_dir), ignore_errors=True)
        # -p pins the AVD directory so we never depend on avdmanager's default location
        p = subprocess.run([self.avdmanager, "create", "avd", "-n", self.avd, "-k", SYSTEM_IMAGE_KEY,
                            "-p", str(avd_dir), "--force"],
                           input="no\n", stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                           timeout=180, env=self.env)
        if p.returncode != 0 or not avd_dir.is_dir():
            raise EmuError("avdmanager create failed (rc=%s, dir=%s, exists=%s):\n%s" % (
                p.returncode, avd_dir, avd_dir.is_dir(), p.stdout[-2000:]))
        cfg = avd_dir / "config.ini"
        text = cfg.read_text(encoding="utf-8") if cfg.is_file() else ""
        overrides = {
            "hw.lcd.width": "1920", "hw.lcd.height": "1080", "hw.lcd.density": "240",
            "hw.keyboard": "yes", "hw.dPad": "yes", "hw.mainKeys": "no",
            "hw.initialOrientation": "landscape", "hw.ramSize": "2048", "vm.heapSize": "256",
            "disk.dataPartition.size": "2G", "hw.cpu.ncore": "2",
            "hw.gpu.enabled": "yes", "hw.gpu.mode": "swiftshader_indirect",
            "hw.audioInput": "no", "hw.audioOutput": "no",
            "hw.camera.back": "none", "hw.camera.front": "none",
            "showDeviceFrame": "no", "fastboot.forceColdBoot": "yes",
        }
        lines = [l for l in text.splitlines() if l.split("=", 1)[0].strip() not in overrides]
        lines += ["%s=%s" % (k, v) for k, v in overrides.items()]
        cfg.write_text("\n".join(lines) + "\n", encoding="utf-8")

    def avd_dir(self):
        return Path(self.env["ANDROID_AVD_HOME"]) / (self.avd + ".avd")

    def start_emulator(self):
        cmd = [self.emulator, "-avd", self.avd, "-no-window", "-no-audio", "-no-boot-anim", "-no-snapshot",
               "-no-snapshot-save", "-no-metrics", "-gpu", "swiftshader_indirect", "-memory", "2048",
               "-cores", "2", "-wipe-data"]
        self.log_file = open(self.log_path, "wb")
        self.proc = subprocess.Popen(cmd, stdout=self.log_file, stderr=subprocess.STDOUT,
                                     env=self.env, start_new_session=True)
        return " ".join(cmd)

    def wait_boot(self):
        deadline = time.time() + self.timeout
        while time.time() < deadline:
            if self.proc.poll() is not None:
                raise EmuError("emulator exited early (code %s), see %s" % (self.proc.returncode, self.log_path))
            rc, out = self.sh([self.adb, "devices"], timeout=15)
            m = re.search(r"^(emulator-\d+)\s+device", out, re.M)
            if m:
                self.serial = m.group(1)
                rc, out = self.adb_sh(["shell", "getprop", "sys.boot_completed"], timeout=15)
                if out.strip() == "1":
                    return
            time.sleep(4)
        raise EmuError("boot timeout after %ds" % self.timeout)

    def stop(self):
        try:
            if self.serial:
                self.adb_sh(["emu", "kill"], timeout=15)
        except Exception:
            pass
        if self.proc is not None:
            try:
                self.proc.wait(timeout=30)
            except subprocess.TimeoutExpired:
                try:
                    os.killpg(os.getpgid(self.proc.pid), signal.SIGTERM)
                except OSError:
                    pass
                try:
                    self.proc.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    os.killpg(os.getpgid(self.proc.pid), signal.SIGKILL)
        try:
            self.log_file.close()
        except Exception:
            pass


def resolve_home(emu):
    rc, out = emu.adb_sh(["shell", "cmd", "package", "resolve-activity", "--brief", "-a",
                          "android.intent.action.MAIN", "-c", "android.intent.category.HOME"], timeout=30)
    lines = [l.strip() for l in out.splitlines() if l.strip()]
    return lines[-1] if lines else out.strip()


def resumed_activity(emu):
    rc, out = emu.adb_sh(["shell", "dumpsys", "activity", "activities"], timeout=30)
    m = re.findall(r"(?:mResumedActivity|ResumedActivity)[^\n]*?([A-Za-z0-9_.]+/[A-Za-z0-9_.$]+)", out)
    return m[-1] if m else ""


def screencap(emu, path):
    p = subprocess.run([emu.adb, "-s", emu.serial, "exec-out", "screencap", "-p"],
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=60)
    if p.returncode != 0 or not p.stdout.startswith(b"\x89PNG"):
        return False
    Path(path).write_bytes(p.stdout)
    return True


def component_is(resolved, package, activity):
    """Match `cmd package resolve-activity --brief` output (may be abbreviated as pkg/.Act)."""
    resolved = resolved.strip()
    if "/" not in resolved:
        return False
    p, a = resolved.split("/", 1)
    if a.startswith("."):
        a = p + a
    return p == package and a.rsplit(".", 1)[-1] == activity


def device_sha(emu, remote):
    """sha256 of a file inside the booted system (adb pull + local hash; API 28 toybox has no sha256sum)."""
    with tempfile.NamedTemporaryFile(delete=False) as f:
        tmp = f.name
    try:
        os.unlink(tmp)                                    # adb pull wants a fresh destination
        rc, out = emu.adb_sh(["pull", remote, tmp], timeout=120)
        if rc != 0 or not Path(tmp).is_file():
            return ""
        return sha256_file(tmp)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)


def png_stats(path):
    """Blank-screen detector (stdlib only): share of non-dark pixels and number of coarse colours.

    A screencap that shows only a black/uniform screen has non_dark ~0 and colors <= 2; a real UI
    (text, tiles, icons, accent colours) is well above both thresholds.
    """
    data = Path(path).read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        return None
    pos, idat, w, h, ct = 8, bytearray(), 0, 0, 0
    while pos + 12 <= len(data):
        ln = struct.unpack(">I", data[pos:pos + 4])[0]
        typ, body = data[pos + 4:pos + 8], data[pos + 8:pos + 8 + ln]
        pos += 12 + ln
        if typ == b"IHDR":
            w, h, bd, ct, _, _, il = struct.unpack(">IIBBBBB", body)
            if bd != 8 or ct not in (2, 6) or il != 0:
                return None
        elif typ == b"IDAT":
            idat += body
        elif typ == b"IEND":
            break
    if not w or not h:
        return None
    bpp = 4 if ct == 6 else 3
    stride = w * bpp
    raw = zlib.decompress(bytes(idat))
    prev = bytearray(stride)
    total = lit = 0
    palette = set()
    for y in range(h):
        base = y * (stride + 1)
        f = raw[base]
        line = bytearray(raw[base + 1:base + 1 + stride])
        if f == 1:
            for i in range(bpp, stride):
                line[i] = (line[i] + line[i - bpp]) & 0xFF
        elif f == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif f == 3:
            for i in range(stride):
                line[i] = (line[i] + (((line[i - bpp] if i >= bpp else 0) + prev[i]) >> 1)) & 0xFF
        elif f == 4:
            for i in range(stride):
                a = line[i - bpp] if i >= bpp else 0
                b = prev[i]
                c = prev[i - bpp] if i >= bpp else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[i] = (line[i] + (a if pa <= pb and pa <= pc else (b if pb <= pc else c))) & 0xFF
        elif f != 0:
            return None
        prev = line
        for x in range(0, stride, 4 * bpp):               # every 4th pixel is plenty for a blank test
            r, g, bl = line[x], line[x + 1], line[x + 2]
            total += 1
            if max(r, g, bl) > 64:
                lit += 1
            palette.add(((r >> 4) << 8) | ((g >> 4) << 4) | (bl >> 4))
    return {"non_dark": round(lit / total, 4) if total else 0.0, "colors": len(palette)}


def is_blank(stats):
    return not stats or stats["non_dark"] < 0.01 or stats["colors"] < 3



def xml_nodes(xml):
    if not xml or "<" not in xml:
        return []
    try:
        root = etree.fromstring(xml[xml.index("<"):])
    except Exception:
        return []
    return list(root.iter("node"))


def xml_has_text(xml, text, exact=False):
    for e in xml_nodes(xml):
        t = e.attrib.get("text") or ""
        if (t == text) if exact else (text in t):
            return True
    return False


def find_text_centers(xml, text, exact=False):
    out = []
    for e in xml_nodes(xml):
        t = e.attrib.get("text") or ""
        if not ((t == text) if exact else t.startswith(text)):
            continue
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", e.attrib.get("bounds", ""))
        if m:
            x1, y1, x2, y2 = (int(g) for g in m.groups())
            if x2 > x1 and y2 > y1:
                out.append(((x1 + x2) // 2, (y1 + y2) // 2))
    return out


def ui_dump(emu, attempts=3):
    xml = ""
    for _ in range(attempts):
        emu.adb_sh(["shell", "uiautomator", "dump", "/sdcard/itv_ui.xml"], timeout=60)
        rc, xml = emu.adb_sh(["shell", "cat", "/sdcard/itv_ui.xml"], timeout=30)
        if "<node" in xml:
            return xml
        time.sleep(2)
    return xml


def tap_text(emu, text, exact=True):
    xml = ui_dump(emu)
    centers = find_text_centers(xml, text, exact=exact)
    if not centers:
        return False
    x, y = centers[0]
    # Let the uiautomator accessibility session teardown finish before injecting motion so
    # window focus does not flip mid-gesture on API 28.
    time.sleep(1.0)
    emu.adb_sh(["shell", "input", "swipe", str(x), str(y), str(x), str(y), "160"], timeout=30)
    time.sleep(1.5)
    return True


def tap_until_xml(emu, tap_label, expect_text, exact_tap=True, exact_expect=True, attempts=4, timeout=10,
                  allow_ok_key=True):
    """Click a TV row by label until expected UI text appears.

    First try is a real 160ms touch (which reliably focuses the row). On retries, follow with
    a DPAD_CENTER keyevent (TV remote OK) on the now-focused row, matching real TV interaction.
    """
    ok = False
    xml = ""
    for i in range(attempts):
        tapped = tap_text(emu, tap_label, exact=exact_tap)
        ok = ok or tapped
        if expect_text is None:
            return tapped, ""
        hit, xml = wait_xml_text(emu, expect_text, exact=exact_expect, timeout=timeout if tapped else 3)
        if hit:
            return True, xml
        if i >= 0 and allow_ok_key and tapped and i < attempts - 1:
            emu.adb_sh(["shell", "input", "keyevent", "23"], timeout=30)
            time.sleep(1.2)
            hit, xml = wait_xml_text(emu, expect_text, exact=exact_expect, timeout=timeout)
            if hit:
                return True, xml
    return ok, xml


def wait_xml_text(emu, text, exact=False, timeout=25):
    deadline = time.time() + timeout
    xml = ""
    while time.time() < deadline:
        xml = ui_dump(emu, attempts=1)
        if xml_has_text(xml, text, exact=exact):
            return True, xml
        time.sleep(2)
    return False, xml


def verify(image, manifest, out_dir, sdk_root, sysdir, avd_name="itv_ci", timeout=600, keep=False):
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    emu = Emulator(sdk_root, sysdir, out, avd_name, timeout, keep)
    for tool in (emu.adb, emu.emulator, emu.avdmanager):
        if not Path(tool).exists():
            raise EmuError("missing Android SDK tool: " + tool)
    image = Path(image)
    if sha256_file(image) != manifest["image_sha256"]:
        raise EmuError("image sha256 does not match manifest.json")

    result = {
        "tool": "itv-emu-verify", "image": image.name, "image_sha256": manifest["image_sha256"],
        "sdk_image": SYSTEM_IMAGE_KEY, "avd": avd_name, "started_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "checks": [], "screenshots": [],
    }
    stock = None
    t0 = time.time()
    tmp_dirs = []

    def record_shot(name, expect_pkg):
        path = out / "screenshots" / name
        path.parent.mkdir(parents=True, exist_ok=True)
        ok = screencap(emu, path)
        st = png_stats(path) if ok else None
        result["screenshots"].append({
            "file": "screenshots/" + name, "activity": resumed_activity(emu),
            "expect_package": expect_pkg, "size": path.stat().st_size if path.exists() else 0,
            "blank": is_blank(st), "stats": st,
        })
        return ok

    try:
        stock = emu.prepare_sysdir(image)
        emu.create_avd()
        cmdline = emu.start_emulator()
        result["emulator_cmd"] = cmdline
        emu.wait_boot()
        result["boot_seconds"] = round(time.time() - t0, 1)

        time.sleep(8)
        emu.adb_sh(["shell", "settings", "put", "global", "policy_control", "immersive.full=*"], timeout=20)

        # Observe cold-boot foreground activity without launching anything manually.
        deadline = time.time() + 120
        initial_resumed = ""
        while time.time() < deadline:
            initial_resumed = resumed_activity(emu)
            if component_is(initial_resumed, "org.itv.setup", "SetupActivity"):
                break
            time.sleep(3)

        home = ""
        deadline = time.time() + 60
        while time.time() < deadline:
            home = resolve_home(emu)
            if "org.itv.launcher" in home:
                break
            time.sleep(3)

        def check(name, ok, detail):
            result["checks"].append({"name": name, "ok": bool(ok), "detail": str(detail)[:400]})
            print("[%s] %s: %s" % ("PASS" if ok else "FAIL", name, str(detail)[:160]), flush=True)

        bad = []
        for k, v in manifest["props"].items():
            rc, got = emu.adb_sh(["shell", "getprop", k], timeout=15)
            if got.strip() != v:
                bad.append("%s=%r (want %r)" % (k, got.strip(), v))
        check("build_props", not bad, "all %d props match (incl. rollback_index=0)" % len(manifest["props"]) if not bad else bad)

        rc, api = emu.adb_sh(["shell", "getprop", "ro.build.version.sdk"], timeout=15)
        check("android_sdk", api.strip() == str(manifest["base"].get("android_sdk")),
              "ro.build.version.sdk=%s" % api.strip())

        rc, pkgs = emu.adb_sh(["shell", "pm", "list", "packages", "-s"], timeout=30)
        missing = [a["package"] for a in manifest["apks"] if a["package"] and ("package:" + a["package"]) not in pkgs]
        check("itv_packages_installed", not missing,
              "%d ITV packages present" % len(manifest["apks"]) if not missing else "missing: %s" % missing)
        stock_gone = "package:com.android.launcher3" not in pkgs
        check("stock_launcher_removed", stock_gone, "com.android.launcher3 absent=%s" % stock_gone)
        check("home_is_itv_launcher", component_is(home, "org.itv.launcher", "HomeActivity"), "resolved HOME: %s" % home)

        bloat = {"com.android.calculator", "com.android.calculator2", "com.android.calendar",
                 "com.android.email", "com.android.browser"}
        present_bloat = sorted(p for p in bloat if ("package:" + p) in pkgs)
        check("fr13_phone_apps_removed", not present_bloat, "present=%s" % present_bloat)

        launcher_pkgs = set()
        for cat in ("android.intent.category.LAUNCHER", "android.intent.category.LEANBACK_LAUNCHER"):
            rc, out_q = emu.adb_sh(["shell", "pm", "query-activities", "--brief", "-a",
                                    "android.intent.action.MAIN", "-c", cat], timeout=60)
            for m in re.finditer(r"([A-Za-z0-9_.]+)/(?:\.?[A-Za-z0-9_.]+)", out_q):
                launcher_pkgs.add(m.group(1))
        internal_home = {"org.itv.ota", "org.itv.diag", "org.itv.maintainer", "org.itv.setup"}
        check("launcher_intent_excludes_internal_tools",
              "org.itv.store" in launcher_pkgs and not (internal_home & launcher_pkgs),
              "launcher packages=" + repr(sorted(launcher_pkgs)))

        boot_sha = [i["sha256"] for i in manifest["injected"] if i["kind"] == "bootanimation"]
        if boot_sha:
            got_sha = device_sha(emu, "/system/media/bootanimation.zip")
            check("bootanimation_in_image", got_sha == boot_sha[0], "device=%s" % got_sha[:16])
        launcher_sha = [a["sha256"] for a in manifest["apks"] if a["package"] == "org.itv.launcher"][0]
        got_sha = device_sha(emu, "/system/priv-app/ITVLauncher/ITVLauncher.apk")
        check("launcher_apk_in_image", got_sha == launcher_sha, "device=%s" % got_sha[:16])

        rc, lsz = emu.adb_sh(["shell", "ls -Zd " + " ".join(SELINUX_PROBE)], timeout=30)
        rows = [l.strip() for l in lsz.splitlines() if l.strip()]
        if "u:object_r" not in lsz:
            rc, lsz = emu.adb_sh(["shell", "stat -c '%C %n' " + " ".join(SELINUX_PROBE)], timeout=30)
            rows = [l.strip() for l in lsz.splitlines() if l.strip()]
        unl = [l for l in rows if SELINUX_LABEL not in l]
        check("selinux_labels", not unl and len(rows) >= 12,
              "%d paths labeled %s" % (len(rows), SELINUX_LABEL) if not unl and len(rows) >= 12
              else "bad/missing: %s" % (unl or rows)[:6])
        rc, lc = emu.adb_sh(["logcat", "-d"], timeout=60)
        avc = [l.strip() for l in lc.splitlines()
               if "avc: denied" in l and ("itv" in l.lower() or "unlabeled" in l)]
        check("no_selinux_denials", not avc, "avc denials touching ITV/unlabeled: %d" % len(avc) if not avc else avc[:3])

        # ---- First-boot wizard (auto-started once on factory state, never afterwards) ----
        check("first_boot_wizard_auto_started", component_is(initial_resumed, "org.itv.setup", "SetupActivity"),
              initial_resumed)
        if initial_resumed.startswith("org.itv.setup/"):
            record_shot("real-08-setup.png", "org.itv.setup")
        wizard_steps = 0
        for _ in range(18):
            cur = resumed_activity(emu)
            if cur.startswith("org.itv.launcher/"):
                break
            tapped = False
            for label in ("开始设置", "继续", "跳过（离线可用）", "进入桌面"):
                if tap_text(emu, label, exact=True):
                    tapped = True
                    wizard_steps += 1
                    break
            if not tapped:
                emu.adb_sh(["shell", "input", "keyevent", "KEYCODE_DPAD_CENTER"], timeout=20)
                time.sleep(1.5)
                wizard_steps += 1
        time.sleep(3)
        after_wizard = resumed_activity(emu)
        setup_flag = emu.adb_sh(["shell", "settings", "get", "global", "itv_setup_done"])[1].strip()
        check("first_boot_wizard_completes_and_persists",
              after_wizard.startswith("org.itv.launcher/") and setup_flag == "1",
              "resumed=%s flag=%s steps=%d" % (after_wizard, setup_flag, wizard_steps))
        prov_val = emu.adb_sh(["shell", "settings", "get", "global", "device_provisioned"])[1].strip()
        check("device_provisioned_after_setup", prov_val == "1", "device_provisioned=%s after wizard" % prov_val)
        emu.adb_sh(["shell", "am", "force-stop", "org.itv.launcher"], timeout=20)
        emu.adb_sh(["shell", "input", "keyevent", "KEYCODE_HOME"], timeout=20)
        time.sleep(4)
        relaunched = resumed_activity(emu)
        check("wizard_not_reshown_after_home_relaunch", relaunched.startswith("org.itv.launcher/"), relaunched)

        focused, dump_out = ui_focus_texts(emu)
        result["home_focus"] = focused
        ok_focus = any(t.split(":", 1)[-1] in HOME_FOCUS_TEXTS for t in focused)
        check("home_default_focus", ok_focus, "focused: %s" % focused)
        home_xml = ui_dump(emu)
        bloat_seen = [b for b in ("Messaging", "Search", "System Trace", "Files")
                      if xml_has_text(home_xml, b, exact=True)]
        check("home_shelf_excludes_phone_bloat", not bloat_seen, "phone_bloat_on_shelf=%s" % bloat_seen)
        record_shot("real-01-home.png", "org.itv.launcher")
        emu.adb_sh(["shell", "input", "keyevent", "KEYCODE_DPAD_DOWN"], timeout=20)
        time.sleep(1.2)
        focused2, _ = ui_focus_texts(emu)
        check("home_dpad_down_focuses_quick_row",
              any(t.split(":", 1)[-1] in {"信号源", "网络", "设置", "全部应用"} for t in focused2), focused2)
        record_shot("real-02-home-focus.png", "org.itv.launcher")

        # ---- Prepare signed OTA packages on host (CI decoded keys) + adversarial extra payload ----
        sys.path.insert(0, str(ROOT / "android" / "tools" / "itv" / "ota"))
        import itv_ota_pack
        patch_date = emu.adb_sh(["shell", "getprop", "ro.build.version.security_patch"])[1].strip() or "2019-01-01"
        ota_tmp = Path(tempfile.mkdtemp(prefix="itv_ci_ota_"))
        tmp_dirs.append(ota_tmp)
        diag_apk = ROOT / "out" / "apk" / "ITVDiag.apk"
        good_zip = ota_tmp / "itv_ota_good.zip"
        evil_zip = ota_tmp / "itv_ota_evil.zip"
        key_path = ROOT / "keys" / "itv_ota_private.pem"
        pack_err = ""
        if key_path.exists() and diag_apk.exists():
            try:
                itv_ota_pack.pack("app", "5.0.0-ci-verify", 50000, 3, patch_date,
                                  "CI loopback OTA", str(key_path), [str(diag_apk)], str(good_zip))
                shutil.copyfile(str(good_zip), str(evil_zip))
                with zipfile.ZipFile(str(evil_zip), "a", compression=zipfile.ZIP_STORED) as zf:
                    zf.write(str(diag_apk), "payload/undeclared_extra.apk")
            except Exception as e:
                pack_err = repr(e)
        else:
            pack_err = "missing key=%s or diag apk=%s" % (key_path.exists(), diag_apk.exists())
        emu.adb_sh(["shell", "mkdir", "-p", "/sdcard/Download"], timeout=20)
        if good_zip.exists() and evil_zip.exists():
            emu.adb_sh(["push", str(good_zip), "/sdcard/Download/itv_ota_good.zip"], timeout=120)
            emu.adb_sh(["push", str(evil_zip), "/sdcard/Download/itv_ota_evil.zip"], timeout=120)
        emu.adb_sh(["shell", "chmod", "644", "/sdcard/Download/itv_ota_good.zip", "/sdcard/Download/itv_ota_evil.zip"], timeout=30)
        emu.adb_sh(["shell", "pm", "grant", "org.itv.ota", "android.permission.READ_EXTERNAL_STORAGE"], timeout=30)
        dl_ls = emu.adb_sh(["shell", "ls", "/sdcard/Download/"], timeout=20)[1]
        check("ota_test_packages_staged", "itv_ota_good.zip" in dl_ls and "itv_ota_evil.zip" in dl_ls,
              pack_err or dl_ls[:200])

        # ---- Real user path: Settings -> 系统 -> 系统更新 ----
        emu.adb_sh(["shell", "am", "start", "-n", "org.itv.settings/.SettingsActivity"], timeout=30)
        time.sleep(3)
        record_shot("real-03-settings.png", "org.itv.settings")
        ok_sys, _ = tap_until_xml(emu, "系统", "系统更新", exact_tap=True, exact_expect=True, attempts=3, timeout=15)
        ok_ota_row, _ = tap_until_xml(emu, "系统更新", "当前系统版本", exact_tap=True, exact_expect=True, attempts=3, timeout=15)
        time.sleep(2)
        ota_resumed = resumed_activity(emu)
        check("settings_system_opens_ota_real_path",
              ok_sys and ok_ota_row and component_is(ota_resumed, "org.itv.ota", "OtaActivity"),
              "tap_sys=%s tap_ota=%s resumed=%s" % (ok_sys, ok_ota_row, ota_resumed))
        if not ok_ota_row or not component_is(ota_resumed, "org.itv.ota", "OtaActivity"):
            (out / "screenshots" / "ota_nav_debug.xml").write_text(ui_dump(emu), encoding="utf-8")

        found_list, _ = wait_xml_text(emu, "itv_ota_evil.zip", exact=False, timeout=15)
        check("ota_lists_downloaded_zips", found_list, "listed=%s" % found_list)
        # Test adversarial package first; it must fail verification without ever reaching install confirmation.
        _, rej_xml = tap_until_xml(emu, "itv_ota_evil.zip", "E_PARSE", exact_tap=True, exact_expect=False,
                                   attempts=3, timeout=20)
        rejected = xml_has_text(rej_xml, "E_PARSE", exact=False)
        check("ota_adversarial_extra_payload_rejected",
              rejected and not xml_has_text(rej_xml, "确认安装升级包", exact=False), "rejected=%s" % rejected)
        if not rejected:
            (out / "screenshots" / "ota_evil_debug.xml").write_text(rej_xml, encoding="utf-8")

        verified, _ = tap_until_xml(emu, "itv_ota_good.zip", "确认安装升级包", exact_tap=True,
                                    exact_expect=False, attempts=3, timeout=20)
        check("ota_valid_signed_package_verifies", verified, "verified=%s" % verified)
        record_shot("real-05-ota.png", "org.itv.ota")
        if verified:
            tap_text(emu, "确认安装升级包", exact=False)
            installed_ui, _ = wait_xml_text(emu, "系统组件更新完成", exact=False, timeout=120)
            rbi = emu.adb_sh(["shell", "settings", "get", "global", "itv_g_itv_rollback_index"])[1].strip()
            check("ota_real_install_and_rollback_index_persisted", installed_ui and rbi == "3",
                  "ui=%s itv_g_itv_rollback_index=%s" % (installed_ui, rbi))
        ok_log_btn, log_ui_xml = tap_until_xml(emu, "导出升级日志", "itv-ota-log.txt", exact_tap=False,
                                               exact_expect=False, attempts=4, timeout=10)
        ota_log_local = out / "pulled-ota-log.txt"
        log_txt = ""
        pull_out = ""
        for _ in range(5):
            pull_rc, pull_out = emu.adb_sh(["pull", "/sdcard/Android/data/org.itv.ota/files/ota/itv-ota-log.txt",
                                            str(ota_log_local)], timeout=60)
            log_txt = ota_log_local.read_text(errors="ignore") if ota_log_local.exists() else ""
            if log_txt:
                break
            time.sleep(2)
        log_ok = ok_log_btn and ("VERIFY_OK" in log_txt or "INSTALL_OK" in log_txt)
        check("ota_log_export_real_file", log_ok,
              log_txt[-160:] if log_ok else "tap=%s pull_rc=%s pull=%s remote_ls=%s" % (
                  ok_log_btn, pull_rc, pull_out.strip()[:80],
                  emu.adb_sh(["shell", "ls", "-l", "/sdcard/Android/data/org.itv.ota/files/ota"], timeout=30)[1].strip()))
        if not log_ok:
            (out / "screenshots" / "ota_export_debug.xml").write_text(log_ui_xml, encoding="utf-8")

        # ---- Store: verified catalog non-empty, real silent install of NextPlayer, Home refresh ----
        emu.adb_sh(["shell", "am", "start", "-n", "org.itv.store/.StoreActivity"], timeout=30)
        time.sleep(5)
        store_xml = ui_dump(emu)
        check("store_shows_verified_apps", xml_has_text(store_xml, "Next Player") and
              not xml_has_text(store_xml, "商店暂无可用应用"), "nextplayer=" + str(xml_has_text(store_xml, "Next Player")))
        record_shot("real-04-store.png", "org.itv.store")
        ok_card, _ = tap_until_xml(emu, "Next Player", "返回列表", exact_tap=True, exact_expect=True,
                                   attempts=3, timeout=12)
        ok_install = tap_text(emu, "安装", exact=True)
        pm_path = ""
        open_btn_seen = False
        last_store_xml = ""
        install_deadline = time.time() + 180
        retried_install = False
        while time.time() < install_deadline:
            pm_path = emu.adb_sh(["shell", "pm", "path", "dev.anilbeesetti.nextplayer"], timeout=30)[1].strip()
            last_store_xml = ui_dump(emu, attempts=1)
            open_btn_seen = xml_has_text(last_store_xml, "打开", exact=True)
            if pm_path.startswith("package:") and open_btn_seen:
                break
            if not retried_install and time.time() > install_deadline - 135 and xml_has_text(last_store_xml, "安装", exact=True):
                tap_text(emu, "安装", exact=True)
                retried_install = True
            time.sleep(4)
        check("store_silently_installs_nextplayer",
              ok_card and ok_install and pm_path.startswith("package:") and open_btn_seen,
              "card=%s tap=%s pm_path=%s open_btn=%s" % (ok_card, ok_install, pm_path[:60], open_btn_seen))
        if not (pm_path.startswith("package:") and open_btn_seen):
            (out / "screenshots" / "store_install_debug.xml").write_text(last_store_xml, encoding="utf-8")

        emu.adb_sh(["shell", "input", "keyevent", "KEYCODE_HOME"], timeout=20)
        time.sleep(5)
        home_xml = ui_dump(emu)
        check("home_shows_store_installed_app",
              (resumed_activity(emu) or "").startswith("org.itv.launcher/") and xml_has_text(home_xml, "Next Player"),
              "has NextPlayer=%s" % xml_has_text(home_xml, "Next Player"))
        record_shot("real-09-home-with-app.png", "org.itv.launcher")

        # ---- Diagnostics & Maintainer reachable from Settings, export real pullable zips ----
        emu.adb_sh(["shell", "am", "start", "-n", "org.itv.diag/.DiagActivity"], timeout=30)
        time.sleep(3)
        ok_diag_btn = tap_text(emu, "导出诊断包", exact=True)
        diag_remote_dir = "/sdcard/Android/data/org.itv.diag/files/diag"
        diag_ls = ""
        for attempt_round in range(2):
            for _ in range(12):
                diag_ls = emu.adb_sh(["shell", "ls", diag_remote_dir], timeout=30)[1].strip()
                if ".zip" in diag_ls:
                    break
                time.sleep(2)
            if ".zip" in diag_ls:
                break
            tap_text(emu, "导出诊断包", exact=True)
        diag_local_dir = out / "pulled-diag"
        diag_local_dir.mkdir(exist_ok=True)
        diag_zip_ok = False
        pulled_evidence = []
        for fname in diag_ls.split():
            if fname.endswith(".zip"):
                local_f = diag_local_dir / fname
                emu.adb_sh(["pull", diag_remote_dir + "/" + fname, str(local_f)], timeout=90)
                try:
                    with zipfile.ZipFile(str(local_f)) as zf:
                        diag_zip_ok = zf.testzip() is None and "itv_probe.json" in zf.namelist() and "perf.json" in zf.namelist()
                        pulled_evidence.append({"name": fname, "entries": zf.namelist(), "bytes": local_f.stat().st_size})
                except Exception:
                    diag_zip_ok = False
        record_shot("real-06-diag.png", "org.itv.diag")
        check("diag_export_valid_zip", ok_diag_btn and diag_zip_ok, diag_ls[:160])

        emu.adb_sh(["shell", "am", "start", "-n", "org.itv.maintainer/.MainActivity"], timeout=30)
        time.sleep(3)
        tap_text(emu, "运行环境检查", exact=True)
        ok_m_btn = tap_text(emu, "导出运行日志", exact=True)
        m_remote_dir = "/sdcard/Android/data/org.itv.maintainer/files/maintainer"
        m_ls = ""
        for attempt_round in range(2):
            for _ in range(12):
                m_ls = emu.adb_sh(["shell", "ls", m_remote_dir], timeout=30)[1].strip()
                if ".zip" in m_ls:
                    break
                time.sleep(2)
            if ".zip" in m_ls:
                break
            tap_text(emu, "导出运行日志", exact=True)
        m_local_dir = out / "pulled-maintainer"
        m_local_dir.mkdir(exist_ok=True)
        m_zip_ok = False
        for fname in m_ls.split():
            if fname.endswith(".zip"):
                local_f = m_local_dir / fname
                emu.adb_sh(["pull", m_remote_dir + "/" + fname, str(local_f)], timeout=90)
                try:
                    with zipfile.ZipFile(str(local_f)) as zf:
                        m_zip_ok = zf.testzip() is None and len(zf.namelist()) >= 1
                        pulled_evidence.append({"name": fname, "entries": zf.namelist(), "bytes": local_f.stat().st_size})
                except Exception:
                    m_zip_ok = False
        record_shot("real-07-maintainer.png", "org.itv.maintainer")
        check("maintainer_export_valid_zip", ok_m_btn and m_zip_ok, m_ls[:160])
        result["pulled_exports"] = pulled_evidence

        check("screenshots_captured",
              set(EXPECTED_CANONICAL_SHOTS).issubset({s["file"].split("/")[-1] for s in result["screenshots"]}),
              "%d/%d expected screenshots captured (%d total)" % (
                  sum(1 for n in EXPECTED_CANONICAL_SHOTS if (out / "screenshots" / n).is_file()),
                  len(EXPECTED_CANONICAL_SHOTS), len(result["screenshots"])))
        wrong = [s["file"] + " -> " + (s["activity"] or "?") for s in result["screenshots"]
                 if s["expect_package"] and not s["activity"].startswith(s["expect_package"])]
        check("screens_show_expected_app", not wrong and len(result["screenshots"]) >= len(EXPECTED_CANONICAL_SHOTS),
              "all screenshots show expected ITV app" if not wrong else wrong)
        blanks = [s["file"] + " " + str(s["stats"]) for s in result["screenshots"] if s["blank"]]
        check("screenshots_not_blank", not blanks and len(result["screenshots"]) >= len(EXPECTED_CANONICAL_SHOTS),
              "all screenshots non-blank (%d)" % len(result["screenshots"]) if not blanks else blanks)

        rc, crash = emu.adb_sh(["logcat", "-d", "-b", "crash"], timeout=30)
        itv_crash = [l.strip() for l in crash.splitlines() if "org.itv" in l]
        check("no_itv_crash", not itv_crash, "crash buffer entries for ITV: %d" % len(itv_crash) if not itv_crash else itv_crash[:3])
        rc, wins = emu.adb_sh(["shell", "dumpsys window windows"], timeout=30)
        dialogs = [l.strip() for l in wins.splitlines()
                   if "Application Error" in l or "Application Not Responding" in l or "keeps stopping" in l]
        check("no_crash_dialogs", not dialogs, "no system crash/ANR dialog" if not dialogs else dialogs[:3])
        rc, lc2 = emu.adb_sh(["logcat", "-d"], timeout=60)
        avc2 = [l.strip() for l in lc2.splitlines()
                if "avc: denied" in l and ("itv" in l.lower() or "unlabeled" in l)]
        check("no_selinux_denials_after_launch", not avc2,
              "avc denials after full user journey: %d" % len(avc2) if not avc2 else avc2[:3])

        result["device"] = {
            "fingerprint": emu.adb_sh(["shell", "getprop", "ro.build.fingerprint"])[1].strip(),
            "abi": emu.adb_sh(["shell", "getprop", "ro.product.cpu.abi"])[1].strip(),
            "model": emu.adb_sh(["shell", "getprop", "ro.product.model"])[1].strip(),
        }
        rc, log = emu.adb_sh(["logcat", "-d"], timeout=60)
        (out / "emulator-logcat.txt").write_text(log[-4 * 1024 * 1024:], encoding="utf-8")
        result["ok"] = all(c["ok"] for c in result["checks"])
        return result
    finally:
        try:
            emu.stop()
        except Exception:
            pass
        emu.restore_sysdir(stock) if stock is not None else None
        if not keep:
            shutil.rmtree(str(emu.avd_dir()), ignore_errors=True)
        for d in tmp_dirs:
            shutil.rmtree(str(d), ignore_errors=True)
        result["finished_at"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
        result.setdefault("ok", False)
        dump_json(result, out / "boot-verify.json")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--image", default=str(ROOT / "out/image/itv-5.0.0-x86_64-user-system.img"))
    ap.add_argument("--manifest", default="")
    ap.add_argument("--out", default=str(ROOT / "out/image"))
    ap.add_argument("--sdk-root", default=os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or "")
    ap.add_argument("--sysdir", default="")
    ap.add_argument("--avd-name", default="itv_ci")
    ap.add_argument("--timeout", type=int, default=600)
    ap.add_argument("--keep", action="store_true")
    args = ap.parse_args()
    manifest_path = Path(args.manifest) if args.manifest else Path(args.image).parent / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    sdk = Path(args.sdk_root)
    sysdir = Path(args.sysdir) if args.sysdir else sdk / DEFAULT_SYSDIR
    try:
        res = verify(args.image, manifest, args.out, sdk, sysdir, args.avd_name, args.timeout, args.keep)
    except Exception as e:
        print("emu verify error: %s" % e, file=sys.stderr)
        dump_json({"tool": "itv-emu-verify", "ok": False, "error": str(e)}, Path(args.out) / "boot-verify.json")
        sys.exit(3)
    passed = sum(1 for c in res["checks"] if c["ok"])
    print("emu verify %s: %d/%d checks, boot %ss, %d screenshots" % (
        "PASS" if res["ok"] else "FAIL", passed, len(res["checks"]), res.get("boot_seconds"), len(res["screenshots"])))
    sys.exit(0 if res["ok"] else 3)


if __name__ == "__main__":
    main()