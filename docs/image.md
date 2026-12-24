# 系统镜像（itv-image + 启动验证）

## 一句话

CI 每次都产出一个**完整的、可启动的 ITV OS 系统镜像** `itv-5.0.0-x86_64-user-system.img`
（AOSP Android 9 / API 28 底座 + ITV 7 个主应用 + 开机动画 + 权限白名单 + keylayout + init + `ro.itv.*` 属性），
并在 GitHub Actions 里用 Android 模拟器（KVM）**真实启动它**、逐项校验、截取真机截图。

| 项 | 值 |
|---|---|
| 基底 | `system-images;android-28;default;x86_64`（AOSP 9，Google 官方 `x86_64-28_r04.zip`，sha256 见 manifest） |
| 容器 | raw GPT 磁盘（1MB 保留区 + 单分区 `system` ext4），与基底字节布局一致，可直接 `-system` 启动或 `fastboot flash system` |
| 体积 | 2,686,451,712 B（原始）/ 约 588 MB（`.img.gz`） |
| 产物 | `itv-5.0.0-x86_64-user-system.img.gz`、`itv-5.0.0-image-manifest.json`、`itv-5.0.0-image-CHANGELOG.md`、`itv-5.0.0-image-FLASH.txt`、`real-*.png`（模拟器真机截图）、`boot-verify.json` |
| 目标命名 | `itv-<ver>-<target>-user`（PRD「一 SoC 一镜像」的 CI 参考目标；SoC 真机目标走通道 D + BSP） |

## 镜像里装了什么（`CHANGELOG.md` 为逐项清单）

- `/system/priv-app/<Id>/<Id>.apk`：ITVLauncher / ITVSettings / ITVStore / ITVMaintainer / ITVOta / ITVDiag / ITVSetup
- `/system/media/bootanimation.zip`：开机动画（1920×1080@30fps 54 帧 = 1.80s，STORED）
- `/system/etc/permissions/privapp-permissions-itv.xml`：按 APK 清单自动生成的 priv-app 白名单（API 28 强制）
- `/system/etc/init/init.itv.rc`、`/system/usr/keylayout/Vendor_0001_Product_0001.kl`
- `/system/build.prop` 追加：`ro.itv.version / ro.itv.image / ro.itv.soc / ro.itv.channel / ro.itv.build_commit`（原有属性逐行保留）
- 删除原厂桌面 `Launcher3QuickStep`（单一 HOME）；保留 AOSP 的 SdkSetup / Provision / ManagedProvisioning / Settings（置备与回退主页），
  首启顺序为 SdkSetup(priority 3) 完成置备并自禁用 → Provision(1) → ITVLauncher(0) 接管桌面。
- **SELinux 标签**：debugfs 写入的 inode 不带 xattr，在 enforcing 的 Android 上会被标成 `u:object_r:unlabeled:s0`，
  导致 `priv_app` 打不开 APK（`Failed to open APK ... I/O error`，Resources 为 null 而崩溃）。所以每个新建目录/文件
  （`/system/priv-app/ITV*`、bootanimation、init.itv.rc、keylayout、privapp-permissions-itv.xml、build.prop）都写入与基底 `/system` 相同的
  `security.selinux=u:object_r:system_file:s0`（带结尾 NUL），并逐个 `ea_get` 回读比对（不符即 `E_LABEL`）。

## 构建

```bash
python3 android/tools/itv/image/itv_image.py build \
  --base "$ANDROID_SDK_ROOT/system-images/android-28/default/x86_64/system.img" \
  --apks out/apk --out out/image --version 5.0.0
```

- 不重打包外部工具链：`itv_image.py` 复用 `itv_repack` 的 debugfs/e2fsck 封装与 `patch_build_prop`；
- 安全红线与 `itv-repack` 一致：GPT/保留区/其他分区不动、容器尺寸不变、写前检查空闲空间（不足即 `E_NO_SPACE`，不 resize 不截断）、
  注入文件逐个回读 size+sha256、新建 inode 的 SELinux 标签逐个回读（`E_LABEL`）、`e2fsck -fn` 必须干净、任何失败删除半成品；
