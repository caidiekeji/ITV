# ITV OS 设计系统（design/）

本目录是 UI 的唯一设计源：令牌、SVG 图标、开机动画与渲染预览都从这里生成，APK 内不引入任何第三方 UI 库。

## 设计原则（PRD §9）

| 项 | 规格 |
|----|------|
| 原则 | 焦点即秩序 / 一屏一事 / 减法优先 / 克制动效 / 深色为默认 |
| 色彩 | **Apple tvOS Settings 深空色场主题**：`#0B0D12` 深空墨底 + 低饱和环境光斑（α 14%/12%/10%）；**列表行 = 6% 白毛玻璃胶囊**（`COLOR_ROW_FILL #0FFFFFFF`）；**聚焦行 = 不透明白板 `#F2F2F7` + 深色字 `#0B0D12`/`#48484F`/`#6E6E77`**；`#F5F5F7` 主文 / `#B6B6C4` 次文 / `#9A9AA6` 三级（组头与左栏描述）/ `#0A84FF` 强调（只承载深色标签）/ `#FF453A` 错误（白板上降级为 `#C9302C`）；图标块 9 色 `TONE_*`；海报 7 组纯色光场（`Itv.PALETTES`） |
| 字号 | 页面标题 34 Bold（整页居中）/ 页面名 26 Bold / 行标题 20 Medium / 行值 16 / 组头 14 Medium / 左栏描述 16 / 时钟 36 Medium / 货架标题 21 Medium / 海报标题 22 Medium / 状态 15 Medium / 图标标签 14 Medium / 角标 11 Medium（系统内置 sans-serif-medium，应用禁自带字体） |
| 栅格 | **设置类页面 = 两栏**：左栏 340dp（大圆角方形图标 240dp + 页面名 + 当前焦点行描述），右栏胶囊行列表宽上限 720dp 右对齐；页面左右内边距 56dp、栏间距 40dp、行高 54dp、行圆角 12dp、行间距 6dp、行图标块 30dp（圆角 7dp）；组间距 22dp、组头下压 6dp。**桌面货架沿用统一 1120dp 网格**：海报 256×144dp（16:9，圆角 22dp）、图标 160×96dp（5:3，圆角 20dp）、沟槽 32dp；首页左右内边距 12dp + 5% 过扫描 |
| 焦点 | **tvOS Settings 白板焦点 + 浮起 + 标签浮现**：设置类页面的聚焦行**整行换成不透明白板并转为深色文字**（1.02x 浮起）；海报/图标放大 1.08x（设置磁贴/chip 1.06x、整行 1.02x），`translationZ` 12dp 柔影（`AppIconView` 的 outline 只覆盖 5:3 图标、不含标签槽），边框 72% 白（非焦点 12–14% 白）；「常用应用」行**仅焦点图标显示名称**（160ms 淡入，22dp 固定槽位不位移），按下 OK 回弹 0.97x；D-pad 中心按下 90ms 即响应 |
| 动效 | 焦点 200ms `cubic-bezier(.4,0,.2,1)`、标签淡入 160ms（Material standard）；按下 90ms；行进场 220ms 淡入 + 上移 12dp、逐行错峰 40ms；焦点滚动 250ms（`SmoothScrollView` / `RowList.SmoothRow`）；系统 animator scale=0 时全部跳过；T3/T4 不启用货架动效 |
| 图标 | 24 网格线形图标（线宽 1.75、圆头圆角）；应用内 **Path 自绘**（`IconView` + `SvgPathParser`），启动图标为多密度 PNG，**禁用 VectorDrawable**（兼容 Android 4.x） |

## 目录

