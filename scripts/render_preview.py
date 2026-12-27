#!/usr/bin/env python3
"""Render the ITV UI design preview screens (1920x1080, TV, 240dpi => 1dp = 1.5px, 5% overscan).

This is a *source-faithful HTML replica* of the programmatic Android views (ITVUi + Activities)
**after the Apple tvOS Settings refactor**: a centred page title, a left pane carrying a large
app squircle + the page name + the description of the currently focused row, and a right column of
frosted pill rows whose focused row turns into an opaque white plate with dark text.

Every colour / dp / sp / radius below is 1:1 with the Java sources: Itv.java, SettingsPage,
SettingsGroup, SettingRow, SettingsActivity, SectionActivity, RemapActivity, StoreActivity,
OtaActivity, DiagActivity, MainActivity (maintainer), SetupActivity, HomeActivity, AppsActivity,
SourceActivity, CardPoster, AppIconView, Osd, StateView. Sample data (clock time, device values)
is illustrative; real device screenshots must be taken on an Android build.

Why not a device screenshot: the cloud host has no /dev/kvm, so an Android emulator cannot run.
The replica exists to verify visual consistency (tokens, hierarchy, focus plate, icon alignment)
and is clearly labelled as a render preview wherever it is shown.

Usage: python3 scripts/render_preview.py [--no-shots]
Outputs: design/preview/pages.html, design/preview/shots/<id>.png, design/preview/overview.png
"""
import argparse
import base64
import html
import json
import math
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
UI_ICONS = ROOT / "design" / "icons" / "ui"
APPS_ROOT = ROOT / "android" / "packages" / "apps" / "ITV"
OUT_DIR = ROOT / "design" / "preview"
SHOTS_DIR = OUT_DIR / "shots"
PAGES = OUT_DIR / "pages.html"

W, H = 1920, 1080
SCALE = 1.5  # 240dpi TV => 1dp = 1.5px
OVERSCAN_X = int(W * 0.05)  # 96px, matches Itv.applyOverscan(percent=5)
OVERSCAN_Y = int(H * 0.05)  # 54px

# ------------------------------------------------------------------ tokens (Itv.java)
BG = "#0B0D12"             # COLOR_BASE  deep-space backdrop
SURFACE = "#1C1C1E"        # COLOR_SURFACE inset-grouped card
SEPARATOR = "#38383A"      # COLOR_SEPARATOR hairline
PLATE = "#F2F2F7"          # COLOR_FOCUS_PLATE white focus plate
ON_PLATE = "#0B0D12"       # COLOR_ON_PLATE
ON_PLATE_2 = "#48484F"     # COLOR_ON_PLATE_2
ON_PLATE_3 = "#6E6E77"     # COLOR_ON_PLATE_3
ERR_PLATE = "#C9302C"      # COLOR_ERROR_ON_PLATE
HUD = "#1F1F23"            # COLOR_HUD (95% opaque)
TRACK = "#3A3A3C"          # COLOR_TRACK
TEXT = "#F5F5F7"           # COLOR_TEXT
TEXT2 = "#B6B6C4"          # COLOR_TEXT2
TEXT3 = "#9A9AA6"          # COLOR_TEXT3
ACCENT = "#0A84FF"         # COLOR_ACCENT
ERROR = "#FF453A"          # COLOR_ERROR
ROW_FILL = "rgba(255,255,255,0.06)"  # COLOR_ROW_FILL  6% white pill
RIM = "rgba(255,255,255,0.15)"       # toneTile 1dp rim
HUD_RGBA = "rgba(31,31,35,0.95)"

# Icon tile tones (Itv.TONE_*): saturated squircle + white glyph.
TONES = {
    "blue": "#0A6FD6",
    "green": "#1E843E",
    "indigo": "#5E5CE6",
    "orange": "#B05A05",
    "pink": "#D23658",
    "purple": "#9B4CD0",
    "teal": "#11788D",
    "graphite": "#6E6E77",
    "red": "#D9382E",
}

# Ambient light blobs (Itv.AMBIENT_BLOB_*): calm, low-saturation.
BLOBS = [((42, 76, 143), 0x24 / 255.0, "14% 2%", "1190px 1190px"),    # #242A4C8F indigo
         ((74, 52, 122), 0x1E / 255.0, "96% 20%", "998px 998px"),     # #1E4A347A violet
         ((31, 94, 104), 0x1A / 255.0, "62% 106%", "1267px 1267px")]  # #1A1F5E68 teal

# Itv.PALETTES: (deep, mid, glow) RGB hex triples, in exact order.
PALETTES = [
    ("#16489E", "#2A6FDB", "#7CC2FF"),
    ("#0B6447", "#118F67", "#6BE8B8"),
    ("#2C3039", "#4D5563", "#B8C6DA"),
    ("#853808", "#BA5A11", "#FFB663"),
    ("#0A4E66", "#0E7594", "#62DEF5"),
    ("#48207A", "#733EC2", "#C79BFF"),
    ("#272C37", "#3E4759", "#A9BBD9"),
]
PAL_IDX = {
    "org.itv.ota": 0, "org.itv.store": 1, "org.itv.settings": 2,
    "org.itv.maintainer": 3, "org.itv.diag": 4, "org.itv.setup": 5,
}
GLYPH_FOR = {
    "org.itv.ota": "upgrade", "org.itv.store": "bag", "org.itv.settings": "gear",
    "org.itv.maintainer": "shield", "org.itv.diag": "pulse", "org.itv.setup": "sliders",
}

# Labels from res/values/strings.xml; same order as AppRepository.CURATED.
# Cold-boot user-facing apps: internal modules (OTA/Maintainer/Diag/Setup) are NOT desktop icons.
APPS = [
    ("商店", "Store", "org.itv.store", "store"),
    ("设置", "Settings", "org.itv.settings", "settings"),
]

# ------------------------------------------------------------------ layout tokens (dp)
SQUIRCLE_RADIUS_F = 0.225
PAGE_PAD_X = 56
PAGE_PAD_Y = 20
PAGE_GAP = 40
PANE_LEFT_W = 340
HERO_TILE_DP = 240
HERO_GLYPH_DP = 108
LIST_MAX_W = 720
ROW_MIN_H = 54
ROW_PAD_L = 16
ROW_PAD_R = 14
ROW_PAD_Y = 7
ROW_GAP = 6
ROW_ICON_DP = 30
ROW_ICON_RADIUS = 7
ROW_ICON_GLYPH_DP = 19
ROW_ICON_GAP = 12
ROW_RADIUS = 12
GROUP_GAP = 22
GROUP_HEADER_GAP = 6
TITLE_TILE_DP = 44
TITLE_GLYPH_DP = 24
WIZARD_COL_MAX_DP = 720
POSTER_W_DP, POSTER_H_DP, POSTER_RADIUS_DP = 256, 144, 22
POSTER_ART_INSET_DP, POSTER_ART_BOX_DP, POSTER_MONO_DP = 24, 84, 48
PLATTER_W_DP, PLATTER_H_DP, PLATTER_RADIUS_DP, PLATTER_LABEL_SLOT_DP = 160, 96, 20, 22


def dp(v):
    """dp -> px with Java Math.round semantics (half-up), not Python's banker's rounding."""
    return int(math.floor(v * SCALE + 0.5))


def hex_rgb(c):
    c = c.lstrip("#")
    return int(c[0:2], 16), int(c[2:4], 16), int(c[4:6], 16)


def rgb_hex(r, g, b):
    return "#%02X%02X%02X" % (int(round(r)), int(round(g)), int(round(b)))


def mix(a, b, r):
    ar, ag, ab = hex_rgb(a)
    br, bg, bb = hex_rgb(b)
    return rgb_hex(ar + (br - ar) * r, ag + (bg - ag) * r, ab + (bb - ab) * r)


def palette_for(seed):
    if seed is None:
        return PALETTES[6]
    if seed in PAL_IDX:
        return PALETTES[PAL_IDX[seed]]
    h = 0
    for ch in seed or "":
        h = (31 * h + ord(ch)) & 0xFFFFFFFF
    signed = h - 2 ** 32 if h >= 2 ** 31 else h
    return PALETTES[(signed & 0x7FFFFFFF) % len(PALETTES)]


