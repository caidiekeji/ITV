# 开机动画（bootanimation.zip）

PRD FR-14：开机动画 ≤2s。设计取「克制动效」：黑底 `#0B0B0F`，居中的应用磁贴 + 一圈强调色进度环 + `ITV OS` 字标。

| 时间 | 画面 |
|------|------|
| 0.00–0.45s | 磁贴（`design/icons/app/launcher.svg`）淡入，缩放 0.92 → 1.00（ease-out cubic） |
| 0.12–1.27s | 172px 半径、5px 线宽的 `#3D8BFF` 圆环从顶部顺时针扫过一周（ease-in-out cubic） |
| 0.45–0.85s | 字标 `ITV OS` 在磁贴下方淡入并上移 10px |
| 1.45–1.75s | 圆环淡出，磁贴 + 字标保持到 1.80s，随后由 Launcher 首帧接管 |

规格：1920×1080（16:9），30fps，54 帧 = **1.80s**；`desc.txt`：`1920 1080 30` + `p 0 0 part0`（循环播放直到系统就绪）。

## 产物与集成

- `android/device/itv/common/bootanimation/bootanimation.zip`（约 1.1MB，**所有条目 STORED**——AOSP 通过 mmap 读帧；
  条目时间戳固定 1980-01-01，可复现）
- `android/device/itv/common/device.mk`：`PRODUCT_COPY_FILES += .../bootanimation.zip:$(TARGET_COPY_OUT_SYSTEM)/media/bootanimation.zip`
- 发布包：`itv_packaging.py` 会把 `bootanimation.zip` 复制为 `itv-<ver>-bootanimation.zip` 并写入 `manifest.json` 的 `bootanim`
- 预览：`design/bootanim/preview.gif`（960×540，54 帧，30fps 播放）

## 重新生成

```bash
python3 android/build/gen_bootanim.py     # 需要 chromium（逐帧截图）+ PIL（预览 GIF）
```

动画是时间 `t` 的纯函数（`frame_state(t)`），不依赖 CSS/JS 动画时钟，因此每帧可独立复现。
注意：帧由 Chromium 光栅化，不同 Chromium 大版本可能产生细微抗锯齿差异；`bootanimation.zip` 已入库，
CI 不重新生成，只校验格式、时长与 STORED 约束（`tests/test_ui_assets.py`）。

## 未验证

- 仅在主机生成与校验 zip 结构；**未在真机 / AOSP 镜像上验证循环播放与首帧衔接**（通道 D 镜像尚未构建）。
- 1920×1080 为基准分辨率；AOSP `bootanimation` 对不一致的面板分辨率居中绘制，不缩放。4K 面板需另出一套 3840×2160 帧。
