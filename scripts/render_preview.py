#!/usr/bin/env python3
"""Render the ITV UI design preview screens (1920x1080, TV, 240dpi => 1dp = 1.5px, 5% overscan).

This is a *source-faithful HTML replica* of the programmatic Android views (ITVUi + Activities):
tokens, dp/sp sizes, paddings, radii, copy strings and tile colours are taken from the Java
sources (Itv.java, HomeActivity, SettingsActivity, SectionActivity, StoreActivity, OtaActivity,
DiagActivity, MainActivity, SetupActivity, NoSignalView, Osd, StateView, SettingRow, SettingTile,
CardPoster, CardBanner, AppIconView, FocusFrame). Sample data (clock time, device values) is
illustrative; real device screenshots must be taken on an Android build.

Why not a device screenshot: the cloud host has no /dev/kvm, so an Android emulator cannot run.
The replica exists to verify visual consistency (tokens, hierarchy, focus ring, icon alignment)
and is clearly labelled as a render preview wherever it is shown.

Usage: python3 scripts/render_preview.py [--no-shots]
Outputs: design/preview/pages.html, design/preview/shots/<id>.png, design/preview/overview.png
"""
import argparse
import base64
import html
import json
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

# Tokens == Itv.java constants (liquid-glass theme)
BG = "#08080E"            # COLOR_BASE backdrop ink
GLASS_SOFT = "rgba(0,0,0,0.22)"
TEXT = "#F5F5F7"
TEXT2 = "#B6B6C4"         # lifted so secondary text stays >= 4.5:1 on frosted glass
ACCENT = "#3D8BFF"
FOCUS = "#FFFFFF"
ERROR = "#FF5A5A"
BLOBS = [((61, 111, 255), 0.26, "14% 2%", "1200px 1100px"),
         ((122, 61, 255), 0.20, "96% 20%", "1000px 950px"),
         ((31, 182, 176), 0.16, "62% 106%", "1300px 1200px")]
TILE_COLORS = [0xFF1E3A5F, 0xFF3B2F63, 0xFF1F4E46, 0xFF5A3A22, 0xFF4A2840, 0xFF2A3F5A,
               0xFF3F4A22, 0xFF502D2D, 0xFF1D4652, 0xFF45355B, 0xFF2F4B3A, 0xFF55462A]

# Labels from res/values/strings.xml; modules that appear in the Launcher (own package excluded)
# Same order as AppRepository.CURATED (the order the launcher falls back to before any usage).
APPS = [
    ("升级", "Ota", "org.itv.ota", "ota"),
    ("商店", "Store", "org.itv.store", "store"),
    ("设置", "Settings", "org.itv.settings", "settings"),
    ("维护", "Maintainer", "org.itv.maintainer", "maintainer"),
    ("诊断", "Diag", "org.itv.diag", "diag"),
    ("向导", "Setup", "org.itv.setup", "setup"),
]
FOCUS_TEXT = "#E6E6F0"
APP_ICON = {a[2]: APPS_ROOT / a[1] / "res" / "mipmap-xxxhdpi" / "ic_launcher.png" for a in APPS}


def app_icon_url(pkg):
    """Path relative to design/preview/pages.html so the preview stays portable."""
    return "../../android/packages/apps/ITV/%s/res/mipmap-xxxhdpi/ic_launcher.png" % {
        a[2]: a[1] for a in APPS}[pkg]


def dp(v):
    return int(round(v * SCALE))


def hex_rgb(c):
    c = c.lstrip("#")
    return int(c[0:2], 16), int(c[2:4], 16), int(c[4:6], 16)


def rgb_hex(r, g, b):
    return "#%02X%02X%02X" % (int(round(r)), int(round(g)), int(round(b)))


def blend(base_hex, over_hex, ratio):
    br, bg, bb = hex_rgb(base_hex)
    orr, og, ob = hex_rgb(over_hex)
    return rgb_hex(br * (1 - ratio) + orr * ratio, bg * (1 - ratio) + og * ratio, bb * (1 - ratio) + ob * ratio)


def java_hash(s):
    h = 0
    for ch in s:
        h = (31 * h + ord(ch)) & 0xFFFFFFFF
    if h >= 2 ** 31:
        h -= 2 ** 32
    return h


def tile_color(pkg):
    return "#%06X" % (TILE_COLORS[abs(java_hash(pkg)) % 12] & 0xFFFFFF)


def icon(name, size_dp, color):
    svg = (UI_ICONS / (name + ".svg")).read_text(encoding="utf-8")
    svg = svg.replace('viewBox="0 0 24 24" fill="none" stroke="currentColor"', 'viewBox="0 0 24 24" fill="none" stroke="%s"' % color)
    svg = svg.replace("<svg ", '<svg width="%d" height="%d" style="display:block;flex:none" ' % (dp(size_dp), dp(size_dp)), 1)
    return svg.strip()


