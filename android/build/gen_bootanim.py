#!/usr/bin/env python3
"""Generate the ITV OS boot animation (PRD FR-14: 开机动画 ≤2s).

Design (dark-first, restrained):
  0.00-0.45s  launcher tile (design/icons/app/launcher.svg) fades in and settles 0.92 -> 1.00
  0.12-1.27s  a 1.75-stroke accent ring sweeps clockwise around the tile (ease-in-out)
  0.45-0.85s  wordmark "ITV OS" fades in below the tile
  1.45-1.75s  ring fades out, tile + wordmark hold until 1.80s
Total: 54 frames @ 30fps = 1.80s (≤ 2s). 1920x1080 (16:9), background #0B0B0F.

Outputs:
  android/device/itv/common/bootanimation/bootanimation.zip   (AOSP format, STORED, fixed timestamps)
  design/bootanim/preview.gif                                 (960x540 preview for humans)
Usage: python3 android/build/gen_bootanim.py [--keep-frames]
Requires: chromium/chromium-browser (frame rasterization), PIL (preview gif).
"""
import argparse
import math
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LAUNCHER_SVG = ROOT / "design" / "icons" / "app" / "launcher.svg"
DEFAULT_OUT = ROOT / "android" / "device" / "itv" / "common" / "bootanimation" / "bootanimation.zip"
DEFAULT_PREVIEW = ROOT / "design" / "bootanim" / "preview.gif"
FRAMES_DIR = ROOT / "out" / "bootanim" / "frames"

W, H, FPS = 1920, 1080, 30
DURATION = 1.8
FRAME_COUNT = int(round(DURATION * FPS))  # 54
BG = "#0B0B0F"
ACCENT = "#3D8BFF"
TEXT = "#F5F5F7"
RING_R = 172.0
RING_STROKE = 5.0
TILE = 184
TILE_CX, TILE_CY = W / 2.0, H / 2.0 - 52.0
FIXED_TIME = (1980, 1, 1, 0, 0, 0)


def clamp01(x):
    return 0.0 if x < 0 else (1.0 if x > 1 else x)


def ease_out_cubic(x):
    x = clamp01(x)
    return 1 - (1 - x) ** 3


def ease_in_out_cubic(x):
    x = clamp01(x)
    return 4 * x * x * x if x < 0.5 else 1 - ((-2 * x + 2) ** 3) / 2


def frame_state(t):
    """Pure function of time -> visual parameters (same curve on every host, no CSS animation)."""
    tile_o = clamp01(t / 0.35)
    tile_s = 0.92 + 0.08 * ease_out_cubic(t / 0.45)
    ring_o = clamp01((t - 0.12) / 0.20) * (1.0 - clamp01((t - 1.45) / 0.30))
    ring_p = ease_in_out_cubic((t - 0.12) / 1.15)
    word_o = clamp01((t - 0.45) / 0.40)
    word_dy = 10.0 * (1 - ease_out_cubic((t - 0.45) / 0.40))
    return tile_o, tile_s, ring_o, ring_p, word_o, word_dy


def frame_html(t):
    tile_o, tile_s, ring_o, ring_p, word_o, word_dy = frame_state(t)
    launcher = LAUNCHER_SVG.read_text(encoding="utf-8").strip()
    launcher = launcher.replace("<svg ", '<svg class="tile" ', 1)
    circ = 2 * math.pi * RING_R
    dash = circ * ring_p
    return """<!doctype html>
<html><head><meta charset="utf-8"><style>
html,body{{margin:0;padding:0;width:{W}px;height:{H}px;background:{BG};overflow:hidden}}
.stage{{position:relative;width:{W}px;height:{H}px;background:{BG}}}
.tile{{position:absolute;left:{tl}px;top:{tt}px;width:{TILE}px;height:{TILE}px;
       opacity:{tile_o:.4f};transform:scale({tile_s:.5f});transform-origin:center center}}
.ringwrap{{position:absolute;left:{rl}px;top:{rt}px;width:{rs}px;height:{rs}px;opacity:{ring_o:.4f}}}
.ringwrap svg{{width:{rs}px;height:{rs}px;display:block}}
.word{{position:absolute;left:0;right:0;top:{wy}px;text-align:center;color:{TEXT};
       font-family:"Noto Sans CJK SC","Noto Sans",sans-serif;font-weight:600;font-size:42px;
       letter-spacing:10px;opacity:{word_o:.4f};transform:translateY({word_dy:.3f}px)}}
</style></head><body><div class="stage">
{launcher}
<div class="ringwrap"><svg viewBox="0 0 {rs} {rs}">
  <circle cx="{rc}" cy="{rc}" r="{RING_R}" fill="none" stroke="{ACCENT}" stroke-width="{RING_STROKE}"
          stroke-linecap="round" stroke-dasharray="{dash:.3f} {circ:.3f}"
          transform="rotate(-90 {rc} {rc})"/>
</svg></div>
<div class="word">ITV&nbsp;OS</div>
</div></body></html>
""".format(W=W, H=H, BG=BG, ACCENT=ACCENT, TEXT=TEXT, TILE=TILE,
           tl=TILE_CX - TILE / 2.0, tt=TILE_CY - TILE / 2.0,
           tile_o=tile_o, tile_s=tile_s, launcher=launcher,
           rs=RING_R * 2 + RING_STROKE * 4, rl=TILE_CX - (RING_R * 2 + RING_STROKE * 4) / 2.0,
           rt=TILE_CY - (RING_R * 2 + RING_STROKE * 4) / 2.0,
           rc=RING_R + RING_STROKE * 2, ring_o=ring_o, RING_R=RING_R, RING_STROKE=RING_STROKE,
           dash=dash, circ=circ, wy=TILE_CY + TILE / 2.0 + 112, word_o=word_o, word_dy=word_dy)