# ------------------------------------------------------------------ icon ink table
# Replica of IconView: the 24-grid glyph is drawn inside its own square box shifted by
# -(inkCx-12, inkCy-12) in viewBox units so the *rendered ink* (not the 24x24 viewBox) sits on the
# box centre. Android does the same with Canvas.translate + ink centre; `overflow:visible` keeps
# overflow icons (e.g. chevron-right) intact because the <svg> box no longer clips to the viewBox.
# Measured ink shifts. The table is derived from PathIcons.java (the same path data the APK
# draws) by the algorithm below, which mirrors IconInk.java: stroke-ink bounds grown by half the
# 1.75 stroke width, ink centre moved to the 24-grid centre, snapped to quarter-grid units.
_STROKE = 1.75
_QUANTUM = 0.25
_STROKE_HALF = _STROKE / 2.0


def _arc_points(x1, y1, rx, ry, rot, laf, sf, x2, y2, steps=32):
    """Flatten an SVG endpoint arc (F.6.5 centre conversion) into sampled points."""
    if rx == 0 or ry == 0 or (x1 == x2 and y1 == y2):
        return [(x2, y2)]
    rx, ry = abs(rx), abs(ry)
    phi = math.radians(rot)
    cosp, sinp = math.cos(phi), math.sin(phi)
    dx, dy = (x1 - x2) / 2.0, (y1 - y2) / 2.0
    x1p = cosp * dx + sinp * dy
    # F.6.5.1: x1' = cos*dx + sin*dy ; y1' = -sin*dx + cos*dy
    y1p = -sinp * dx + cosp * dy
    lam = x1p * x1p / (rx * rx) + y1p * y1p / (ry * ry)
    if lam > 1.0:
        k = math.sqrt(lam)
        rx *= k
        ry *= k
    num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
    den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    c = math.sqrt(max(0.0, num / den)) if den else 0.0
    if laf == sf:
        c = -c
    cxp = c * rx * y1p / ry
    cyp = -c * ry * x1p / rx
    cx = cosp * cxp - sinp * cyp + (x1 + x2) / 2.0
    cy = sinp * cxp + cosp * cyp + (y1 + y2) / 2.0

    def ang(ux, uy, vx, vy):
        nu = math.hypot(ux, uy)
        nv = math.hypot(vx, vy)
        if nu == 0.0 or nv == 0.0:
            return 0.0
        d = max(-1.0, min(1.0, (ux * vx + uy * vy) / (nu * nv)))
        a = math.acos(d)
        return -a if ux * vy - uy * vx < 0 else a

    th1 = ang(1.0, 0.0, (x1p - cxp) / rx, (y1p - cyp) / ry)
    dth = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
    if sf == 0 and dth > 0:
        dth -= 2 * math.pi
    if sf == 1 and dth < 0:
        dth += 2 * math.pi
    out = []
    for i in range(1, steps + 1):
        t = th1 + dth * i / steps
        out.append((cosp * rx * math.cos(t) - sinp * ry * math.sin(t) + cx,
                    sinp * rx * math.cos(t) + cosp * ry * math.sin(t) + cy))
    return out


def _flatten_path(d):
    """Sample an SVG path string (M/L/H/V/C/S/Q/T/A/Z) into a point cloud (enough for extents)."""
    toks = re.findall(r"[MmLlHhVvCcSsQqTtAaZz]|-?\d*\.?\d+(?:[eE][-+]?\d+)?", d or "")
    pts = []
    i, n = 0, len(toks)
    cur = (0.0, 0.0)
    start = (0.0, 0.0)
    lastc = None
    prev = ""
    cmd = None

    def num():
        nonlocal i
        v = float(toks[i])
        i += 1
        return v

    while i < n:
        if re.match(r"[A-Za-z]", toks[i]):
            cmd = toks[i]
            i += 1
        c = cmd
        if c in "Mm":
            x, y = num(), num()
            if c == "m":
                x += cur[0]
                y += cur[1]
            cur = (x, y)
            start = cur
            pts.append(cur)
            cmd = "L" if c == "M" else "l"
        elif c in "Ll":
            x, y = num(), num()
            if c == "l":
                x += cur[0]
                y += cur[1]
            cur = (x, y)
            pts.append(cur)
        elif c in "Hh":
            x = num()
            cur = (x + (cur[0] if c == "h" else 0.0), cur[1])
            pts.append(cur)
        elif c in "Vv":
            y = num()
            cur = (cur[0], y + (cur[1] if c == "v" else 0.0))
            pts.append(cur)
        elif c in "Cc":
            x1, y1, x2, y2, x, y = (num() for _ in range(6))
            if c == "c":
                x1 += cur[0]; y1 += cur[1]; x2 += cur[0]; y2 += cur[1]; x += cur[0]; y += cur[1]
            p0 = cur
            for k in range(1, 17):
                t = k / 16.0; mt = 1 - t
                pts.append((mt ** 3 * p0[0] + 3 * mt * mt * t * x1 + 3 * mt * t * t * x2 + t ** 3 * x,
                            mt ** 3 * p0[1] + 3 * mt * mt * t * y1 + 3 * mt * t * t * y2 + t ** 3 * y))
            lastc = (x2, y2); cur = (x, y)
        elif c in "Ss":
            x2, y2, x, y = (num() for _ in range(4))
            if c == "s":
                x2 += cur[0]; y2 += cur[1]; x += cur[0]; y += cur[1]
            p0 = cur
            x1, y1 = (2 * cur[0] - lastc[0], 2 * cur[1] - lastc[1]) if (prev in "CcSs" and lastc) else cur
            for k in range(1, 17):
                t = k / 16.0; mt = 1 - t
                pts.append((mt ** 3 * p0[0] + 3 * mt * mt * t * x1 + 3 * mt * t * t * x2 + t ** 3 * x,
                            mt ** 3 * p0[1] + 3 * mt * mt * t * y1 + 3 * mt * t * t * y2 + t ** 3 * y))
            lastc = (x2, y2); cur = (x, y)
        elif c in "Qq":
            x1, y1, x, y = (num() for _ in range(4))
            if c == "q":
                x1 += cur[0]; y1 += cur[1]; x += cur[0]; y += cur[1]
            p0 = cur
            for k in range(1, 17):
                t = k / 16.0; mt = 1 - t
                pts.append((mt * mt * p0[0] + 2 * mt * t * x1 + t * t * x,
                            mt * mt * p0[1] + 2 * mt * t * y1 + t * t * y))
            cur = (x, y)
        elif c in "Tt":
            x, y = num(), num()
            if c == "t":
                x += cur[0]; y += cur[1]
            x1, y1 = (2 * cur[0] - lastc[0], 2 * cur[1] - lastc[1]) if (prev in "QqTt" and lastc) else cur
            p0 = cur
            for k in range(1, 17):
                t = k / 16.0; mt = 1 - t
                pts.append((mt * mt * p0[0] + 2 * mt * t * x1 + t * t * x,
                            mt * mt * p0[1] + 2 * mt * t * y1 + t * t * y))
            cur = (x, y)
        elif c in "Aa":
            rx, ry, rot = num(), num(), num()
            laf, sf = num(), num()
            x, y = num(), num()
            if c == "a":
                x += cur[0]; y += cur[1]
            pts.extend(_arc_points(cur[0], cur[1], rx, ry, rot, int(laf), int(sf), x, y))
            cur = (x, y)
        elif c in "Zz":
            cur = start
            pts.append(cur)
        else:
            raise ValueError("unsupported SVG path command %r in %r" % (c, d[:40]))
        prev = c
        if c not in "CcSs":
            lastc = None
    return pts


def _measure_icon_table():
    """Mirror of IconInk.inkBounds on the PathIcons.java data: {name: (dx, dy)} quarter-grid."""
    src = (APPS_ROOT / "ITVUi" / "src" / "org" / "itv" / "ui" / "PathIcons.java").read_text(encoding="utf-8")
    ni = src.index("NAMES = {")
    di = src.index("DATA = {")
    names = re.findall(r'"([a-z0-9-]+)"', src[ni:di])
    datas = re.findall(r'^\s+"([^"]+)",\s*$', src[di:], re.M)
    if len(names) != len(datas):
        raise SystemExit("PathIcons NAMES/DATA mismatch %d vs %d" % (len(names), len(datas)))
    out = {}
    for name, d in zip(names, datas):
        pts = _flatten_path(d)
        xs = [p[0] for p in pts]
        ys = [p[1] for p in pts]
        minx, maxx = min(xs) - _STROKE_HALF, max(xs) + _STROKE_HALF
        miny, maxy = min(ys) - _STROKE_HALF, max(ys) + _STROKE_HALF
        cx, cy = (minx + maxx) / 2.0, (miny + maxy) / 2.0
        dx = round((12.0 - cx) / _QUANTUM) * _QUANTUM
        dy = round((12.0 - cy) / _QUANTUM) * _QUANTUM
        out[name] = (dx + 0.0, dy + 0.0)
    return out


