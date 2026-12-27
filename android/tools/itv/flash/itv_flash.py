#!/usr/bin/env python3
"""itv-flash: produce a flashing plan for a single image/partition (PRD FR-16, lanes A/B/D).

This tool never touches a device by itself: it validates the inputs, writes an explicit plan
(and optionally an executable shell script) with backup + flash + restore steps for the lane the
router selected. Executing the script requires a real device and the vendor tools on the host;
whether a real flash succeeds cannot be verified in CI.

Refuses (exit 2) when the route says the lane is unavailable, or when a lane-B image targets any
partition other than system (boot/recovery/vendor must stay stock for lane B).

Usage:
  itv_flash.py --route out/route.json --lane B --image out/repack/itv_s905x4_system.img --soc s905x4
  itv_flash.py ... --script out/flash.sh
"""
import argparse
import json
import re
import shlex
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "common"))
from itv_common import dump_json, sha256_file  # noqa: E402

# Values that end up inside generated adb/fastboot commands or --script output.
PARTITION_RE = re.compile(r"^[A-Za-z0-9_.-]+$")
SOC_RE = re.compile(r"^[A-Za-z0-9_.-]+$")
# Build artifacts may live under paths with spaces; only reject command metacharacters.
IMAGE_BAD_RE = re.compile(r"[`$;&|()<>!*?\n\r]")

VENDOR_TOOLS = {
    "Amlogic": "Amlogic USB Burning Tool（需原厂整包 img；单分区可用 fastboot flash system）",
    "Rockchip": "RKDevTool（需原厂 update.img / loader + parameter；单分区可用 fastboot）",
    "Allwinner": "PhoenixSuit / PhoenixUSBPro（原厂包）；单分区可用 fastboot",
    "HiSilicon": "原厂 USB 强刷工具（仅原厂包具备）；通道 E 无需刷机",
}
LANE_B_ALLOWED_PARTITIONS = {"system"}
LANE_A_NEEDS = "SD 卡启动镜像（boot.ini / 引导脚本由 BSP 生成，本工具只写卡）"


def plan(route, lane, image, partition="system", soc=None):
    if partition is not None and partition != "" and not PARTITION_RE.match(partition):
        raise ValueError("invalid partition name: %r" % (partition,))
    if soc is not None and soc != "" and not SOC_RE.match(soc):
        raise ValueError("invalid soc name: %r" % (soc,))
    if image and IMAGE_BAD_RE.search(image):
        raise ValueError("invalid image path: %r" % (image,))
    lanes = (route or {}).get("lanes", {})
    info = lanes.get(lane)
    if not info or not info.get("available"):
        raise ValueError("lane %s is not available for vendor %s: %s" %
                         (lane, (route or {}).get("vendor"), (info or {}).get("reason", "no route data")))
    vendor = (route or {}).get("vendor", "Unknown")
    img = Path(image)
    if lane in ("B", "D") and not img.is_file():
        raise ValueError("image not found: %s" % image)
    if lane == "B" and partition not in LANE_B_ALLOWED_PARTITIONS:
        raise ValueError("lane B must only flash the system partition (got %s); boot/recovery/vendor stay stock" % partition)
    steps = []
    if lane in ("B", "D"):
        sha = sha256_file(img)
        qpart = shlex.quote(partition)
        qimg = shlex.quote(str(img))
        steps += [
            {"step": "backup", "cmd": "adb shell 'dd if=/dev/block/by-name/%s of=/sdcard/stock_%s.img' && adb pull /sdcard/stock_%s.img" % (qpart, qpart, qpart),
             "why": "刷前备份原分区，保证可回滚"},
            {"step": "verify", "cmd": "adb shell 'sha256sum /dev/block/by-name/%s'  # 与 restore_stock.json 对照" % qpart,
             "why": "确认目标分区与设备型号一致"},
            {"step": "flash", "cmd": "adb reboot bootloader && fastboot flash %s %s && fastboot reboot" % (qpart, qimg),
             "why": "只刷 %s 分区；boot/recovery/vendor 不改动" % partition},
        ]
        restore = {"step": "restore", "cmd": "fastboot flash %s stock_%s.img" % (shlex.quote(partition), partition),
                   "why": "救砖/还原：刷回备份的原厂镜像；或用厂商 USB 强刷原厂整包"}
    elif lane == "A":
        sha = sha256_file(img) if img.is_file() else ""
        steps += [
            {"step": "write_card", "cmd": "dd if=%s of=/dev/sdX bs=4M conv=fsync status=progress" % shlex.quote(str(img)),
             "why": LANE_A_NEEDS + "；/dev/sdX 必须替换为实际读卡器设备，拔卡即回原厂系统"},
        ]
        restore = {"step": "restore", "cmd": "拔掉 SD 卡/启动 U 盘后重启", "why": "外置启动不改内部存储，拔卡即回原厂"}
    else:
        steps += [{"step": "none", "cmd": "无需刷机：使用打包好的 APK 套件（通道 %s）" % lane,
                   "why": "应用覆盖通道不修改系统分区"}]
        sha = sha256_file(img) if img.is_file() else ""
        restore = {"step": "restore", "cmd": "卸载 ITV 应用即可", "why": "通道 E 可逆"}
    return {
        "lane": lane,
        "vendor": vendor,
        "soc": soc or "",
        "partition": partition,
        "image": str(img.resolve()) if img.is_file() else str(image),
        "image_sha256": sha,
        "vendor_tool": VENDOR_TOOLS.get(vendor, "按原厂方式强刷"),
        "steps": steps,
        "restore": restore,
        "warning": "刷机有风险：dtb/分区表必须与板型匹配（PRD §12.1 #2/#3）；先在目标机型实测救砖路径。",
        "executed": False,
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--route", required=True)
    ap.add_argument("--lane", choices=["A", "B", "C", "D", "E"], required=True)
    ap.add_argument("--image", default="")
    ap.add_argument("--partition", default="system")
    ap.add_argument("--soc", default="")
    ap.add_argument("--script", default="", help="write an executable shell script of the steps")
    ap.add_argument("-o", "--output", default="")
    args = ap.parse_args()
    route = json.loads(Path(args.route).read_text(encoding="utf-8"))
    try:
        res = plan(route, args.lane, args.image or "", args.partition, args.soc)
    except ValueError as e:
        print("flash plan refused: %s" % e, file=sys.stderr)
        sys.exit(2)
    if args.script:
        lines = ["#!/bin/sh", "# ITV flash plan (lane %s) — review every line, then run manually." % args.lane,
                 "# image sha256: %s" % res["image_sha256"], "set -e"]
        for s in res["steps"] + [res["restore"]]:
            lines.append("# %s: %s" % (s["step"], s["why"]))
            lines.append(s["cmd"] if not s["cmd"].startswith("#") else "true  # " + s["cmd"])
        out = Path(args.script)
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text("\n".join(lines) + "\n", encoding="utf-8")
        out.chmod(0o755)
        res["script"] = str(out)
    text = dump_json(res, args.output)
    if not args.output:
        print(text)
    else:
        print("flash plan (lane %s, not executed): %s" % (args.lane, args.output))


if __name__ == "__main__":
    main()