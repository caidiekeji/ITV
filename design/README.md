# ITV OS 设计系统（design/）

本目录是 UI 的唯一设计源：令牌、SVG 图标、开机动画与渲染预览都从这里生成，APK 内不引入任何第三方 UI 库。

## 设计原则（PRD §9）

| 项 | 规格 |
|----|------|
| 原则 | 焦点即秩序 / 一屏一事 / 减法优先 / 克制动效 / 深色为默认 |
| 色彩 | **Apple tvOS 深空色场主题**：`#0B0D12` 深空墨底 + 低饱和环境光斑（α 14%/12%/10%）+ 7 组纯色光场色板（`Itv.PALETTES`：钴蓝/翡翠/石墨/琥珀/深青/梅紫/石板灰）/ `#F5F5F7` 主文（海报标题纯白 `#FFFFFF`）/ `#B6B6C4` 次文 / `#3D8BFF` 强调 / `#FF5A5A` 错误 |
| 字号 | 时钟 36 Medium（字距 -2.5%）/ 行标题 21 Medium / 海报标题 22 Medium / 状态 15 Medium / 图标标签 14 Medium / 角标 11 Medium（系统内置 sans-serif-medium，应用禁自带字体） |
| 栅格 | **统一 1120dp 网格**：推荐海报 256×144dp（严格 16:9，圆角 22dp）4×256+3×32 = 常用图标 160×96dp（tvOS 5:3，圆角 20dp）6×160+5×32 = **1120dp**；沟槽统一 32dp，货架标题与首卡左边缘零内缩对齐，行纵向留白 18dp；首页左右内边距 12dp + 5% 过扫描 |
| 焦点 | **tvOS 浮起 + 72% 白细圆角边 + 标签浮现**：海报/图标放大 1.08x（设置磁贴/chip 1.06x、整行 1.02x），`translationZ` 12dp 柔影（`AppIconView` 的 outline 只覆盖 5:3 图标、不含标签槽），边框 72% 白（非焦点 12–14% 白）；「常用应用」行**仅焦点图标显示名称**（160ms 淡入，22dp 固定槽位不位移），按下 OK 回弹 0.97x；D-pad 中心按下 90ms 即响应 |
| 动效 | 焦点 200ms `cubic-bezier(.4,0,.2,1)`、标签淡入 160ms（Material standard）；按下 90ms；行进场 220ms 淡入 + 上移 12dp、逐行错峰 40ms；焦点滚动 250ms（`SmoothScrollView` / `RowList.SmoothRow`）；系统 animator scale=0 时全部跳过；T3/T4 不启用货架动效 |
| 图标 | 24 网格线形图标（线宽 1.75、圆头圆角）；应用内 **Path 自绘**（`IconView` + `SvgPathParser`），启动图标为多密度 PNG，**禁用 VectorDrawable**（兼容 Android 4.x） |

## 目录