```
design/
  icons/ui/*.svg     23 个 24x24 线形图标（stroke=currentColor, fill=none）
  icons/app/*.svg    7 个 48x48 应用启动图标（圆角底 + 白色线形图形）
  bootanim/          开机动画说明 + preview.gif（54 帧 @30fps = 1.80s）
  preview/           源码 1:1 复刻的 HTML 预览 + **18 张** 1920x1080 截图 + overview.png（home / home-apps / home-compact = 桌面；settings / settings-display / store / store-list / store-detail / ota / diag / maintainer / setup / remap / source = 两栏页面；no-signal / states / osd / apps）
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
| 设置中心 / 分区行首图标块 | `network` `display` `sound` `storage` `apps` `system` `remote` `developer` |
| 页面左栏大图标（`Itv.glyphTile`） | 设置 `gear`、显示 `display`、升级 `upgrade`、诊断 `pulse`、维护 `shield`、重映射 `remote`、信号源 `source` |
| SettingRow | 右端 `chevron-right`；左端可选 30dp `TONE_*` 圆角方形图标块（升级/诊断/维护/商店详情操作行：`upgrade` `download` `inbox` `pulse` `system` `gear` `shield`） |
| 页面标题（`Itv.titleRow`） | 全部应用 `apps`（橙色块） |
| StateView | `inbox`（空态）、`alert`（错误态） |
| NoSignalView | `no-signal` 56dp |

## 渲染预览（重要说明）

`design/preview/` 是**源码 1:1 复刻的 HTML 渲染预览**，不是真机截图：开发云主机没有 `/dev/kvm`，
Android 模拟器无法启动，所以用与 Java 代码相同的令牌、dp/sp 尺寸、圆角、文案、色板映射
（含 Java `String.hashCode()` 复算）在 Chromium 无头模式下按 1920×1080、240dpi（1dp = 1.5px）、
5% 过扫描截图。样例数据（时间、设备值、catalog 计数）为示意值，真机实跑结果见下方模拟器实拍。

重新生成：

```bash
python3 scripts/render_preview.py        # -> design/preview/pages.html + shots/*.png + overview.png
```

预览共 **18 屏**；两栏页面支持 **D-pad 模拟**：打开 `design/preview/pages.html#settings` 后按方向键，
焦点环在行之间移动，**左栏描述会随焦点行实时切换**（与 tvOS 行为一致），可直接用来验收「描述入左栏」这条设计决策。

### 真机截图（`design/preview/real/`）

`design/preview/real/real-01-home.png … real-08-setup.png` 是 CI 把构建出的系统镜像在 Android 模拟器里
**真实启动后**用 `screencap` 截的（不是 HTML 复刻）：桌面 / 桌面焦点下移 / 设置 / 商店 / 升级 / 诊断 / 维护 / 首启向导，
同目录 `boot-verify.json` 是这一次启动的全部 19 项断言结果。截图里的时间、内存、`catalog 时间` 等是模拟器里的真实值，
与 HTML 预览的示意值不同属正常。

当前这批真机截图来自 GitHub Actions run **`51676026921`**（代码 commit `8503b67`，Apple tvOS 卡片与比例改造）：
KVM 模拟器 **19/19 断言 PASS**、启动 32.9s、默认焦点 `FrameLayout:升级`（`home_default_focus` 通过）、`ITVLauncher` sha256 前缀 `63eed42543c9f299`、镜像 sha256 `1d706b3ff025a1cd736e24954ecd82b3581ef430d9a3e7cf5728ee697182c531`、SELinux 拒绝 0、ITV 崩溃 0。`real-01` 为推荐海报焦点，`real-02` 为按一次 DPAD_DOWN 后的 5:3 图标焦点与标签浮现。

## Apple tvOS Settings 风格重构（本轮：整页两栏 + 白板焦点行 + 描述入左栏）

> 用户反馈：「设置中心的列表太丑，应该是仿苹果的风格」。本轮把 **设置 / 分区 / 系统更新 / 诊断 / 系统维护 /
> 按键重映射 / 信号源 / 商店详情** 共 8 类页面，从「iOS inset-grouped 卡片 + 2 列液态玻璃磁贴」整体重写为
> **Apple tvOS Settings 语言**；并把行内描述文字整体移入左栏（tvOS 的真实做法），窄屏再落回行内——**信息不丢**。

### A1 竞品参照（先调研，再动手）

