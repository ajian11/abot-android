#!/usr/bin/env python3
"""从 SVG 源生成 ABot 安卓图标全套资源。

输入：tools/abot_icon.svg（512x512 画布，透明底，内含 <symbol id="abot">）
输出：
  app/src/main/res/drawable/ic_launcher_foreground.xml   自适应图标前景（矢量，源画布映射到 88/108，内容落在 66dp 安全区内）
  app/src/main/res/drawable/ic_launcher_monochrome.xml   Android 13+ 主题图标（单色）
  app/src/main/res/drawable/ic_launcher_background.xml   自适应图标背景（石墨渐变）
  app/src/main/res/mipmap-{mdpi..xxxhdpi}/ic_launcher.png / ic_launcher_round.png  Android 7.x 老桌面图标
  download/icon-preview.png                              预览图

用法：python3 tools/make_app_icon.py
"""
import re
from io import BytesIO
from pathlib import Path

import cairosvg
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent  # abot-android/
RES = ROOT / "app/src/main/res"
SRC = Path(__file__).resolve().parent / "abot_icon.svg"
CANVAS = 512
ICON_IN_FG = 88 / 108  # 源画布占 108dp 前景的比例
BG_STOPS = [("#1D212B", 0.0), ("#111319", 0.52), ("#08090C", 1.0)]
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
MONO = "#FFFFFFFF"
# SVG objectBoundingBox 渐变方向 (x1,y1,x2,y2)
GRAD_DIR = {"silver": (0, 0, 0, 1), "emerald": (0, 0, 0, 1), "bluePrism": (0, 0, 1, 1), "gloss": (0, 0, 0, 1)}


def argb(hexcolor: str, opacity: float = 1.0) -> str:
    h = hexcolor.lstrip("#")
    return "#%02X%02X%02X%02X" % (round(opacity * 255), int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))


def gradient_xml(indent: str, attr: str, stops, opacity: float, direction, box) -> str:
    x0, y0, x1, y1 = box
    w, h = x1 - x0, y1 - y0
    gx1, gy1, gx2, gy2 = direction
    lines = [
        f'{indent}<aapt:attr name="android:{attr}">',
        f'{indent}  <gradient android:type="linear"'
        f' android:startX="{x0 + gx1 * w:.1f}" android:startY="{y0 + gy1 * h:.1f}"'
        f' android:endX="{x0 + gx2 * w:.1f}" android:endY="{y0 + gy2 * h:.1f}">',
    ]
    for c, o, so in stops:
        lines.append(f'{indent}    <item android:offset="{o}" android:color="{argb(c, opacity * so)}" />')
    lines += [f"{indent}  </gradient>", f"{indent}</aapt:attr>"]
    return "\n".join(lines)


def rough_bbox(d: str):
    """路径粗略包围盒（取所有控制点极值；线性渐变足够）"""
    nums = [float(v) for v in re.findall(r"-?\d+\.?\d*", d)]
    xs, ys = nums[0::2], nums[1::2]
    return min(xs), min(ys), max(xs), max(ys)


def shape_to_path(el: str, tag: str, attrs: dict) -> str:
    if tag == "path":
        return attrs["d"]
    if tag == "rect":
        x, y, w, h, r = (float(attrs[k]) for k in ("x", "y", "width", "height", "rx"))
        return (f"M{x + r} {y} H{x + w - r} A{r} {r} 0 0 1 {x + w} {y + r} V{y + h - r} "
                f"A{r} {r} 0 0 1 {x + w - r} {y + h} H{x + r} A{r} {r} 0 0 1 {x} {y + h - r} "
                f"V{y + r} A{r} {r} 0 0 1 {x + r} {y} Z")
    cx, cy, r = float(attrs["cx"]), float(attrs["cy"]), float(attrs["r"])
    k = 0.5523 * r
    return (f"M{cx + r} {cy} C{cx + r} {cy + k} {cx + k} {cy + r} {cx} {cy + r} "
            f"C{cx - k} {cy + r} {cx - r} {cy + k} {cx - r} {cy} C{cx - r} {cy - k} {cx - k} {cy - r} {cx} {cy - r} "
            f"C{cx + k} {cy - r} {cx + r} {cy - k} {cx + r} {cy} Z")


