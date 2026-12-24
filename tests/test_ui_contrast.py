#!/usr/bin/env python3
"""WCAG 2.x contrast checks for the UI token pairs (including focused states) and the new poster scrim.

Computed, not eyeballed: L = 0.2126R + 0.7152G + 0.0722B (sRGB linearised), ratio = (L1+.05)/(L2+.05).
Text pairs must reach >= 4.5:1; large/bold glyph tiles >= 3:1.  The same easing/focus rules live in
Itv.java (COLOR_TEXT_ON_FOCUS, COLOR_CARD + COLOR_ACCENT 30% tonal focus fill).
"""
import unittest

BG, CARD, OVERLAY = "#0B0B0F", "#16161C", "#1F1F27"
TEXT, TEXT2, TEXT_ON_FOCUS = "#F5F5F7", "#9A9AA5", "#C9C9D2"
ACCENT, ERROR = "#3D8BFF", "#FF5A5A"
TILE_COLORS = ["1E3A5F", "3B2F63", "1F4E46", "5A3A22", "4A2840", "2A3F5A",
               "3F4A22", "502D2D", "1D4652", "45355B", "2F4B3A", "55462A"]


def _lin(c):
    c = c / 255.0
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def _rgb(h):
    h = h.lstrip("#")
    return int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16)


def luminance(h):
    r, g, b = _rgb(h)
    return 0.2126 * _lin(r) + 0.7152 * _lin(g) + 0.0722 * _lin(b)


def contrast(a, b):
    la, lb = luminance(a), luminance(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def blend(base, over, ratio):
    a, b = _rgb(base), _rgb(over)
    return "#%02X%02X%02X" % tuple(int(round(a[i] * (1 - ratio) + b[i] * ratio)) for i in range(3))


class ContrastTest(unittest.TestCase):
    def test_static_text_pairs(self):
        pairs = [
            (TEXT, BG, 4.5), (TEXT2, BG, 4.5), (TEXT, CARD, 4.5), (TEXT2, CARD, 4.5),
            (TEXT2, OVERLAY, 4.5), (TEXT, OVERLAY, 4.5), (ERROR, BG, 4.5),
            (BG, ACCENT, 4.5),            # retry/primary label on accent
        ]
        for fg, bg, need in pairs:
            self.assertGreaterEqual(contrast(fg, bg), need, "%s on %s = %.2f" % (fg, bg, contrast(fg, bg)))

    def test_focused_states(self):
        tonal30 = blend(CARD, ACCENT, 0.30)
        tonal35 = blend(CARD, ACCENT, 0.35)
        self.assertGreaterEqual(contrast(TEXT, tonal30), 4.5)
        self.assertGreaterEqual(contrast(TEXT_ON_FOCUS, tonal30), 4.5)
        self.assertGreaterEqual(contrast(TEXT, tonal35), 4.5)
        # secondary text must brighten on focus: plain TEXT2 on tonal30 is only 4.14:1
        self.assertLess(contrast(TEXT2, tonal30), 4.5)
        # icon glyphs (graphical objects, 3:1): accent on overlay tiles, white on accent icon box
        self.assertGreaterEqual(contrast(ACCENT, OVERLAY), 3.0)
        self.assertGreaterEqual(contrast(TEXT, ACCENT), 3.0)
        # retry button: dark label on accent = 5.9, focused light fill = 18.0
        self.assertGreaterEqual(contrast(BG, TEXT), 4.5)

    def test_poster_and_badge_scrims(self):
        for t in TILE_COLORS:
            top = "#" + t
            bottom = blend(top, "#000000", 0.82)
            self.assertGreaterEqual(contrast(TEXT, bottom), 4.5, "poster title on " + t)
            self.assertGreaterEqual(contrast(TEXT2, bottom), 4.5, "poster subtitle on " + t)
            self.assertGreaterEqual(contrast(TEXT, blend(top, "#000000", 0.40)), 4.5, "badge on " + t)


if __name__ == "__main__":
    unittest.main()
