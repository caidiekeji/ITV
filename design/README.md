# ITV OS 设计系统（design/）

本目录是 UI 的唯一设计源：令牌、SVG 图标、开机动画与渲染预览都从这里生成，APK 内不引入任何第三方 UI 库。

## 设计原则（PRD §9）

| 项 | 规格 |
|----|------|
| 原则 | 焦点即秩序 / 一屏一事 / 减法优先 / 克制动效 / 深色为默认 |
| 色彩 | `#0B0B0F` 底 / `#16161C` 卡 / `#1F1F27` 浮层 / `#F5F5F7` 主文 / `#9A9AA5` 次文 / `#3D8BFF` 强调（≤5%）/ `#FFFFFF` 焦点 / `#FF5A5A` 错误 |
| 字号 | 28 / 18 / 14 / 12 sp（系统内置字体，应用禁自带字体） |
| 栅格 | 4dp 栅格；圆角 8 / 12 / 16 dp；边距 24 / 32 / 48 dp + 5% 过扫描 |
| 焦点 | 1.05 缩放 + 2dp 白描边（FocusFrame）；行/磁贴焦点底色 = 卡片色与强调色 30% 混合 |
| 动效 | 单一曲 100 / 150 / 200 ms；T3/T4 关闭 |
| 图标 | 24 网格线形图标（线宽 1.75、圆头圆角）；应用内 **Path 自绘**（`IconView` + `SvgPathParser`），启动图标为多密度 PNG，**禁用 VectorDrawable**（兼容 Android 4.x） |

## 目录

```
design/
  icons/ui/*.svg     23 个 24x24 线形图标（stroke=currentColor, fill=none）
  icons/app/*.svg    7 个 48x48 应用启动图标（圆角底 + 白色线形图形）
  bootanim/          开机动画说明 + preview.gif（54 帧 @30fps = 1.80s）
  preview/           源码 1:1 复刻的 HTML 预览 + 16 张 1920x1080 截图 + overview.png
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
同目录 `boot-verify.json` 是这一次启动的全部 18 项断言结果。截图里的时间、内存、`catalog 时间` 等是模拟器里的真实值，
与 HTML 预览的示意值不同属正常。

## 开机动画

见 `design/bootanim/README.md`：1920×1080 @30fps，54 帧 = 1.80s（PRD FR-14 ≤2s），
产物 `android/device/itv/common/bootanimation/bootanimation.zip`（STORED、固定时间戳），
`android/device/itv/common/device.mk` 将其安装到 `/system/media/bootanimation.zip`；生成脚本 `android/build/gen_bootanim.py`。