```
design/
  icons/ui/*.svg     23 个 24x24 线形图标（stroke=currentColor, fill=none）
  icons/app/*.svg    7 个 48x48 应用启动图标（圆角底 + 白色线形图形）
  bootanim/          开机动画说明 + preview.gif（54 帧 @30fps = 1.80s）
  preview/           源码 1:1 复刻的 HTML 预览 + 16 张 1920x1080 截图 + overview.png（home = 时钟条 + 推荐 16:9 海报行 / 常用应用 5:3 图标行；home-apps = 图标焦点标签浮现）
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
Android 模拟器无法启动，所以用与 Java 代码相同的令牌、dp/sp 尺寸、圆角、文案、色板映射
（含 Java `String.hashCode()` 复算）在 Chromium 无头模式下按 1920×1080、240dpi（1dp = 1.5px）、
5% 过扫描截图。样例数据（时间、设备值、catalog 计数）为示意值，真机实跑结果见下方模拟器实拍。

重新生成：

```bash
python3 scripts/render_preview.py        # -> design/preview/pages.html + shots/*.png + overview.png
```

### 真机截图（`design/preview/real/`）

`design/preview/real/real-01-home.png … real-08-setup.png` 是 CI 把构建出的系统镜像在 Android 模拟器里
**真实启动后**用 `screencap` 截的（不是 HTML 复刻）：桌面 / 桌面焦点下移 / 设置 / 商店 / 升级 / 诊断 / 维护 / 首启向导，
同目录 `boot-verify.json` 是这一次启动的全部 19 项断言结果。截图里的时间、内存、`catalog 时间` 等是模拟器里的真实值，
与 HTML 预览的示意值不同属正常。

当前这批真机截图来自 GitHub Actions run **`51676026921`**（代码 commit `8503b67`，Apple tvOS 卡片与比例改造）：
KVM 模拟器 **19/19 断言 PASS**、启动 32.9s、默认焦点 `FrameLayout:升级`（`home_default_focus` 通过）、`ITVLauncher` sha256 前缀 `63eed42543c9f299`、镜像 sha256 `1d706b3ff025a1cd736e24954ecd82b3581ef430d9a3e7cf5728ee697182c531`、SELinux 拒绝 0、ITV 崩溃 0。`real-01` 为推荐海报焦点，`real-02` 为按一次 DPAD_DOWN 后的 5:3 图标焦点与标签浮现。

## Apple tvOS 主题（本轮：仿苹果比例与色彩海报，替换旧液态玻璃三行桌面）

> 旧「液态玻璃」三行桌面的问题：方图标外再套一层玻璃外框（双层框、圆角相切）；推荐卡 240×140dp（12:7 非标准比例）底部混入 72% 黑色变脏橄榄/褐紫、重复挂「系统」胶囊；第三行直接露出 AOSP 彩色图标与英文截断名；行间距与左边距层层叠加。本轮按 Apple HIG / tvOS 重做，保留无第三方 UI 库、纯 Java View + Path 自绘约束。

### 设计决策摘要

| 决策点 | 结论 |
|--------|------|
| 定位 | Apple TV 主屏秩序：**上方 Top Shelf（16:9 推荐海报）+ 下方 tvOS 5:3 横版应用图标行**，两行列宽严格相等、左对齐；删除第三行「应用」杂乱货架（全部应用入口常驻常用应用行第 6 格） |
| 海报比例 | `CardPoster` 256×144dp = **16:9**（严格电视内容宽画幅，4 张完整 + 第 5 张右缘露边提示可横滑），圆角 22dp |
| 应用图标比例 | `AppIconView` 160×96dp = **5:3**（Apple HIG tvOS 图标 800×480 同比例，不是方形），圆角 20dp；**去掉外层玻璃框**，品牌色渐变底 + 居中 38dp 纯白 Path 图形（非 ITV 应用保留 64dp 圆角应用图标置于中性 slate 底上） |
| 海报色彩 | **纯色光场 `Itv.posterArt`**：左深右中 7 组调色板 + 右上径向柔光晕（峰 α 0x6B≈42%，r=175dp）+ 底部暗角 scrim（α 0→0x9E≈62%）；**不再 72% 混黑、不再焦点染蓝**，聚焦只改描边为 72% 白、内容色场完全不变 |
| 海报信息 | 左上 48dp 纯白 Path 大图标（无图形条目用 34sp Medium 首字母 monogram）+ 左下 22sp Medium 纯白标题（左距 22dp、底距 15dp）；Home 推荐卡**不挂「系统」胶囊**（badge GONE），商店卡保留类别胶囊但改为 65% 墨色小胶囊放右上 |
| 标签策略 | 常用应用行 `setLabelOnFocusOnly(true)`：非焦点名称 alpha=0（保留 22dp 固定槽位与 text，uiautomator 可读、不跳动），聚焦 160ms 淡入纯白 14sp Medium；AppsActivity 与 T3/T4 紧凑网格 `always` 常显 |
| 首页结构与默认焦点 | 时钟条（44dp 高，36sp Medium 时钟 + 15sp Medium 日期/状态，离线改中性灰不亮红）→ **推荐**（默认焦点第 1 张「升级」，焦点框内首个非空 text 为「升级」，命中 CI `HOME_FOCUS_TEXTS`）→ **常用应用**（5 个常用 + 全部应用）；按一次 DPAD_DOWN 到图标行，真机 `real-01` 拍海报焦点、`real-02` 拍 5:3 图标焦点与标签浮现 |
| 色彩底座 | `COLOR_BASE = #0B0D12`；环境光斑 α 收敛到 0x24 / 0x1E / 0x1A（最亮像素 `rgb(15,22,36)`），把色彩留给卡片；设置/商店/维护等非海报卡片仍沿用玻璃令牌承载面板 |