ICON_INK = _measure_icon_table()


def icon_box(name, size_dp):
    """(boxDp, dxUnits, dyUnits): box == requested size; dx/dy == quantised ink shift in 24-grid units."""
    if name not in ICON_INK:
        raise KeyError("icon %r has no PathIcons glyph (no ink shift)" % name)
    dx, dy = ICON_INK[name]
    return float(size_dp), dx, dy


def icon(name, size_dp, color):
    """Copy of IconView: the 24-grid viewBox IS the icon box; the glyph is translated by
    IconInk's quarter-grid shift so its stroked ink sits on the box centre. overflow:visible keeps
    glyphs whose ink bleeds past the grid (wifi-off) intact."""
    box, dx, dy = icon_box(name, size_dp)
    svg = (UI_ICONS / (name + ".svg")).read_text(encoding="utf-8")
    svg = svg.replace('fill="none" stroke="currentColor"', 'fill="none" stroke="%s"' % color, 1)
    px = dp(box)
    style = "display:block;flex:none;overflow:visible"
    if dx or dy:
        style += ";transform:translate(%.3fpx,%.3fpx)" % (dx * px / 24.0, dy * px / 24.0)
    svg = svg.replace("<svg ", '<svg width="%d" height="%d" style="%s" ' % (px, px, style), 1)
    return svg.strip()


def icon_current(name, size_dp):
    """Same geometry as icon() but the stroke stays `currentColor` so CSS can restyle it
    (the chevron swaps from TEXT2 to ON_PLATE_2 when its row becomes the white plate)."""
    box, dx, dy = icon_box(name, size_dp)
    svg = (UI_ICONS / (name + ".svg")).read_text(encoding="utf-8")
    px = dp(box)
    style = "display:block;flex:none;overflow:visible;color:inherit"
    if dx or dy:
        style += ";transform:translate(%.3fpx,%.3fpx)" % (dx * px / 24.0, dy * px / 24.0)
    svg = svg.replace("<svg ", '<svg width="%d" height="%d" style="%s" ' % (px, px, style), 1)
    return svg.strip()


def _blob_css(b):
    (r, g, bl), a, pos, size = b
    return "radial-gradient(%s at %s, rgba(%d,%d,%d,%.4f) 0%%, rgba(%d,%d,%d,0) 100%%)" % (
        size, pos, r, g, bl, a, r, g, bl)


AMBIENT = ",".join(_blob_css(b) for b in BLOBS)

# ------------------------------------------------------------------ token CSS
# Single source of truth for the replica: every colour / size below is 1:1 with Itv.java.
TOKENS = {
    "--bg": BG,
    "--surface": SURFACE,
    "--separator": SEPARATOR,
    "--plate": PLATE,
    "--on-plate": ON_PLATE,
    "--on-plate-2": ON_PLATE_2,
    "--on-plate-3": ON_PLATE_3,
    "--err-plate": ERR_PLATE,
    "--hud": HUD_RGBA,
    "--track": TRACK,
    "--text": TEXT,
    "--text2": TEXT2,
    "--text3": TEXT3,
    "--accent": ACCENT,
    "--error": ERROR,
    "--row": ROW_FILL,
    "--rim": RIM,
    # layout (dp -> px)
    "--pad-x": "%dpx" % dp(PAGE_PAD_X),
    "--pad-y": "%dpx" % dp(PAGE_PAD_Y),
    "--page-gap": "%dpx" % dp(PAGE_GAP),
    "--pane-w": "%dpx" % dp(PANE_LEFT_W),
    "--hero": "%dpx" % dp(HERO_TILE_DP),
    "--hero-r": "%dpx" % dp(HERO_TILE_DP * SQUIRCLE_RADIUS_F),
    "--list-w": "%dpx" % dp(LIST_MAX_W),
    "--row-h": "%dpx" % dp(ROW_MIN_H),
    "--row-r": "%dpx" % dp(ROW_RADIUS),
    "--row-pl": "%dpx" % dp(ROW_PAD_L),
    "--row-pr": "%dpx" % dp(ROW_PAD_R),
    "--row-py": "%dpx" % dp(ROW_PAD_Y),
    "--row-gap": "%dpx" % dp(ROW_GAP),
    "--row-icon": "%dpx" % dp(ROW_ICON_DP),
    "--row-icon-r": "%dpx" % dp(ROW_ICON_RADIUS),
    "--row-icon-gap": "%dpx" % dp(ROW_ICON_GAP),
    "--group-gap": "%dpx" % dp(GROUP_GAP),
    "--group-head-gap": "%dpx" % dp(GROUP_HEADER_GAP),
    # type (sp -> px)
    "--fs-page": "%dpx" % dp(34),
    "--fs-hero": "%dpx" % dp(26),
    "--fs-row": "%dpx" % dp(20),
    "--fs-value": "%dpx" % dp(16),
    "--fs-group": "%dpx" % dp(14),
    "--fs-caption": "%dpx" % dp(16),
    "--fs-clock": "%dpx" % dp(36),
    "--fs-section": "%dpx" % dp(21),
    "--fs-poster": "%dpx" % dp(22),
    "--fs-status": "%dpx" % dp(15),
    "--fs-badge": "%dpx" % dp(11),
    "--fs-label": "%dpx" % dp(14),
    "--fs-title": "%dpx" % dp(26),
    "--fs-subtitle": "%dpx" % dp(18),
    "--fs-body": "%dpx" % dp(15),
    "--fs-small": "%dpx" % dp(13),
    # motion
    "--dur-fast": "100ms",
    "--dur-mid": "150ms",
    "--dur-slow": "200ms",
    "--ease": "cubic-bezier(.4,0,.2,1)",
    "--ease-spring": "cubic-bezier(.2,.9,.3,1.15)",
    "--shadow-plate": "0 10px 28px rgba(0,0,0,0.55)",
    "--shadow-card": "0 24px 54px rgba(0,0,0,0.60)",
}


def _token_css():
    return ":root{" + ";".join("%s:%s" % (k, v) for k, v in TOKENS.items()) + "}\n"