def icon_px(name, px, color):
    svg = (UI_ICONS / (name + ".svg")).read_text(encoding="utf-8")
    svg = svg.replace('viewBox="0 0 24 24" fill="none" stroke="currentColor"', 'viewBox="0 0 24 24" fill="none" stroke="%s"' % color)
    svg = svg.replace("<svg ", '<svg width="%d" height="%d" style="display:block;flex:none" ' % (px, px), 1)
    return svg.strip()


AMBIENT = ("radial-gradient(%(s1)s at %(p1)s, rgba(%(r1)d,%(g1)d,%(b1)d,%(a1)s), rgba(%(r1)d,%(g1)d,%(b1)d,0) 68%%)" % {
    "s1": BLOBS[0][3], "p1": BLOBS[0][2], "r1": BLOBS[0][0][0], "g1": BLOBS[0][0][1], "b1": BLOBS[0][0][2], "a1": BLOBS[0][1]}
    + "," + ("radial-gradient(%(s2)s at %(p2)s, rgba(%(r2)d,%(g2)d,%(b2)d,%(a2)s), rgba(%(r2)d,%(g2)d,%(b2)d,0) 68%%)" % {
    "s2": BLOBS[1][3], "p2": BLOBS[1][2], "r2": BLOBS[1][0][0], "g2": BLOBS[1][0][1], "b2": BLOBS[1][0][2], "a2": BLOBS[1][1]})
    + "," + ("radial-gradient(%(s3)s at %(p3)s, rgba(%(r3)d,%(g3)d,%(b3)d,%(a3)s), rgba(%(r3)d,%(g3)d,%(b3)d,0) 66%%)" % {
    "s3": BLOBS[2][3], "p3": BLOBS[2][2], "r3": BLOBS[2][0][0], "g3": BLOBS[2][0][1], "b3": BLOBS[2][0][2], "a3": BLOBS[2][1]}))

# Liquid-glass surface: frosted translucent fill + 1dp specular edge + top inner highlight.
# (Android API 28 has no RenderEffect backdrop blur: the device build uses the same fill/edge/
#  sheen but relies on the ambient blobs showing through; the preview adds backdrop-filter.)
GLASS = ("background:linear-gradient(180deg,rgba(255,255,255,0.14),rgba(255,255,255,0.04));"
         "border:1.5px solid rgba(255,255,255,0.16);"
         "backdrop-filter:blur(22px) saturate(140%);-webkit-backdrop-filter:blur(22px) saturate(140%);"
         "box-shadow:inset 0 1.5px 0 rgba(255,255,255,0.22);")
GLASS_FOCUS = ("background:linear-gradient(180deg,rgba(61,139,255,0.40),rgba(61,139,255,0.26));"
               "border-color:rgba(255,255,255,0.55);"
               "box-shadow:inset 0 1.5px 0 rgba(255,255,255,0.45);")