### 关键令牌（`Itv.java` == `scripts/render_preview.py`）

| 令牌 / 常量 | 值 | 用途 |
|-------------|----|------|
| `COLOR_BASE` | `#0B0D12` | 深空墨底（所有 Activity `Itv.ambient()`） |
| `AMBIENT_BLOB_INDIGO / VIOLET / TEAL` | `#242A4C8F` / `#1E4A347A` / `#1A1F5E68` | 低饱和径向光斑，中心 (14%,2%) r=0.62·max / (96%,20%) r=0.52 / (62%,106%) r=0.66 |
| `PALETTES`（`Itv.paletteFor(pkg/seed)`） | 0 钴蓝 `#16489E/#2A6FDB/#7CC2FF` · 1 翡翠 `#0B6447/#118F67/#6BE8B8` · 2 石墨 `#2C3039/#4D5563/#B8C6DA` · 3 琥珀 `#853808/#BA5A11/#FFB663` · 4 深青 `#0A4E66/#0E7594/#62DEF5` · 5 梅紫 `#48207A/#733EC2/#C79BFF` · 6 石板 `#272C37/#3E4759/#A9BBD9` | 6 个系统应用固定映射（升级/商店/设置/维护/诊断/向导），其他包哈希到 0–6，null seed 用 6 号石板（「全部应用」）；每项为 (deep, mid, glow) |
| `Itv.glyphFor(pkg)` | ota→upgrade, store→bag, settings→gear, maintainer→shield, diag→pulse, setup→sliders | 海报/图标共用的白色 Path 图形名 |
| `CardPoster` 常量 | `WIDTH_DP=256, HEIGHT_DP=144, RADIUS_DP=22` | 16:9 海报 |
| `AppIconView` 常量 | `ICON_W_DP=160, ICON_H_DP=96, LABEL_SLOT_DP=22, RADIUS_DP=20` | 5:3 图标 + 固定标签槽（自然总高 126dp） |
| `GRID_GAP_DP` / `FOCUS_SCALE_CARD` / `ANIM_FOCUS` / `ANIM_LABEL` | 32dp / 1.08f / 200ms / 160ms | 统一货架沟槽与 tvOS 动效 |

### 对比度（`tests/test_ui_contrast.py` 直接从 `Itv.java` 读色合成实算）

模型与 Java 完全一致：`poster_pixel` 按 (deep→mid 线性插值) + 右上光晕（0x6B 峰 α，175dp 半径线性衰减）+ 全高 scrim（0→0x9E 随 y 线性），对全部 7 组色板逐像素扫描图标区、标题区、胶囊区；`iconPlatter` 按 mid→deep 顶底渐变扫描图形区。聚焦与非聚焦海报内层颜色完全一致，仅描边 14% 白→72% 白。

| 组合（7 组色板最差值 / 最亮环境光 `rgb(15,22,36)`） | 对比度 | 要求 |
|------|--------|------|
| 海报纯白 Path 图标区（x24–72, y28–80） | **7.15:1** | ≥ 4.5 |
| 海报纯白标题区（x22–234, y100–132） | **8.42:1** | ≥ 4.5 |
| 商店类别胶囊（65% 墨底 `(11,14,20)` 叠色场上白字） | **11.17:1** | ≥ 4.5 |
| 5:3 图标 38dp 纯白 Path 图形区（渐变 platter） | **4.72:1** | ≥ 4.5（图形规范 3:1 亦远超） |
| 72% 白焦点细边对最亮环境光 | **9.70:1** | ≥ 3.0 |
| 环境光上 TEXT / TEXT2 / ERROR | **16.63 / 9.04 / 5.92** | ≥ 4.5 |
| 玻璃面板（顶面）TEXT / TEXT2；焦点玻璃上 TEXT / TEXT_ON_FOCUS | **11.0 / 5.97；8.77 / 7.71** | ≥ 4.5 |

### 其他同步改动

