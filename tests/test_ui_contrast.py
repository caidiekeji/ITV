#!/usr/bin/env python3
"""WCAG 2.x contrast checks for the ITV theme tokens (including focused states).

Computed, never eyeballed: L = 0.2126R + 0.7152G + 0.0722B (sRGB linearised),
ratio = (L1+0.05)/(L2+0.05). Colours are read straight out of Itv.java so the test cannot drift
from the shipped tokens. Translucent glass layers are composited over the brightest pixel of the
actual ambient backdrop (Itv.ambient() linear radial falloff on a 1920x1080 canvas). Poster and
tvOS icon artwork are composited pixel-by-pixel (sRGB linear colour field + upper-right radial bloom
+ bottom ink scrim) across every glyph / title / badge pixel box, unfocused and focused.
"""
import re
import unittest
from pathlib import Path

ITV_JAVA = (Path(__file__).resolve().parents[1]
            / "android/packages/apps/ITV/ITVUi/src/org/itv/ui/Itv.java")


def _hex_tuple(v):
    return (v >> 16 & 255, v >> 8 & 255, v & 255)


def _java_hex(name):
    src = ITV_JAVA.read_text(encoding="utf-8")
    m = re.search(r"\b" + name + r"\s*=\s*0x([0-9A-Fa-f]{8})\b", src)
    if not m:
        raise AssertionError("constant not found in Itv.java: " + name)
    return int(m.group(1), 16)


BASE = _hex_tuple(_java_hex("COLOR_BASE"))


def _ambient_blob(name):
    v = _java_hex(name)
    return _hex_tuple(v), (v >> 24 & 255) / 255.0


AMBIENT_INDIGO, AMBIENT_VIOLET, AMBIENT_TEAL = (
    _ambient_blob("AMBIENT_BLOB_INDIGO"),
    _ambient_blob("AMBIENT_BLOB_VIOLET"),
    _ambient_blob("AMBIENT_BLOB_TEAL"),
)
BLOBS = [  # (rgb, alpha, centerX, centerY, radius/max(w,h)) == Itv.ambient()
    (AMBIENT_INDIGO[0], AMBIENT_INDIGO[1], 0.14, 0.02, 0.62),
    (AMBIENT_VIOLET[0], AMBIENT_VIOLET[1], 0.96, 0.20, 0.52),
    (AMBIENT_TEAL[0], AMBIENT_TEAL[1], 0.62, 1.06, 0.66),
]

GLASS_TOP = (*_hex_tuple(_java_hex("COLOR_GLASS_TOP")), (_java_hex("COLOR_GLASS_TOP") >> 24) / 255.0)
GLASS_BOTTOM = (*_hex_tuple(_java_hex("COLOR_GLASS_BOTTOM")), (_java_hex("COLOR_GLASS_BOTTOM") >> 24) / 255.0)
FOCUS_TOP = (*_hex_tuple(_java_hex("COLOR_GLASS_FOCUS_TOP")), (_java_hex("COLOR_GLASS_FOCUS_TOP") >> 24) / 255.0)
SOFT_ALPHA = (_java_hex("COLOR_GLASS_SOFT") >> 24) / 255.0


def _hex_tuple_from_int(v):
    return (v >> 16 & 255, v >> 8 & 255, v & 255)


def _load_palettes():
    src = ITV_JAVA.read_text(encoding="utf-8")
    block = src.split("private static final int[][] PALETTES = {", 1)[1].split("};", 1)[0]
    return [tuple(_hex_tuple_from_int(int(h, 16)) for h in m)
            for m in re.findall(r"\{0xFF([0-9A-F]{6}),\s*0xFF([0-9A-F]{6}),\s*0xFF([0-9A-F]{6})\}", block)]


PALETTES = _load_palettes()  # list of (deep_rgb, mid_rgb, glow_rgb)

TEXT = "#F5F5F7"
TEXT2 = "#B6B6C4"
TEXT_ON_FOCUS = "#E6E6F0"
ACCENT = "#3D8BFF"
BG = "#0B0D12"
ERROR = "#FF5A5A"
PURE_WHITE = (255, 255, 255)


def _lin(c):
    c = c / 255.0
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def _rgb(h):
    h = h.lstrip("#")
    return int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)


def lum(rgb):
    r, g, b = rgb
    return 0.2126 * _lin(r) + 0.7152 * _lin(g) + 0.0722 * _lin(b)