CSS = _token_css() + """
*{box-sizing:border-box}
html,body{margin:0;padding:0;background:#000;font-family:"Noto Sans CJK SC","Noto Sans",sans-serif;
  color:var(--text);-webkit-font-smoothing:antialiased}
.screen{position:relative;width:1920px;height:1080px;background:var(--bg);overflow:hidden;display:none}
.screen::before{content:"";position:absolute;inset:0;pointer-events:none;background:@AMBIENT@}
.screen.on{display:block}
.safe{position:absolute;left:96px;right:96px;top:54px;bottom:54px}

/* ================= tvOS Settings page shell ================= */
.page{position:absolute;inset:0;padding:var(--pad-y) var(--pad-x);display:flex;flex-direction:column}
.pagetitle{font-size:var(--fs-page);font-weight:700;text-align:center;line-height:1.15;
  margin-bottom:27px;letter-spacing:-.4px}
.pagebody{flex:1;display:flex;align-items:flex-start;min-height:0}
.leftpane{width:var(--pane-w);margin-right:var(--page-gap);flex:none}
.rightcol{flex:1;display:flex;justify-content:flex-end;min-width:0;height:100%}
.list{width:min(var(--list-w),100%)}

/* left pane: app squircle + page name + focused-row description */
.hero{width:var(--hero);height:var(--hero);border-radius:var(--hero-r);display:flex;align-items:center;
  justify-content:center;margin-bottom:27px;overflow:hidden}
.heroblock{margin-bottom:27px}
.heroname{font-size:var(--fs-hero);font-weight:700;line-height:1.15;margin-bottom:12px}
.herodesc{font-size:var(--fs-caption);color:var(--text2);line-height:1.25}

/* coloured squircle glyph tile (Itv.glyphTile / Itv.toneTile) */
.tile{display:flex;align-items:center;justify-content:center;flex:none}

/* ================= list groups + pill rows ================= */
.group{margin-bottom:var(--group-gap)}
.group:last-child{margin-bottom:0}
.grouphead{font-size:var(--fs-group);font-weight:500;color:var(--text3);letter-spacing:.04em;
  margin-bottom:var(--group-head-gap);line-height:1.2}
.rows{display:flex;flex-direction:column}
.row{display:flex;align-items:center;min-height:var(--row-h);border-radius:var(--row-r);
  padding:var(--row-py) var(--row-pr) var(--row-py) var(--row-pl);background:var(--row);
  margin-bottom:var(--row-gap);transition:transform var(--dur-mid) var(--ease),background var(--dur-mid);
  transform-origin:50% 50%}
.row:last-child{margin-bottom:0}
.row.focused{background:var(--plate);transform:scale(1.02);z-index:3;box-shadow:var(--shadow-plate)}
.row.static{background:var(--row)}
.row .rt{flex:1;min-width:0;font-size:var(--fs-row);font-weight:500;line-height:1.1;color:var(--text);
  white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.row .rv{font-size:var(--fs-value);color:var(--text2);line-height:1.1;margin-left:18px;
  white-space:nowrap}
.row .chev{margin-left:12px;display:flex;flex:none;color:var(--text2)}
.row.focused .chev{color:var(--on-plate-2)}
.row.destructive .rt{color:var(--error)}
.row.focused .rt{color:var(--on-plate)}
.row.focused.destructive .rt{color:var(--err-plate)}
.row.focused .rv{color:var(--on-plate-2)}
.row .iconwell{width:var(--row-icon);height:var(--row-icon);border-radius:var(--row-icon-r);
  display:flex;align-items:center;justify-content:center;margin-right:var(--row-icon-gap);flex:none}

/* ================= home (Apple tvOS shelves) ================= */
.home{padding:12px 18px;display:flex;flex-direction:column;height:100%}
.clockbar{display:flex;align-items:center;height:66px;flex:none}
.clock{font-size:var(--fs-clock);font-weight:500;line-height:1.05;letter-spacing:-1.35px;
  font-family:"Noto Sans","Noto Sans CJK SC",sans-serif;font-variant-numeric:tabular-nums}
.date{font-size:var(--fs-status);font-weight:500;color:var(--text2);margin-left:24px;line-height:1.1}
.netbox{display:flex;align-items:center;margin-right:30px}
.nettext{font-size:var(--fs-status);font-weight:500;color:var(--text2);margin-left:10px;line-height:1.1}
.chip{display:flex;align-items:center;height:66px;border-radius:33px;padding:0 27px;background:var(--row);
  transition:transform var(--dur-mid) var(--ease),background var(--dur-mid)}
.chip.focused-raw{background:var(--plate)}
.chip .lbl{font-size:var(--fs-status);font-weight:500;margin-left:12px;line-height:1.1;color:var(--text)}
.chip.focused-raw .lbl{color:var(--on-plate)}
.shelf{margin-top:42px;flex:none}
.rowhead{font-size:var(--fs-section);font-weight:500;line-height:1.2;margin:0 0 21px 0}
.shelfrow{display:flex;padding:27px 0;flex:none;gap:48px}
.shelfrow:last-child{padding-bottom:44px}

/* 16:9 poster: colour field, upper-right bloom, bottom scrim, hairline rim; glyph ink-centred. */
.poster{position:relative;flex:none;width:384px;height:216px;border-radius:33px;overflow:hidden;
  border:2px solid var(--rim);transition:border-color var(--dur-mid),box-shadow var(--dur-mid)}
.poster .pglyph{position:absolute;left:63px;top:63px;width:72px;height:72px;display:flex;align-items:center;
  justify-content:center;color:#fff;font-size:51px;font-weight:500;line-height:1}
.poster .pbadge{position:absolute;right:21px;top:21px;font-size:var(--fs-badge);font-weight:500;color:#fff;
  background:rgba(11,14,20,0.65);border-radius:15px;padding:6px 13.5px;line-height:1.15}
.poster .pt{position:absolute;left:33px;right:33px;bottom:23px;font-size:var(--fs-poster);font-weight:500;
  color:#fff;line-height:1.1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}

/* 5:3 app icon platter: colour gradient + optical-centre glyph (0.54/0.50 from AppIconView). */
.appitem{display:flex;flex-direction:column;align-items:center;width:240px;flex:none}
.tvicon{position:relative;width:240px;height:144px;border-radius:30px;overflow:hidden;
  border:2px solid rgba(255,255,255,0.12);transition:border-color var(--dur-mid),box-shadow var(--dur-mid)}
.tvicon .glyph{position:absolute;left:54%;top:50%;display:flex;align-items:center;justify-content:center;
  transform:translate(-50%,-50%);transition:transform var(--dur-mid) var(--ease-spring)}
.appitem .al{font-size:var(--fs-label);font-weight:500;line-height:1;margin-top:12px;height:33px;
  width:240px;display:flex;align-items:center;justify-content:center;white-space:nowrap;overflow:hidden;
  text-overflow:ellipsis;color:var(--text);opacity:0;transition:opacity 160ms var(--ease)}
.appitem.on .al{opacity:1}
.appitem.always .al{opacity:1;color:var(--text2)}
.appitem.always.on .al{color:var(--text)}

/* compact home / apps grid (4 columns, 160x96dp platters) */
.grid4{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));row-gap:27px;column-gap:48px;
  padding:27px 0}
.cell{display:flex;justify-content:center}
.cell .appitem{width:240px}

/* focus frame (tvOS gentle lift) */
.ff{position:relative;display:inline-block;transform-origin:50% 50%;
  transition:transform var(--dur-mid) var(--ease),filter var(--dur-mid) var(--ease)}
.ff.focused{transform:scale(var(--fs,1.08));z-index:5}
.ff.focused .poster,.ff.focused .tvicon{border-color:rgba(255,255,255,0.72);box-shadow:var(--shadow-card)}

/* ================= store home (single column) ================= */
.storecol{position:absolute;inset:0;padding:var(--pad-y) var(--pad-x);display:flex;flex-direction:column;
  align-items:center;overflow:hidden}
.storetitle{font-size:var(--fs-page);font-weight:700;line-height:1.15;margin-bottom:9px}
.storesub{font-size:var(--fs-body);color:var(--text2);line-height:1.2;margin-bottom:24px;text-align:center}
.storebody{width:min(1080px,100%)}
.emptyhero{display:flex;flex-direction:column;align-items:center;text-align:center;padding:36px 0 24px;
  gap:15px}
.emptyhero .eicon{width:132px;height:132px;border-radius:50%;background:rgba(255,255,255,0.06);
  display:flex;align-items:center;justify-content:center;margin-bottom:9px}
.emptyhero .et{font-size:var(--fs-title);font-weight:700;line-height:1.1;margin-top:6px}
.emptyhero .eh{font-size:var(--fs-body);color:var(--text2);line-height:1.45;max-width:780px}

/* ================= wizard ================= */
.wizard{position:absolute;inset:0;padding:54px var(--pad-x);display:flex;justify-content:center}
.wizardcol{width:min(1080px,100%);display:flex;flex-direction:column;align-items:center}
.wizardcol>.group{width:100%}
.steps{display:flex;gap:9px;align-items:center}
.steps .dot{width:44px;height:7px;border-radius:3.5px;background:var(--track)}
.steps .dot.on{background:var(--accent);width:88px}
.stephead{font-size:var(--fs-group);color:var(--text3);font-weight:500;letter-spacing:.04em;line-height:1.1}
.titlerow{display:flex;align-items:center;gap:21px}
.titlerow .t{font-size:var(--fs-hero);font-weight:700;line-height:1.15}
.wiztitle{font-size:var(--fs-page);font-weight:700;line-height:1.15;margin-top:18px;margin-bottom:15px;
  text-align:center}
.wizbody{font-size:var(--fs-body);color:var(--text2);line-height:1.3;text-align:center;margin-bottom:30px}

/* ================= empty / error states ================= */
.statewrap{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center}
.stitle{font-size:var(--fs-title);font-weight:700;line-height:1.1}
.shint{font-size:var(--fs-body);color:var(--text2);line-height:1.1;margin-top:15px}
.retry{margin-top:30px;background:var(--accent);color:var(--bg);font-size:var(--fs-row);font-weight:700;
  border-radius:18px;padding:18px 36px;line-height:1.1}
.retry.focused{background:var(--plate);color:var(--on-plate)}
.spin{width:60px;height:60px;border-radius:50%;border:6px solid rgba(255,255,255,0.16);
  border-top-color:var(--accent);margin-bottom:24px;animation:spin 900ms linear infinite}
@keyframes spin{to{transform:rotate(360deg)}}

/* ================= OSD ================= */
.dim{position:absolute;inset:0;background:rgba(0,0,0,0.45)}
.volpanel{position:absolute;left:50%;bottom:72px;transform:translateX(-50%);width:720px;border-radius:28px;
  padding:27px 36px;background:var(--hud);animation:volin var(--dur-slow) var(--ease) both}
@keyframes volin{from{opacity:0;transform:translate(-50%,16px)}to{opacity:1;transform:translate(-50%,0)}}
.volpanel .vl{font-size:var(--fs-row);font-weight:700;line-height:1.1}
.segs{display:flex;gap:9px;margin-top:18px}
.segs div{flex:1;height:15px;border-radius:4.5px;background:var(--track)}
.segs div.on{background:var(--accent)}
.toasts{position:absolute;top:132px;right:48px;display:flex;flex-direction:column;align-items:flex-end;gap:12px}
.toast{border-radius:20px;padding:18px 27px;font-size:var(--fs-value);max-width:540px;line-height:1.1;
  background:var(--hud);animation:toastin var(--dur-slow) var(--ease) both}
.toast:nth-child(2){animation-delay:80ms}
@keyframes toastin{from{opacity:0;transform:translateX(24px)}to{opacity:1;transform:none}}

/* reduced motion (system animator scale 0) */
html.nomotion *{animation:none !important;transition:none !important}
@media (prefers-reduced-motion:reduce){*{animation:none !important;transition:none !important}}
"""
CSS = CSS.replace("@AMBIENT@", AMBIENT)