- 删除 `Itv.TILE_COLORS`、`tileColor()`、`glassTinted()`（全仓无残留调用），消灭 72% 混黑脏色来源。
- 商店 `StoreActivity` 海报改为无 glyph 走首字母 monogram（`CardPoster` 第 3 参 `glyphName=null`），右上保留类别胶囊（墨色磨砂小胶囊）。
- `RowList` 横向 padding 归零（标题与首卡左缘对齐，消除以往 10/12dp 叠加偏移），纵向 padding 18dp 容纳 1.08x 放大与 12dp 阴影；`FocusFrame` 阴影由组件自身 outline 提供（`AppIconView` 自定义 `OutlineProvider` 只圈 5:3 图标矩形，标签下方无矩形暗框）。
- 历史「液态玻璃」章节已由本节替换；下方「上一轮 UI 修订」保留为历史决策记录（其中 240×140、1.10x、无边框描边、20dp 间距等已被本节取代）。

## 上一轮 UI 修订（针对评审 5 条意见）

### 调研依据（不闭门造车）

| 来源 | 结论 → 落地 |
|------|-------------|
| Android TV 设计指南 · 焦点系统（developer.android.com/design/ui/tv/guides/styles/focus-system） | 官方焦点提示 = scale（1.025 / 1.05 / 1.1）+ glow（阴影带 2–32dp）+ outline + 颜色；小元素推荐 1.1 → 卡片/图标 1.10x、整行 1.02x、8dp 抬升阴影，删除描边 |
| Android TV 设计指南 · 卡片（.../guides/components/cards） | 卡片布局间距 20dp；宽卡片 16:9 类；紧凑卡片底部加半透明黑色渐变保证文字可读 → 本轮改为 `CardPoster` 240×140dp 染色玻璃（底色 `blend(tint,黑,0.72)` α 0.80 保底），间距 20dp |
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
- **推荐卡片不再空荡**：`CardPoster` 新布局 - 左上 52dp 真实应用图标、右上类别胶囊（系统/应用）、底部 18sp 粗体标题（图标取值 `ri.loadIcon(pm)`）；无图标时退回 `apps` 线形图标占位（商店目录卡）。本轮已去掉 12sp 说明行，卡片只留 图标 + 胶囊 + 标题。
- **桌面三行一屏**：去掉"应用库"大横幅（与"应用"行重复且占 140dp），改为 时钟条 → **常用应用**（默认焦点）→ **推荐** → **应用**（"全部应用"磁贴收在常用应用行末，首屏可见，打开 `AppsActivity`；"应用"行只列应用）；1080p@240dpi + 5% 过扫描下总高约 585dp < 648dp 无需滚动。T3/T4 保持 4 列紧凑网格。
- **wifi-off 图标**：旧路径丢掉了外弧与中弧的右半段（只剩下左侧残段 + 斜线），重画为 Lucide `wifi-off` 几何（同心圆 r=15/10/5，中心 (12,20)，圆头 1.75 线宽，斜线 2,2→22,22），`gen_icons.py` 重新生成 `PathIcons`。
- **对比度**：`tests/test_ui_contrast.py` 已改为液态玻璃合成模型（最亮环境光像素 → 玻璃/焦点玻璃 → 文本，见「液态玻璃主题」表），正文 ≥ 4.5:1、图形 ≥ 3:1。
- **首屏焦点（真机验证暴露后修复）**：Android TV 焦点在触摸模式下也必须可取（`setFocusableInTouchMode(true)`）；`HomeActivity.focusDefault()` 只接受落在当前桌面层级内的焦点（避免把 decor/加载态误当成已有焦点而吞掉首次默认聚焦），并在窗口获得焦点时恢复；`ItvRuntime.init()` 预先写入 `Settings.Secure.immersive_mode_confirmations=confirmed`，避免 AOSP 首次全屏提示 "Viewing full screen" 盖住桌面并抢走窗口焦点（模拟器/带导航栏的设备会出现，纯电视无导航栏时不触发）。`itv_emu_verify.py` 新增第 19 项断言 `home_default_focus`（uiautomator 焦点节点须是首行入口）。
- **后续（调研到但本轮不做）**：最近打开行、继续观看/观看历史、竖向导航、应用文件夹、万能卡片、壁纸/屏保商店。

## 开机动画

见 `design/bootanim/README.md`：1920×1080 @30fps，54 帧 = 1.80s（PRD FR-14 ≤2s），
产物 `android/device/itv/common/bootanimation/bootanimation.zip`（STORED、固定时间戳），
`android/device/itv/common/device.mk` 将其安装到 `/system/media/bootanimation.zip`；生成脚本 `android/build/gen_bootanim.py`。