# CSS templates: @GLASS@ / @GLASS_FOCUS@ / @AMBIENT@ / @FOCUS_TEXT@ / @TEXT@ / @TEXT2@ / @ACCENT@ / @BG@ / @SOFT@
CSS = """
*{box-sizing:border-box}
html,body{margin:0;padding:0;background:#000;font-family:"Noto Sans CJK SC","Noto Sans",sans-serif;
  color:@TEXT@;-webkit-font-smoothing:antialiased}
.screen{position:relative;width:1920px;height:1080px;background:@BG@;overflow:hidden;display:none}
.screen::before{content:"";position:absolute;inset:0;pointer-events:none;background:@AMBIENT@}
.screen.on{display:block}
.safe{position:absolute;left:96px;right:96px;top:54px;bottom:54px;display:flex;flex-direction:column}
.scrollpad-settings{padding:42px 72px 42px 72px}
.titlerow{display:flex;align-items:center}
.titlerow .t{font-size:42px;font-weight:700;line-height:1.1}
.sub{font-size:21px;color:@TEXT2@;line-height:1.1}
.body{font-size:21px;line-height:1.1}
.caption{font-size:18px;line-height:1.1}
.spacer{flex:1}
/* Focus frame: scale + 8dp lift glow, NO outline (Android TV scale/glow indication).
   --fs: 1.10 cards & app tiles, 1.06 chips/tiles, 1.02 full-width rows; 180ms standard easing. */
.ff{position:relative;display:flex;transform-origin:50% 50%;transition:transform 180ms cubic-bezier(.4,0,.2,1),box-shadow 180ms cubic-bezier(.4,0,.2,1)}
.ff.focused{transform:scale(var(--fs,1.10));z-index:5;box-shadow:0 18px 44px rgba(0,0,0,0.55)}
.ff.srow-wrap{width:100%}.ff.srow-wrap.focused{--fs:1.02}
/* Home */
.home{padding:12px 36px 12px 36px;display:flex;flex-direction:column}
.clockbar{display:flex;align-items:center;height:54px;flex:none;padding:0 15px}
.clock{font-size:42px;font-weight:700;line-height:1.1;letter-spacing:0.5px}
.date{font-size:21px;color:@TEXT2@;margin-left:21px;line-height:1.1}
.netbox{display:flex;align-items:center;margin-right:24px}
.nettext{font-size:21px;color:@TEXT2@;margin-left:9px;line-height:1.1}
.chip{display:flex;align-items:center;border-radius:18px;padding:12px 21px 12px 24px;@GLASS@}
.chip.focused-raw{@GLASS_FOCUS@}
.chip .lbl{font-size:21px;font-weight:700;margin-left:12px;line-height:1.1}
/* Shelves: title 18sp bold (left inset 12dp) + 10dp pad row; card gaps 20dp, tile gaps 16dp */
.rowhead{font-size:27px;font-weight:700;line-height:1.1;margin:0 0 6px 18px}
.row{display:flex;padding:15px;flex:none}
.poster{flex:none;width:360px;height:210px;border-radius:30px;padding:18px 21px 21px 21px;display:flex;flex-direction:column;
  box-sizing:border-box;border:1.5px solid rgba(255,255,255,0.16);
  backdrop-filter:blur(24px) saturate(145%);-webkit-backdrop-filter:blur(24px) saturate(145%);
  box-shadow:inset 0 1.5px 0 rgba(255,255,255,0.22)}
.poster .ptop{display:flex;align-items:flex-start}
.poster .pico{width:78px;height:78px;display:block;flex:none}
.poster .pico-blank{width:78px;height:78px;border-radius:21px;background:@SOFT@;border:1.5px solid rgba(255,255,255,0.16);display:flex;align-items:center;justify-content:center}
.poster .badge{margin-left:auto;font-size:18px;font-weight:700;background:rgba(255,255,255,0.16);border:1.5px solid rgba(255,255,255,0.18);
  border-radius:15px;padding:6px 13px 5px 13px;line-height:1.1}
.poster .pt{font-size:27px;font-weight:700;line-height:1.1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.ff.focused .poster{border-color:rgba(255,255,255,0.55);filter:brightness(1.12) saturate(1.12);
  box-shadow:inset 0 1.5px 0 rgba(255,255,255,0.45)}
.approw{display:flex;padding:15px}
.appitem{display:flex;flex-direction:column;align-items:center;padding:9px;width:168px}
.appitem img,.appitem .glyph{width:120px;height:120px;border-radius:30px;display:block}
.appitem .glyph{background:@SOFT@;border:1.5px solid rgba(255,255,255,0.16);display:flex;align-items:center;justify-content:center}
.appitem .al{font-size:18px;line-height:1.1;margin-top:9px;max-width:150px;white-space:nowrap;overflow:hidden;
  text-overflow:ellipsis;text-align:center;color:@TEXT2@}
.appitem.on .al{color:@TEXT@}
.appitem.on{@GLASS@border-radius:27px}
/* Settings tiles (icon + name only) */
.grid2{display:flex;flex-wrap:wrap;gap:21px}
.tile{flex:1 1 calc(50% - 11px);min-height:138px;border-radius:30px;@GLASS@
  display:flex;align-items:center;padding:27px 33px}
.tile.focused{@GLASS_FOCUS@transform:scale(1.06);box-shadow:inset 0 1.5px 0 rgba(255,255,255,0.45),0 18px 40px rgba(0,0,0,0.55);z-index:2}
.tile .ibox{width:66px;height:66px;border-radius:18px;background:@SOFT@;border:1.5px solid rgba(255,255,255,0.14);display:flex;align-items:center;justify-content:center;margin-right:27px;flex:none}
.tile.focused .ibox{background:#3D8BFF;border-color:rgba(255,255,255,0.4)}
.tile .tt{font-size:30px;font-weight:700;line-height:1.1}
/* Setting rows */
.srow{display:flex;align-items:center;border-radius:24px;padding:18px 24px 18px 30px;@GLASS@}
.srow.focused{@GLASS_FOCUS@transform:scale(1.02);box-shadow:inset 0 1.5px 0 rgba(255,255,255,0.45),0 14px 34px rgba(0,0,0,0.5);z-index:2}
.srow.focused .ss,.srow.focused .sv{color:@FOCUS_TEXT@}
.srow.static{transform:none}
.srow .itext{flex:1;min-width:0}
.srow .top{display:flex;align-items:center}
.srow .st{flex:1;font-size:27px;line-height:1.1}
.srow .sv{font-size:21px;color:@TEXT2@;line-height:1.1;margin-left:12px;white-space:nowrap}
.srow .ss{font-size:18px;color:@TEXT2@;line-height:1.1;margin-top:6px}
.srow .chev{margin-left:12px;display:flex}
.srow .ifocus{width:57px;height:57px;border-radius:15px;background:@SOFT@;border:1.5px solid rgba(255,255,255,0.14);display:flex;align-items:center;justify-content:center;margin-right:24px;flex:none}
/* Empty / states */
.statewrap{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center}
.stitle{font-size:42px;font-weight:700;line-height:1.1}
.shint{font-size:21px;color:@TEXT2@;line-height:1.1;margin-top:15px}
.retry{margin-top:30px;background:#3D8BFF;color:@BG@;font-size:27px;font-weight:700;border-radius:18px;padding:18px 36px;line-height:1.1}
.retry.focused{background:#FFFFFF;color:@BG@;transform:scale(1.06);box-shadow:0 18px 40px rgba(0,0,0,0.55)}
.grid2g{display:flex;flex-wrap:wrap;margin:0 -15px}
.grid2g > div{width:50%;padding:0 15px 24px 15px}
/* OSD */
.dim{position:absolute;inset:0;background:rgba(0,0,0,0.45);backdrop-filter:blur(3px)}
.volpanel{position:absolute;left:50%;bottom:72px;transform:translateX(-50%);width:720px;border-radius:28px;padding:27px 36px;@GLASS@}
.volpanel .vl{font-size:27px;font-weight:700;line-height:1.1}
.segs{display:flex;gap:9px;margin-top:18px}
.segs div{flex:1;height:15px;border-radius:4.5px}
.toasts{position:absolute;top:132px;right:48px;display:flex;flex-direction:column;align-items:flex-end;gap:12px}
.toast{border-radius:20px;padding:18px 27px;font-size:21px;max-width:540px;line-height:1.1;@GLASS@}
/* Steps */
.stephead{font-size:21px;color:@ACCENT@;font-weight:700;line-height:1.1}
/* Spin */
.spin{width:60px;height:60px;border-radius:50%;border:6px solid rgba(255,255,255,0.16);border-top-color:@ACCENT@;margin-bottom:24px}
"""
for _k, _v in (("@BG@", BG), ("@GLASS_FOCUS@", GLASS_FOCUS), ("@GLASS@", GLASS), ("@AMBIENT@", AMBIENT),
               ("@FOCUS_TEXT@", FOCUS_TEXT), ("@TEXT2@", TEXT2), ("@TEXT@", TEXT), ("@ACCENT@", ACCENT),
               ("@SOFT@", GLASS_SOFT)):
    CSS = CSS.replace(_k, _v)


