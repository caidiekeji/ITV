#!/usr/bin/env python3
"""Generate deterministic PNG launcher icons (no third-party imaging libs).

Icons are PNG only (PRD FR-14: VectorDrawable is forbidden for Android 4.x compatibility).
Run: python3 android/build/gen_icons.py
"""
import json
import struct
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APPS_ROOT = ROOT / "android" / "packages" / "apps" / "ITV"
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def hex_rgb(h):
    h = h.lstrip("#")
    return int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)


def write_png(path, width, height, pixels):
    """pixels: list of rows, each row list of (r,g,b,a)."""
    raw = bytearray()
    for row in pixels:
        raw.append(0)
        for r, g, b, a in row:
            raw += bytes((r, g, b, a))

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png)


def in_round_rect(x, y, x0, y0, x1, y1, r):
    if x < x0 or x > x1 or y < y0 or y > y1:
        return False
    for cx, cy in ((x0 + r, y0 + r), (x1 - r, y0 + r), (x0 + r, y1 - r), (x1 - r, y1 - r)):
        if (x < x0 + r or x > x1 - r) and (y < y0 + r or y > y1 - r):
            dx = x - cx
            dy = y - cy
            if dx * dx + dy * dy <= r * r:
                return True
    if (x0 + r <= x <= x1 - r) or (y0 + r <= y <= y1 - r):
        return True
    return (x0 + r <= x <= x1 - r) and (y0 <= y <= y1) or (y0 + r <= y <= y1 - r) and (x0 <= x <= x1)


def make_icon(size, bg_hex, fg=(245, 245, 247)):
    bg = hex_rgb(bg_hex)
    s = float(size)
    r = s * 0.22
    px = []
    # TV glyph geometry (relative): screen 0.22..0.78 x 0.28..0.66, stand bar 0.40..0.60 x 0.72..0.78
    sx0, sx1 = 0.22 * s, 0.78 * s
    sy0, sy1 = 0.27 * s, 0.65 * s
    t = max(2.0, s * 0.055)
    ex0, ex1 = 0.38 * s, 0.62 * s
    ey0, ey1 = 0.71 * s, 0.78 * s
    for y in range(size):
        row = []
        for x in range(size):
            if not in_round_rect(x, y, 0, 0, size - 1, size - 1, r):
                row.append((0, 0, 0, 0))
                continue
            col = bg
            # screen outline
            in_outer = sx0 <= x <= sx1 and sy0 <= y <= sy1
            in_inner = (sx0 + t) <= x <= (sx1 - t) and (sy0 + t) <= y <= (sy1 - t)
            if in_outer and not in_inner:
                col = fg
            # stand bar
            if ex0 <= x <= ex1 and ey0 <= y <= ey1:
                col = fg
            # small accent bar (app "signal" line)
            if in_inner and (0.32 * s <= x <= 0.68 * s) and (sy0 + 2.3 * t <= y <= sy0 + 2.9 * t):
                col = fg[:3]
            row.append((col[0], col[1], col[2], 255))
        px.append(row)
    return px


def main():
    cfg = json.loads((ROOT / "android" / "build" / "apps.json").read_text(encoding="utf-8"))
    count = 0
    for app in cfg["apps"]:
        module = APPS_ROOT / app["module"]
        for density, size in DENSITIES.items():
            p = module / "res" / ("mipmap-" + density) / "ic_launcher.png"
            write_png(p, size, size, make_icon(size, app.get("iconColor", "#3D8BFF")))
            count += 1
    print("generated %d icons" % count)


if __name__ == "__main__":
    main()