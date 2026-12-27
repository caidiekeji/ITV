# 架构

## 分层（对应 PRD 的 L1-L4）

| 层 | 内容 | SoC 相关？ |
|----|------|-----------|
| L1 内核/BSP | 厂商内核、dtb、驱动 | 是（全部来自 BSP，本仓库不含） |
| L2 设备配置 | `device/itv/<vendor>/<soc>/`：BoardConfig/device.mk/overlay/init/vendor_hooks.json/.kl | 是（每 SoC ≤300 行，门禁强制） |
| L3 能力抽象 | `Capability`：Probe、AdapterRegistry、Provider 链、DegradationMatrix、VendorHooks、Keymap、Sanitize | 否 |
| L4 应用层 | ITVUi 组件库 + Launcher/Settings/Store/Maintainer/Ota/Diag/Setup + Legacy Kit | 否（零第三方依赖、零 SoC 字符串） |

## 业务代码如何做到零 SoC 分支

1. **Probe**（`org.itv.capability.Probe`）从 JSON 读事实：`soc.vendor/api/ram_mb/decoder/audio/display/input/storage/secboot/perf`。
2. **VendorHooks** 读取 `assets/itv_fallback_hooks.json`（唯一白名单数据文件）：按 `match.vendor` 或
   `match.hardware` 前缀匹配厂商，返回 keylayout 文件名、remote cfg 路径、quirks、sysfs 路径覆盖（如显示模式节点）。
3. **Provider 链**（`AdapterRegistry`）：同一能力按注册顺序尝试 Provider；`isAvailable` 为真且 `invoke` 返回 OK 即胜出；
   UNSUPPORTED/ERROR/异常继续向后；全失败返回 UNSUPPORTED（不抛异常）。链尾为 `NullProvider`。
4. **DegradationMatrix**：根据 Probe 事实决定设置项是否可见、是否显示横幅、是否推荐通道 B 重打包。
5. **Keymap**：默认键位 + 用户重映射（`itv_keymap` prefs）或 `itv_keymap.xml`，动作只有 `source/apps/settings/none`。

Android 侧 Provider 实现（`org.itv.capability.android`）：
`DisplayModeApi23Provider`（Api 23+ 官方 API）、`SysfsDisplayModeProvider`（VendorHooks.paths.display_mode）、
`DisplayHdrApi24Provider`、`AudioPolicyApiProvider`、`TifInputProvider`、`HdmiCecProvider`、
`PackageInstallerSystemProvider`（静默安装）、`PackageInstallerUserConfirmProvider`（用户确认安装，结果广播
`org.itv.capability.INSTALL_RESULT`）、`ActivityOverscanProvider`。

## 应用清单（11 APK）

| APK | 包名 | minSdk | 说明 |
|-----|------|--------|------|
| ITVLauncher | org.itv.launcher | 21 | HOME；时钟条 + 横幅 + 海报行 + 应用行；T3/T4 4 列；信号源页（TvView + 无信号页 + 屏保） |
| ITVSettings | org.itv.settings | 21 | 8 分类设置；按降级矩阵隐藏不支持项；按键重映射 |
| ITVStore | org.itv.store | 21 | 自建商店：catalog 验签、详情、SILENT_INSTALL/用户确认、U 盘导入 zip |
| ITVMaintainer | org.itv.maintainer | 21 | 心跳/开机计数；3 次连续失败尝试 `recovery` 重启（无权限时如实记录） |
| ITVOta | org.itv.ota | 21 | OTA 包验签（哈希→签名→回滚索引→补丁日期）；失败即删；system 包交 Recovery 并如实报错 |
| ITVDiag | org.itv.diag | 21 | 一键导出诊断 zip（probe+日志+性能+信息），标识符仅保留哈希前 8 位 |
| ITVSetup | org.itv.setup | 21 | 5 步向导：欢迎→网络→遥控键测→过扫描→完成 |
| ITVLauncher4 | org.itv.legacy.launcher | 14 | Legacy Kit 桌面（4.x） |
| ITVStoreLegacy | org.itv.legacy.store | 14 | Legacy 商店（org.json + RSA-SHA256 验签） |
| ITVMaintainerLegacy | org.itv.legacy.maintainer | 14 | Legacy 维护 |
| ITVDiagLegacy | org.itv.legacy.diag | 14 | Legacy 诊断 |

ITVUi（`org.itv.ui`）：`FocusFrame`（tvOS 浮起放大：卡片/5:3 图标 1.08x + 12dp 阴影）、`CardPoster`（256×144dp 16:9 纯色光场海报）、`AppIconView`（160×96dp 5:3 tvOS 图标，仅焦点浮现名称）、
`RowList`、`SettingsPage`（Apple tvOS Settings 页面骨架：整页居中标题 + 左栏大圆角方形图标/页面名/当前焦点行描述 + 右栏胶囊行列表；宽度 <900dp 自动塌缩为单列并把描述内联到行下）、`SettingsGroup`（可选灰色组头 + 行容器）、`SettingRow`（tvOS 列表行：左 30dp 彩色圆角方形图标 + 标题 + 右值 + chevron；聚焦时整行变白色板并转为深色文字，描述移入左栏）、`StateView`（加载/空/错误/内容四态）、`Osd`、`NoSignalView`。
资源全部程序化，不引用 `R`；图标为 PNG 多密度（48-192px），无 VectorDrawable。