| 参照 | 观察 | 落地 |
|------|------|------|
| **tvOS Settings 真机截图**（`searched-images/Apple_TV_tvOS_Settings_app_scr_2026-12-26T21-55-07_189efa24_1.jpg`） | 左栏是一个**巨大的圆角方形应用图标**，其下是应用名；右栏是**一列圆角胶囊行**，未聚焦行 = 半透明浅色胶囊，聚焦行 = **纯白胶囊 + 深色文字 + 右端 chevron**；页面标题「Settings」**居中于整页顶部** | `SettingsPage` 1:1 复刻该骨架（居中标题 / 左栏大图标 / 右栏胶囊行 / 白板焦点） |
| 同上 | 行内**没有**描述文案；被聚焦行的说明出现在**左栏**应用名下方 | `SettingRow` 只保留 标签 / 值 / 箭头；`SettingsPage.bind()` 把行的描述交给左栏 |
| 同上 | 聚焦态是**白底深字**（不是描边、不是蓝色高亮），非聚焦行是磨砂浅胶囊 | `COLOR_FOCUS_PLATE #F2F2F7` + `COLOR_ON_PLATE #0B0D12`；非聚焦 `COLOR_ROW_FILL` 6% 白 |
| **tvOS / iOS HIG 列表度量** | 行高 ≈44pt、胶囊圆角、左右内边距 16/14pt、行首小圆角方形图标 | `ROW_MIN_H 54dp` / `ROW_RADIUS 12dp` / `ROW_PAD_L 16dp` / `ROW_PAD_R 14dp` / `ROW_ICON_DP 30dp`（圆角 7dp） |
| **tvOS Settings 右栏宽度** | 列表**不铺满**整屏，右侧留白 | `LIST_MAX_W 720dp`，宽屏右对齐 |
| **tvOS Settings 窄屏形态**（iPad / iPhone） | 左栏消失，说明文字回到行下方 | `SettingsPage.WIDE_MIN_DP = 900dp`；窄屏 `setInlineHint(true)`，描述内联到标签下 |
| **Android TV 设计指南 · 焦点系统**（上一轮沿用） | 焦点 = scale + 抬升，不用描边 | 行 1.02x、海报/图标 1.08x、`translationZ` 12dp；白板本身即焦点提示 |

### A2 版式（先定版式，再写代码）

```
┌─────────────── 1920×1080（5% 过扫描后可用区 1728×972）───────────────┐
│                    〔 设置 〕  ← 整页居中标题 SP_PAGE 34 Bold            │
│  ┌── 左栏 340dp ──┐    ┌── 右栏胶囊列表 ≤720dp（右对齐）──────┐        │
│  │ ▢ 240dp 圆角方形 │    │ （组头，可选，灰 14sp）              │        │
│  │   TONE_* 色块   │    │ ┌──────────────────────────────────┐ │        │
│  │                 │    │ │ ▣ 网络                     › │ │ ← 白板焦点行
│  │ 设置             │    │ └──────────────────────────────────┘ │        │
│  │ ← 当前焦点行描述  │    │ ▣ 显示                     › │        │
│  └─────────────────┘    └──────────────────────────────────────┘        │
└──────────────────────────────────────────────────────────────────────────┘
   行高 54dp · 行圆角 12dp · 行间距 6dp · 行图标块 30dp · 组间距 22dp
```

### A3 沿用与重构（改造先读后动）