# ---------------------------------------------------------------- helpers
def ff(inner, focused=False, extra_style="", scale=None):
    st = extra_style
    if scale:
        st = "--fs:%s;%s" % (scale, st)
    return '<div class="ff%s" style="%s">%s</div>' % (" focused" if focused else "", st, inner)


def setting_row(icon_name, title, subtitle, value, focused=False):
    icon_box = ""
    if icon_name:
        icon_box = '<div class="ifocus">%s</div>' % icon(icon_name, 22, ACCENT)
    sub = '<div class="ss">%s</div>' % html.escape(subtitle) if subtitle else ""
    val = '<div class="sv">%s</div>' % html.escape(value) if value else ""
    chev_color = TEXT if focused else TEXT2
    return ('<div class="srow%s">%s<div class="itext"><div class="top"><div class="st">%s</div>%s</div>%s</div>'
            '<div class="chev">%s</div></div>') % (
        " focused" if focused else "", icon_box, html.escape(title), val, sub,
        icon_px("chevron-right", dp(18), chev_color))


def rgba(hex_color, alpha):
    r, g, b = hex_rgb(hex_color)
    return "rgba(%d,%d,%d,%.2f)" % (r, g, b, alpha)


def tile(icon_name, title, focused=False):
    return ('<div class="tile%s"><div class="ibox">%s</div><div class="tt">%s</div></div>') % (
        " focused" if focused else "", icon(icon_name, 24, TEXT if focused else ACCENT),
        html.escape(title))


def poster(label, badge, color, pkg=None, focused=False):
    """Wide 240x140dp tinted liquid-glass card: icon top-left, glass badge top-right, title bottom."""
    top = blend(color, "#FFFFFF", 0.06)
    bottom = blend(color, "#000000", 0.72)
    if pkg:
        ic = '<img class="pico" src="%s" alt="">' % app_icon_url(pkg)
    else:
        ic = '<div class="pico-blank">%s</div>' % icon_px("apps", dp(26), TEXT)
    inner = ('<div class="poster" style="background:linear-gradient(180deg,%s 0%%,%s 100%%)">'
             '<div class="ptop">%s<div class="badge">%s</div></div><div class="spacer"></div>'
             '<div class="pt">%s</div></div>') % (
        rgba(top, 0.74), rgba(bottom, 0.80), ic, html.escape(badge), html.escape(label))
    return ff(inner, focused) + '<div style="width:30px;flex:none"></div>'


def tile_html(label, pkg=None, focused=False, gap_px=24):
    if pkg:
        ic = '<img src="%s" alt="">' % app_icon_url(pkg)
    else:
        ic = '<div class="glyph">%s</div>' % icon("apps", 36, ACCENT)
    inner = '<div class="appitem%s">%s<div class="al">%s</div></div>' % (" on" if focused else "", ic, html.escape(label))
    return ff(inner, focused) + '<div style="width:%dpx;flex:none"></div>' % gap_px


