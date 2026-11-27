"""分组页（封面卡片）与主题色的设计预览。"""
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
REG = r"C:\Windows\Fonts\msyh.ttc"
OUT = r"D:\bizhiruanjian\preview"

PRIMARY = (103, 80, 164)
ON_PRIMARY = (255, 255, 255)
PC = (234, 221, 255)
ON_PC = (33, 0, 93)
SURFACE = (254, 247, 255)
SURF_CONT = (243, 237, 247)
SURF_HIGH = (236, 230, 240)
ON_SURF = (29, 27, 32)
ON_SV = (73, 69, 79)
OUTLINE = (202, 196, 208)


def F(sz, bold=True):
    try:
        return ImageFont.truetype(BOLD if bold else REG, sz)
    except Exception:
        return ImageFont.truetype(r"C:\Windows\Fonts\simhei.ttf", sz)


BASE = r"C:\Windows\Web\Wallpaper"
SRCS = [
    BASE + r"\Windows\img0.jpg",
    BASE + r"\Spotlight\img14.jpg",
    BASE + r"\Windows\img19.jpg",
    BASE + r"\ThemeC\img29.jpg",
    BASE + r"\ThemeC\img31.jpg",
    BASE + r"\ThemeB\img24.jpg",
]
SRCS = [p for p in SRCS if os.path.exists(p)]
_c = {}


def src(i):
    p = SRCS[i % len(SRCS)]
    if p not in _c:
        _c[p] = Image.open(p).convert("RGB")
    return _c[p]


def cover(i, w, h):
    im = src(i)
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


def statusbar(c):
    d = ImageDraw.Draw(c)
    w = c.size[0]
    d.text((36, 22), "13:20", font=F(18), fill=(30, 34, 42))
    d.arc([w - 150, 20, w - 116, 42], 200, 340, fill=(30, 34, 42), width=3)
    d.arc([w - 143, 26, w - 123, 42], 200, 340, fill=(30, 34, 42), width=3)
    d.ellipse([w - 135, 36, w - 128, 43], fill=(30, 34, 42))
    d.rounded_rectangle([w - 92, 22, w - 42, 42], radius=5, outline=(30, 34, 42), width=2)
    d.rounded_rectangle([w - 88, 26, w - 62, 38], radius=2, fill=(30, 34, 42))
    return c


def group_card(c, x, y, w, h, idx, name, count, palette=None):
    """封面 = 组里第一张图，底部渐变 + 组名/张数，右上删除按钮"""
    c = pr(c, cover(idx, w, h), (x, y), 20)
    grad = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    gd = ImageDraw.Draw(grad)
    span = int(h * 0.66)
    for i in range(span):
        yy = h - i
        t = i / span
        gd.line([(0, yy), (w, yy)], fill=(6, 6, 10, int(180 * (1 - t) ** 1.5)))
    c = pr(c, Image.alpha_composite(cover(idx, w, h).convert("RGBA"), grad), (x, y), 20)
    d = ImageDraw.Draw(c)
    d.text((x + 16, y + h - 68), name, font=F(22), fill=(255, 255, 255))
    d.text((x + 16, y + h - 40), f"{count} 张", font=F(14, False), fill=(238, 238, 242))
    # 删除按钮
    bx, by = x + w - 34, y + 10
    c = rr(c, [bx, by, bx + 24, by + 24], 12, fill=(0, 0, 0, 110))
    d = ImageDraw.Draw(c)
    d.line([bx + 8, by + 8, bx + 16, by + 16], fill=(255, 255, 255), width=2)
    d.line([bx + 16, by + 8, bx + 8, by + 16], fill=(255, 255, 255), width=2)
    return c


def empty_card(c, x, y, w, h, text):
    c = rr(c, [x, y, x + w, y + h], 20, fill=SURF_HIGH, outline=OUTLINE, width=2)
    d = ImageDraw.Draw(c)
    cx, cy = x + w / 2, y + h / 2 - 8
    d.rounded_rectangle([cx - 22, cy - 16, cx + 4, cy + 2], radius=5, outline=ON_SV, width=3)
    d.rounded_rectangle([cx - 12, cy - 4, cx + 24, cy + 18], radius=5, outline=ON_SV, width=3)
    d.text((cx, y + h - 30), text, font=F(15), fill=ON_SV, anchor="mm")
    return c


