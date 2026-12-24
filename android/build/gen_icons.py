#!/usr/bin/env python3
"""Generate ITV UI icon artifacts from the SVG sources in design/icons/.

Inputs (committed):
  design/icons/ui/*.svg   24x24 line icons (stroke currentColor, 1.75, round caps/joins)
  design/icons/app/*.svg  48x48 rounded-tile launcher icons with a white line glyph

Outputs (generated, committed, deterministic):
  android/packages/apps/ITV/ITVUi/src/org/itv/ui/PathIcons.java
      name -> SVG path data table; drawn at runtime with Canvas Path (PRD §9 allows Path
      self-drawing and bans VectorDrawable for Android 4.x compatibility).
  android/packages/apps/ITV/<module>/res/mipmap-<density>/ic_launcher.png
      rasterized from design/icons/app/*.svg by android/tools/design/SvgRaster.java (Java2D),
      which reuses SvgPathParser so PNG icons and in-app Path icons share one geometry source.

Usage: python3 android/build/gen_icons.py   (needs JAVA_HOME / javac for the PNG step)
"""
import json
import os
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APPS_ROOT = ROOT / "android" / "packages" / "apps" / "ITV"
SVG_UI = ROOT / "design" / "icons" / "ui"
SVG_APP = ROOT / "design" / "icons" / "app"
RASTER_SRC = ROOT / "android" / "tools" / "design" / "SvgRaster.java"
PARSER_SRC = APPS_ROOT / "ITVUi" / "src" / "org" / "itv" / "ui" / "SvgPathParser.java"
PATH_ICONS = APPS_ROOT / "ITVUi" / "src" / "org" / "itv" / "ui" / "PathIcons.java"
DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

DEFAULT_UI_STROKE_W = 1.75


def fmt(v):
    """Compact, deterministic number formatting for path data."""
    s = ("%.3f" % float(v)).rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def _circle_d(cx, cy, rx, ry):
    return "M %s %s A %s %s 0 1 0 %s %s A %s %s 0 1 0 %s %s Z" % (
        fmt(cx - rx), fmt(cy), fmt(rx), fmt(ry), fmt(cx + rx), fmt(cy),
        fmt(rx), fmt(ry), fmt(cx - rx), fmt(cy))


def _line_d(x1, y1, x2, y2):
    return "M %s %s L %s %s" % (fmt(x1), fmt(y1), fmt(x2), fmt(y2))


def _rect_d(x, y, w, h, rx, ry):
    if rx <= 0 and ry <= 0:
        return "M %s %s H %s V %s H %s Z" % (fmt(x), fmt(y), fmt(x + w), fmt(y + h), fmt(x))
    if rx <= 0:
        rx = ry
    if ry <= 0:
        ry = rx
    rx = min(rx, w / 2.0)
    ry = min(ry, h / 2.0)
    return ("M %s %s H %s A %s %s 0 0 1 %s %s V %s A %s %s 0 0 1 %s %s "
            "H %s A %s %s 0 0 1 %s %s V %s A %s %s 0 0 1 %s %s Z") % (
        fmt(x + rx), fmt(y), fmt(x + w - rx),
        fmt(rx), fmt(ry), fmt(x + w), fmt(y + ry),
        fmt(y + h - ry), fmt(rx), fmt(ry), fmt(x + w - rx), fmt(y + h),
        fmt(x + rx), fmt(rx), fmt(ry), fmt(x), fmt(y + h - ry),
        fmt(y + ry), fmt(rx), fmt(ry), fmt(x + rx), fmt(y))


def _translate(transform):
    if not transform:
        return 0.0, 0.0
    m = re.match(r"\s*translate\(\s*([-0-9.]+)(?:[\s,]+([-0-9.]+))?\s*\)\s*$", transform)
    if not m:
        raise ValueError("unsupported transform: %r" % transform)
    return float(m.group(1)), float(m.group(2) or 0.0)


def _local(tag):
    return tag.split("}")[-1]


def _num(el, name, default=0.0):
    v = el.get(name)
    return default if v is None else float(v)