def app_item(label, pkg, focused=False, gap_px=24):
    img = app_icon_url(pkg)
    inner = '<div class="appitem%s"><img src="%s" alt=""><div class="al">%s</div></div>' % (
        " on" if focused else "", img, html.escape(label))
    return ff(inner, focused) + '<div style="width:%dpx;flex:none"></div>' % gap_px


def clock_bar(focus_chip=False, online=True):
    net_color = TEXT2 if online else ERROR
    net_icon = "network" if online else "wifi-off"
    chip = '<div class="chip%s">%s<div class="lbl">信号源</div></div>' % (
        " focused-raw" if focus_chip else "", icon("source", 18, TEXT))
    chip_wrapped = ff(chip, focus_chip, scale="1.06")
    return ('<div class="clockbar"><div class="clock">21:42</div><div class="date">12月25日 星期五</div>'
            '<div class="spacer"></div><div class="netbox">%s<div class="nettext" style="color:%s">%s</div></div>%s</div>') % (
        icon(net_icon, 16, net_color), net_color, "已联网" if online else "离线", chip_wrapped)


# ---------------------------------------------------------------- screens
SCREENS = []


def add(sid, label, body, note=""):
    SCREENS.append((sid, label, body, note))


# 1-3. Home (T1/T2): clock bar + 常用应用 + 推荐 + 应用 (three shelves, one screen, no banner)
def home_body(focus_freq_idx=None, focus_poster_idx=None, focus_app_idx=None, focus_chip=False):
    freq = "".join(tile_html(a[0], a[2], focused=(i == focus_freq_idx)) for i, a in enumerate(APPS))
    freq += tile_html("全部应用", None, focused=False)
    posters_html = "".join(poster(a[0], "系统", tile_color(a[2]), a[2], focused=(i == focus_poster_idx))
                           for i, a in enumerate(APPS[:5]))
    apps_html = "".join(app_item(a[0], a[2], focused=(i == focus_app_idx)) for i, a in enumerate(APPS))
    return """
<div class="safe"><div class="home">
  %s
  <div style="height:15px"></div>
  <div class="rowhead">常用应用</div>
  <div class="row">%s</div>
  <div class="rowhead" style="margin-top:6px">推荐</div>
  <div class="row">%s</div>
  <div class="rowhead" style="margin-top:6px">应用</div>
  <div class="row">%s</div>
</div></div>
""" % (clock_bar(focus_chip=focus_chip), freq, posters_html, apps_html)


add("home", "桌面（T1/T2）· 初始焦点在常用应用第 1 项（1.10 放大 + 抬升，无描边）", home_body(focus_freq_idx=0), "默认焦点：常用应用第一个")
add("home-apps", "桌面（T1/T2）· 推荐卡片焦点（液态玻璃 + 图标 + 标题）", home_body(focus_poster_idx=1), "推荐卡 240x140dp 染色玻璃，间距 20dp，末位露边")
add("home-compact", "桌面（T3/T4 紧凑版）· 4 列大图标，无货架", """
<div class="safe"><div class="home">
  %s
  <div style="height:18px"></div>
  <div style="display:flex;flex-wrap:wrap">%s</div>
</div></div>
""" % (clock_bar(), "".join(ff('<div class="appitem%s" style="width:100%%">%s<div class="al">%s</div></div>' % (
    " on" if i == 0 else "", ('<img src="%s" alt="">' % app_icon_url(a[2])), html.escape(a[0])),
    focused=(i == 0), scale="1.06", extra_style="width:25%;padding:12px 0 9px 0;justify-content:flex-start")
    for i, a in enumerate(APPS))), "T3/T4 降级：仅应用网格 + 时钟条")

# 4. Settings hub — 2x4 icon tile grid
SECTIONS = [("network", "网络"), ("display", "显示"), ("sound", "声音"), ("storage", "存储"),
            ("apps", "应用"), ("system", "系统"), ("remote", "遥控"), ("developer", "开发者")]
tiles_html = "".join(tile(s[0], s[1], focused=(i == 0)) for i, s in enumerate(SECTIONS))
add("settings", "设置中心 · 2 列液态玻璃磁贴（图标 + 名称）", """
<div class="safe"><div class="col scrollpad-settings">
  <div class="titlerow" style="margin-bottom:30px">%s<div class="t" style="margin-left:15px">设置</div></div>
  <div class="grid2">%s</div>
</div></div>
""" % (icon("gear", 28, ACCENT), tiles_html), "8 个分区一屏可扫读，图标用 Path 自绘")

# 5. Settings section (display) — first row focused
rows = [("显示模式", "按 OK 切换，仅列出设备报告的模式", "1920x1080p60"),
        ("HDR", "由屏幕与解码器协商（只读）", "HDR10, HLG"),
        ("过扫描校正", "0 / 3 / 5 / 8%", "5%"),
        ("屏保", "无操作后进入纯黑屏保", "5 分钟")]