def new_group_field(c, x, y, w):
    c = rr(c, [x, y, x + w - 96, y + 56], 14, fill=(255, 255, 255), outline=OUTLINE, width=2)
    d = ImageDraw.Draw(c)
    d.text((x + 16, y + 28), "新分组名称", font=F(16, False), fill=(130, 126, 138), anchor="lm")
    c = rr(c, [x + w - 84, y, x + w, y + 56], 28, fill=PRIMARY)
    ImageDraw.Draw(c).text((x + w - 42, y + 28), "添加", font=F(16), fill=ON_PRIMARY, anchor="mm")
    return c


def portrait_groups():
    W, H = 1000, 1500
    c = Image.new("RGBA", (W, H), SURFACE + (255,))
    c = statusbar(c)
    d = ImageDraw.Draw(c)
    d.text((40, 66), "分组", font=F(34), fill=ON_SURF)
    d.text((42, 114), "6 个分组 · 点卡片进入该组轮播", font=F(15, False), fill=ON_SV)
    c = new_group_field(c, 40, 156, W - 80)

    gap = 16
    cw = (W - 80 - gap) // 2
    chh = int(cw / 1.5)
    names = [("风景", 12), ("人物", 8), ("机甲", 5), ("游戏", 9), ("插画", 3)]
    n = 0
    for i in range(3):
        for col in range(2):
            x = 40 + col * (cw + gap)
            y = 236 + i * (chh + gap)
            if n < len(names):
                c = group_card(c, x, y, cw, chh, n, names[n][0], names[n][1])
            else:
                c = empty_card(c, x, y, cw, chh, "未分组 2 张")
            n += 1

    # 底部导航
    BAR = 96
    c = rr(c, [0, H - BAR, W, H], 0, fill=SURF_CONT)
    d = ImageDraw.Draw(c)
    for i, (t, on) in enumerate([("壁纸", False), ("分组", True), ("设置", False)]):
        cx = W / 2 - 220 + i * 220
        if on:
            c = rr(c, [cx - 34, H - BAR + 20, cx + 34, H - BAR + 60], 16, fill=(232, 222, 248))
            d = ImageDraw.Draw(c)
        col = ON_SURF if on else ON_SV
        if t == "壁纸":
            d.rounded_rectangle([cx - 10, H - BAR + 30, cx + 10, H - BAR + 50], radius=3, outline=col, width=2)
        elif t == "分组":
            d.rounded_rectangle([cx - 12, H - BAR + 33, cx + 2, H - BAR + 44], radius=3, outline=col, width=2)
            d.rounded_rectangle([cx - 6, H - BAR + 38, cx + 12, H - BAR + 50], radius=3, outline=col, width=2)
        else:
            d.ellipse([cx - 10, H - BAR + 30, cx + 10, H - BAR + 50], outline=col, width=2)
        d.text((cx, H - 18), t, font=F(12), fill=col, anchor="mm")
    return c


def landscape_groups():
    W, H = 1600, 1000
    c = Image.new("RGBA", (W, H), SURFACE + (255,))
    c = statusbar(c)
    RAIL = 104
    c = rr(c, [0, 44, RAIL, H], 0, fill=SURF_CONT)
    for i, t in enumerate(["壁纸", "分组", "设置"]):
        y = 120 + i * 96
        on = (t == "分组")
        cx = RAIL // 2
        if on:
            c = rr(c, [cx - 32, y - 26, cx + 32, y + 30], 16, fill=(232, 222, 248))
        d = ImageDraw.Draw(c)
        col = ON_SURF if on else ON_SV
        ink = PRIMARY if on else ON_SV
        if t == "壁纸":
            d.rounded_rectangle([cx - 12, y - 12, cx + 12, y + 12], radius=3, outline=ink, width=2)
        elif t == "分组":
            d.rounded_rectangle([cx - 14, y - 12, cx + 2, y + 1], radius=3, outline=ink, width=2)
            d.rounded_rectangle([cx - 7, y - 5, cx + 14, y + 10], radius=3, outline=ink, width=2)
        else:
            d.ellipse([cx - 12, y - 12, cx + 12, y + 12], outline=ink, width=2)
        d.text((cx, y + 44), t, font=F(12), fill=col, anchor="mm")

    d.text((RAIL + 40, 66), "分组", font=F(36), fill=ON_SURF)
    d.text((RAIL + 42, 116), "6 个分组 · 点卡片进入该组轮播", font=F(16, False), fill=ON_SV)
    c = new_group_field(c, RAIL + 40, 156, 560)

    names = [("风景", 12), ("人物", 8), ("机甲", 5), ("游戏", 9), ("插画", 3), ("未分组", 2)]
    gap = 16
    x0 = RAIL + 40
    cw = (W - 40 - x0 - gap * 3) // 4
    chh = int(cw / 1.5)
    for i in range(4):
        c = group_card(c, x0 + i * (cw + gap), 236, cw, chh, i, names[i][0], names[i][1])
    for i in range(2):
        c = group_card(c, x0 + i * (cw + gap), 236 + chh + gap, cw, chh, 4 + i, names[4 + i][0], names[5][1])
    return c


