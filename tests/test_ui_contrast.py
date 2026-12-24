#!/usr/bin/env python3
"""WCAG 2.x contrast checks for the liquid-glass theme tokens (including focused states).

Computed, not eyeballed: L = 0.2126R + 0.7152G + 0.0722B (sRGB linearised), ratio = (L1+.05)/(L2+.05).
The theme is translucent, so every pair is evaluated against the brightest backdrop pixel that the
shipped ambient backdrop can actually produce: COLOR_BASE (#08080E) + the three radial blobs from
Itv.ambient() (indigo / violet / teal, linear radial falloff over a 1920x1080 canvas).  On top of that
pixel we composite the brightest glass layer (top 14% white) or the focused glass layer (the accent
40% top of Itv.glass(focused=true), painted straight over the ambient — no white sheen).  Mirrors
Itv.java constants:
COLOR_BASE / AMBIENT_BLOB_* / COLOR_GLASS_TOP / COLOR_GLASS_FOCUS_TOP / COLOR_GLASS_SOFT /
COLOR_TEXT2 = #B6B6C4 / COLOR_TEXT_ON_FOCUS = #E6E6F0.
"""
import unittest

BASE = (8, 8, 14)                 # Itv.COLOR_BASE #08080E
# (rgb, alpha, centerX, centerY, radius / max(w,h)) — Itv.ambient()
BLOBS = [((61, 111, 255), 0x42 / 255.0, 0.14, 0.02, 0.62),   # AMBIENT_BLOB_INDIGO #423D6FFF 26%
         ((122, 61, 255), 0x33 / 255.0, 0.96, 0.20, 0.52),   # AMBIENT_BLOB_VIOLET #337A3DFF 20%
         ((31, 182, 176), 0x29 / 255.0, 0.62, 1.06, 0.66)]   # AMBIENT_BLOB_TEAL   #291FB6B0 16%
GLASS_TOP = (255, 255, 255, 0.14)     # COLOR_GLASS_TOP 0x24FFFFFF
GLASS_BOTTOM = (255, 255, 255, 0.04)  # COLOR_GLASS_BOTTOM 0x0AFFFFFF
FOCUS_TOP = (61, 139, 255, 0.40)      # COLOR_GLASS_FOCUS_TOP 0x663D8BFF (checked at gradient top)
SOFT = (0, 0, 0, 0x38 / 255.0)        # COLOR_GLASS_SOFT 0x38000000 (ink well behind glyphs)
TEXT, TEXT2, TEXT_ON_FOCUS = "#F5F5F7", "#B6B6C4", "#E6E6F0"
ACCENT, BG, ERROR = "#3D8BFF", "#08080E", "#FF5A5A"
TILE_COLORS = ["1E3A5F", "3B2F63", "1F4E46", "5A3A22", "4A2840", "2A3F5A",
               "3F4A22", "502D2D", "1D4652", "45355B", "2F4B3A", "55462A"]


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
    """Alpha-composite `fg` (rgb tuple, or (rgb, a) slice) at `alpha` over `bg` (rgb tuple)."""
    return tuple(int(round(fg[i] * alpha + bg[i] * (1 - alpha))) for i in range(3))


def blend(base_hex, over_hex, ratio):
    a, b = _rgb(base_hex), _rgb(over_hex)
    return tuple(int(round(a[i] * (1 - ratio) + b[i] * ratio)) for i in range(3))


def ambient_at(x, y, w=1920, h=1080):
    """Pixel colour of Itv.ambient() at (x, y): base ink + 3 radial blobs (linear falloff)."""
    rmax = max(w, h)
    px = BASE
    for col, a, cx, cy, rf in BLOBS:
        dx, dy, rad = x - cx * w, y - cy * h, rf * rmax
        f = max(0.0, 1.0 - (dx * dx + dy * dy) ** 0.5 / rad)
        if f > 0:
            px = over(col, a * f, px)
    return px


def worst_ambient(w=1920, h=1080, step=12):
    """Brightest pixel the ambient backdrop can produce (scanned on a 12px lattice)."""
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
    """Itv.glass(focused=true) = accent-tinted gradient 40%->26% straight over the ambient backdrop;
    TEXT_ON_FOCUS is specified for the top stop (the brightest focus pixel)."""
    return over(FOCUS_TOP[:3], FOCUS_TOP[3], backdrop)


class ContrastTest(unittest.TestCase):
    def test_ambient_backdrop(self):
        amb = worst_ambient()
        # base ink + blobs must stay dark enough that TEXT / TEXT2 read >= 4.5:1 with no glass layer
        self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), amb), 4.5, "TEXT on ambient %s" % (amb,))
        self.assertGreaterEqual(contrast_rgb(_rgb(TEXT2), amb), 4.5, "TEXT2 on ambient %s" % (amb,))
        self.assertGreaterEqual(contrast_rgb(_rgb(ERROR), amb), 4.5, "ERROR on ambient %s" % (amb,))

    def test_static_glass_surface(self):
        amb = worst_ambient()
        top = glass_top(amb, GLASS_TOP)
        bottom = glass_top(amb, GLASS_BOTTOM)
        for g in (top, bottom):
            self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), g), 4.5, "TEXT on glass %s" % (g,))
            self.assertGreaterEqual(contrast_rgb(_rgb(TEXT2), g), 4.5, "TEXT2 on glass %s" % (g,))
        # icon well (22% ink over the glass) must carry the accent glyph as a 3:1 graphical object
        well = over(SOFT[:3], SOFT[3], top)
        self.assertGreaterEqual(contrast_rgb(_rgb(ACCENT), well), 3.0, "accent glyph on well %s" % (well,))

    def test_focused_glass_surface(self):
        amb = worst_ambient()
        fg = focus_glass(amb)
        self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), fg), 4.5, "TEXT on focus %s" % (fg,))
        self.assertGreaterEqual(contrast_rgb(_rgb(TEXT_ON_FOCUS), fg), 4.5, "TEXT_ON_FOCUS %s" % (fg,))
        # white glyph on the focused tile's accent icon box; retry button labels
        self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), _rgb(ACCENT)), 3.0)
        self.assertGreaterEqual(contrast_rgb(_rgb(BG), _rgb(ACCENT)), 4.5)
        self.assertGreaterEqual(contrast_rgb(_rgb(BG), (255, 255, 255)), 4.5)

    def test_tinted_glass_posters(self):
        amb = worst_ambient()
        for t in TILE_COLORS:
            top_hex = "#" + t
            top = blend(top_hex, "#FFFFFF", 0.06)   # Itv.glassTinted unfocused top lift
            bottom = blend(top_hex, "#000000", 0.72)  # bottom deepens the tint
            c_top = over(top, 0xBD / 255.0, amb)
            c_bot = over(bottom, 0xCC / 255.0, amb)
            self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), c_top), 4.5, "poster title(top) " + t)
            self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), c_bot), 4.5, "poster title(bottom) " + t)
            badge = over((255, 255, 255), 0.16, c_top)   # badge 0x29FFFFFF
            self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), badge), 4.5, "badge on " + t)
            # focused poster: top lift 16% white at 0xCC alpha over the same worst backdrop
            ftop = blend(top_hex, "#FFFFFF", 0.16)
            c_ftop = over(ftop, 0xCC / 255.0, amb)
            self.assertGreaterEqual(contrast_rgb(_rgb(TEXT), c_ftop), 4.5, "poster title focused " + t)


if __name__ == "__main__":
    unittest.main()