| 类别 | 沿用（未改） | 重构 |
|------|-------------|------|
| 命名 | `Itv.*` 常量族、`org.itv.ui` 包结构、`SettingRow` / `SettingsGroup` / `SettingsPage`（新名即职责）、所有 `tag`（`row-system-update` / `row-confirm-install` / `row-pick-ota` / `row-export-ota-log` / `ota-cand-*` / `btn-store-install` / `btn-store-open` / `row-dev-diag` / `remap`） | — |
| Token | `COLOR_BASE` / `PALETTES` / `TONE_*` / `FOCUS_SCALE_*` / `Itv.standardEasing()` / `Itv.surface()` / `Itv.posterArt()` / `Itv.iconPlatter()` | **新增** `COLOR_FOCUS_PLATE` `COLOR_ON_PLATE` `COLOR_ON_PLATE_2` `COLOR_ON_PLATE_3` `COLOR_ERROR_ON_PLATE` `COLOR_ROW_FILL` `COLOR_HUD` `COLOR_TEXT3` `SP_PAGE` `SP_HERO` `SP_ROW` `SP_VALUE` `SP_GROUP` `SP_CAPTION` `PAGE_PAD_X/Y` `PAGE_GAP` `PANE_LEFT_W` `HERO_TILE_DP` `LIST_MAX_W` `ROW_*` `GROUP_GAP` `SQUIRCLE_RADIUS_F`；**删除** `COLOR_SURFACE_2` `COLOR_SUCCESS` `GROUP_RADIUS` `TILE_RADIUS` `HERO_RADIUS_F` |
| 组件 | `IconView` + `PathIcons` + `SvgPathParser`（24 网格 Path 自绘，禁 VectorDrawable）、`FocusFrame`、`CardPoster`、`AppIconView`、`StateView`、`Osd`、`NoSignalView`、`RowList` | **新增** `SettingsPage` / `SettingsGroup`；**重写** `SettingRow`；**删除** `SettingTile` / `OptionRow` / `CardBanner`（死代码，全仓无引用） |
| 页面 | 8 个 Activity 的文件路径、入口 Intent、`open_section` 深链、按键重映射协议不变 | 8 类页面内部全部换成 `SettingsPage` 骨架；`SetupActivity` 仍为单列向导（720dp 居中） |

### B1/B2 令牌与色彩语义

| 令牌 | 值 | 用途（语义） |
|------|----|------------|
| `COLOR_BASE` | `#0B0D12` | 深空墨底（全站背景） |
| `AMBIENT_BLOB_INDIGO/VIOLET/TEAL` | `#242A4C8F` / `#1E4A347A` / `#1A1F5E68` | 低饱和环境光斑，只做氛围、不承载信息 |
| `COLOR_SURFACE` | `#1C1C1E` | 分组卡片面（`Itv.surface`） |
| `COLOR_ROW_FILL` | `#0FFFFFFF` | **未聚焦行**的磨砂胶囊（6% 白） |
| `COLOR_FOCUS_PLATE` | `#F2F2F7` | **聚焦行**的不透明白板 |
| `COLOR_ON_PLATE` / `_2` / `_3` | `#0B0D12` / `#48484F` / `#6E6E77` | 白板上的主标签 / 次值 / 三级说明 |
| `COLOR_ERROR_ON_PLATE` | `#C9302C` | 白板上的破坏性标签（系统红在白板只有 3.05:1，故单列一枚） |
| `COLOR_HUD` | `#F21F1F23` | OSD 音量面板 / 提示卡 / 桌面信号源 chip（95% 不透明） |
| `COLOR_TEXT` / `TEXT2` / `TEXT3` | `#F5F5F7` / `#B6B6C4` / `#9A9AA6` | 主文 / 次值 / 组头与左栏描述 |
| `COLOR_ACCENT` | `#0A84FF` | **只**用于深色标签与细节点（链接、选中、重试按钮底），**不做大面积铺色、不承载白字** |
| `COLOR_ERROR` | `#FF453A` | 深色面上的错误文案 |
| `TONE_BLUE/GREEN/INDIGO/ORANGE/PINK/PURPLE/TEAL/GRAPHITE/RED` | `#0A6FD6` `#1E843E` `#5E5CE6` `#B05A05` `#D23658` `#9B4CD0` `#11788D` `#6E6E77` `#D9382E` | 图标块色（每色承载白色 Path 图形；`TONE_RED` 仅用于破坏性行） |
| `SQUIRCLE_RADIUS_F` | `0.225` | 圆角方形（squircle 近似）半径系数 = 边长 × 0.225 |

### E1 对比度（`tests/test_ui_contrast.py` 直接从 `Itv.java` 读色实算，不是目测）

表面模型：底 = 环境光渐变；未聚焦行 = 6% 白胶囊叠在**最亮环境光像素 `rgb(15.4,21.9,35.6)`** 上；聚焦行 = 不透明白板；图标块 = `TONE_*` 顶 8% 压黑渐变；HUD = 95% 暗色。