def parse_svg(path):
    """Return (viewBox, elements). Each element: {d, fill, stroke, width, tx, ty}."""
    tree = ET.parse(str(path))
    root = tree.getroot()
    vb = root.get("viewBox") or "0 0 24 24"
    view_box = [float(x) for x in vb.replace(",", " ").split()]
    if len(view_box) != 4:
        raise ValueError("%s: bad viewBox %r" % (path, vb))
    base = {
        "fill": root.get("fill", "none"),
        "stroke": root.get("stroke", "none"),
        "stroke-width": root.get("stroke-width", str(DEFAULT_UI_STROKE_W)),
    }
    out = []

    def walk(el, style, tx, ty):
        tag = _local(el.tag)
        st = dict(style)
        for k in ("fill", "stroke", "stroke-width"):
            if el.get(k) is not None:
                st[k] = el.get(k)
        dx, dy = _translate(el.get("transform"))
        tx += dx
        ty += dy
        if tag in ("svg", "g"):
            for child in el:
                walk(child, st, tx, ty)
            return
        if tag == "path":
            d = el.get("d", "").strip()
        elif tag == "circle":
            d = _circle_d(_num(el, "cx"), _num(el, "cy"), _num(el, "r"), _num(el, "r"))
        elif tag == "ellipse":
            d = _circle_d(_num(el, "cx"), _num(el, "cy"), _num(el, "rx"), _num(el, "ry"))
        elif tag == "line":
            d = _line_d(_num(el, "x1"), _num(el, "y1"), _num(el, "x2"), _num(el, "y2"))
        elif tag == "rect":
            w, h = _num(el, "width"), _num(el, "height")
            rx = el.get("rx")
            ry = el.get("ry")
            rx = _num(el, "rx") if rx is not None else (_num(el, "ry") if ry is not None else 0.0)
            ry = _num(el, "ry") if ry is not None else rx
            d = _rect_d(_num(el, "x"), _num(el, "y"), w, h, rx, ry)
        else:
            raise ValueError("%s: unsupported SVG element <%s>" % (path, tag))
        if not d:
            return
        out.append({
            "d": d,
            "fill": st["fill"],
            "stroke": st["stroke"],
            "width": float(st["stroke-width"]) if st["stroke-width"] not in ("none", None) else 0.0,
            "tx": tx,
            "ty": ty,
        })

    walk(root, base, 0.0, 0.0)
    return view_box, out


def load_ui_icons():
    icons = {}
    for f in sorted(SVG_UI.glob("*.svg")):
        _vb, elems = parse_svg(f)
        parts = []
        for e in elems:
            if e["stroke"] in ("none", None):
                raise ValueError("%s: UI icons must be stroke-only (found fill-only shape)" % f.name)
            if e["fill"] != "none":
                raise ValueError("%s: UI icons must use fill=none" % f.name)
            parts.append(" ".join(e["d"].split()))
        icons[f.stem] = " ".join(parts)
    if not icons:
        raise SystemExit("no UI icons found in %s" % SVG_UI)
    return icons


def write_path_icons(icons):
    names = sorted(icons)
    lines = []
    lines.append("package org.itv.ui;")
    lines.append("")
    lines.append("import android.content.Context;")
    lines.append("")
    lines.append("/**")
    lines.append(" * GENERATED by android/build/gen_icons.py from design/icons/ui/*.svg — do not edit.")
    lines.append(" * SVG path data (24x24 viewBox, stroke %.2f, round caps/joins) drawn through" % DEFAULT_UI_STROKE_W)
    lines.append(" * IconView + SvgPathParser. PRD §9: Path self-drawing instead of VectorDrawable.")
    lines.append(" */")
    lines.append("public final class PathIcons {")
    lines.append("    public static final int VIEWBOX = 24;")
    lines.append("    public static final float STROKE_WIDTH = %sf;" % fmt(DEFAULT_UI_STROKE_W))
    lines.append("")
    lines.append("    private static final String[] NAMES = {")
    for n in names:
        lines.append('            "%s",' % n)
    lines.append("    };")
    lines.append("")
    lines.append("    private static final String[] DATA = {")
    for n in names:
        lines.append('            "%s",' % icons[n].replace("\\", "\\\\").replace('"', '\\"'))
    lines.append("    };")
    lines.append("")
    lines.append("    private PathIcons() {")
    lines.append("    }")
    lines.append("")
    lines.append("    /** Path data for an icon name, or null when the name is unknown. */")
    lines.append("    public static String data(String name) {")
    lines.append("        for (int i = 0; i < NAMES.length; i++) {")
    lines.append("            if (NAMES[i].equals(name)) {")
    lines.append("                return DATA[i];")
    lines.append("            }")
    lines.append("        }")
    lines.append("        return null;")
    lines.append("    }")
    lines.append("")
    lines.append("    public static String[] names() {")
    lines.append("        return NAMES.clone();")
    lines.append("    }")
    lines.append("")
    lines.append("    /** Convenience factory: a tinted path-drawn icon of sizeDp x sizeDp. */")
    lines.append("    public static IconView view(Context c, String name, float sizeDp, int color) {")
    lines.append("        return new IconView(c, name, sizeDp, color);")
    lines.append("    }")
    lines.append("}")
    lines.append("")
    PATH_ICONS.parent.mkdir(parents=True, exist_ok=True)
    PATH_ICONS.write_text("\n".join(lines), encoding="utf-8")


