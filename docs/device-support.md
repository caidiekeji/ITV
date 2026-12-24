# 设备支持与 Bringup

## 目录结构

```
android/device/itv/
├── channels.json          # itv-route 读取的厂商通道事实（source_build / vendor_overlay / bsp / socs）
├── common/                # 共享 makefile、overlay、init、sepolicy 说明
├── template/              # 新 SoC 复制即用（占位符 {{VENDOR}} {{SOC}} ...）
├── amlogic/<soc>/         # 6 个
├── rockchip/<soc>/        # 6 个
├── allwinner/<soc>/       # 6 个
└── hisilicon/<soc>/       # 3 个
```

## 新增一个 SoC（AC-16：人工补 ≤5 项）

```bash
python3 android/tools/itv/bringup/itv_bringup.py --vendor Amlogic --soc s905x4 --api 30 --tier T1     [--display-node /sys/class/display/mode] [--quirk delay_bt_init]
# 重新生成全部参考配置（已有目录需 --force）：
python3 android/tools/itv/bringup/itv_bringup.py --generate-all --force
```

生成的 `README.md` 列出必须由人（真机）确认的 5 项：
1. BSP 源码路径（`BoardConfig.mk` 的 `-include`）
2. 内核 / dtb 来源（`TARGET_KERNEL_SOURCE` / `BOARD_PREBUILT_DTBIMAGE_DIR`；**禁止手写 dtb**）
3. 分区大小与 AVB 开关（来自真机 `parameter.txt` / probe）
4. 遥控 cfg 与 `.kl` 实测键值
5. 显示模式节点 / 音频节点实测（填入 `vendor_hooks.json` 的 `paths`）

之后按 `itv-probe → itv-route → 对应通道工具` 验证。`BoardConfig.mk` 不写任何未经验证的分区数值。

## 约束（门禁）

- 业务代码（`android/packages/apps/ITV/**`，除 `itv_fallback_hooks.json`）禁止出现任何厂商/SoC 字符串：`itv_soc_purity.py`
- 每个 SoC 目录 ≤300 行（不含 README）：`itv_soc_purity.py`
- 预装应用 ≤8（T4 ≤12）、常驻服务 ≤25：`itv_sizegate.py`（镜像模式从 system.img / rc 统计）
- patch 文件总数 ≤40：`itv_sizegate.py`

## 现状

- 21 个 SoC 目录是由 `itv-bringup --generate-all` 生成的**参考骨架**：makefile/overlay/init/.kl/hooks 齐全，
  但 **未在 AOSP 中编译、未在真机验证**；`BoardConfig.mk` 中 BSP include 路径为占位。
- `vendor/itv/`、`bootable/recovery-itv/` 为骨架占位，不含未经验证的 C++ 或 sepolicy 实现。