rows_html = "".join(setting_row(None, t, s, v, focused=(i == 0)) + '<div style="height:15px"></div>' for i, (t, s, v) in enumerate(rows))
add("settings-display", "设置 › 显示 · 行焦点 + 图标 chevron", """
<div class="safe"><div class="col scrollpad-settings">
  <div class="t" style="font-size:42px;font-weight:700;margin-bottom:24px">显示</div>
  %s
</div></div>
""" % rows_html, "SectionActivity.buildDisplay 行（值来自 probe）")

# 6. Store — actual empty state (0 verified entries) with import row
add("store", "商店 · 当前真实状态（0 款已校验）", """
<div class="safe"><div class="col scrollpad-settings" style="padding-top:42px">
  <div class="titlerow" style="margin-bottom:12px">%s<div class="t" style="margin-left:15px">商店</div></div>
  <div class="sub" style="margin-top:9px">无广告 · 无账号 · 已校验 0 款 · 目录时间 2026-12-24T17:12:57Z</div>
  <div style="margin-top:54px">%s</div>
  <div class="t" style="font-size:42px;font-weight:700;margin-top:21px">商店暂无可用应用</div>
  <div class="body" style="color:#B6B6C4;margin-top:15px;line-height:1.35">目录签名有效，但还没有通过 SHA-256 与证书校验上架的应用；可通过 U 盘导入已签名目录。</div>
  <div style="height:36px"></div>
  %s
</div></div>
""" % (icon("bag", 28, ACCENT), icon("inbox", 40, TEXT2), setting_row(None, "从 U 盘导入目录", "选择目录包 zip（含 catalog.json + catalog.sig）", "", focused=True)), "空态 + 导入入口（修复了空态被 showReady 覆盖的问题）")

# 7. Store — populated layout preview (when entries are verified)
catalog = json.loads((ROOT / "store" / "catalog.json").read_text(encoding="utf-8"))
CAT_LABEL = {"media": "影视媒体", "tools": "工具", "game": "游戏", "music": "音乐", "read": "阅读", "eff": "效率"}


def store_row(title, apps):
    ps = "".join(poster(a["name"], CAT_LABEL.get(a["category"], a["category"]),
                        tile_color(a["package"])) for a in apps)
    return '<div style="height:12px"></div><div class="rowhead">%s</div><div class="row">%s</div>' % (html.escape(title), ps)


media = [a for a in catalog["apps"] if a["category"] == "media"][:6]
populated = store_row("精选", catalog["apps"][:6]) + store_row("必备", catalog["apps"][6:12])
add("store-list", "商店 · 有已校验应用时的布局（源码布局预览）", """
<div class="safe"><div class="col scrollpad-settings" style="padding-top:42px">
  <div class="titlerow" style="margin-bottom:12px">%s<div class="t" style="margin-left:15px">商店</div></div>
  <div class="sub" style="margin-top:9px">无广告 · 无账号 · 已校验 24 款 · 目录时间 2026-12-24T17:12:57Z</div>
  %s
</div></div>
""" % (icon("bag", 28, ACCENT), populated), "当前目录 24 款全部 verified:false，此屏仅验证布局；海报名称取自真实 catalog")

# 8. OTA
ota_rows = (setting_row(None, "当前版本", "", "ITV OS 5.0.0 (50000) · Android 11") + '<div style="height:12px"></div>' +
            setting_row(None, "回滚索引", "", "1") + '<div style="height:12px"></div>' +
            setting_row(None, "安全补丁", "", "2026-12-01") + '<div style="height:12px"></div>' +
            setting_row(None, "升级槽位", "", "应用套件：用户确认/静默安装；系统包：Recovery（需系统签名）") + '<div style="height:12px"></div>' +
            setting_row(None, "最近结果", "", "尚未升级"))
add("ota", "系统升级 · 标题图标 + 行图标 + chevron", """
<div class="safe"><div class="col scrollpad-settings">
  <div class="titlerow" style="margin-bottom:15px">%s<div class="t" style="margin-left:15px">系统升级</div></div>
  <div class="body" style="color:#B6B6C4;margin-bottom:21px">校验顺序：SHA-256 → 签名 → rollback_index → 补丁日期；任一失败立即删除升级包。</div>
  %s
  <div style="height:18px"></div>
  %s
  <div style="height:15px"></div>
  %s
</div></div>
""" % (icon("upgrade", 28, ACCENT), ota_rows,
       setting_row("download", "选择升级包", "选择 itv_ota_*.zip（由 itv_ota_pack.py 签名生成）", "按 OK 选择", focused=True),
       setting_row("inbox", "导出升级日志", "记录每次校验的时间与结果码", "/sdcard/Download/itv_ota.log")), "pick 行默认焦点")

# 9. Diag
diag_rows = [("设备", "Amlogic · s905x4 · Android 11 (API 30)", "Tier T1 · 内核 5.4.180"),
             ("解码能力", "h264=true hevc=true av1=false 4k60=true", ""),
             ("显示", "模式 [1920x1080p60] · HDR [hdr10, hlg]", ""),
             ("输入", "TIF=false · CEC=true · HDMI 口 2", ""),
             ("帧耗时采样", "P50 / P95（最近 120 帧）", "14 ms / 31 ms"),
             ("最近导出", "脱敏：MAC/序列号/Android ID 仅保留哈希前 8 位", "itv_diag_20261225.zip")]
