# ITV OS 5.0

Android 电视系统套件：Launcher / Settings / Store / Maintainer / OTA / Diag / Setup + Capability 能力抽象层 +
Legacy Kit（Android 4.0+）+ 主机侧工具链（probe / route / repack / ota / diag / flash / sizegate / packaging）。
设计目标见需求文档：一套业务代码、一个 SoC 一个镜像、业务层零 SoC 分支。

## 当前状态（如实）

| 项 | 状态 |
|----|------|
| 11 个 APK（7 主应用 + 4 Legacy Kit） | ✅ 真实编译、签名(v1+v2)、zipalign；字节级可复现（本地 = CI 的 sha256 一致）；产物见 CI artifacts |
| UI 设计系统 + SVG 图标体系（`design/`） | ✅ 23 个 UI 线形图标（Path 自绘 `IconView` + `SvgPathParser`，无 VectorDrawable）+ 7 个独立启动图标（5 密度 PNG）；16 张 1920×1080 渲染预览（**HTML 1:1 复刻，非真机截图**） |
| 开机动画（FR-14 ≤2s） | ✅ `bootanimation.zip` 1920×1080@30fps 54 帧 = 1.80s，STORED、固定时间戳；已打进系统镜像 `/system/media/bootanimation.zip`（启动后哈希校验）；**逐帧播放未在真机验证** |
| Capability 核心 + Provider 链 + 降级矩阵 | ✅ 实现；主机 JVM 测试 40 项全过（含 SvgPathParser 7 项），行覆盖 92.7%（阈值 70%） |
| Python 主机工具单测 | ✅ probe/route/repack/ota/store/gates/bringup/packaging/flash 等，合成夹具 |
| 应用商店 catalog（24 个种子条目） | ✅ 签名校验通过；其中 2 个已 `verified:true`（kodi x86、nextplayer x86_64），22 个 pending；未校验不上架 |
| 主机侧工具 | ✅ itv-probe / route / compat / repack / ota-pack / flash / diag / sizegate / packaging / bringup |
| device/itv 四家 21 个 SoC 配置层 + template + common | ✅ 已生成（**参考配置，未在真机验证**） |
| OTA 包（kind=app） | ✅ 签名并自校验；设备端恢复需系统签名/真机验证 |
| 完整系统镜像（AOSP API 28 x86_64 底座 + ITV 全套件 + 开机动画） | ✅ CI 每次构建都产出 `itv-5.0.0-x86_64-user-system.img`（raw GPT/ext4 system 分区，2,686,451,712 B，约 561MB gz）；[Release v5.0.0](https://github.com/caidiekeji/ITV/releases/tag/v5.0.0) 已随包发布 `itv-5.0.0-x86_64-user-system.img.gz` + image manifest/CHANGELOG/FLASH/SHA256SUMS；e2fsck 干净、12 项注入文件回读 sha256、19 个新建目录/文件回读 SELinux 标签 `u:object_r:system_file:s0`；构建脚本 `android/tools/itv/image/itv_image.py`（注意：镜像未做字节级可复现，sha256 以同次运行随附 manifest/`SHA256SUMS.txt` 为准） |
| 镜像真实启动验证 + 真机截图 | ✅ CI 用 KVM 启动 Android 模拟器真实引导该镜像，19 项断言全过：`ro.itv.*` 属性、7 个系统包、单一 HOME、首屏默认焦点、注入文件哈希、SELinux 标签与 0 条 avc denied、置备完成、逐个打开 8 个 ITV 页面且无崩溃/无弹窗/截图非空；真机截图在 `design/preview/real/real-*.png` |
| 厂商 BSP 整机镜像（21 SoC：bootloader/dtb/kernel + system） | ❌ 未构建：需厂商 BSP 源码树；`device/itv` 21 份配置 + `out/image/profiles/*.json` 为通道 D 产物契约 |
| 真机刷机 / 断电 50 次 / 实机性能 | ❌ 未验证（CI 无真机；仅模拟器启动验证） |
| 24 款商店应用的真实 APK 下载校验 | ❌ 未做（全部 pending） |

## 快速开始

```bash
# 依赖：JDK 17、Android build-tools 34.0.0（aapt2/d8/zipalign/apksigner）、platform android-28、python3、openssl、e2fsprogs
export JAVA_HOME=/path/to/jdk-17
export ANDROID_SDK_ROOT=/path/to/sdk        # 含 build-tools/34.0.0 与 platforms/android-28/android.jar
bash scripts/load_keys.sh                    # 仅解码测试用签名私钥（keys/*.pem.b64）；发布签名走仓库外密钥

python3 android/build/gen_icons.py           # design/icons/*.svg -> PathIcons.java + mipmap PNG（需 javac）
python3 android/build/build_android.py       # -> out/apk/*.apk + out/apk/index.json
python3 -m unittest discover -s tests -p 'test_*.py' -v
bash scripts/run_java_tests.sh               # JUnit + JaCoCo 覆盖率
python3 android/tools/itv/gates/itv_lint.py
python3 android/tools/itv/gates/itv_soc_purity.py
python3 android/tools/itv/sizegate/itv_sizegate.py --tier T1
# 完整系统镜像（需 AOSP API 28 x86_64 系统镜像；启动验证另需模拟器 + KVM，见 docs/image.md）
python3 android/tools/itv/image/itv_image.py build --base <sdk system.img> --apks out/apk --out out/image
python3 android/tools/itv/packaging/itv_packaging.py --patch-date 2026-12-01   # -> out/release/5.0.0/
```

## 目录

```
android/
  build/           无 Gradle 的 APK 构建（aapt2 -> javac -> d8 -> zipalign -> apksigner）
  packages/apps/ITV/   Capability / ITVUi / 7 主应用 / LegacyCommon / LegacyKit / Android.bp（AOSP 用）
  device/itv/      common + template + 4 家 21 个 SoC + channels.json
  vendor/itv/      看门狗/诊断（通道 D 骨架）
  bootable/recovery-itv/  recovery 定制占位
  patches/         patch 队列策略（当前 0 个 patch 文件）
  tools/itv/       主机工具（Python 标准库）
store/             商店 catalog（catalog.json / catalog.sig / apps/*.json / cdn.json）
keys/              测试签名密钥（私有 PEM 以 .pem.b64 入库，CI 解码；**非生产密钥**，发布签名必须用仓库外私钥）
docs/              文档
tests/             Python 单测 + Java 主机测试
scripts/           load_keys.sh / run_java_tests.sh / sync_aosp_assets.py / render_preview.py
design/            UI 设计源：SVG 图标 / 开机动画 / 渲染预览（见 design/README.md）
.github/workflows/ CI
```

文档索引：`design/README.md`、`design/bootanim/README.md`、`docs/image.md`、`docs/architecture.md`、`build.md`、`lanes.md`、`compatibility.md`、`device-support.md`、
`brick-recovery.md`、`store.md`、`llm-protocol.md`、`community.md`。