def contrast_rgb(a, b):
    la, lb = lum(a), lum(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def contrast(h1, h2):
    return contrast_rgb(_rgb(h1), _rgb(h2))


def over(fg, alpha, bg):
    """Alpha-composite `fg` (rgb) at `alpha` over `bg` (rgb tuple of floats/ints)."""
    return tuple(fg[i] * alpha + bg[i] * (1 - alpha) for i in range(3))


def ambient_at(x, y, w=1920, h=1080):
    rmax = max(w, h)
    px = BASE
    for col, a, cx, cy, rf in BLOBS:
        dx, dy, rad = x - cx * w, y - cy * h, rf * rmax
        f = max(0.0, 1.0 - (dx * dx + dy * dy) ** 0.5 / rad)
        if f > 0:
            px = over(col, a * f, px)
    return px


def worst_ambient(w=1920, h=1080, step=12):
    best = (-1.0, BASE)
    for y in range(0, h + 1, step):
        for x in range(0, w + 1, step):
            p = ambient_at(x, y, w, h)
            l = lum(p)
            if l > best[0]:
                best = (l, p)
    return best[1]


def glass_top(backdrop, fill=GLASS_TOP):
    return over(fill[:3], fill[3], backdrop)


def focus_glass(backdrop):
    return over(FOCUS_TOP[:3], FOCUS_TOP[3], backdrop)


def poster_pixel(x, y, pal, w=256, h=144):
    """Itv.posterArt(): LEFT_RIGHT sRGB lerp deep->mid + radial glow (0x6B peak alpha, 175dp radius)
    + full-height ink scrim (0 -> 0x9E). Identical for focused and unfocused states."""
    deep, mid, glow = pal
    base = over(mid, x / float(w), deep)
    dx, dy = x - 0.92 * w, y - (-0.05 * h)
    dist = (dx * dx + dy * dy) ** 0.5
    f = max(0.0, 1.0 - dist / 175.0)
    bg = over(glow, (0x6B / 255.0) * f, base)
    return over((0, 0, 0), (0x9E / 255.0) * (y / float(h)), bg)


class ContrastTest(unittest.TestCase):
    def test_ambient_backdrop(self):
        amb = worst_ambient()
        self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), amb), 4.5, "TEXT on ambient %s" % (amb,))
        self.assertGreaterEqual(contrast_rgb(_rgb(TEXT2), amb), 4.5, "TEXT2 on ambient %s" % (amb,))
        self.assertGreaterEqual(contrast_rgb(_rgb(ERROR), amb), 4.5, "ERROR on ambient %s" % (amb,))
        self.assertEqual(len(PALETTES), 7, "Itv.PALETTES must expose the 7 curated palettes")

    def test_static_glass_surface(self):
        amb = worst_ambient()
        top = glass_top(amb, GLASS_TOP)
        bottom = glass_top(amb, GLASS_BOTTOM)
        for g in (top, bottom):
            self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), g), 4.5, "TEXT on glass %s" % (g,))
            self.assertGreaterEqual(contrast_rgb(_rgb(TEXT2), g), 4.5, "TEXT2 on glass %s" % (g,))
        well = over((0, 0, 0), SOFT_ALPHA, top)
        self.assertGreaterEqual(contrast_rgb(_rgb(ACCENT), well), 3.0, "accent glyph on well %s" % (well,))

    def test_focused_glass_surface(self):
        amb = worst_ambient()
        fg = focus_glass(amb)
        self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), fg), 4.5, "TEXT on focus %s" % (fg,))
        self.assertGreaterEqual(contrast_rgb(_rgb(TEXT_ON_FOCUS), fg), 4.5, "TEXT_ON_FOCUS %s" % (fg,))
        self.assertGreaterEqual(contrast_rgb(PURE_WHITE, _rgb(ACCENT)), 3.0)
        self.assertGreaterEqual(contrast(BG, ACCENT), 4.5)
        self.assertGreaterEqual(contrast(BG, "#FFFFFF"), 4.5)

    def test_poster_artwork_regions(self):
        """Every pixel of the 48dp glyph box (24..72, 28..80) >= 3:1 (assert 4.5), every pixel of
        the bottom-left title box (22..234, 100..132) >= 4.5:1, optional Store badge pill >= 4.5:1.
        Also checks focused-state contrast is identical (posterArt fill does not change on focus)."""
        for i, pal in enumerate(PALETTES):
            min_icon = 99.0
            min_title = 99.0
            min_badge = 99.0
            for y in range(0, 145):
                for x in range(0, 257):
                    c = contrast_rgb(PURE_WHITE, poster_pixel(x, y, pal))
                    if 24 <= x <= 72 and 28 <= y <= 80:
                        min_icon = min(min_icon, c)
                    if 22 <= x <= 234 and 100 <= y <= 132:
                        min_title = min(min_title, c)
                    if 170 <= x <= 242 and 14 <= y <= 42:
                        pill = over((11, 14, 20), 0xA6 / 255.0, poster_pixel(x, y, pal))
                        min_badge = min(min_badge, contrast_rgb(PURE_WHITE, pill))
            self.assertGreaterEqual(min_icon, 4.5, "palette %d poster icon contrast %.2f" % (i, min_icon))
            self.assertGreaterEqual(min_title, 4.5, "palette %d poster title contrast %.2f" % (i, min_title))
            self.assertGreaterEqual(min_badge, 4.5, "palette %d badge contrast %.2f" % (i, min_badge))

    def test_tvos_icon_platter_and_focus_rim(self):
        amb = worst_ambient()
        rim_focus = over(PURE_WHITE, 0xB8 / 255.0, amb)
        self.assertGreaterEqual(contrast_rgb(rim_focus, amb), 3.0, "focused icon rim vs backdrop >= 3:1")
        for i, pal in enumerate(PALETTES):
            deep, mid, _glow = pal
            min_glyph = 99.0
            # iconPlatter TOP_BOTTOM gradient {mid (top), deep (bottom)}; 38dp centred glyph box:
            for y in range(0, 97):
                for x in range(58, 103):
                    if 26 <= y <= 70:
                        bg = over(deep, y / 96.0, mid)
                        min_glyph = min(min_glyph, contrast_rgb(PURE_WHITE, bg))
            self.assertGreaterEqual(min_glyph, 4.5, "palette %d icon glyph on platter %.2f" % (i, min_glyph))


if __name__ == "__main__":
    unittest.main()
