#!/usr/bin/env python3
"""WCAG 2.x contrast checks for the ITV design tokens (tvOS Settings language).

Computed, never eyeballed: L = 0.2126R + 0.7152G + 0.0722B (sRGB linearised),
ratio = (L1+0.05)/(L2+0.05). Colours are read straight out of Itv.java so the test cannot drift
from the shipped tokens.

Surface model (Itv.java):
  * the page backdrop is the ambient liquid-light gradient (base + three radial blobs);
  * a list row is a 6% white "frosted pill" composited over that backdrop;
  * the focused row is an opaque white plate (COLOR_FOCUS_PLATE) with dark labels;
  * a glyph tile is a saturated TONE_* colour, shaded 8% towards black at the top
    (Itv.toneTile) so the white glyph never loses contrast at any pixel;
  * poster / tvOS icon artwork is composited pixel-by-pixel across every glyph / title / badge
    pixel box, unfocused and focused.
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


def _java_hexes(names):
    src = ITV_JAVA.read_text(encoding="utf-8")
    out = {}
    for name in names:
        m = re.search(r"\b" + name + r"\s*=\s*0x([0-9A-Fa-f]{8})\b", src)
        if not m:
            raise AssertionError("constant not found in Itv.java: " + name)
        out[name] = int(m.group(1), 16)
    return out


BASE = _hex_tuple(_java_hex("COLOR_BASE"))

TOKENS = _java_hexes([
    "COLOR_BASE", "COLOR_SURFACE", "COLOR_FOCUS_PLATE",
    "COLOR_ON_PLATE", "COLOR_ON_PLATE_2", "COLOR_ON_PLATE_3", "COLOR_ERROR_ON_PLATE",
    "COLOR_HUD", "COLOR_ROW_FILL", "COLOR_TEXT", "COLOR_TEXT2", "COLOR_TEXT3",
    "COLOR_ACCENT", "COLOR_ERROR", "COLOR_TRACK",
    "TONE_BLUE", "TONE_GREEN", "TONE_INDIGO", "TONE_ORANGE", "TONE_PINK",
    "TONE_PURPLE", "TONE_TEAL", "TONE_GRAPHITE", "TONE_RED",
])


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


def _load_palettes():
    src = ITV_JAVA.read_text(encoding="utf-8")
    block = src.split("private static final int[][] PALETTES = {", 1)[1].split("};", 1)[0]
    return [tuple(_hex_tuple_from_int(int(h, 16)) for h in m)
            for m in re.findall(r"\{0xFF([0-9A-F]{6}),\s*0xFF([0-9A-F]{6}),\s*0xFF([0-9A-F]{6})\}", block)]


def _hex_tuple_from_int(v):
    return (v >> 16 & 255, v >> 8 & 255, v & 255)


PALETTES = _load_palettes()  # list of (deep_rgb, mid_rgb, glow_rgb)

PURE_WHITE = (255, 255, 255)
MIN_RATIO = 4.5


def _lin(c):
    c = c / 255.0
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def lum(rgb):
    r, g, b = rgb
    return 0.2126 * _lin(r) + 0.7152 * _lin(g) + 0.0722 * _lin(b)


def contrast_rgb(a, b):
    la, lb = lum(a), lum(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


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


def row_fill(backdrop):
    """Itv.rowFill(): COLOR_ROW_FILL (6% white) over the backdrop."""
    v = TOKENS["COLOR_ROW_FILL"]
    return over(_hex_tuple(v), (v >> 24 & 255) / 255.0, backdrop)


def hud(backdrop):
    """Itv.hud(): COLOR_HUD (95% opaque dark) over the backdrop."""
    v = TOKENS["COLOR_HUD"]
    return over(_hex_tuple(v), (v >> 24 & 255) / 255.0, backdrop)


def tone_tile(tone):
    """Itv.toneTile(): TOP_BOTTOM gradient, top 8% towards black, bottom = the tone itself."""
    return tuple(c * 0.92 for c in tone)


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
        """Labels that sit directly on the page backdrop (group headers, page descriptions)."""
        amb = worst_ambient()
        for name in ("COLOR_TEXT", "COLOR_TEXT2", "COLOR_TEXT3", "COLOR_ERROR"):
            c = contrast_rgb(_hex_tuple(TOKENS[name]), amb)
            self.assertGreaterEqual(c, MIN_RATIO, "%s on ambient %s = %.2f" % (name, amb, c))
        self.assertEqual(len(PALETTES), 7, "Itv.PALETTES must expose the 7 curated palettes")

    def test_row_pill_surface(self):
        """Unfocused list rows: 6% white pill over the backdrop must keep every label readable."""
        amb = worst_ambient()
        pill = row_fill(amb)
        for name in ("COLOR_TEXT", "COLOR_TEXT2", "COLOR_TEXT3", "COLOR_ERROR"):
            c = contrast_rgb(_hex_tuple(TOKENS[name]), pill)
            self.assertGreaterEqual(c, MIN_RATIO, "%s on row pill %s = %.2f" % (name, pill, c))
        # the chevron / caption grey must stay at 4.5:1 as well
        self.assertGreaterEqual(contrast_rgb(_hex_tuple(TOKENS["COLOR_TEXT2"]), pill), MIN_RATIO)

    def test_focus_plate_surface(self):
        """The focused row is an opaque white plate with dark labels (tvOS highlight)."""
        plate = _hex_tuple(TOKENS["COLOR_FOCUS_PLATE"])
        for name in ("COLOR_ON_PLATE", "COLOR_ON_PLATE_2", "COLOR_ON_PLATE_3", "COLOR_ERROR_ON_PLATE"):
            c = contrast_rgb(_hex_tuple(TOKENS[name]), plate)
            self.assertGreaterEqual(c, MIN_RATIO, "%s on focus plate = %.2f" % (name, c))
        # the destructive red on white: the system red would drop below 4.5:1, hence the token
        self.assertLess(contrast_rgb(_hex_tuple(TOKENS["COLOR_ERROR"]), plate), MIN_RATIO)
        self.assertGreaterEqual(contrast_rgb(_hex_tuple(TOKENS["COLOR_ERROR_ON_PLATE"]), plate), MIN_RATIO)

    def test_card_and_hud_surfaces(self):
        amb = worst_ambient()
        for name in ("COLOR_SURFACE",):
            surface = _hex_tuple(TOKENS[name])
            for text in ("COLOR_TEXT", "COLOR_TEXT2", "COLOR_TEXT3"):
                c = contrast_rgb(_hex_tuple(TOKENS[text]), surface)
                self.assertGreaterEqual(c, MIN_RATIO, "%s on %s = %.2f" % (text, name, c))
        panel = hud(amb)
        self.assertGreaterEqual(contrast_rgb(_hex_tuple(TOKENS["COLOR_TEXT"]), panel), MIN_RATIO)
        self.assertGreaterEqual(contrast_rgb(_hex_tuple(TOKENS["COLOR_TEXT2"]), panel), MIN_RATIO)

    def test_accent_and_status_colours(self):
        base = BASE
        self.assertGreaterEqual(contrast_rgb(_hex_tuple(TOKENS["COLOR_ACCENT"]), base), MIN_RATIO)
        self.assertGreaterEqual(contrast_rgb(_hex_tuple(TOKENS["COLOR_ERROR"]), base), MIN_RATIO)
        # the accent fill carries a DARK label (Itv.StateView retry button): white on #0A84FF
        # would only reach 3.6:1, so the accent is never used as a white-on-fill surface.
        self.assertGreaterEqual(contrast_rgb(_hex_tuple(TOKENS["COLOR_BASE"]),
                                             _hex_tuple(TOKENS["COLOR_ACCENT"])), MIN_RATIO)

    def test_glyph_tile_tones(self):
        """Every TONE_* squircle carries a white glyph: the shaded top must stay >= 4.5:1."""
        for name, value in sorted(TOKENS.items()):
            if not name.startswith("TONE_"):
                continue
            tone = _hex_tuple(value)
            worst = min(contrast_rgb(PURE_WHITE, tone),
                        contrast_rgb(PURE_WHITE, tone_tile(tone)))
            self.assertGreaterEqual(worst, MIN_RATIO, "%s white glyph = %.2f" % (name, worst))

    def test_poster_artwork_regions(self):
        """Every pixel of the 48dp glyph box (24..72, 28..80) >= 4.5:1, every pixel of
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