# ------------------------------------------------------------------ helpers
def tone_tile(glyph, tone, size_dp, glyph_dp, radius_dp=None, extra_style=""):
    """Itv.glyphTile / Itv.toneTile: coloured squircle + centred white Path glyph."""
    base = TONES.get(tone, TONES["graphite"])
    top = mix(base, "#000000", 0.08)  # Itv.toneTile darkens the top by 8%
    r = dp(radius_dp if radius_dp is not None else size_dp * SQUIRCLE_RADIUS_F)
    style = ("background:linear-gradient(180deg,%s,%s);border-radius:%dpx;"
             "box-shadow:inset 0 0 0 1.5px var(--rim)") % (top, base, r)
    return ('<div class="tile" style="width:%dpx;height:%dpx;%s%s">%s</div>') % (
        dp(size_dp), dp(size_dp), style, extra_style, icon(glyph, glyph_dp, "#FFFFFF"))


def row(title, hint="", value="", tone=None, glyph=None, focused=False, chevron=False,
        destructive=False, static=False):
    """SettingRow replica: [squircle glyph] label ... value  chevron.

    The description is NOT rendered inside the row (tvOS moves it to the left pane); it travels
    with the row as data-desc so the D-pad simulation can swap the left-pane text on focus.
    """
    glyph_html = ""
    if glyph:
        glyph_html = ('<div class="iconwell" style="%s">%s</div>') % (
            "background:linear-gradient(180deg,%s,%s);box-shadow:inset 0 0 0 1.5px var(--rim)"
            % (mix(TONES.get(tone, TONES["graphite"]), "#000000", 0.08),
               TONES.get(tone, TONES["graphite"])),
            icon(glyph, ROW_ICON_GLYPH_DP, "#FFFFFF"))
    val = '<div class="rv">%s</div>' % html.escape(value) if value else ""
    ch = '<div class="chev">%s</div>' % icon_current("chevron-right", 18) if chevron else ""
    cls = "row"
    if focused:
        cls += " focused"
    if destructive:
        cls += " destructive"
    if static:
        cls += " static"
    attrs = "" if static else ' data-focus-frame="1"'
    desc = ' data-desc="%s"' % html.escape(hint, quote=True) if hint else ""
    return '<div class="%s"%s%s>%s<div class="rt">%s</div>%s%s</div>' % (
        cls, attrs, desc, glyph_html, html.escape(title), val, ch)


def title_row(glyph, title, tone):
    """Itv.titleRow replica: a coloured squircle glyph tile + the page title."""
    return '<div class="titlerow">%s<div class="t">%s</div></div>' % (
        tone_tile(glyph, tone, TITLE_TILE_DP, TITLE_GLYPH_DP), html.escape(title))


def group(header, rows_html):
    """SettingsGroup replica: optional gray header + a column of pill rows."""
    head = '<div class="grouphead">%s</div>' % html.escape(header) if header else ""
    return '<div class="group">%s<div class="rows">%s</div></div>' % (head, "".join(rows_html))


def settings_page(page_title, hero_glyph, hero_tone, hero_name, hero_desc, list_html,
                  hero_override=""):
    """SettingsPage replica: centred page title + left pane + right-aligned list column."""
    hero = hero_override
    if not hero and hero_glyph:
        hero = tone_tile(hero_glyph, hero_tone, HERO_TILE_DP, HERO_GLYPH_DP)
    if hero_override:
        hero_block = '<div class="heroblock">%s</div>' % hero
    else:
        hero_block = '<div class="hero">%s</div>' % hero if hero else ""
    return """
<div class="safe"><div class="page">
  <div class="pagetitle">%s</div>
  <div class="pagebody">
    <div class="leftpane">%s<div class="heroname">%s</div><div class="herodesc">%s</div></div>
    <div class="rightcol"><div class="list">%s</div></div>
  </div>
</div></div>
""" % (html.escape(page_title), hero_block, html.escape(hero_name),
       html.escape(hero_desc), list_html)


def poster(label, badge=None, glyph=None, seed=None, focused=False, w_dp=POSTER_W_DP,
           h_dp=POSTER_H_DP, framed=True):
    """Exact replica of CardPoster: pure colour field (deep->mid) + radial glow (upper-right,
    peak alpha 0x6B) + bottom scrim, hairline rim; the 48dp glyph sits in the 84dp artwork zone
    (24dp inset) with its ink centred."""
    deep, mid, glow = palette_for(seed)
    g = hex_rgb(glow)
    bg = ("background-image:linear-gradient(180deg,rgba(0,0,0,0) 0%%,rgba(0,0,0,0.62) 100%%),"
          "radial-gradient(circle 263px at 92%% -5%%,rgba(%d,%d,%d,0.4196) 0%%,rgba(%d,%d,%d,0) 100%%),"
          "linear-gradient(90deg,%s 0%%,%s 100%%)") % (g[0], g[1], g[2], g[0], g[1], g[2], deep, mid)
    if glyph:
        hero = icon(glyph, 48, "#FFFFFF")
    else:
        ch = (label or "?")[0].upper()
        hero = '<span>%s</span>' % html.escape(ch)
    b = '<div class="pbadge">%s</div>' % html.escape(badge) if badge else ""
    style = "%s;width:%dpx;height:%dpx;border-radius:%dpx" % (
        bg, dp(w_dp), dp(h_dp), dp(POSTER_RADIUS_DP))
    inner = ('<div class="poster" style="%s"><div class="pglyph">%s</div>%s<div class="pt">%s</div></div>') % (
        style, hero, b, html.escape(label))
    if framed:
        return focus_frame(inner, focused)
    return inner


def icon_tile(label, pkg=None, glyph=None, seed=None, focused=False, always_label=False):
    """Exact replica of AppIconView: 160x96dp (5:3) platter, 38dp white glyph, fixed 22dp label
    slot (visible only on focus when always_label=False)."""
    deep, mid, _g = palette_for(seed or pkg or label)
    body = icon(glyph or GLYPH_FOR.get(pkg or ""), 38, "#FFFFFF") if (glyph or GLYPH_FOR.get(pkg or "")) else ""
    cls = "appitem%s%s" % (" on" if focused else "", " always" if always_label else "")
    hero = '<div class="glyph">%s</div>' % body if body else ""
    inner = ('<div class="%s"><div class="tvicon" style="background:linear-gradient(180deg,%s,%s)">%s</div>'
             '<div class="al">%s</div></div>') % (cls, mid, deep, hero, html.escape(label))
    return focus_frame(inner, focused)