def paths_xml(body: str, gradients: dict, mono: bool) -> str:
    out = []
    ind = "        "
    for m in re.finditer(r"<(path|rect|circle)\b[^>]*?/>", body):
        tag, el = m.group(1), m.group(0)
        attrs = dict(re.findall(r'([\w-]+)="([^"]*)"', el))
        if mono and attrs.get("fill", "").startswith("url(#gloss"):
            continue  # 单色图不要高光
        d = shape_to_path(el, tag, attrs)
        box = rough_bbox(d)
        simple = [f'android:pathData="{d}"']
        children = []

        fill = attrs.get("fill", "none")
        if fill != "none":
            op = float(attrs.get("opacity", 1))
            g = re.match(r"url\(#([^)]+)\)", fill)
            if mono:
                simple.append(f'android:fillColor="{argb(MONO, op)}"')
            elif g:
                children.append(gradient_xml(ind + "    ", "fillColor", gradients[g.group(1)], op, GRAD_DIR[g.group(1)], box))
            else:
                simple.append(f'android:fillColor="{argb(fill, op)}"')

        stroke = attrs.get("stroke", "none")
        if stroke != "none":
            cap = "round" if attrs.get("stroke-linecap") == "round" else "butt"
            join = "round" if attrs.get("stroke-linejoin") == "round" else "miter"
            simple.append(f'android:strokeWidth="{float(attrs["stroke-width"]):g}" '
                          f'android:strokeLineCap="{cap}" android:strokeLineJoin="{join}"')
            g = re.match(r"url\(#([^)]+)\)", stroke)
            if mono:
                simple.append(f'android:strokeColor="{MONO}"')
            else:
                children.append(gradient_xml(ind + "    ", "strokeColor", gradients[g.group(1)], 1, GRAD_DIR[g.group(1)], box))

        attrs_txt = "\n" + "".join(ind + "    " + a + "\n" for a in simple)
        if children:
            out.append(f"{ind}<path{attrs_txt}{ind}>\n" + "\n".join(children) + f"\n{ind}</path>")
        else:
            out.append(f"{ind}<path{attrs_txt}{ind}/>")
    return "\n".join(out) + "\n"


def vector_header(comment: str) -> str:
    scale = ICON_IN_FG
    off = (1 - scale) / 2 * 108
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            f"{comment}\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    xmlns:aapt="http://schemas.android.com/aapt"\n'
            '    android:width="108dp"\n    android:height="108dp"\n'
            '    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
            f'    <group android:translateX="{off:.2f}" android:translateY="{off:.2f}" '
            f'android:scaleX="{scale:.6f}" android:scaleY="{scale:.6f}">\n')


FOOTER = "    </group>\n</vector>\n"


def gradient_bg(size: int, radius: float) -> Image.Image:
    """石墨渐变底（145deg：左上亮、右下暗）+ 圆角遮罩"""
    small = Image.new("RGB", (64, 64))
    px = small.load()
    stops = [(0, 0x1D, 0x21, 0x2B), (0.52, 0x11, 0x13, 0x19), (1, 0x08, 0x09, 0x0C)]
    for y in range(64):
        for x in range(64):
            t = min(max((x * 0.574 + y * 0.819) / (63 * 1.393), 0), 1)
            for (p0, *c0), (p1, *c1) in zip(stops, stops[1:]):
                if p0 <= t <= p1:
                    k = (t - p0) / (p1 - p0)
                    px[x, y] = tuple(round(a * (1 - k) + b * k) for a, b in zip(c0, c1))
                    break
    img = small.resize((size, size), Image.BICUBIC).convert("RGBA")
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, size - 1, size - 1), radius=radius, fill=255)
    img.putalpha(mask)
    return img