- 每次构建还会输出 `profiles/<vendor>_<soc>.json` × 21：每个 SoC 的 `aosp_lunch`、`ro.itv.*` 属性、设备目录，
  即「一 SoC 一镜像」的通道 D 产物契约。

## 真实启动验证（`itv_emu_verify.py`）

CI 在 ubuntu-latest 上开 KVM、装 `emulator` + `platform-tools` + API 28 系统镜像，把构建出的 `.img` 换进 SDK 系统镜像目录，
以 1920×1080 / 240dpi / landscape AVD 冷启动（`-no-window -gpu swiftshader_indirect`），然后断言：

| 检查 | 说明 |
|---|---|
| `build_props` | `getprop` 读到的每个 `ro.itv.*` == 构建时写入值（证明启动的就是我们的镜像） |
| `android_sdk` | `ro.build.version.sdk=28` |
| `itv_packages_installed` | `pm list packages -s` 含全部 7 个 `org.itv.*` 系统包 |
| `stock_launcher_removed` / `home_is_itv_launcher` | `com.android.launcher3` 不存在，HOME 解析为 `org.itv.launcher/.HomeActivity` |
| `resumed_is_itv_home` | 前台 Activity 是 ITVLauncher |
| `bootanimation_in_image` / `launcher_apk_in_image` | `adb pull` 设备内文件后本地算 sha256，与构建产物一致（API 28 toybox 无 `sha256sum`） |
| `selinux_labels` | `ls -Zd` 检查注入的目录/文件全部是 `u:object_r:system_file:s0`，无 `unlabeled` |
| `no_selinux_denials` / `no_selinux_denials_after_launch` | logcat 无涉及 ITV / unlabeled 的 `avc: denied`（启动前 + 逐个打开应用后） |
| `device_provisioned` | 首启置备已完成（`device_provisioned=1`） |
| `launcher_process_alive` / `home_default_focus` | 桌面进程存活；`uiautomator dump` 的焦点节点文本是桌面首行某个入口（升级/商店/设置/维护/诊断/向导/全部应用）——防"冷启动首屏没有可见焦点"回归；它同时证明系统全屏提示（ImmersiveModeConfirmation）没有盖住桌面 |
| `launcher_process_alive` | 桌面进程存活 |
| `screenshots_captured` | 真机截图 8 张：桌面 / 桌面焦点下移 / 设置 / 商店 / 升级 / 诊断 / 维护 / 首启 |
| `screens_show_expected_app` | 每张截图的前台 Activity 都是期望的 `org.itv.*` 页面（`am start` 真打开了） |
| `screenshots_not_blank` | 逐张解码 PNG 统计非暗像素占比与颜色数，排除黑屏/纯色帧 |
| `no_itv_crash` / `no_crash_dialogs` | 全部页面打开后 crash buffer 无 ITV 记录、窗口里没有 "keeps stopping"/ANR 弹窗 |

结果写入 `out/image/boot-verify.json`，截图在 `out/image/screenshots/real-*.png`。

## 实测（CI run 51649306704，commit 291e347）

| 项 | 值 |
|---|---|
| 镜像 | `itv-5.0.0-x86_64-user-system.img`，2,686,451,712 B，sha256 `3698250dd3897ea5…`（`.img.gz` sha256 `10cbd43f694d0d5f…`） |
| 模拟器冷启动 | `boot_seconds=36.8`（`-wipe-data`，1920×1080/240dpi，KVM + swiftshader_indirect） |
| 断言 | 19/19 PASS（`design/preview/real/boot-verify.json`） |
| 真机截图 | 8 张，逐张校验前台 Activity 与期望包一致、PNG 非空（`design/preview/real/real-*.png`） |