def clock_bar(focus_chip=False, online=True):
    net_icon = "network" if online else "wifi-off"
    chip = '<div class="chip%s">%s<div class="lbl">信号源</div></div>' % (
        " focused-raw" if focus_chip else "", icon("source", 18, TEXT))
    chip_wrapped = focus_frame(chip, focus_chip, scale="1.05")
    return ('<div class="clockbar"><div class="clock">21:42</div><div class="date">12月25日 星期五</div>'
            '<div style="flex:1"></div><div class="netbox">%s<div class="nettext">%s</div></div>%s</div>') % (
        icon(net_icon, 18, TEXT2), "已联网" if online else "离线", chip_wrapped)


def focus_frame(inner, focused=False, scale=None, extra=""):
    """FocusFrame replica: only the frames that Android wraps animate the focus scale."""
    st = "--fs:%s;%s" % (scale or "1.08", extra)
    cls = "ff%s" % (" focused" if focused else "")
    return '<div class="%s" style="%s" data-focus-frame="1">%s</div>' % (cls, st, inner)


def rows_block(rows_html_list):
    """SettingsGroup.add() appends rows with a 6dp bottom gap each."""
    return '<div class="rows">%s</div>' % "".join(rows_html_list)


# ------------------------------------------------------------------ screens
SCREENS = []


def add(sid, label, body, note="", default_desc=""):
    SCREENS.append((sid, label, body, note, default_desc))


# 1-3. Home (T1/T2): Apple tvOS layout — 16:9 Top Shelf + 5:3 app icon row on one 1120dp grid.
QUICK_ICONS = [("信号源", "source"), ("网络", "network"), ("设置", "gear"), ("全部应用", "apps")]


def home_body(focus_poster_idx=None, focus_icon_idx=None, focus_chip=False):
    posters_html = poster("商店", None, "bag", "org.itv.store", focused=(focus_poster_idx == 0))
    icons = [icon_tile(label, glyph=glyph, focused=(i == focus_icon_idx))
             for i, (label, glyph) in enumerate(QUICK_ICONS)]
    return """
<div class="safe"><div class="home">
  %s
  <div class="shelf"><div class="rowhead">应用</div><div class="shelfrow">%s</div></div>
  <div class="shelf"><div class="rowhead">快捷功能</div><div class="shelfrow" style="padding-right:24px">%s</div></div>
</div></div>
""" % (clock_bar(focus_chip=focus_chip), posters_html, "".join(icons))


add("home", "桌面 · 初始焦点：「应用」行第 1 张「商店」海报（OTA/维护/诊断不在桌面）",
    home_body(focus_poster_idx=0), "默认焦点：应用行第 1 张；工具入口收进设置与全部应用")
add("home-apps", "桌面 · 焦点下移到「快捷功能」第 1 个 5:3 图标（信号源）",
    home_body(focus_icon_idx=0), "4 个 160x96dp（5:3）快捷图标；未聚焦图标隐藏名称")
add("home-compact", "桌面（T3/T4 紧凑版）· 可见应用 5:3 图标网格（名称常显）", """
<div class="safe"><div class="home">
  %s
  <div class="grid4" style="margin-top:18px">%s</div>
</div></div>
""" % (clock_bar(), "".join(
    '<div class="cell">%s</div>' % icon_tile(a[0], pkg=a[2], focused=(i == 0), always_label=True)
    for i, a in enumerate(APPS))),
    "T3/T4 紧凑：仅可见应用网格 + 时钟条，图标名称常显")

# 4. Settings hub — tvOS Settings: left app squircle + right column of pill rows.
SECTIONS = [("network", "网络", "network", "blue"),
            ("display", "显示", "display", "indigo"),
            ("sound", "声音", "sound", "pink"),
            ("storage", "存储", "storage", "teal"),
            ("apps", "应用", "apps", "orange"),
            ("system", "系统", "system", "graphite"),
            ("remote", "遥控", "remote", "purple"),
            ("developer", "开发者", "developer", "green")]
SECTION_HINTS = {
    "network": "无线网络、以太网与当前连接状态。",
    "display": "显示模式、HDR 与界面安全边距。",
    "sound": "媒体音量、静音与 HDMI 音频编码偏好。",
    "storage": "内部存储容量与 U 盘挂载状态。",
    "apps": "已安装应用的启动入口与详情。",
    "system": "系统更新、维护、版本与安全补丁信息。",
    "remote": "键位配置、当前按键映射与重映射。",
    "developer": "诊断导出、调试开关与受限项说明。",
}
settings_rows = [row(label, SECTION_HINTS[key], "", tone, glyph, focused=(i == 0), chevron=True)
                 for i, (key, label, glyph, tone) in enumerate(SECTIONS)]
add("settings", "设置中心 · tvOS Settings 两栏（左栏大图标 + 右栏胶囊行）",
    settings_page("设置", "gear", "graphite", "设置",
                  "选择一个分类查看其中的具体设置。",
                  group(None, settings_rows)),
    "8 个分区一屏可扫读；聚焦行变白板，描述移到左栏", "选择一个分类查看其中的具体设置。")

# 5. Settings section (display) — same page shell, grouped rows
display_rows = group("画面", [
    row("显示模式", "按 OK 切换，仅列出设备报告的模式。", "1920x1080p60", focused=True),
    row("HDR", "由屏幕与解码器协商（只读）。", "HDR10 · HLG"),
])
display_ui = group("界面", [
    row("界面安全边距", "仅对 ITV 界面内缩生效（第三方视频应用不受影响）：0 / 3 / 5 / 8%。", "5%"),
    row("信号源待机黑屏", "信号源播放无操作后自动黑屏，按任意键唤醒。", "5 分钟"),
])
add("settings-display", "设置 › 显示 · 左栏跟随焦点行更新描述",
    settings_page("显示", "display", "indigo", "显示", "本页设置会立即生效。",
                  display_rows + display_ui),
    "行内无描述文字；聚焦「显示模式」时描述出现在左栏", "本页设置会立即生效。")

# 6. Store — actual empty state (0 verified entries) with import row
add("store", "商店 · 当前真实状态（0 款已校验）", """
<div class="safe"><div class="storecol">
  <div class="storetitle">商店</div>
  <div class="storesub">无广告 · 无账号 · 已校验 0 款 · 目录时间 2026-12-24T17:12:57Z</div>
  <div class="storebody">
    <div class="emptyhero">
      <div class="eicon">%s</div>
      <div class="et">商店暂无可用应用</div>
      <div class="eh">目录签名有效，但还没有通过 SHA-256 与证书校验上架的应用；可通过 U 盘导入已签名目录。</div>
    </div>
    %s
  </div>
</div></div>
""" % (icon("inbox", 40, TEXT2),
       group("目录", [row("从 U 盘导入目录", "选择目录包 zip（含 catalog.json + catalog.sig）。",
                          focused=True)])),
    "空态 + 导入入口（修复了空态被 showReady 覆盖的问题）")

# 7. Store — populated layout preview (when entries are verified)
catalog = json.loads((ROOT / "store" / "catalog.json").read_text(encoding="utf-8"))
CAT_LABEL = {"media": "影视媒体", "tools": "工具", "game": "游戏", "music": "音乐", "read": "阅读", "eff": "效率"}


def store_shelf(title, apps):
    ps = "".join(poster(a["name"], CAT_LABEL.get(a["category"], a["category"]), None, a["package"])
                 for a in apps)
    return '<div class="rowhead">%s</div><div class="shelfrow">%s</div>' % (html.escape(title), ps)


populated = store_shelf("精选", catalog["apps"][:6]) + store_shelf("必备", catalog["apps"][6:12])
add("store-list", "商店 · 有已校验应用时的布局（源码布局预览）", """
<div class="safe"><div class="storecol" style="align-items:flex-start;padding-left:48px;padding-right:48px">
  <div class="storetitle" style="width:100%%;text-align:center">商店</div>
  <div class="storesub" style="width:100%%">无广告 · 无账号 · 已校验 24 款 · 目录时间 2026-12-24T17:12:57Z</div>
  <div style="width:100%%">%s</div>
</div></div>
""" % populated, "当前目录 24 款全部 verified:false，此屏仅验证布局；海报名称取自真实 catalog")