def place(bg: Image.Image, icon: Image.Image) -> Image.Image:
    size = bg.width
    ic = icon.resize((round(size * ICON_IN_FG),) * 2, Image.LANCZOS)
    bg.alpha_composite(ic, ((size - ic.width) // 2, (size - ic.height) // 2))
    return bg


def main():
    svg = SRC.read_text(encoding="utf-8")
    body = re.search(r"<symbol[^>]*>(.*?)</symbol>", svg, re.S).group(1)
    defs = re.search(r"<defs>.*?</defs>", svg, re.S).group(0)
    gradients = {}
    for m in re.finditer(r'<linearGradient id="([^"]+)"[^>]*>(.*?)</linearGradient>', defs, re.S):
        stops = []
        for st in re.finditer(r"<stop\b[^>]*/?>", m.group(2)):
            a = dict(re.findall(r'([\w-]+)="([^"]*)"', st.group(0)))
            stops.append((a["stop-color"], float(a.get("offset", 0)), float(a.get("stop-opacity", 1))))
        gradients[m.group(1)] = stops

    # ---- 矢量资源 ----
    (RES / "drawable/ic_launcher_foreground.xml").write_text(
        vector_header("<!-- ABot 图标前景：银白 AB / ot_ + 电光蓝胶囊 + 翡翠绿光标；底色由 adaptive background 提供 -->")
        + paths_xml(body, gradients, False) + FOOTER, encoding="utf-8")
    (RES / "drawable/ic_launcher_monochrome.xml").write_text(
        vector_header("<!-- ABot 主题图标（Android 13+ 单色）：与前景同构图，纯 alpha -->")
        + paths_xml(body, gradients, True) + FOOTER, encoding="utf-8")
    items = "".join(f'                <item android:offset="{o}" android:color="{c}" />\n' for c, o in BG_STOPS)
    (RES / "drawable/ic_launcher_background.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<!-- 自适应图标背景：石墨渐变（左上亮、右下暗） -->\n"
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    xmlns:aapt="http://schemas.android.com/aapt"\n'
        '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'
        '    <path android:pathData="M0 0 H108 V108 H0 Z">\n'
        '        <aapt:attr name="android:fillColor">\n'
        '            <gradient android:type="linear" android:startX="18" android:startY="0" android:endX="90" android:endY="108">\n'
        + items +
        '            </gradient>\n'
        '        </aapt:attr>\n'
        '    </path>\n'
        '</vector>\n', encoding="utf-8")

    # ---- 位图（发光用 PIL 高斯模糊模拟 feGaussianBlur）----
    def render(fragment: str, size: int) -> Image.Image:
        doc = ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="%d" height="%d">' % (size, size)
               + defs + re.sub(r'\sfilter="[^"]*"', "", fragment) + "</svg>")
        return Image.open(BytesIO(cairosvg.svg2png(bytestring=doc.encode("utf-8"),
                                                   output_width=size, output_height=size))).convert("RGBA")

    icon = render(body, 1024)
    pill = re.search(r'<rect x="340" y="378"[^>]*/>', body).group(0)
    glow = render(pill, 1024).filter(ImageFilter.GaussianBlur(14))
    icon = Image.alpha_composite(glow, icon)

    for dpi, k in DENSITIES.items():
        d = RES / f"mipmap-{dpi}"
        size = round(48 * k)
        place(gradient_bg(size, size * 0.2), icon).save(d / "ic_launcher.png")
        place(gradient_bg(size, size / 2), icon).save(d / "ic_launcher_round.png")

    # ---- 预览图 ----
    prev = Image.new("RGBA", (1000, 360), (11, 12, 15, 255))
    prev.alpha_composite(place(gradient_bg(220, 50), icon), (40, 70))
    x = 300
    for s, r in ((120, 27), (72, 17), (48, 11)):
        prev.alpha_composite(place(gradient_bg(s, r), icon), (x, 70 + (220 - s) // 2))
        x += s + 24
    prev.alpha_composite(place(gradient_bg(220, 110), icon), (740, 70))
    out = ROOT / "build/icon-preview.png"
    out.parent.mkdir(exist_ok=True)
    prev.save(out)
    print("written:", out)


if __name__ == "__main__":
    main()
