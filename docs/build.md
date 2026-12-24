# 构建

## 依赖

- JDK 17（`JAVA_HOME`）
- Android SDK 片段（`ANDROID_SDK_ROOT`）：`build-tools/34.0.0/`（aapt2、d8、zipalign、apksigner）与
  `platforms/android-28/android.jar`。不需要 Gradle，不需要联网下载依赖。
- python3（仅标准库）、openssl、e2fsprogs（`mke2fs`/`debugfs`/`e2fsck`，repack 与镜像门禁用）

缺失时 `build_android.py` 会给出明确的缺失项错误。CI 里直接从 `dl.google.com` 下载
`build-tools_r34-linux.zip` 与 `platform-28_r06.zip` 解包（见 `.github/workflows/build.yml`）。

## APK 构建链路（`android/build/build_android.py`）

1. `aapt2 compile` 编译各模块 `res/` → `aapt2 link` 生成资源 APK + `R.java`（包名由清单决定）。
2. `javac --release 8` 编译应用源码 + 共享模块源码（`ITVUi`/`Capability`/`LegacyCommon` 以源码方式编入每个 APK）。
3. `d8` 生成 `classes.dex`；把 dex 合入 APK（`jar uf`）。
4. 合入 `assets`（`Capability/assets/itv_fallback_hooks.json`；ITVStore 额外带 `store/catalog.json`、
   `catalog.sig`、`store_public.pem`；ITVOta 带 `ota_public.pem`）。
5. `zipalign` → `apksigner sign --v1-signing-enabled true --v2-signing-enabled true`。
6. 输出 `out/apk/<ID>.apk` 与 `out/apk/index.json`（id/package/version/minSdk/targetSdk/size/sha256/signerSha256）。

**可复现构建**：组装阶段用固定条目时间戳（1980-01-01 00:00）与 STORED 方式重写 APK zip（随后 zipalign + 签名），
`v4` idsig 关闭；因此同一 commit + 同一工具链在任意时区/主机产出的 APK 字节一致（已在本地两次构建与 GitHub Actions
之间对比 sha256 验证）。代价是 dex 不压缩，11 个 APK 合计约 0.85MB（T1 预算 20MB / T4 12MB）。

配置在 `android/build/apps.json`（versionCode 50000 / versionName 5.0.0 / targetSdk 28 / 签名
`keys/itv_testkey.jks`，alias `itv`，密码 `android`）。

### 图标与开机动画产物

| 生成物 | 命令 | 依赖 |
|--------|------|------|
| `ITVUi/src/org/itv/ui/PathIcons.java`（23 个 UI 图标的路径表） | `python3 android/build/gen_icons.py` | `design/icons/ui/*.svg` |
| 11 个 APK × 5 密度 `res/mipmap-*/ic_launcher.png` | 同上（调用 `android/tools/design/SvgRaster.java`） | `design/icons/app/*.svg`、`device/itv/*/apps.json` 的 `icon` 字段、javac |
| `android/device/itv/common/bootanimation/bootanimation.zip` | `python3 android/build/gen_bootanim.py` | chromium + PIL；产物已入库，CI 不重跑 |
| `design/preview/pages.html` + `shots/*.png` + `overview.png` | `python3 scripts/render_preview.py` | chromium（无头截图）；仅用于设计查验，不参与 APK 构建 |

图标栅格器 `SvgRaster.java` 与 Android 端共用 `SvgPathParser`，保证 PNG 与 APK 内 `IconView` 绘制的路径完全一致；
`tests/test_ui_assets.py` 与 `tests/java/org/itv/ui/SvgPathParserTest.java` 校验二者同源。

## 密钥（仅测试用途，非生产密钥）

| 文件 | 用途 |
|------|------|
| `keys/itv_testkey.jks` | APK 签名（v1+v2） |
| `keys/itv_ota_private.pem.b64` / `itv_ota_public.pem` | OTA manifest 签名（RSA-SHA256） |
| `keys/itv_store_private.pem.b64` / `itv_store_public.pem` | 商店 catalog 签名 |

GitHub push protection 会拦截裸私钥文件，因此私有 PEM 以 base64（`.pem.b64`）入库，
`scripts/load_keys.sh` 在构建前解码为 `keys/*.pem`（已 gitignore）。

## AOSP 源码构建（通道 D，未在 CI 验证）

`android/packages/apps/ITV/Android.bp` 定义 11 个 `android_app`（platform 签名、priv-app、overrides 原 Launcher/Provision）。
构建前运行 `python3 scripts/sync_aosp_assets.py` 把 catalog 与公钥拷入 `Store/assets`、`Ota/assets`（gitignored）。
完整镜像还需要厂商 BSP 与 AOSP 9/11/13 源码树，本仓库 CI 不做这一步。

## 测试与门禁

| 命令 | 内容 |
|------|------|
| `python3 -m unittest discover -s tests -p 'test_*.py'` | Python 主机工具测试（合成夹具） |
| `bash scripts/run_java_tests.sh` | JUnit 4 跑 Capability 核心 / OtaRules / StoreCrypto / SvgPathParser + JaCoCo 行覆盖（阈值 70%） |
| `python3 scripts/render_preview.py` | 生成 UI 渲染预览（HTML 1:1 复刻 + 16 张 1920×1080 截图 + overview）；不参与门禁 |
| `itv_lint.py` | targetSdk 28、minSdk、无 androidx、无 VectorDrawable、无 TODO、HOME 唯一、无自带字体 |
| `itv_soc_purity.py` | 业务代码零 SoC 字符串（白名单仅 `itv_fallback_hooks.json`）；device 每 SoC ≤300 行 |
| `itv_sizegate.py` | APK 体积 / 包数 / 镜像预算 / 预装数 / 服务数 / patch 文件数 / 代码行数 |
| `itv_packaging.py` | 汇总门禁并产出 `out/release/<ver>/`（apps zip + OTA + manifest + SHA256SUMS） |
