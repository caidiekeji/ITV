# ITV OS 设计系统（design/）

本目录是 UI 的唯一设计源：令牌、SVG 图标、开机动画与渲染预览都从这里生成，APK 内不引入任何第三方 UI 库。

## 设计原则（PRD §9）

| 项 | 规格 |
|----|------|
| 原则 | 焦点即秩序 / 一屏一事 / 减法优先 / 克制动效 / 深色为默认 |
| 色彩 | `#0B0B0F` 底 / `#16161C` 卡 / `#1F1F27` 浮层 / `#F5F5F7` 主文 / `#9A9AA5` 次文（焦点态提亮为 `#C9C9D2`，混合后对比度 7.0:1）/ `#3D8BFF` 强调（≤5%）/ `#FF5A5A` 错误；**不再使用白色描边做焦点** |
| 字号 | 28 / 18 / 14 / 12 sp（系统内置字体，应用禁自带字体） |
| 栅格 | 4dp 栅格；圆角 8 / 12 / 16 dp；边距 24 / 32 / 48 dp + 5% 过扫描；**卡片间距 20dp（推荐卡）/ 16dp（应用图标）**，货架标题 18sp 粗体、标题与内容 4dp、行内上下留白 10dp |
| 焦点 | **放大 + 抬升，无描边**（Android TV 的 scale + glow）：卡片/应用图标 1.10x、设置磁贴与 chip 1.06x、整行 1.02x，`translationZ` 抬升 8dp 阴影，底色提亮（卡片色与强调色 30% 混合），按下 OK 回弹 0.97x；D-pad 中心按下 90ms 即响应 |
| 动效 | 焦点 180ms `cubic-bezier(.4,0,.2,1)`（Material standard）；按下 90ms；行进场 220ms 淡入 + 上移 12dp、逐行错峰 40ms；焦点滚动 250ms（`SmoothScrollView` / `RowList.SmoothRow`）；系统 animator scale=0 时全部跳过；T3/T4 不启用货架动效 |
| 图标 | 24 网格线形图标（线宽 1.75、圆头圆角）；应用内 **Path 自绘**（`IconView` + `SvgPathParser`），启动图标为多密度 PNG，**禁用 VectorDrawable**（兼容 Android 4.x） |

## 目录

```
design/
  icons/ui/*.svg     23 个 24x24 线形图标（stroke=currentColor, fill=none）
  icons/app/*.svg    7 个 48x48 应用启动图标（圆角底 + 白色线形图形）
  bootanim/          开机动画说明 + preview.gif（54 帧 @30fps = 1.80s）
  preview/           源码 1:1 复刻的 HTML 预览 + 16 张 1920x1080 截图 + overview.png（home = 时钟条 + 常用应用/推荐/应用三行）
```

## 生成链（一条几何源，两处消费）

```
design/icons/ui/*.svg ──(gen_icons.py)──▶ ITVUi/src/org/itv/ui/PathIcons.java ──▶ 运行时 IconView (Android Canvas Path)
design/icons/app/*.svg ─(gen_icons.py → SvgRaster.java / Java2D)─▶ 11 个 APK × 5 密度 mipmap-*/ic_launcher.png
```

- `android/build/gen_icons.py`：解析 SVG（path / circle / ellipse / line / rect / 简单 translate），
  生成 `PathIcons.java` 路径表，并调用 `android/tools/design/SvgRaster.java`（复用同一份 `SvgPathParser`）栅格化启动图标。
- `SvgPathParser.java` 是纯 Java（无 Android 依赖），因此有 JVM 单测 `tests/java/org/itv/ui/SvgPathParserTest.java`，
  保证 23 个图标路径全部可解析、圆弧端点正确。
- `tests/test_ui_assets.py` 校验：`PathIcons` 表 == SVG 源；代码中引用的图标名全部存在；
  7 个主应用启动图标互不相同且 5 个密度尺寸正确。

## 应用内图标落点