# 8. Store detail — SettingsPage with a poster hero
detail_info = group("应用信息", [
    row("版本", None, "org.itv.nextplayer · v1.4.2", static=True),
    row("分类", None, "影视媒体", static=True),
    row("大小", None, "12.68 MB", static=True),
    row("最低系统", None, "Android API 21", static=True),
    row("支持 ABI", None, "[armeabi-v7a, arm64-v8a]", static=True),
    row("SHA-256", None, "3f9a1c07b2e4…", static=True),
])
detail_actions = group(None, [
    row("安装", "下载后校验 SHA-256、包名与 APK 签名证书。", "按 OK 安装", focused=True),
    row("返回列表", "回到商店首页。", chevron=False),
])
add("store-detail", "商店 › 详情 · 左栏海报 + 右栏信息与操作",
    settings_page("Next Player", None, "green", "Next Player", "未安装",
                  detail_info + detail_actions,
                  hero_override=poster("Next Player", "影视媒体", None, "org.itv.nextplayer",
                                        w_dp=320, h_dp=180, framed=False)),
    "海报替换左栏 squircle；安装 / 返回列表为行动行", "未安装")

# 9. OTA — grouped pages, same shell
ota_info = group("版本信息", [
    row("当前系统版本", None, "5.0.0（构建 50000）", static=True),
    row("防降级保护索引", None, "1", static=True),
    row("安全补丁", None, "2026-12-01", static=True),
])
ota_install = group("待安装", [
    row("确认安装升级包 v5.0.1", "已通过签名、完整性、防降级与补丁日期校验。",
        "3 个组件 · 按 OK 安装", tone="blue", glyph="upgrade", focused=True),
])
ota_pkg = group("本机升级包", [
    row("itv_ota_good.zip", "本机存储 · 2048 KB", "按 OK 校验", tone="teal", glyph="inbox"),
])
ota_tools = group("工具", [
    row("从文件夹选择升级包", "支持选择 Download 目录中的 itv_ota zip 包。", "浏览存储…",
        tone="blue", glyph="download"),
    row("导出升级日志", "保存校验与安装记录到共享目录供售后提取。", "导出",
        tone="purple", glyph="inbox"),
])
add("ota", "系统更新 · 版本信息 / 待安装 / 本机包 / 工具",
    settings_page("系统更新", "upgrade", "blue", "系统更新",
                  "先校验签名、完整性、防降级索引与补丁日期，再由你确认安装。",
                  ota_info + ota_install + ota_pkg + ota_tools),
    "待安装行默认焦点；签名校验失败时提示文案为 E_PARSE 原始串",
    "先校验签名、完整性、防降级索引与补丁日期，再由你确认安装。")

# 10. Diag
diag_device = group("设备", [
    row("设备", None, "Amlogic · s905x4 · Android 11", static=True),
    row("解码能力", None, "h264=true hevc=true av1=false 4k60=true", static=True),
    row("显示", None, "模式 [1920x1080p60] · HDR [hdr10, hlg]", static=True),
])
diag_perf = group("性能", [
    row("帧耗时采样", "P50 / P95（最近 120 帧）", "14 ms / 31 ms"),
    row("最近导出", "脱敏：MAC/序列号/Android ID 仅保留哈希前 8 位", "itv_diag_20261225.zip"),
])
diag_tools = group("工具", [
    row("导出诊断包", "zip 目标 ≤3 秒：probe + 日志 + 性能", "", tone="pink", glyph="pulse",
        focused=True),
    row("查看 itv_probe.json", "完整能力快照（提交 issue 时附上）。", "", tone="graphite", glyph="system"),
    row("重新采样帧耗时", "约 0.5 秒", "", tone="teal", glyph="gear"),
])
add("diag", "诊断 · 设备 / 性能 / 工具",
    settings_page("诊断", "pulse", "pink", "诊断", "硬件能力快照、帧耗时统计与脱敏诊断包。",
                  diag_device + diag_perf + diag_tools),
    "首操作行默认焦点", "硬件能力快照、帧耗时统计与脱敏诊断包。")

# 11. Maintainer
maint_status = group("状态", [
    row("内部可用空间", "数据分区剩余容量。", "3.6 GB", static=True),
    row("可用运行内存", "空闲内存 / 总内存。", "912 MB / 2048 MB", static=True),
])
maint_actions = group("操作", [
    row("清理 ITV 缓存", "删除本机 ITV 应用缓存临时文件。", "立即清理", focused=True),
    row("运行环境检查", "检查信号源服务、安装器与存储空间。", "开始检查"),
    row("导出运行日志", "脱敏设备快照 + 日志 zip，导出到共享目录。", "导出"),
])
maint_danger = group("危险操作", [
    row("重启进入 Recovery", "系统恢复模式（操作前需二次确认）。", "重启", tone="red", glyph="shield",
        destructive=True),
])
add("maintainer", "系统维护 · 状态 / 操作 / 危险操作",
    settings_page("系统维护", "shield", "orange", "系统维护", "查看存储与内存状态，按需清理缓存或导出日志。",
                  maint_status + maint_actions + maint_danger),
    "危险行使用红色标签与红色图标块（白板上的红为 #C9302C）",
    "查看存储与内存状态，按需清理缓存或导出日志。")

# 12. Setup wizard — single centred column (720dp cap)
add("setup", "首启向导 · 步骤 1 / 5", """
<div class="safe"><div class="wizard"><div class="wizardcol">
  <div class="stephead">首启向导 · 步骤 1 / 5</div>
  <div class="steps" style="margin-top:18px"><i class="dot on"></i><i class="dot"></i><i class="dot"></i><i class="dot"></i><i class="dot"></i></div>
  <div class="wiztitle">欢迎使用 ITV OS</div>
  <div class="wizbody">5 步完成，约 1 分钟。</div>
  %s
</div></div>
""" % group(None, [row("开始设置", "下一步：网络", focused=True)]),
    "步骤进度 + 居中标题 + 行动行")

# 13. Key remap — two columns + capture hint
remap_hint = '<div style="font-size:var(--fs-caption);color:var(--text2);line-height:1.25;margin-bottom:27px">%s</div>' % html.escape(
    "选择动作后按下遥控键完成绑定；映射在系统应用内生效。")
remap_rows = group("遥控键动作", [
    row("信号源", "按 OK 进入捕获，再按下要绑定的遥控键。", "菜单键", focused=True),
    row("全部应用", "按 OK 进入捕获，再按下要绑定的遥控键。", "未绑定"),
    row("设置", "按 OK 进入捕获，再按下要绑定的遥控键。", "未绑定"),
    row("无动作（禁用按键）", "按 OK 进入捕获，再按下要绑定的遥控键。", "未绑定"),
])
remap_reset = group("重置", [
    row("恢复默认映射", "清除全部自定义按键。", ""),
])
add("remap", "按键重映射 · 遥控键动作 + 重置",
    settings_page("按键重映射", "remote", "purple", "按键重映射",
                  "选择动作后按下遥控键完成绑定；映射在系统应用内生效。",
                  remap_hint + remap_rows + remap_reset),
    "捕获中时提示文字变为「请按下要绑定的遥控键…」",
    "选择动作后按下遥控键完成绑定；映射在系统应用内生效。")

# 14. Source list
src_rows = group("输入源", [
    row("HDMI 1", "按 OK 切换到该输入源。", "当前", tone="teal", glyph="source", focused=True),
    row("HDMI 2", "按 OK 切换到该输入源。", "HDMI"),
    row("AV", "按 OK 切换到该输入源。", "AV"),
    row("有线电视", "按 OK 切换到该输入源。", "RF"),
])
add("source", "选择信号源 · SourceActivity 列表",
    settings_page("信号源", "source", "teal", "信号源", "仅列出设备真实报告的输入源。", src_rows),
    "仅列出设备真实报告的输入源", "仅列出设备真实报告的输入源。")

# 15. No signal
add("no-signal", "无信号页 · NoSignalView", """
<div class="safe"><div class="statewrap" style="background:#000000;margin:-54px -96px;height:1080px">
  %s
  <div class="stitle" style="margin-top:27px">无信号</div>
  <div style="font-size:var(--fs-row);color:var(--text2);margin-top:18px">信号源：HDMI 1</div>
  <div class="shint" style="margin-top:36px">请检查信号线，或按返回键切换信号源</div>
</div></div>
""" % icon("no-signal", 56, TEXT2), "禁止静默黑屏（PRD FR-03）")

