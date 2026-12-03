#!/usr/bin/env python3
"""用真实等宽字体轮廓生成 ASCII 风格图标：矢量前景(adaptive) + 各分辨率 PNG + 预览图"""
import os
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.boundsPen import BoundsPen
from PIL import Image, ImageDraw, ImageFont

ROOT = "/home/z/my-project/ABot-Android/app/src/main/res"
FONT = "/usr/share/fonts/opentype/urw-base35/NimbusMonoPS-Bold.otf"
GOLD = (201, 162, 77)
BG = (10, 10, 10)
ROWS = [
    "   /\\   ",
    "  /  \\  ",
    " / /\\ \\ ",
    "/_/  \\_\\",
]
COL_TIGHT = 0.72    # 字符间距压缩，让相邻线条相连
LINE_H_RATIO = 0.86  # 行高

font = TTFont(FONT)
gs = font.getGlyphSet()
cmap = font.getBestCmap()
hmtx = font["hmtx"]
upm = font["head"].unitsPerEm
LINE_H = upm * LINE_H_RATIO
COL_W = hmtx[cmap[ord('/')]][0] * COL_TIGHT  # 等宽字宽 × 压缩系数

def glyph_path(ch, ox, oy, s):
    """该字符在 (ox,oy) 基线位置、缩放 s 后的 SVG path（已翻转 y 轴）及其 bbox"""
    name = cmap[ord(ch)]
    if ch == ' ':
        return None, None
    pen = SVGPathPen(gs, ntos=lambda v: f"{v:.2f}")
    tpen = TransformPen(pen, (s, 0, 0, -s, ox, oy))
    gs[name].draw(tpen)
    bp = BoundsPen(gs)
    gs[name].draw(bp)
    x0, y0, x1, y1 = bp.bounds
    return pen.getCommands(), (ox + x0*s, oy - y1*s, ox + x1*s, oy - y0*s)

def compose(size_units, target_w):
    """把 ROWS 排进 size_units 画布，宽约 target_w；返回 path 列表与垂直居中修正量"""
    s = target_w / (COL_W * len(ROWS[0]))
    x0 = (size_units - COL_W*len(ROWS[0])*s) / 2
    total_h = LINE_H*s*len(ROWS)
    y0 = (size_units - total_h)/2 + upm*0.72*s  # 首行基线
    cmds, bb = [], None
    for r, row in enumerate(ROWS):
        for c, ch in enumerate(row):
            d, b = glyph_path(ch, x0 + c*COL_W*s, y0 + r*LINE_H*s, s)
            if d:
                cmds.append(d)
                bb = b if bb is None else (min(bb[0],b[0]),min(bb[1],b[1]),max(bb[2],b[2]),max(bb[3],b[3]))
    dy = (size_units - (bb[1] + bb[3])) / 2  # 垂直居中修正
    return cmds, dy

def write_vector(path, size, target_w, color):
    cmds, dy = compose(size, target_w)
    body = "\n    ".join(f'<path android:pathData="{c}" android:fillColor="{color}" />' for c in cmds)
    xml = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- ASCII 风格 "A"：由等宽字体字符 / \\ _ 的真实轮廓组成，黑底由 adaptive background 提供 -->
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
    open(tmp, "w").write(xml)
    os.replace(tmp, path)

# ---------- 1. 自适应图标前景（108dp，安全区中心 66dp） ----------
write_vector(f"{ROOT}/drawable/ic_launcher_foreground.xml", 108, 60, "#C9A24D")
# Android 13+ 主题图标的单色层
write_vector(f"{ROOT}/drawable/ic_launcher_monochrome.xml", 108, 60, "#FFFFFFFF")

# ---------- 2. 传统图标 PNG（含背景） ----------
def draw_ascii(img_size, pad_ratio=0.17):
    layer = Image.new("RGBA", (img_size, img_size), (0,0,0,0))
    avail = img_size * (1 - 2*pad_ratio)
    font_px = int(avail / (0.6 * COL_TIGHT * len(ROWS[0])))
    f = ImageFont.truetype(FONT, font_px)
    asc, desc = f.getmetrics()
    line_h = int(font_px * LINE_H_RATIO)
    total_h = line_h*(len(ROWS)-1) + asc + desc
    cw = font_px * 0.6 * COL_TIGHT
    y = int((img_size - total_h)/2)
    d = ImageDraw.Draw(layer)
    for r, row in enumerate(ROWS):
        x = (img_size - cw*len(row))/2
        for ch in row:
            if ch != ' ':
                d.text((x, y + r*line_h), ch, font=f, fill=GOLD+(255,))
            x += cw
    return layer

def rounded_bg(size, radius_ratio):
    img = Image.new("RGBA", (size, size), (0,0,0,0))
    ImageDraw.Draw(img).rounded_rectangle([0,0,size-1,size-1], radius=size*radius_ratio, fill=BG+(255,))
    return img

def circle_bg(size):
    img = Image.new("RGBA", (size, size), (0,0,0,0))
    ImageDraw.Draw(img).ellipse([0,0,size-1,size-1], fill=BG+(255,))
    return img

sizes = {"mdpi":48,"hdpi":72,"xhdpi":96,"xxhdpi":144,"xxxhdpi":192}
for name, s in sizes.items():
    os.makedirs(f"{ROOT}/mipmap-{name}", exist_ok=True)
    sq = rounded_bg(s, 0.0)        # 方形，系统套 mask
    sq.alpha_composite(draw_ascii(s))
    sq.save(f"{ROOT}/mipmap-{name}/ic_launcher.png")
    ci = circle_bg(s)
    ci.alpha_composite(draw_ascii(s, pad_ratio=0.22))
    ci.save(f"{ROOT}/mipmap-{name}/ic_launcher_round.png")

# ---------- 3. 预览图 ----------
prev = Image.new("RGB", (1000, 560), (28, 28, 30))
big = rounded_bg(360, 0.22); big.alpha_composite(draw_ascii(360))
prev.paste(big, (40, 60), big)
small = rounded_bg(144, 0.22); small.alpha_composite(draw_ascii(144))
prev.paste(small, (470, 80), small)
s2 = small.resize((96,96), Image.LANCZOS); prev.paste(s2, (490, 260), s2)
s3 = small.resize((64,64), Image.LANCZOS); prev.paste(s3, (500, 400), s3)
circ = circle_bg(144); circ.alpha_composite(draw_ascii(144, pad_ratio=0.22))
prev.paste(circ, (700, 80), circ)
d = ImageDraw.Draw(prev)
f = ImageFont.truetype("/usr/share/fonts/truetype/chinese/SarasaMonoSC-Regular.ttf", 16)
d.text((40, 440), "ABot · ASCII 风格图标（黑底 #0A0A0A + 金色 #C9A24D）", font=f, fill=(230,230,230))
d.text((470, 440), "桌面实际显示尺寸 144 / 96 / 64 px", font=f, fill=(170,170,170))
os.makedirs("/home/z/my-project/download", exist_ok=True)
prev.save("/home/z/my-project/download/ABot-icon-preview.png")
print("ok")
