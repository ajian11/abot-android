#!/usr/bin/env python3
"""ABot 终端风格图标：黑底 + 金色等宽粗体 "ABot" + 绿色 "_" 光标
生成：自适应图标矢量前景(Android 8+)、主题单色层、各分辨率 PNG、预览图
依赖：fontTools, Pillow   运行：python3 tools/make_wordmark_icon.py
"""
import os
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.boundsPen import BoundsPen
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app/src/main/res")
FONT = "/usr/share/fonts/opentype/urw-base35/NimbusMonoPS-Bold.otf"
TEXT, CURSOR = "ABot", "_"
GOLD, GOLD_HEX = (201, 162, 77), "#C9A24D"
GREEN, GREEN_HEX = (61, 220, 132), "#3DDC84"
BG = (10, 10, 10)
COL_TIGHT = 0.90   # 字符间距略压缩
COL_W_EM = 0.6     # Nimbus Mono 等宽字宽 = 0.6em

font = TTFont(FONT)
gs = font.getGlyphSet()
cmap = font.getBestCmap()

def glyph(ch, ox, oy, s):
    """字符在基线 (ox,oy)、缩放 s（字号/em）下的 SVG path 与 bbox（y 轴已翻转，向下为正）"""
    pen = SVGPathPen(gs, ntos=lambda v: f"{v:.2f}")
    gs[cmap[ord(ch)]].draw(TransformPen(pen, (s, 0, 0, -s, ox, oy)))
    bp = BoundsPen(gs); gs[cmap[ord(ch)]].draw(bp)
    x0, y0, x1, y1 = bp.bounds
    return pen.getCommands(), (ox + x0*s, oy - y1*s, ox + x1*s, oy - y0*s)

def layout(text_width, cursor_width, baseline_y, x_left, fp):
    """返回 [(color_hex, path)] 与整体 bbox"""
    upm = font["head"].unitsPerEm
    s = fp / upm
    cw = fp * COL_W_EM * COL_TIGHT
    items, bb = [], None
    for i, (ch, w, color) in enumerate([(c, text_width/len(TEXT), GOLD_HEX) for c in TEXT] + [(CURSOR, cursor_width, GREEN_HEX)]):
        d, b = glyph(ch, x_left, baseline_y, s)
        items.append((color, d))
        bb = b if bb is None else (min(bb[0], b[0]), min(bb[1], b[1]), max(bb[2], b[2]), max(bb[3], b[3]))
        x_left += w
    return items, bb

def compose(canvas, target_w):
    fp = target_w / (COL_W_EM * COL_TIGHT * (len(TEXT) + 1))
    x0 = (canvas - fp*COL_W_EM*COL_TIGHT*(len(TEXT)+1)) / 2
    baseline = canvas / 2 + fp * 0.22          # 粗略基线，之后用 bbox 校正
    items, bb = layout(0, 0, baseline, x0, fp)
    w = fp * COL_W_EM * COL_TIGHT
    items, bb = layout(w*len(TEXT), w, baseline, x0, fp)
    dy = canvas - (bb[1] + bb[3])              # 垂直居中
    return items, dy/2

def write_vector(path, size, target_w, text_color, cursor_color):
    items, dy = compose(size, target_w)
    body = "\n    ".join(f'<path android:pathData="{d}" android:fillColor="{text_color if c == GOLD_HEX else cursor_color}" />'
                        for c, d in items)
    xml = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- 终端风格 "ABot_"：等宽粗体真实字形，金色文字 + 绿色下划线光标；黑底由 adaptive background 提供 -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size}dp"
    android:height="{size}dp"
    android:viewportWidth="{size}"
    android:viewportHeight="{size}">
    <group android:translateY="{dy:.2f}">
    {body}
    </group>
</vector>
'''
    tmp = path + ".tmp"
    open(tmp, "w").write(xml); os.replace(tmp, path)

# ---------- 1. 矢量：自适应图标前景（安全区中心 66dp 内）+ 主题单色层 ----------
write_vector(f"{ROOT}/drawable/ic_launcher_foreground.xml", 108, 60, GOLD_HEX, GREEN_HEX)
write_vector(f"{ROOT}/drawable/ic_launcher_monochrome.xml", 108, 60, "#FFFFFFFF", "#FFFFFFFF")

# ---------- 2. 传统图标 PNG ----------
def draw_text(size, pad_ratio):
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    fp = int(size * (1 - 2*pad_ratio) / (COL_W_EM * COL_TIGHT * (len(TEXT) + 1)))
    f = ImageFont.truetype(FONT, fp)
    cw = fp * COL_W_EM * COL_TIGHT
    asc, desc = f.getmetrics()
    # 以 "ABot_" 的整体高度（含下划线）居中
    bbox = f.getbbox(TEXT + CURSOR)
    total_h = bbox[3] - bbox[1]
    x = (size - cw * (len(TEXT) + 1)) / 2
    y = (size - total_h) / 2 - bbox[1]
    d = ImageDraw.Draw(layer)
    for i, ch in enumerate(TEXT):
        d.text((x + i*cw, y), ch, font=f, fill=GOLD + (255,))
    d.text((x + len(TEXT)*cw, y), CURSOR, font=f, fill=GREEN + (255,))
    return layer

def rounded_bg(size, r=0.0):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ImageDraw.Draw(img).rounded_rectangle([0, 0, size-1, size-1], radius=size*r, fill=BG + (255,))
    return img

def circle_bg(size):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ImageDraw.Draw(img).ellipse([0, 0, size-1, size-1], fill=BG + (255,))
    return img

for name, s in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
    os.makedirs(f"{ROOT}/mipmap-{name}", exist_ok=True)
    sq = rounded_bg(s); sq.alpha_composite(draw_text(s, 0.16)); sq.save(f"{ROOT}/mipmap-{name}/ic_launcher.png")
    ci = circle_bg(s); ci.alpha_composite(draw_text(s, 0.21)); ci.save(f"{ROOT}/mipmap-{name}/ic_launcher_round.png")

# ---------- 3. 预览图 ----------
prev = Image.new("RGB", (760, 420), (28, 28, 30))
def put(img, x, y): prev.paste(img, (x, y), img)
big = rounded_bg(300, 0.22); big.alpha_composite(draw_text(300, 0.16)); put(big, 40, 40)
t = rounded_bg(144, 0.22); t.alpha_composite(draw_text(144, 0.16)); put(t, 400, 40)
put(t.resize((96, 96), Image.LANCZOS), 400, 220)
put(t.resize((64, 64), Image.LANCZOS), 520, 240)
c = circle_bg(144); c.alpha_composite(draw_text(144, 0.21)); put(c, 580, 40)
d = ImageDraw.Draw(prev)
f = ImageFont.truetype("/usr/share/fonts/truetype/chinese/SarasaMonoSC-Regular.ttf", 15)
d.text((40, 360), "ABot · 终端风格图标  黑底 #0A0A0A · 金色 ABot · 绿色光标 _", font=f, fill=(230, 230, 230))
d.text((400, 330), "桌面实际显示尺寸 144 / 96 / 64 px", font=f, fill=(160, 160, 160))
os.makedirs("/home/z/my-project/download", exist_ok=True)
prev.save("/home/z/my-project/download/ABot-icon-preview.png")
print("ok")
