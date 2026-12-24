# 兼容性与降级

## Tier 判定（`itv_probe.py` 与 `TierCalculator` 一致）

| Tier | 条件 | 开机预算 | 待机 RSS | 桌面形态 |
|------|------|----------|----------|----------|
| T1 | API ≥30 且 RAM ≥2GB | ≤12s | ≤700MB | 时钟条 + 横幅 + 海报行 + 应用行 |
| T2 | API ≥27 且 RAM ≥1GB | ≤20s | ≤600MB | 同上 |
| T3 | API ≥23 | ≤30s | ≤450MB | 4 列网格，无横幅/无动效 |
| T4 | 其他（Android 4.x） | ≤40s | ≤350MB | 4 列网格，Legacy Kit |

`perf.tier_override`（1-4）可手动覆盖，非法值忽略。上限与下限均在单测中覆盖。
开机/待机/断电等指标为 PRD 目标值：**未在真机测量**。

## 能力降级矩阵（`DegradationMatrix`）

| 设置/能力 | 显示条件 |
|-----------|----------|
| 显示模式 / HDR | `display.modes` / `display.hdr` 非空 |
| 音频直通 | `audio.hdmi_passthrough` 非空 |
| 信号源 / CEC | `input.tif && hdmi_ports>0` / `input.cec` |
| Wi-Fi / 蓝牙 / 以太网 | `features.*` 为真 |
| OTA A/B | `secboot.avb && secboot.verity_disablable` |
| 过扫描 / 屏保 / 静默安装 | 始终可见（Provider 链决定实际能力） |
| 未知设置项 | 显示（fail-visible） |
| 不推荐通道 B | `secboot.avb && !verity_disablable` |

## 21 个 SoC 参考配置（`device/itv/<vendor>/<soc>/`）

> 以下 API / Tier 为**典型参考默认值**，不是实测数据；真机以 `itv-probe` 输出为准。

| 厂商 | SoC | 参考 API | 参考 Tier | 通道 |
|------|-----|----------|-----------|------|
| Amlogic | s905x4, s905x3, s905x2, s905x, s905, s805 | 30/28/28/23/21/19 | T1/T2/T2/T3/T4/T4 | A,B,D,E |
| Rockchip | rk3568, rk3566, rk3528, rk3326, rk3399, rk3368 | 30/30/33/28/28/23 | T1/T1/T1/T3/T2/T3 | A,B,C,D,E |
| Allwinner | h616, h618, h6, h313, h3, a523 | 30/30/28/30/19/33 | T2/T2/T2/T3/T4/T1 | A,B,C,D,E |
| HiSilicon | hi3798mv300, hi3798mv200, hi3798mv100 | 23/21/19 | T3/T4/T4 | B,E |

每个目录含 `BoardConfig.mk`、`itv_<soc>.mk`、`device.mk`、`init.itv.rc`、`keylayout/`、`overlays/`、
`vendor_hooks.json`、`README.md`（列出人工必须补齐的 ≤5 项）。新增未支持 SoC：
`python3 android/tools/itv/bringup/itv_bringup.py --vendor <Vendor> --soc <soc>`。

## 应用 minSdk

- 主套件 7 APK：minSdk 21（Android 5.0+）
- Legacy Kit 4 APK：minSdk 14（Android 4.0+），无 platform API、无 AndroidX，使用 `org.json` 与自带 Base64
- targetSdk 固定 28（保留 legacy 存储访问）；商店版另设 34 是后续工作