diag_html = "".join(setting_row(None, t, s, v) + '<div style="height:15px"></div>' for t, s, v in diag_rows)
add("diag", "诊断 · 设备/能力/采样 + 操作行", """
<div class="safe"><div class="col scrollpad-settings">
  <div class="titlerow" style="margin-bottom:15px">%s<div class="t" style="margin-left:15px">诊断</div></div>
  %s
  <div style="height:3px"></div>
  %s
  <div style="height:15px"></div>
  %s
  <div style="height:15px"></div>
  %s
</div></div>
""" % (icon("pulse", 28, ACCENT), diag_html,
       setting_row("download", "导出诊断包", "zip 目标 ≤3 秒：probe + 日志 + 性能", "", focused=True),
       setting_row("inbox", "查看 itv_probe.json", "完整能力快照（提交 issue 时附上）", ""),
       setting_row(None, "重新采样帧耗时", "约 0.5 秒", "")), "首操作行默认焦点")

# 10. Maintainer
maint_rows = [("守护服务", "START_STICKY，30 秒心跳，60 秒无异常视为启动成功", "运行中"),
              ("启动失败计数", "连续 3 次启动失败 → 尝试回滚到 Recovery", "0"),
              ("最近心跳", "", "21:41:56"),
              ("系统内存", "可用 / 总计", "912 MB / 2048 MB"),
              ("本进程内存 (PSS)", "常驻内存", "18 MB"),
              ("可见服务数", "常驻预算 ≤25（Android 8+ 仅本应用可见）", "1"),
              ("自检结果", "", "4/4 通过（38ms）")]
maint_html = "".join(setting_row(None, t, s, v) + '<div style="height:15px"></div>' for t, s, v in maint_rows)
add("maintainer", "维护与自愈 · 守护状态与操作", """
<div class="safe"><div class="col scrollpad-settings">
  <div class="titlerow" style="margin-bottom:15px">%s<div class="t" style="margin-left:15px">维护与自愈</div></div>
  %s
  <div style="height:15px"></div>
  %s
  <div style="height:15px"></div>
  %s
  <div style="height:15px"></div>
  %s
</div></div>
""" % (icon("shield", 28, ACCENT), maint_html,
       setting_row("pulse", "运行自检", "探针 / 存储 / 预置链 / 服务", "", focused=True),
       setting_row("shield", "启动守护服务", "手动拉起看门狗", ""),
       setting_row("download", "导出日志", "探针 + 本应用日志 zip（目标 ≤3 秒）", "")), "操作行带图标")

# 11. Setup wizard
add("setup", "首启向导 · 步骤 1 / 5", """
<div class="safe" style="padding:54px 84px 54px 84px">
  <div class="stephead">首启向导 · 步骤 1 / 5</div>
  <div style="height:24px"></div>
  <div class="t" style="font-size:42px;font-weight:700">欢迎使用 ITV OS</div>
  <div style="height:27px"></div>
  <div style="font-size:27px;color:@TEXT2@;line-height:1.35">一套代码 · 四家 SoC · 一 SoC 一镜像。首启向导只需 5 步，全部完成约 1 分钟。</div>
  <div style="height:18px"></div>
  <div class="body" style="color:#B6B6C4;line-height:1.35">硬件不支持的选项不会出现在系统中；受限能力会明确标注“需刷机解锁”。</div>
  <div style="height:36px"></div>
  %s
</div>
""" % setting_row(None, "开始设置", "下一步：网络", "", focused=True), "步骤文案 + 行动行")

# 12. No signal
add("no-signal", "无信号页 · NoSignalView", """
<div class="safe"><div class="statewrap" style="background:#000000;margin:-54px -96px;height:1080px">
  %s
  <div class="stitle" style="margin-top:27px">无信号</div>
  <div style="font-size:27px;color:@TEXT2@;margin-top:18px">信号源：HDMI 1</div>
  <div class="shint" style="margin-top:36px">请检查信号线，或按返回键切换信号源</div>
</div></div>
""" % icon("no-signal", 56, TEXT2), "禁止静默黑屏（PRD FR-03）")

# 13. State trio
add("states", "四态组件 · Loading / Empty / Error", """
<div style="position:absolute;inset:0;display:flex">
  <div style="flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;border-right:1px solid #16161C">
    <div class="spin"></div><div style="font-size:27px;color:@TEXT2@">正在准备桌面</div>
  </div>
  <div style="flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;border-right:1px solid #16161C">
    %s<div class="stitle" style="margin-top:21px">没有可显示的应用</div>
    <div class="shint">安装应用后回到桌面即可看到</div>
  </div>
  <div style="flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center">
    %s<div style="font-size:27px;font-weight:700;color:#FF5A5A;margin-top:18px">桌面加载失败：RuntimeException</div>
    <div class="retry focused">重试</div>
  </div>
</div>
""" % (icon("inbox", 40, TEXT2), icon("alert", 36, ERROR)), "StateView：loading / empty(inbox) / error(alert + 重试)")