def find_jdk_bin():
    jh = os.environ.get("JAVA_HOME")
    if jh and (Path(jh) / "bin" / "javac").is_file():
        return Path(jh) / "bin"
    for cand in sorted(Path("/home/user/toolchain").glob("jdk-*")):
        if (cand / "bin" / "javac").is_file():
            return cand / "bin"
    javac = shutil.which("javac")
    if javac:
        return Path(javac).parent
    raise SystemExit("javac not found for PNG rasterization; set JAVA_HOME")


def build_app_icon_specs(cfg):
    """Return one spec block per SVG launcher icon: all FILL lines, then per-density ICON+STROKE lines."""
    icon_cache = {}
    blocks = []
    for app in cfg["apps"]:
        key = app.get("icon")
        if not key:
            raise SystemExit("apps.json: app %s has no \"icon\" key" % app["id"])
        svg = SVG_APP / (key + ".svg")
        if not svg.is_file():
            raise SystemExit("missing launcher icon source: %s" % svg)
        if key not in icon_cache:
            icon_cache[key] = parse_svg(svg)
            fills = []
            strokes = []
            for e in icon_cache[key][1]:
                if e["fill"] not in ("none", None):
                    color = e["fill"]
                    if not color.startswith("#") or len(color) != 7:
                        raise SystemExit("%s: concrete #RRGGBB fill required, got %r" % (svg.name, color))
                    fills.append("FILL\t%s\t%s\t%s\t%s" % (fmt(e["tx"]), fmt(e["ty"]), color, e["d"]))
                if e["stroke"] not in ("none", None):
                    color = e["stroke"]
                    if not color.startswith("#") or len(color) != 7:
                        raise SystemExit("%s: concrete #RRGGBB stroke required, got %r" % (svg.name, color))
                    strokes.append("STROKE\t%s\t%s\t%s\t%s\t%s" % (
                        fmt(e["tx"]), fmt(e["ty"]), color, fmt(e["width"]), e["d"]))
            module = APPS_ROOT / app["module"]
            lines = []
            for density, size in DENSITIES.items():
                out = module / "res" / ("mipmap-" + density) / "ic_launcher.png"
                lines.extend(fills)
                lines.extend(strokes)
                lines.append("ICON\t%s\t%d\t%s" % (fmt(icon_cache[key][0][2]), size, out))
            blocks.append("\n".join(lines) + "\n")
    return blocks


def rasterize(spec_blocks):
    jdk = find_jdk_bin()
    work = Path(tempfile.mkdtemp(prefix="itv_svg_"))
    try:
        classes = work / "classes"
        classes.mkdir()
        subprocess.run([str(jdk / "javac"), "--release", "8", "-encoding", "UTF-8", "-nowarn",
                        "-d", str(classes), str(PARSER_SRC), str(RASTER_SRC)], check=True)
        spec_file = work / "spec.tsv"
        spec_file.write_text("".join(spec_blocks), encoding="utf-8")
        subprocess.run([str(jdk / "java"), "-Djava.awt.headless=true", "-cp", str(classes),
                        "SvgRaster", str(spec_file)], check=True)
    finally:
        shutil.rmtree(work, ignore_errors=True)


def main():
    icons = load_ui_icons()
    write_path_icons(icons)
    print("generated PathIcons.java: %d ui icons" % len(icons))

    cfg = json.loads((ROOT / "android" / "build" / "apps.json").read_text(encoding="utf-8"))
    specs = build_app_icon_specs(cfg)
    rasterize(specs)
    print("generated launcher icons: %d apps x %d densities" % (len(cfg["apps"]), len(DENSITIES)))


if __name__ == "__main__":
    main()