| 组合 | 实测 | 要求 |
|------|------|------|
| `TEXT` / `TEXT2` / `TEXT3` / `ERROR` on 最亮环境光 | **16.63 / 9.04 / 6.51 / 5.32** | ≥ 4.5 |
| `TEXT` / `TEXT2` / `TEXT3` / `ERROR` on 行胶囊 | **14.35 / 7.79 / 5.61 / 4.59** | ≥ 4.5 |
| `ON_PLATE` / `ON_PLATE_2` / `ON_PLATE_3` / `ERROR_ON_PLATE` on 白板 | **17.42 / 8.13 / 4.52 / 4.77** | ≥ 4.5 |
| （对照）系统红 `COLOR_ERROR` on 白板 | 3.05 | < 4.5，故另设 `ERROR_ON_PLATE` |
| `TEXT` / `TEXT2` / `TEXT3` on `COLOR_SURFACE` | **15.63 / 8.49 / 6.11** | ≥ 4.5 |
| `TEXT` / `TEXT2` on HUD | **15.17 / 8.24** | ≥ 4.5 |
| `ACCENT` on `BASE`，`BASE`（深字）on `ACCENT` | **5.33 / 5.33** | ≥ 4.5（强调色只配深色标签） |
| 9 个 `TONE_*` 上的白色图形（含顶 8% 压黑） | **4.61 ~ 5.13** | ≥ 4.5 |
| 海报图形区 / 标题区 / 类别胶囊（7 组色板逐像素） | **7.15 / 8.42 / 11.17** | ≥ 4.5 |
| 5:3 图标 38dp 白字（7 组色板 platter 渐变） | **4.72** | ≥ 4.5 |

### B3 组件状态与变体矩阵

| 组件 | 变体 | 状态 |
|------|------|------|
| `SettingsPage` | 默认两栏 / 窄屏单列（`WIDE_MIN_DP=900`） | 标题始终可见；左栏描述随焦点切换 |
| `SettingsGroup` | 有组头 / 无组头 | 组头灰 14sp；行间距 6dp |
| `SettingRow` | 普通 / 行动（chevron）/ 静态只读（`setStatic`）/ 破坏性（`setDestructive`）/ 带图标块（`TONE_*`） | default（磨砂胶囊 + 白字）→ focus（白板 + 深字 + 1.02x）→ 不可聚焦（`setStatic`）；构造时未获焦不启动动画（避免 20 行同时起动画） |
| `Itv.glyphTile` | 9 种 `TONE_*` | 默认（顶部压黑 8%，保证白字 ≥4.5:1） |
| `CardPoster` | 品牌 glyph / 首字母 monogram | default / focus（只锐化描边，色场不变） |
| `AppIconView` | 焦点才显名 / 名称常显 | default / focus（1.08x + 72% 白边 + 标签 160ms 淡入） |
| `StateView` | loading / empty / error / ready | 四态齐备（`states` 屏逐态呈现） |
| `Osd` | 音量面板 / 提示卡 / Toast | 最多 2 条提示卡；音量 10 段 |

### C1 动效参数（只用 transform / opacity）

| 动效 | 参数 | 属性 |
|------|------|------|
| 焦点浮起（行 / 海报 / 图标） | 200ms `cubic-bezier(.4,0,.2,1)`，`scale` 1.02–1.08 + `translationZ` 12dp | transform |
| 按下 OK 回弹 | 90ms，0.97x | transform |
| 图标标签淡入 | 160ms | opacity |
| 行进场 | 220ms 淡入 + 上移 12dp，逐行错峰 40ms | opacity + transform |
| 焦点滚动 | 250ms（`SmoothScrollView` / `RowList.SmoothRow`） | transform |
| 降级 | `Itv.motionEnabled()` 读系统 animator scale=0 → 全部跳过；HTML 预览另有 `prefers-reduced-motion` 兜底 | — |

### 验收对照（Frontend Quality Guard）