# 14. OSD (volume + 2 toasts over home)
dim_home = ('%s'
            '<div class="dim"></div>'
            '<div class="toasts"><div class="toast">显示模式：1920x1080p60</div><div class="toast">升级包校验通过：v5.0.0</div></div>'
            '<div class="volpanel"><div class="vl">音量 40</div><div class="segs">%s</div></div>') % (
    home_body(focus_freq_idx=0),
    "".join('<div style="background:%s"></div>' % (ACCENT if i < 4 else "#33333D") for i in range(10)))
add("osd", "OSD · 音量条（480dp/10 段）+ 右上提示卡（≤2）", dim_home, "FR-14")

# 15. Apps grid
cells = []
for i, a in enumerate(APPS):
    cells.append(ff('<div class="appitem" style="width:100%%"><img src="%s" alt=""><div class="al">%s</div></div>' % (
        app_icon_url(a[2]), html.escape(a[0])), focused=(i == 0),
        extra_style="width:25%;padding:12px 0 9px 0;justify-content:flex-start"))
grid_rows = "".join('<div style="display:flex">%s</div>' % "".join(cells[r * 4:(r + 1) * 4]) for r in range(2))
add("apps", "全部应用 · 4 列图标网格（AppsActivity）", """
<div class="safe"><div style="padding:36px 48px 36px 48px">
  <div class="titlerow" style="margin-bottom:24px">%s<div class="t" style="margin-left:15px">全部应用</div></div>
  <div style="display:flex;flex-wrap:wrap">%s</div></div></div>
""" % (icon("apps", 28, ACCENT), "".join(ff('<div class="appitem%s" style="width:100%%">%s<div class="al">%s</div></div>' % (
    " on" if i == 0 else "", ('<img src="%s" alt="">' % app_icon_url(a[2])), html.escape(a[0])),
    focused=(i == 0), scale="1.06", extra_style="width:25%;padding:12px 0 9px 0;justify-content:flex-start")
    for i, a in enumerate(APPS))), "4 列 × N 行，20dp 间距")

# 16. Source list
src_rows = ["HDMI 1", "HDMI 2", "AV", "有线电视"]
src_html = "".join(
    ff('<div class="srow%s static" style="flex:1;margin-bottom:12px;padding:24px 36px">%s<div style="font-size:27px;margin-left:18px">%s</div></div>' % (
        " focused" if i == 0 else "", icon("source", 24, TEXT if i == 0 else TEXT2), html.escape(s)),
       focused=(i == 0), scale="1.02")
    for i, s in enumerate(src_rows))
add("source", "选择信号源 · SourceActivity 列表", """
<div class="safe"><div class="col scrollpad-settings" style="padding:54px 72px 54px 72px">
  <div class="t" style="font-size:42px;font-weight:700;margin-bottom:30px">选择信号源</div>
  %s
</div></div>
""" % src_html, "仅列出设备真实报告的输入源")


def build_pages():
    nav = "".join('<a href="#%s">%s</a>' % (sid, html.escape(label)) for sid, label, _b, _n in SCREENS)
    body = []
    for sid, label, content, note in SCREENS:
        body.append('<section class="screen" id="%s" data-label="%s">%s</section>' % (sid, html.escape(label), content))
    doc = """<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><title>ITV OS UI preview</title><style>%s</style></head>
<body>
<!-- RENDER PREVIEW ONLY: source-faithful HTML replica of the Android views (no emulator available on host).
     Open as pages.html#<screen-id>; scripts/render_preview.py screenshots each screen at 1920x1080. -->
%s
<script>
function show(){var id=decodeURIComponent((location.hash||'').slice(1))||'home';
  var all=document.querySelectorAll('.screen');
  for(var i=0;i<all.length;i++){all[i].classList.toggle('on', all[i].id===id);}}
window.addEventListener('hashchange', show); show();
</script>
</body></html>
""" % (CSS, "\n".join(body))
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    PAGES.write_text(doc, encoding="utf-8")


def find_chromium():
    import shutil
    for name in ("chromium", "chromium-browser", "google-chrome"):
        p = shutil.which(name)
        if p:
            return p
    raise SystemExit("chromium not found")


def render_shots():
    SHOTS_DIR.mkdir(parents=True, exist_ok=True)
    chromium = find_chromium()
    for sid, label, _b, _n in SCREENS:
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
    try:
        font = ImageFont.truetype("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc", 17)
    except Exception:
        font = ImageFont.load_default()
    for i, (sid, label, _b, _n) in enumerate(SCREENS):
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
    args = ap.parse_args()
    build_pages()
    print("pages -> %s (%d screens)" % (PAGES, len(SCREENS)))
    if not args.no_shots:
        render_shots()
        build_overview()


if __name__ == "__main__":
    main()