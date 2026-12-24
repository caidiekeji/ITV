# 交付通道（A/B/C/D/E）

| 通道 | 名称 | 条件 | 工具 | 保真度 |
|------|------|------|------|--------|
| A | 外置启动 SD/USB | 设备上报 `storage.sd_boot`/`usb_boot` 且厂商通道矩阵包含 A | `itv-probe` → `itv-route` → `itv-flash` | 95 |
| B | 原厂固件重打包 | 有原厂 system 镜像；`secboot.avb && !verity_disablable` 时不推荐 | `itv-repack` | 85 |
| C | Vendor Overlay | API ≥ 26 且厂商支持（Rockchip/Allwinner） | 路由与配置（`device.mk`/overlay） | 90 |
| D | 源码构建 | 厂商有 BSP（Amlogic/Rockchip/Allwinner） | AOSP + `device/itv` + `Android.bp` + `itv-image` | 100 |
| E | 应用覆盖 | Android 4.0+（API ≥ 14），永远在列表中 | 11 个 APK + Legacy Kit | 55 |

选择顺序：安全优先 `A > C > B > D > E`；保真优先 `D > A > C > B > E`。
未知 SoC：`itv-route` 只给 E，不崩溃。通道事实来自 `android/device/itv/channels.json`（由 `itv-bringup --generate-all` 生成），
新增厂商不需要改 `itv_route.py`。

## itv-repack（通道 B）

`android/tools/itv/repack/itv_repack.py --recipe recipe.json [--facts '{"verity_mode":"enforcing"}'] [--format sparse|raw]`

1. 读入原厂镜像（raw ext4 或 Android sparse；内置纯 Python sparse 编解码），保持原始块数/大小。
2. 用 `debugfs` 遍历 `/system/priv-app`、`/system/app`；对每个 APK 用 `aapt2 dump badging` 取包名（取不到时退回目录名匹配）。
3. 按配方 `remove`（如 `com.*.adsdk`）删除包目录；`disable_launcher` 删除原桌面（单 HOME 规则）。
4. 注入：`inject.priv_app`（ITV APK）、`inject.permissions_xml`（`/system/etc/permissions/privapp-permissions-itv.xml`）、
   `keylayout`（`/system/usr/keylayout/`）、`build.prop` 键值合并（`prop_overrides`）、`init_delay`（`/system/etc/init/itv_delay.rc`）。
5. 校验每个注入文件存在且字节数一致、被删目录确实消失；`e2fsck -fn` 退出码必须为 0。
6. 输出 `itv_<soc>_system.img`、`change_manifest.json`（删了/注入了什么、sha256、原镜像 sha256）、
   `restore_stock.json`、`FLASH.txt`。
7. 任何失败：删除中间目录与半成品，不输出镜像。
8. verity：配方 `verity=disable_if_possible` 且设备 `verity_mode=enforcing`（或 avb 且非 disabled）→ `E_VERITY_LOCKED`，
   因为只改 system 不可能关闭 enforcing verity，硬刷会起不来。
9. 永不触碰 boot / recovery / vendor / dtb。

已知限制：`init_delay` 只能对 vendor 已声明、且名称确定的服务做延迟启动（系统 rc 不能重定义 vendor service），
输出里 `init_delay.effective` 如实标注；对通配符只记录不执行。真实原厂固件的成功率未统计（合成 ext4 夹具冒烟通过）。

## itv-ota（OTA 包）

`android/tools/itv/ota/itv_ota_pack.py --kind app --version-name 5.0.1 --version-code 50001 --rollback-index 2 --patch-date 2026-12-01 --payload out/apk/*.apk --out out/ota/itv_ota_5.0.1.zip`

zip 内容：`manifest.json`、`manifest.sig`（RSA-SHA256，对 manifest 原始字节签名）、`payload/<file>`。
设备端（`OtaRules.java`）顺序：payload SHA-256 → 签名 → `rollback_index` 不低于当前值 → `patch_date` 不早于当前补丁日期。
`--verify` 可在主机复验；`OtaRulesTest` 用 Python 生成的包驱动设备端规则（含篡改哈希、篡改 manifest、错误公钥、
回滚不足、补丁日期过旧、顺序优先级）。

## itv-flash

只生成刷写计划/脚本（备份 → 校验 → 刷 system → 还原），不直接操作设备；通道 B 只允许 `system` 分区；
通道不可用时拒绝（退出码 2）。真正刷机需要真机与 fastboot/厂商工具。

## itv-image（通道 D 的 CI 可执行部分）

`android/tools/itv/image/itv_image.py` 在干净 AOSP API 28 底座上原位组装 ITV 完整系统镜像（7 APK + 开机动画 + 权限白名单 +
init + keylayout + `ro.itv.*` 属性，删原厂桌面），产物 `itv-<ver>-<target>-user-system.img`（raw GPT/ext4，可 `fastboot flash system`
或在模拟器启动）；`itv_emu_verify.py` 用 KVM 启动模拟器做真实启动验证与真机截图。21 个 SoC 的通道 D 产物契约（`lunch` 名、属性、
设备目录）由 `out/image/profiles/<vendor>_<soc>.json` 给出；厂商 BSP（bootloader/dtb/kernel）整机镜像仍需 BSP 源码树。
详见 `docs/image.md`。
