# HiSilicon hi3798mv100

状态：**参考配置（未在真机验证）**。API 19 / Tier 参考值 T4 / 通道 B,E。
itv-probe 判定的 vendor 必须解析为 `HiSilicon`（hardware 前缀匹配 `hi3798`）。

## 人工必须补齐的 ≤5 项（PRD AC-16）

| # | 项 | 填哪里 | 当前值 |
|---|----|--------|--------|
| 1 | BSP 源码路径（vendor/hisilicon/hi3798mv100） | `BoardConfig.mk` 的 `-include` | 占位，未验证 |
| 2 | 内核 / dtb 来源 | `BoardConfig.mk` 注释项 | 空 |
| 3 | 分区大小 + AVB 开关（来自真机 parameter.txt / probe） | `BoardConfig.mk` | 仅策略值 `BOARD_AVB_ENABLE=false` |
| 4 | 遥控 cfg 与 `.kl` 键值实测 | `keylayout/Vendor_0001_Product_0001.kl` + `vendor_hooks.json` | 通用键位 |
| 5 | 显示模式节点 / 音频节点实测 | `vendor_hooks.json` 的 `paths` | 空（需真机实测后填 paths.display_mode） |

## 验证顺序

1. `python3 android/tools/itv/probe/itv_probe.py --out out/itv_probe.json`（真机采集，产出真实 facts）
2. `python3 android/tools/itv/route/itv_route.py --probe out/itv_probe.json`（得到可用通道）
3. 按通道执行：A 外置启动 / B `itv-repack` 重打包 / C vendor overlay / D AOSP+BSP 源码构建 / E APK 覆盖