def find_chromium():
    for name in ("chromium", "chromium-browser", "google-chrome", "chrome"):
        p = shutil.which(name)
        if p:
            return p
    raise SystemExit("chromium not found; install chromium or pass --chromium")


def render_frames(chromium, frames_dir):
    frames_dir.mkdir(parents=True, exist_ok=True)
    for old in frames_dir.glob("*.png"):
        old.unlink()
    tmp = Path(tempfile.mkdtemp(prefix="itv_bootanim_"))
    try:
        for i in range(FRAME_COUNT):
            t = i / float(FPS)
            html = tmp / ("f%04d.html" % i)
            html.write_text(frame_html(t), encoding="utf-8")
            out = frames_dir / ("%04d.png" % i)
            subprocess.run([
                chromium, "--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars",
                "--force-device-scale-factor=1", "--default-background-color=0B0B0Fff",
                "--window-size=%d,%d" % (W, H),
                "--screenshot=" + str(out), html.as_uri(),
            ], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            if not out.is_file() or out.stat().st_size == 0:
                raise SystemExit("frame %d render failed" % i)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def write_zip(out_zip, frames_dir):
    out_zip.parent.mkdir(parents=True, exist_ok=True)
    if out_zip.exists():
        out_zip.unlink()
    desc = "%d %d %d\np 0 0 part0\n" % (W, H, FPS)
    # bootanimation.zip entries MUST be STORED (AOSP mmap-reads frames); fixed timestamp for reproducibility.
    with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_STORED) as z:
        zi = zipfile.ZipInfo("desc.txt", FIXED_TIME)
        zi.compress_type = zipfile.ZIP_STORED
        zi.external_attr = 0o644 << 16
        z.writestr(zi, desc.encode("ascii"))
        for i in range(FRAME_COUNT):
            src = frames_dir / ("%04d.png" % i)
            zi = zipfile.ZipInfo("part0/%04d.png" % i, FIXED_TIME)
            zi.compress_type = zipfile.ZIP_STORED
            zi.external_attr = 0o644 << 16
            z.writestr(zi, src.read_bytes())


def write_preview(frames_dir, preview_path):
    from PIL import Image
    preview_path.parent.mkdir(parents=True, exist_ok=True)
    frames = []
    for i in range(FRAME_COUNT):
        im = Image.open(frames_dir / ("%04d.png" % i)).convert("RGB")
        frames.append(im.resize((960, 540), Image.LANCZOS))
    # one shared palette keeps flat dark colours stable across frames
    pal = frames[FRAME_COUNT // 3].quantize(colors=64, method=Image.MEDIANCUT)
    qframes = [f.quantize(palette=pal, dither=Image.NONE) for f in frames]
    qframes[0].save(str(preview_path), save_all=True, append_images=qframes[1:],
                    duration=int(round(1000.0 / FPS)), loop=0, optimize=False, disposal=1)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=str(DEFAULT_OUT))
    ap.add_argument("--preview", default=str(DEFAULT_PREVIEW))
    ap.add_argument("--frames-dir", default=str(FRAMES_DIR))
    ap.add_argument("--chromium", default="")
    ap.add_argument("--keep-frames", action="store_true")
    ap.add_argument("--no-preview", action="store_true")
    args = ap.parse_args()
    chromium = args.chromium or find_chromium()
    frames_dir = Path(args.frames_dir)
    render_frames(chromium, frames_dir)
    out_zip = Path(args.out)
    write_zip(out_zip, frames_dir)
    durations = []
    total = FRAME_COUNT / float(FPS)
    print("bootanimation: %d frames @ %dfps = %.2fs, %d bytes -> %s" % (
        FRAME_COUNT, FPS, total, out_zip.stat().st_size, out_zip))
    if not args.no_preview:
        write_preview(frames_dir, Path(args.preview))
        print("preview gif -> %s (%d bytes)" % (args.preview, Path(args.preview).stat().st_size))
    if not args.keep_frames:
        shutil.rmtree(frames_dir, ignore_errors=True)
    if total > 2.0:
        raise SystemExit("boot animation exceeds the 2s budget: %.2fs" % total)


if __name__ == "__main__":
    main()