def theme_panel():
    W, H = 1200, 690
    c = Image.new("RGBA", (W, H), SURFACE + (255,))
    d = ImageDraw.Draw(c)
    d.text((48, 40), "设置 · 主题颜色", font=F(32), fill=ON_SURF)
    d.text((50, 86), "选一个喜欢的强调色，状态卡、分组标签、按钮会跟着变", font=F(15, False), fill=ON_SV)

    palettes = [
        ("紫", (103, 80, 164), (234, 221, 255), (33, 0, 93)),
        ("蓝", (11, 87, 208), (211, 227, 253), (4, 30, 73)),
        ("青", (0, 106, 96), (198, 240, 234), (0, 32, 28)),
        ("橙", (139, 80, 0), (255, 220, 192), (43, 23, 0)),
        ("粉", (152, 64, 97), (255, 217, 226), (62, 0, 29)),
        ("靛", (74, 92, 146), (218, 226, 249), (4, 26, 64)),
    ]
    c = rr(c, [40, 130, W - 40, 330], 24, fill=SURF_CONT)
    d = ImageDraw.Draw(c)
    d.text((68, 156), "强调色", font=F(16), fill=PRIMARY)
    for i, (label, p, pc, opc) in enumerate(palettes):
        cx = 96 + i * 168
        cy = 240
        if i == 0:
            c = rr(c, [cx - 40, cy - 40, cx + 40, cy + 40], 40, outline=p, width=3)
            d = ImageDraw.Draw(c)
        d.ellipse([cx - 30, cy - 30, cx + 30, cy + 30], fill=p)
        if i == 0:
            d.line([cx - 11, cy, cx - 3, cy + 9], fill=(255, 255, 255), width=4)
            d.line([cx - 3, cy + 9, cx + 12, cy - 9], fill=(255, 255, 255), width=4)
        d.text((cx, cy + 56), label, font=F(15), fill=ON_SV, anchor="mm")

    d.text((48, 356), "效果对比（状态卡）", font=F(17), fill=ON_SURF)
    for i, (label, p, pc, opc) in enumerate(palettes[:3]):
        x = 40 + i * 376
        y = 396
        w = 352
        c = rr(c, [x, y, x + w, y + 150], 22, fill=pc)
        c = pr(c, cover(i, 96, 96), (x + 16, y + 27), 14)
        d = ImageDraw.Draw(c)
        d.text((x + 128, y + 34), "下次切换 · 明天 08:00", font=F(15), fill=opc)
        d.text((x + 128, y + 60), "全部壁纸 · 5 张 · 还剩 23 小时", font=F(12, False), fill=opc)
        c = rr(c, [x + w - 116, y + 104, x + w - 20, y + 144], 20, fill=p)
        ImageDraw.Draw(c).text((x + w - 68, y + 124), "换一张", font=F(14), fill=(255, 255, 255), anchor="mm")

    d.text((48, 580), "深色模式会自动换成同色系的暗色板，不用单独设置", font=F(14, False), fill=ON_SV)
    return c


pg = portrait_groups().convert("RGB")
lg = landscape_groups().convert("RGB")
pg.save(os.path.join(OUT, "ui5_groups_port.png"))
lg.save(os.path.join(OUT, "ui5_groups_land.png"))

pad = 26
ph = 980
pw = int(ph * 1000 / 1500)
lw = 1080
lh = int(lw * 1000 / 1600)
sheet = Image.new("RGB", (pad * 3 + pw + lw, pad * 2 + ph), (232, 234, 238))
sheet.paste(pg.resize((pw, ph), Image.LANCZOS), (pad, pad))
sheet.paste(lg.resize((lw, lh), Image.LANCZOS), (pad * 2 + pw, pad + (ph - lh) // 2))
sheet.save(os.path.join(OUT, "ui5_groups.png"))

theme_panel().convert("RGB").save(os.path.join(OUT, "ui5_theme.png"))
print("done")