| 条款 | 结论 | 落地方式 |
|------|------|---------|
| **A1** 类型判断与竞品参照 | 通过 | 判定为「TV 设置类界面」；参照 tvOS Settings 真机截图 + tvOS/iOS HIG 列表度量 + Android TV 焦点指南，结论与落地见上表 |
| **A2** 版式先于编码 | 通过 | 先定两栏骨架与区块顺序（居中标题 → 左栏图标/描述 → 右栏胶囊列表），再落代码；预览复刻 1:1 |
| **A3** 改造先读后动 | 通过 | 沿用 `Itv.*` 命名与全部 `tag`/Intent 契约；重写仅限页面骨架与 `SettingRow`，见「沿用与重构」表 |
| **B1** Token 单一来源 | 通过 | 颜色/字号/间距/圆角/动效全部为 `Itv.*` 常量；HTML 预览令牌与 Java 一一对应（`scripts/render_preview.py` 的 `TOKENS` 表） |
| **B2** 色彩语义与撞色 | 通过 | 每个色 token 有用途注释；强调色只做细节点（面积 <2%）；白板与磨砂胶囊分属两套语义 |
| **B3** 组件状态与变体 | 通过 | 组件状态与变体矩阵见上（`SettingRow` 5 变体 × 3 状态；`StateView` 四态） |
| **B4** 分类按需覆盖 | 通过 | 组件清单与页面需求一一对应；删除 `SettingTile`/`OptionRow`/`CardBanner` 三个无引用组件，无未使用组件 |
| **C1** 动效差异化 + 硬约束 | 通过 | 浮起/回弹/淡入/进场/滚动五类不同动效；只动 transform 与 opacity；`motionEnabled()` + `prefers-reduced-motion` 双降级 |
| **C2** SVG / 媒体动画预算 | 不适用 | 无 SVG 描边动画需求；图标为静态 Path 自绘，无外部动画库依赖 |
| **D1** 功能归置与页面边界 | 通过 | 8 个分区各自分页（`SectionActivity` 按 `section` 渲染），无万能长页；诊断 JSON 单独成页 |
| **D2** 语义命名与结构完整性 | 通过 | `SettingsPage`（页面骨架）/ `SettingsGroup`（分组）/ `SettingRow`（行）/ `Itv`（令牌）职责单一，可独立复用 |
| **E1** 可访问性 | 通过 | 正文/次文/三级全部 ≥4.5:1（实算表见上）；焦点可见且焦点即唯一高亮；D-pad 可达全流程；`Itv.noFocusHighlight` 关闭系统方框 |
| **E2** 性能预算 | 通过 | 动效只用 transform/opacity；无布局抖动；图标为 Path 自绘（无位图缩放） |
| **E3** 状态完整性 | 通过 | `StateView` 覆盖 loading/empty/error/ready；商店空态 + 导入入口；诊断/OTA 的失败路径均为真实文案（`E_PARSE` 等） |
| **E4** 响应式 | 通过 | `WIDE_MIN_DP=900dp` 两档：≥900dp 两栏；<900dp 单列 + 描述内联（信息不丢） |
| **E5** 代码与依赖治理 | 通过 | 零第三方 UI 库；删除 3 个死组件 + 5 个死令牌 + 6 个死 helper；75 个 Java 文件语法全通过；86 个单测中 UI 相关 16/16 通过（余 6 个为 openssl/Windows 临时路径环境问题，与本轮无关） |
| **E6** 文档与回归 | 通过 | 本节 + `docs/architecture.md` 组件清单；`design/preview/` 18 张截图 + overview.png 为视觉对比记录 |

## 上一轮：Apple tvOS 主题（海报 / 图标比例与色彩，保留为历史决策记录）

> 本节记录**上一轮**的海报 / 图标比例与色彩决策，**其「液态玻璃 / 玻璃面板」对比度表已被本轮的两栏 + 白板焦点模型取代**
> （现行对比度实算表见上方「E1 对比度」）。海报（`CardPoster` 16:9 纯色光场）与 5:3 图标（`AppIconView`）部分仍然有效。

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