已发布的 Release [v5.0.0](https://github.com/caidiekeji/ITV/releases/tag/v5.0.0)（tag 指向同一 commit `291e347`，tag CI run 51651909006 success）共 20 个资产，
其中镜像为 `itv-5.0.0-x86_64-user-system.img.gz`（588,221,593 B，`.img` 2,686,451,712 B，`.img.gz` sha256 `65e6d96019f76ae4c80134ed3d659fbf18e35ed11c2e8eddd78572a70b45e820`），
另含 `itv-5.0.0-image-manifest.json`（`.img` sha256 `6d2d3d0ec4999faad526319087427fa4e510f789ae58773d68bf562989479dd0`）、
`itv-5.0.0-image-CHANGELOG.md`、`itv-5.0.0-image-FLASH.txt`、`SHA256SUMS.txt` 与 8 张 `real-*.png`。

**每次构建的镜像 sha256 不同**：`debugfs` 写入的 inode 时间戳与 ext4 超级块/位图时间戳取当前时间，同一 commit 两次 CI 构建（main run `3698250d…`、tag run `6d2d3d0e…`；本地连跑两次 `56beedc8…` / `052c8067…`）字节不相同。
镜像内文件内容一致（12 个注入文件回读 sha256 与构建产物一致、`e2fsck -fn` 干净、SELinux 标签与目录权限逐项校验），**校验镜像请以同一次运行随附的 manifest / `SHA256SUMS.txt` 为准**。
字节级可复现需在 `debugfs` 写入后用 `set_inode_field`/`set_super_value` 固定 ctime/mtime/wtime 等时间字段，当前未做，列为遗留项。

真实启动暴露并已修复的两个问题（预览与单测都发现不了，只有真机跑起来才会出现）：

1. **SELinux 未标注**：debugfs 写入的 inode 没有 `security.selinux` xattr，enforcing 的 Android 把它们当 `u:object_r:unlabeled:s0`，
   `priv_app` 连目录都 search 不了（avc denied），`AssetManager.addAssetPath` 失败 → `Resources` 为 null →
   每个 ITV 应用一启动就 `NullPointerException`（截图只剩系统「keeps stopping」弹窗）。修复：每个新建目录/文件写入与基底一致的
   `u:object_r:system_file:s0`（带结尾 NUL）并 `ea_get` 回读（`E_LABEL`）。
2. **首启向导只画出一行标题**：`Itv.spacer` 的高度只写在 LayoutParams 里，`SettingRow.addSpaced` 又把 LayoutParams 换成
   `WRAP_CONTENT`；普通 `View` 在 `AT_MOST` 下会把自己量成「全部剩余高度」，于是 `SetupActivity` 的 `MATCH_PARENT` 列里
   spacer 吃掉整屏、后面的内容全被裁掉（Diag/Maintainer 的 ScrollView 里则是 spacer 塌成 0 高）。修复：高度放进
   `onMeasure`（`setMeasuredDimension(..., dp(heightDp))`）。这一条由 `screenshots_not_blank` 断言抓到。

## 边界（如实）

- 这是 **x86_64 参考镜像**：用于证明 ITV OS 系统层（应用 + 配置 + 开机动画）能组成一个真实可启动的 Android 系统。
- Amlogic / Rockchip / Allwinner / HiSilicon 的 **21 个 SoC 真机整机镜像**（bootloader / dtb / kernel / vendor）仍需厂商 BSP 源码树，
  公开 CI 无法凭空构建；设备树（`android/device/itv/`）、`Android.bp`、`itv_<soc>.mk` 属性契约与 `profiles/*.json` 已就绪，
  有 BSP 的机器上 `lunch itv_<soc>-user && make` 即可产出整机镜像。
- 模拟器验证覆盖：冷启动、系统属性/包/单一 HOME/注入文件、截图；**不覆盖**：真机刷机、断电感官、真实遥控器红外、性能与开机耗时实测。
- 开机动画在镜像内按哈希校验，但无头模拟器用 `-no-boot-anim` 加速启动，动画逐帧播放未在模拟器录制。