| 位置 | 图标 |
|------|------|
| 桌面时钟条 | `source`（信号源 chip）、`network` / `wifi-off`（联网状态） |
| 设置中心（2 列磁贴） | `network` `display` `sound` `storage` `apps` `system` `remote` `developer` |
| SettingRow | 右侧 `chevron-right`；可选的左侧 22dp 图标（Ota/Diag/Maintainer 的操作行） |
| OptionRow | 选中态 `check` + “已选择” |
| StateView | `inbox`（空态）、`alert`（错误态） |
| NoSignalView | `no-signal` 56dp |
| 页面标题 | `Itv.titleRow`：设置 `gear`、商店 `bag`、升级 `upgrade`、诊断 `pulse`、维护 `shield` |

## 渲染预览（重要说明）

`design/preview/` 是**源码 1:1 复刻的 HTML 渲染预览**，不是真机截图：开发云主机没有 `/dev/kvm`，
Android 模拟器无法启动，所以用与 Java 代码相同的令牌、dp/sp 尺寸、圆角、文案、tile 配色
（含 Java `String.hashCode()` 复算）在 Chromium 无头模式下按 1920×1080、240dpi（1dp = 1.5px）、
5% 过扫描截图。样例数据（时间、设备值、catalog 计数）为示意值，真机截图需在有 Android 设备时补拍。

重新生成：

```bash
python3 scripts/render_preview.py        # -> design/preview/pages.html + shots/*.png + overview.png
```

### 真机截图（`design/preview/real/`）

`design/preview/real/real-01-home.png … real-08-setup.png` 是 CI 把构建出的系统镜像在 Android 模拟器里
**真实启动后**用 `screencap` 截的（不是 HTML 复刻）：桌面 / 桌面焦点下移 / 设置 / 商店 / 升级 / 诊断 / 维护 / 首启向导，
同目录 `boot-verify.json` 是这一次启动的全部 19 项断言结果。截图里的时间、内存、`catalog 时间` 等是模拟器里的真实值，
与 HTML 预览的示意值不同属正常。

## 本轮 UI 修订（针对评审 5 条意见）

### 调研依据（不闭门造车）

| 来源 | 结论 → 落地 |
|------|-------------|
| Android TV 设计指南 · 焦点系统（developer.android.com/design/ui/tv/guides/styles/focus-system） | 官方焦点提示 = scale（1.025 / 1.05 / 1.1）+ glow（阴影带 2–32dp）+ outline + 颜色；小元素推荐 1.1 → 卡片/图标 1.10x、整行 1.02x、8dp 抬升阴影，删除描边 |
| Android TV 设计指南 · 卡片（.../guides/components/cards） | 卡片布局间距 20dp；宽卡片 16:9 类；紧凑卡片底部加半透明黑色渐变保证文字可读 → `CardPoster` 240×140dp、渐变底到 82% 黑、间距 20dp |
| Android TV 设计指南 · 列表/滚动 | 列表滚动动画约 250ms，末位卡片露边提示还有内容 → `SmoothScrollView` / `RowList` smoothScrollTo，推荐行第 5 张露出约 88dp |
| Material 3 motion（m3.material.io/styles/motion/easing-and-duration） | "begin & end on screen" 用 standard 曲线 + 200ms 档；小控件 100–150ms → 焦点 180ms `cubic-bezier(.4,0,.2,1)`、按下 90ms |
| ioDroplet《TV Design Principles Part 2》 | 5% 边距、24px 基准字、避免纯白、货架布局、最后一项露边 → 过扫描 5%、行标题 18sp 粗体、保留 `#F5F5F7` 非纯白、三行货架 |
| Google TV「Your Apps」行（Light Reading，Google I/O 2024） | 桌面把应用行做成专门的"你的应用"货架，一行可见更多应用、并提供排序 ▸ 本轮做成"常用应用"行（6 个，按使用频率排序） |
| 当贝桌面（官网/教程） | 常用应用固定 5 席，支持按使用频率"智能排序"、置顶/替换/移除 → `AppRepository.frequent()`：桌面启动次数（自有 prefs，无权限）×10min + 系统 UsageStats 14 天前台时长（特权桌面持有 `PACKAGE_USAGE_STATS`，已写入生成的 `privapp-permissions-itv.xml`），冷启动无数据时按系统应用固定顺序兜底；系统 UsageStats 单桶 < 60s 视为开机噪声不计（FallbackHome 经 `com.android.settings` 积累的几秒前台时长，不能挤掉常驻服务） |
| 华为智慧屏（HarmonyOS） | 快捷操作栏 = 常用应用 + 最近打开 → 常用应用行置于首屏第一行并作为默认焦点；"最近打开"列入后续（见下） |
| MIUI for TV 3.0 / 4.0 | 焦点涟漪动效、沉浸式背景、纵向导航、观看历史 → 焦点放大+抬升即时响应；纵向导航/观看历史不在本轮范围 |

