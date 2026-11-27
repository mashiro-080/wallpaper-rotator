"""主题色扩展（10 色）+ 纯白 / 纯黑外观 的预览。"""
import os

from PIL import Image, ImageDraw, ImageFont

BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
REG = r"C:\Windows\Fonts\msyh.ttc"
OUT = r"D:\bizhiruanjian\preview"
BASE = r"C:\Windows\Web\Wallpaper"


def F(sz, bold=True):
    try:
        return ImageFont.truetype(BOLD if bold else REG, sz)
    except Exception:
        return ImageFont.truetype(r"C:\Windows\Fonts\simhei.ttf", sz)


def cover(path, w, h):
    im = Image.open(path).convert("RGB")
    sw, sh = im.size
    r = w / h
    if sw / sh > r:
        ch, cw = sh, int(sh * r)
    else:
        cw, ch = sw, int(sw / r)
    cx, cy = (sw - cw) // 2, (sh - ch) // 2
    return im.crop((cx, cy, cx + cw, cy + ch)).resize((w, h), Image.LANCZOS)


def rr(c, box, r, fill=None, outline=None, width=1):
    layer = Image.new("RGBA", c.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)
    return Image.alpha_composite(c, layer)


def pr(c, im, xy, r):
    w, h = im.size
    mask = Image.new("L", (w * 4, h * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w * 4 - 1, h * 4 - 1], radius=r * 4, fill=255)
    c.paste(im, xy, mask.resize((w, h), Image.LANCZOS))
    return c


ACCENTS = [
    ("紫罗兰", (139, 92, 246)),
    ("天蓝", (59, 130, 246)),
    ("湖青", (14, 165, 164)),
    ("薄荷", (16, 185, 129)),
    ("青柠", (132, 204, 22)),
    ("蜜黄", (245, 158, 11)),
    ("珊瑚", (249, 115, 22)),
    ("樱花", (236, 72, 153)),
    ("莓红", (239, 68, 68)),
    ("石墨", (100, 116, 139)),
]


def lum(rgb):
    return (0.299 * rgb[0] + 0.587 * rgb[1] + 0.114 * rgb[2]) / 255


W, H = 1400, 900
c = Image.new("RGBA", (W, H), (254, 247, 255, 255))
d = ImageDraw.Draw(c)
d.text((56, 44), "设置 · 主题", font=F(34), fill=(29, 27, 32))
d.text((58, 92), "10 种主题色 + 跟随系统 / 纯白 / 纯黑 三种外观", font=F(16, False), fill=(73, 69, 79))

# 主题色面板
c = rr(c, [40, 140, W - 40, 470], 26, fill=(243, 237, 247))
d = ImageDraw.Draw(c)
d.text((70, 168), "主题色", font=F(17), fill=(103, 80, 164))
for i, (name, rgb) in enumerate(ACCENTS):
    col, row = i % 5, i // 5
    cx = 150 + col * 250
    cy = 258 + row * 130
    if i == 0:
        c = rr(c, [cx - 44, cy - 44, cx + 44, cy + 44], 44, outline=rgb, width=3)
        d = ImageDraw.Draw(c)
    d.ellipse([cx - 33, cy - 33, cx + 33, cy + 33], fill=rgb)
    if i == 0:
        ink = (255, 255, 255) if lum(rgb) < 0.6 else (30, 30, 30)
        d.line([cx - 12, cy, cx - 3, cy + 10], fill=ink, width=4)
        d.line([cx - 3, cy + 10, cx + 13, cy - 10], fill=ink, width=4)
    d.text((cx, cy + 58), name, font=F(15), fill=(73, 69, 79), anchor="mm")

# 外观
d.text((70, 520), "外观", font=F(17), fill=(103, 80, 164))
chips = [("跟随系统", False), ("纯白", False), ("纯黑", False)]
x = 70
for label, on in chips:
    tw = d.textlength(label, font=F(16))
    w = int(tw) + 44
    c = rr(c, [x, 552, x + w, 602], 25, fill=(232, 222, 248) if on else (255, 255, 255),
           outline=(202, 196, 208), width=1)
    d = ImageDraw.Draw(c)
    d.text((x + w / 2, 577), label, font=F(16), fill=(33, 0, 93) if on else (73, 69, 79), anchor="mm")
    x += w + 12

# 三种外观的效果
d.text((56, 640), "效果对比", font=F(18), fill=(29, 27, 32))

preview = BASE + r"\Windows\img0.jpg"
demos = [
    ("纯白", (255, 255, 255), (245, 245, 247), (17, 17, 20), (110, 110, 120)),
    ("跟随系统 · 浅色（紫罗兰）", (237, 231, 255), (255, 255, 255), (46, 16, 101), (90, 70, 130)),
    ("纯黑", (0, 0, 0), (14, 14, 16), (245, 245, 247), (150, 150, 158)),
]
for i, (label, card_bg, thumb_bg, text_col, sub_col) in enumerate(demos):
    x = 40 + i * 452
    y = 680
    w = 420
    c = rr(c, [x, y, x + w, y + 170], 22, fill=card_bg, outline=(0, 0, 0, 40) if i == 0 else None, width=1)
    c = pr(c, cover(preview, 96, 96), (x + 16, y + 37), 14)
    d = ImageDraw.Draw(c)
    d.text((x + 128, y + 42), "下次切换 · 明天 08:00", font=F(15), fill=text_col)
    d.text((x + 128, y + 68), "全部壁纸 · 5 张 · 还剩 23 小时", font=F(12, False), fill=sub_col)
    c = rr(c, [x + w - 122, y + 112, x + w - 20, y + 152], 20, fill=(139, 92, 246))
    ImageDraw.Draw(c).text((x + w - 71, y + 132), "换一张", font=F(14), fill=(255, 255, 255), anchor="mm")
    d = ImageDraw.Draw(c)
    d.text((x, y + 182), label, font=F(14, False), fill=(90, 86, 98))

c.convert("RGB").save(os.path.join(OUT, "ui6_theme.png"))
print("saved")