# 16. State trio
add("states", "四态组件 · Loading / Empty / Error", """
<div style="position:absolute;inset:0;display:flex">
  <div style="flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;border-right:1.5px solid var(--separator)">
    <div class="spin"></div><div style="font-size:var(--fs-row);color:var(--text2)">正在准备桌面</div>
  </div>
  <div style="flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;border-right:1.5px solid var(--separator)">
    %s<div class="stitle" style="margin-top:21px">没有可显示的应用</div>
    <div class="shint">安装应用后回到桌面即可看到</div>
  </div>
  <div style="flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center">
    %s<div style="font-size:var(--fs-row);font-weight:700;color:var(--error);margin-top:18px">桌面加载失败：RuntimeException</div>
    <div class="retry focused">重试</div>
  </div>
</div>
""" % (icon("inbox", 40, TEXT2), icon("alert", 36, ERROR)), "StateView：loading / empty(inbox) / error(alert + 重试)")

# 17. OSD (volume + 2 toasts over home)
dim_home = ('%s'
            '<div class="dim"></div>'
            '<div class="toasts"><div class="toast">显示模式：1920x1080p60</div><div class="toast">升级包校验通过：v5.0.0</div></div>'
            '<div class="volpanel"><div class="vl">音量 40</div><div class="segs">%s</div></div>') % (
    home_body(focus_poster_idx=0),
    "".join('<div class="%s"></div>' % ("on" if i < 4 else "") for i in range(10)))
add("osd", "OSD · 音量条（480dp/10 段）+ 右上提示卡（≤2）", dim_home, "FR-14")

# 18. Apps grid (AppsActivity: 4-column grid of 5:3 icon platters, labels always shown)
add("apps", "全部应用 · 4 列 5:3 图标网格（AppsActivity）", """
<div class="safe"><div style="padding:36px var(--pad-x)">
  %s
  <div class="grid4">%s</div></div></div>
""" % (title_row("apps", "全部应用", "orange"), "".join(
    '<div class="cell">%s</div>' % icon_tile(a[0], pkg=a[2], focused=(i == 0), always_label=True)
    for i, a in enumerate(APPS))),
    "4 列等宽网格，每个格子内 160x96dp 图标居中，名称常显")


def build_pages():
    body = []
    for sid, label, content, note, default_desc in SCREENS:
        body.append('<section class="screen" id="%s" data-label="%s" data-default-desc="%s">%s</section>'
                    % (sid, html.escape(label), html.escape(default_desc, quote=True), content))
    doc = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><title>ITV OS UI preview</title><style>@CSS@</style></head>
<body>
<!-- RENDER PREVIEW ONLY: source-faithful HTML replica of the Android views (no emulator available on host).
     Open as pages.html#<screen-id>; scripts/render_preview.py screenshots each screen at 1920x1080.
     Arrow keys move the focus ring between the focusable items (D-pad simulation); on a two-column
     Settings page the left pane description follows the focused row, exactly like tvOS. -->
@BODY@
<script>
(function(){
  var all = document.querySelectorAll('.screen');
  function framesOf(screen){return screen.querySelectorAll('[data-focus-frame]');}
  function syncDesc(screen){
    var d = screen.querySelector('.herodesc');
    if(!d){return;}
    var frames = framesOf(screen), cur = null;
    for(var i=0;i<frames.length;i++){ if(frames[i].classList.contains('focused')){cur=frames[i];break;} }
    var t = (cur && cur.getAttribute('data-desc')) || screen.getAttribute('data-default-desc') || '';
    d.textContent = t;
  }
  function show(){var id=decodeURIComponent((location.hash||'').slice(1))||'home';
    for(var i=0;i<all.length;i++){all[i].classList.toggle('on', all[i].id===id);}
    for(var j=0;j<all.length;j++){syncDesc(all[j]);}
  }
  document.addEventListener('keydown',function(e){
    var dir={ArrowRight:1,ArrowDown:1,ArrowLeft:-1,ArrowUp:-1}[e.key];
    if(!dir){return;}
    var on=document.querySelector('.screen.on'); if(!on){return;}
    var frames=framesOf(on); if(!frames.length){return;}
    var i=-1; for(var k=0;k<frames.length;k++){if(frames[k].classList.contains('focused')){i=k;break;}}
    i=(i+dir+frames.length)%frames.length;
    for(var k=0;k<frames.length;k++){frames[k].classList.toggle('focused',k===i);}
    syncDesc(on);
    e.preventDefault();
  });
  window.addEventListener('hashchange', show); show();
})();
</script>
</body></html>
""".replace("@CSS@", CSS).replace("@BODY@", "\n".join(body))
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    PAGES.write_text(doc, encoding="utf-8")


CHROME_OVERRIDE = None


def find_chromium():
    import os
    import shutil
    if CHROME_OVERRIDE:
        return CHROME_OVERRIDE
    env = os.environ.get("ITV_CHROME")
    if env:
        return env
    for name in ("chromium", "chromium-browser", "google-chrome", "google-chrome-stable"):
        p = shutil.which(name)
        if p:
            return p
    # Windows hosts: standard Chrome / Edge install locations (chrome.exe / msedge.exe).
    for cand in (
        r"C://Program Files//Google//Chrome//Application//chrome.exe",
        r"C://Program Files (x86)//Google//Chrome//Application//chrome.exe",
        os.path.expandvars(r"%LOCALAPPDATA%\Google\Chrome\Application\chrome.exe"),
        r"C://Program Files (x86)//Microsoft//Edge//Application//msedge.exe",
        r"C://Program Files//Microsoft//Edge//Application//msedge.exe",
    ):
        if os.path.isfile(cand):
            return cand
    # Dev Channel / Canary: chrome.exe lives one level down (Application\<version>\chrome.exe).
    for root in (r"C://Program Files//Google//Chrome//Application",
                 r"C://Program Files (x86)//Google//Chrome//Application"):
        if os.path.isdir(root):
            for ver in sorted(os.listdir(root), reverse=True):
                cand = os.path.join(root, ver, "chrome.exe")
                if os.path.isfile(cand):
                    return cand
    raise SystemExit("chromium/chrome/edge not found (set ITV_CHROME=<path to chrome.exe>)")


def render_shots():
    SHOTS_DIR.mkdir(parents=True, exist_ok=True)
    chromium = find_chromium()
    for sid, label, _b, _n, _d in SCREENS:
        out = SHOTS_DIR / (sid + ".png")
        subprocess.run([
            chromium, "--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars",
            "--force-device-scale-factor=1", "--window-size=%d,%d" % (W, H),
            "--virtual-time-budget=1200", "--screenshot=" + str(out),
            PAGES.as_uri() + "#" + sid,
        ], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print("rendered %d screenshots -> %s" % (len(SCREENS), SHOTS_DIR))


def build_overview():
    from PIL import Image, ImageDraw, ImageFont
    cols, tw, th, pad, cap = 4, 480, 270, 16, 34
    rows = (len(SCREENS) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * (tw + pad) + pad, rows * (th + cap + pad) + pad), (5, 5, 8))
    d = ImageDraw.Draw(sheet)
    font = None
    for cand in ("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
                 r"C://Windows//Fonts//msyh.ttc",
                 r"C://Windows//Fonts//simhei.ttf"):
        try:
            font = ImageFont.truetype(cand, 17)
            break
        except Exception:
            continue
    if font is None:
        font = ImageFont.load_default()
    for i, (sid, label, _b, _n, _d) in enumerate(SCREENS):
        shot = SHOTS_DIR / (sid + ".png")
        if not shot.is_file():
            continue
        im = Image.open(shot).convert("RGB").resize((tw, th), Image.LANCZOS)
        x = pad + (i % cols) * (tw + pad)
        y = pad + (i // cols) * (th + cap + pad)
        sheet.paste(im, (x, y))
        d.text((x + 2, y + th + 6), label, fill=(154, 154, 165), font=font)
    out = OUT_DIR / "overview.png"
    sheet.save(out)
    print("overview -> %s" % out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--no-shots", action="store_true")
    ap.add_argument("--chrome", default=None, help="path to chromium/chrome/msedge executable")
    args = ap.parse_args()
    global CHROME_OVERRIDE
    CHROME_OVERRIDE = args.chrome
    build_pages()
    print("pages -> %s (%d screens)" % (PAGES, len(SCREENS)))
    if not args.no_shots:
        render_shots()
        build_overview()


if __name__ == "__main__":
    main()