### 取舍与实现

- **无边框焦点**：`FocusFrame` 不再 `dispatchDraw` 描边；自身只做缩放（`FocusFrame.wrap(c, child, scale)`，默认 1.10），按下 OK 0.97x 回弹；`Itv.focusScale()` 给自管焦点的行/磁贴/chip。父容器 `clipChildren=false`、货架内边距 10dp 容纳 1.10x 溢出；`translationZ` 让放大项绘制在兄弟之上。
- **去冗余 "ITV" 字眼**：应用名 → 桌面 / 设置 / 商店 / 维护 / 升级 / 诊断 / 向导（Legacy 4 版同名 + " 4"）；页面标题 `商店`、`首启向导 · 步骤 n / 5`、"系统应用内生效"、"按 OK 进入桌面"；保留 OS 品牌名仅首启欢迎语 `欢迎使用 ITV OS` 与系统属性 `ro.itv.*`。
- **推荐卡片不再空荡**：`CardPoster` 新布局 - 左上 52dp 真实应用图标、右上类别胶囊（系统/应用）、底部 18sp 粗体标题 + 12sp 一句说明（图标取值 `ri.loadIcon(pm)`，说明来自 `AppRepository.DESCRIPTIONS`）；无图标时退回 `apps` 线形图标占位（商店目录卡）。
- **桌面三行一屏**：去掉"应用库"大横幅（与"应用"行重复且占 140dp），改为 时钟条 → **常用应用**（默认焦点）→ **推荐** → **应用**（"全部应用"磁贴收在常用应用行末，首屏可见，打开 `AppsActivity`；"应用"行只列应用）；1080p@240dpi + 5% 过扫描下总高约 585dp < 648dp 无需滚动。T3/T4 保持 4 列紧凑网格。
- **wifi-off 图标**：旧路径丢掉了外弧与中弧的右半段（只剩下左侧残段 + 斜线），重画为 Lucide `wifi-off` 几何（同心圆 r=15/10/5，中心 (12,20)，圆头 1.75 线宽，斜线 2,2→22,22），`gen_icons.py` 重新生成 `PathIcons`。
- **对比度**：`tests/test_ui_contrast.py` 计算所有文本/底色组合（含焦点态 tonal `#223960` 上 `#C9C9D2` = 7.0:1、主文 10.6:1、卡片渐变最差 6.97:1），正文 ≥ 4.5:1、图形 ≥ 3:1。顺带修正 `StateView` 重试按钮（旧版焦点白底白字 1.0:1 → 现在深色字 + 5.9/18.0）。
- **首屏焦点（真机验证暴露后修复）**：Android TV 焦点在触摸模式下也必须可取（`setFocusableInTouchMode(true)`）；`HomeActivity.focusDefault()` 只接受落在当前桌面层级内的焦点（避免把 decor/加载态误当成已有焦点而吞掉首次默认聚焦），并在窗口获得焦点时恢复；`ItvRuntime.init()` 预先写入 `Settings.Secure.immersive_mode_confirmations=confirmed`，避免 AOSP 首次全屏提示 "Viewing full screen" 盖住桌面并抢走窗口焦点（模拟器/带导航栏的设备会出现，纯电视无导航栏时不触发）。`itv_emu_verify.py` 新增第 19 项断言 `home_default_focus`（uiautomator 焦点节点须是首行入口）。
- **后续（调研到但本轮不做）**：最近打开行、继续观看/观看历史、竖向导航、应用文件夹、万能卡片、壁纸/屏保商店。

## 开机动画

见 `design/bootanim/README.md`：1920×1080 @30fps，54 帧 = 1.80s（PRD FR-14 ≤2s），
产物 `android/device/itv/common/bootanimation/bootanimation.zip`（STORED、固定时间戳），
`android/device/itv/common/device.mk` 将其安装到 `/system/media/bootanimation.zip`；生成脚本 `android/build/gen_bootanim.py`。
