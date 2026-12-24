#!/bin/sh
# itv_sizegate.sh — PRD §10.2 预算门禁（AOSP 构建产物目录）
# 用法: ./itv_sizegate.sh out/target/product/<board> [T1|T3|T4]
# 环境变量: ITV_TIER（默认 T1）、ITV_APK_DIR（默认仓库 out/apk）
set -e
DIR="${1:?usage: itv_sizegate.sh <target_dir> [tier]}"
TIER="${2:-${ITV_TIER:-T1}}"
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../../../.." && pwd)"
APK_DIR="${ITV_APK_DIR:-$ROOT/out/apk}"
exec python3 "$HERE/itv_sizegate.py" --tier "$TIER" --target-dir "$DIR" --apks "$APK_DIR" --patches "$ROOT/android/patches"