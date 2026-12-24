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
import subprocess
import sys
import time
from pathlib import Path

_HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(_HERE.parent / "common"))
from itv_common import ROOT, dump_json, sha256_file  # noqa: E402

SYSTEM_IMAGE_KEY = "system-images;android-28;default;x86_64"
DEFAULT_SYSDIR = "system-images/android-28/default/x86_64"
SHOTS = [
    # (action, activity to expect, screenshot name, settle seconds)
    ("home", None, "real-01-home.png", 3),
    ("key:KEYCODE_DPAD_DOWN", "org.itv.launcher", "real-02-home-focus.png", 1.2),
    ("am:org.itv.settings/org.itv.settings.SettingsActivity", "org.itv.settings", "real-03-settings.png", 2.5),
    ("am:org.itv.store/org.itv.store.StoreActivity", "org.itv.store", "real-04-store.png", 2.5),
    ("am:org.itv.ota/org.itv.ota.OtaActivity", "org.itv.ota", "real-05-ota.png", 2.5),
    ("am:org.itv.diag/org.itv.diag.DiagActivity", "org.itv.diag", "real-06-diag.png", 2.5),
    ("am:org.itv.maintainer/org.itv.maintainer.MainActivity", "org.itv.maintainer", "real-07-maintainer.png", 2.5),
    ("am:org.itv.setup/org.itv.setup.SetupActivity", "org.itv.setup", "real-08-setup.png", 2.5),
]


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
    try:
        stock = emu.prepare_sysdir(image)
        emu.create_avd()
        cmdline = emu.start_emulator()
        result["emulator_cmd"] = cmdline
        emu.wait_boot()
        result["boot_seconds"] = round(time.time() - t0, 1)

        # give the launcher + provisioning a moment to settle, then hide the phone decor to mimic TV
        time.sleep(8)
        emu.adb_sh(["shell", "settings", "put", "global", "policy_control", "immersive.full=*"], timeout=20)

        # wait until the resolved HOME is ITVLauncher (provisioners disable themselves after first boot)
        home = ""
        deadline = time.time() + 120
        while time.time() < deadline:
            home = resolve_home(emu)
            if "org.itv.launcher" in home:
                break
            time.sleep(3)
        time.sleep(5)

        def check(name, ok, detail):
            result["checks"].append({"name": name, "ok": bool(ok), "detail": str(detail)[:400]})
            print("[%s] %s: %s" % ("PASS" if ok else "FAIL", name, str(detail)[:160]))

        # 1) build props injected into build.prop
        bad = []
        for k, v in manifest["props"].items():
            rc, got = emu.adb_sh(["shell", "getprop", k], timeout=15)
            if got.strip() != v:
                bad.append("%s=%r (want %r)" % (k, got.strip(), v))
        check("build_props", not bad, "all %d ro.itv.* props match" % len(manifest["props"]) if not bad else bad)

        # 2) base API level
        rc, api = emu.adb_sh(["shell", "getprop", "ro.build.version.sdk"], timeout=15)
        check("android_sdk", api.strip() == str(manifest["base"].get("android_sdk")),
              "ro.build.version.sdk=%s" % api.strip())

        # 3) ITV suite installed as system packages
        rc, pkgs = emu.adb_sh(["shell", "pm", "list", "packages", "-s"], timeout=30)
        missing = [a["package"] for a in manifest["apks"] if a["package"] and ("package:" + a["package"]) not in pkgs]
        check("itv_packages_installed", not missing,
              "%d/%d ITV packages present in pm list -s" % (len(manifest["apks"]) - len(missing), len(manifest["apks"]))
              if not missing else "missing: %s" % missing)

        # 4) stock launcher gone, ITVLauncher is the HOME
        stock_gone = "package:com.android.launcher3" not in pkgs
        check("stock_launcher_removed", stock_gone, "com.android.launcher3 absent=%s" % stock_gone)
        check("home_is_itv_launcher", "org.itv.launcher/org.itv.launcher.HomeActivity" in home,
              "resolved HOME: %s" % home)

        # 5) the resumed (foreground) activity is our launcher
        resumed = resumed_activity(emu)
        check("resumed_is_itv_home", "org.itv.launcher" in resumed, "resumed: %s" % resumed)

        # 6) injected files inside the booted system match the build (bootanimation + launcher apk)
        boot_sha = [i["sha256"] for i in manifest["injected"] if i["kind"] == "bootanimation"]
        if boot_sha:
            rc, got = emu.adb_sh(["shell", "sha256sum", "/system/media/bootanimation.zip"], timeout=20)
            got_sha = got.split()[0] if got.split() else ""
            check("bootanimation_in_image", got_sha == boot_sha[0], "device=%s" % got_sha[:16])
        launcher_sha = manifest["apks"][0]["sha256"]
        rc, got = emu.adb_sh(["shell", "sha256sum", "/system/priv-app/ITVLauncher/ITVLauncher.apk"], timeout=20)
        got_sha = got.split()[0] if got.split() else ""
        check("launcher_apk_in_image", got_sha == launcher_sha, "device=%s" % got_sha[:16])

        # 7) first-boot provisioning completed (the AOSP provisioner ran before our launcher took over)
        rc, prov = emu.adb_sh(["shell", "settings", "get", "global", "device_provisioned"], timeout=20)
        check("device_provisioned", prov.strip() == "1", "device_provisioned=%s" % prov.strip())

        # 8) launcher process alive, no crash records for org.itv
        rc, pid = emu.adb_sh(["shell", "pidof", "org.itv.launcher"], timeout=15)
        check("launcher_process_alive", bool(pid.strip()), "pid=%s" % pid.strip())
        rc, crash = emu.adb_sh(["logcat", "-d", "-b", "crash"], timeout=30)
        itv_crash = [l for l in crash.splitlines() if "org.itv" in l or "itv" in l.lower() and "FATAL" in l]
        check("no_itv_crash", not itv_crash, "crash buffer entries for ITV: %d" % len(itv_crash) if not itv_crash
              else itv_crash[:3])

        # 9) real screenshots from the booted image
        shots_dir = out / "screenshots"
        shots_dir.mkdir(parents=True, exist_ok=True)
        for action, expect, name, settle in SHOTS:
            path = shots_dir / name
            if action.startswith("am:"):
                emu.adb_sh(["shell", "am", "start", "-n", action[3:]], timeout=30)
            elif action.startswith("key:"):
                emu.adb_sh(["shell", "input", "keyevent", action[4:]], timeout=20)
            time.sleep(settle)
            if screencap(emu, path):
                result["screenshots"].append({"file": "screenshots/" + name, "activity": resumed_activity(emu),
                                              "expect_package": expect, "size": path.stat().st_size})
        check("screenshots_captured", len(result["screenshots"]) == len(SHOTS),
              "%d/%d screenshots" % (len(result["screenshots"]), len(SHOTS)))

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