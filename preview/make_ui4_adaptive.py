"""UI4（Material 3）平板横屏 / 竖屏适配预览。"""
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
REG = r"C:\Windows\Fonts\msyh.ttc"
OUT = r"D:\bizhiruanjian\preview"

# Material 3 baseline 调色
PRIMARY = (103, 80, 164)
ON_PRIMARY = (255, 255, 255)
PRIMARY_CONTAINER = (234, 221, 255)
ON_PRIMARY_CONTAINER = (33, 0, 93)
SURFACE = (254, 247, 255)
SURFACE_CONT = (243, 237, 247)
SURFACE_HIGH = (236, 230, 240)
ON_SURFACE = (29, 27, 32)
ON_SURFACE_VAR = (73, 69, 79)
OUTLINE_VAR = (202, 196, 208)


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
_cache = {}


def src(i):
    p = SRCS[i % len(SRCS)]
    if p not in _cache:
        _cache[p] = Image.open(p).convert("RGB")
    return _cache[p]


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
    mask = mask.resize((w, h), Image.LANCZOS)
    c.paste(im, xy, mask)
    return c


def chip(c, xy, text, size=17, bg=(255, 255, 255), fg=ON_SURFACE_VAR, outline=OUTLINE_VAR, pad=(18, 9)):
    d = ImageDraw.Draw(c)
    tw = d.textlength(text, font=F(size))
    w = int(tw) + pad[0] * 2
    h = size + pad[1] * 2
    c = rr(c, [xy[0], xy[1], xy[0] + w, xy[1] + h], h // 2, fill=bg, outline=outline, width=1)
    ImageDraw.Draw(c).text((xy[0] + w / 2, xy[1] + h / 2), text, font=F(size), fill=fg, anchor="mm")
    return c, w, h


def statusbar(c, dark=True):
    d = ImageDraw.Draw(c)
    col = (30, 34, 42) if dark else (255, 255, 255)
    w = c.size[0]
    d.text((36, 22), "08:12", font=F(19), fill=col)
    d.arc([w - 176, 20, w - 138, 44], 200, 340, fill=col, width=3)
    d.arc([w - 168, 26, w - 146, 44], 200, 340, fill=col, width=3)
    d.ellipse([w - 160, 38, w - 153, 45], fill=col)
    d.rounded_rectangle([w - 110, 24, w - 54, 44], radius=5, outline=col, width=2)
    d.rounded_rectangle([w - 106, 28, w - 76, 40], radius=2, fill=col)
    d.rectangle([w - 52, 30, w - 48, 38], fill=col)
    return c


# ---- 图标（几何近似，够表达即可）
def ic_image(d, cx, cy, s, col):
    d.rounded_rectangle([cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2], radius=s * 0.22, outline=col, width=max(2, int(s * 0.1)))
    d.ellipse([cx + s * 0.05, cy - s * 0.3, cx + s * 0.3, cy - s * 0.05], fill=col)
    d.polygon([(cx - s * 0.3, cy + s * 0.3), (cx - s * 0.02, cy - s * 0.02), (cx + s * 0.32, cy + s * 0.3)], fill=col)


def ic_group(d, cx, cy, s, col):
    d.rounded_rectangle([cx - s / 2, cy - s * 0.32, cx + s * 0.1, cy + s * 0.04], radius=s * 0.1, outline=col, width=max(2, int(s * 0.1)))
    d.rounded_rectangle([cx - s * 0.28, cy - s * 0.1, cx + s / 2, cy + s * 0.36], radius=s * 0.1, outline=col, width=max(2, int(s * 0.1)))


def ic_gear(d, cx, cy, s, col):
    d.ellipse([cx - s * 0.42, cy - s * 0.42, cx + s * 0.42, cy + s * 0.42], outline=col, width=max(2, int(s * 0.1)))
    d.ellipse([cx - s * 0.16, cy - s * 0.16, cx + s * 0.16, cy + s * 0.16], outline=col, width=max(2, int(s * 0.09)))


def nav_item(d, cx, cy, label, icon, active):
    col = ON_SURFACE if active else ON_SURFACE_VAR
    icon(d, cx, cy - 6, 26, PRIMARY if active else ON_SURFACE_VAR)
    d.text((cx, cy + 22), label, font=F(13), fill=col, anchor="mm")


def tonal_card(c, box, thumb_i, title, sub, btn_text="换一张", compact=False):
    c = rr(c, box, 24, fill=PRIMARY_CONTAINER)
    x0, y0, x1, y1 = box
    h = y1 - y0
    ts = h - 32
    c = pr(c, cover(thumb_i, ts, ts), (x0 + 16, y0 + 16), 16)
    d = ImageDraw.Draw(c)
    tx = x0 + 16 + ts + 16
    d.text((tx, y0 + (18 if compact else 22)), title, font=F(21 if compact else 24), fill=ON_PRIMARY_CONTAINER)
    d.text((tx, y0 + (48 if compact else 58)), sub, font=F(15, False), fill=(73, 60, 110))
    bw, bh = 132 if compact else 150, 44 if compact else 48
    bx, by = x1 - bw - 18, y0 + h / 2 - bh / 2
    c = rr(c, [bx, by, bx + bw, by + bh], bh // 2, fill=PRIMARY)
    ImageDraw.Draw(c).text((bx + bw / 2, by + bh / 2), btn_text, font=F(17 if compact else 18), fill=ON_PRIMARY, anchor="mm")
    return c


def grid(c, x0, y0, x1, cols, rows, ratio=1.5, gap=16, radius=18, start=0):
    d = ImageDraw.Draw(c)
    w = (x1 - x0 - gap * (cols - 1)) / cols
    h = w / ratio
    n = start
    for r in range(rows):
        for col in range(cols):
            x = x0 + col * (w + gap)
            y = y0 + r * (h + gap)
            c = pr(c, cover(n, int(w), int(h)), (int(x), int(y)), radius)
            n += 1
    return c, y0 + rows * h + (rows - 1) * gap


def fab(c, cx, cy, r=30, label=None):
    d = ImageDraw.Draw(c)
    if label:
        tw = d.textlength(label, font=F(19))
        w = int(tw) + 96
        c = rr(c, [cx - w, cy - 28, cx, cy + 28], 16, fill=PRIMARY)
        ImageDraw.Draw(c).text((cx - w + 34, cy), "＋", font=F(24), fill=ON_PRIMARY, anchor="lm")
        ImageDraw.Draw(c).text((cx - w + 62, cy), label, font=F(18), fill=ON_PRIMARY, anchor="lm")
        return c
    c = rr(c, [cx - r, cy - r, cx + r, cy + r], 18, fill=PRIMARY)
    ImageDraw.Draw(c).text((cx, cy), "＋", font=F(34), fill=ON_PRIMARY, anchor="mm")
    return c


# ---------------------------------------------------------------- 横屏
def landscape():
    W, H = 1600, 1000
    c = Image.new("RGBA", (W, H), SURFACE + (255,))
    c = statusbar(c)

    # 左侧 NavigationRail
    RAIL = 104
    c = rr(c, [0, 44, RAIL, H], 0, fill=SURFACE_CONT)
    d = ImageDraw.Draw(c)
    cx = RAIL // 2
    for i, (label, icon, active) in enumerate([("壁纸", ic_image, True), ("分组", ic_group, False), ("设置", ic_gear, False)]):
        y = 150 + i * 96
        if active:
            c = rr(c, [cx - 30, y - 40, cx + 30, y + 2], 16, fill=PRIMARY_CONTAINER)
            d = ImageDraw.Draw(c)
        nav_item(d, cx, y, label, icon, active)

    # 大标题
    d.text((RAIL + 40, 66), "壁纸轮播", font=F(38), fill=ON_SURFACE)
    d.text((RAIL + 42, 122), "每天 08:00 自动换一张 · 桌面 + 锁屏", font=F(17, False), fill=ON_SURFACE_VAR)

    # tonal 卡片
    c = tonal_card(c, [RAIL + 40, 168, W - 40, 288], 0, "下次切换 · 明天 08:00",
                   "全部壁纸 · 顺序 · 还剩 23 小时 48 分")

    # chips
    d = ImageDraw.Draw(c)
    x = RAIL + 40
    for t, on in [("全部 12", True), ("风景 5", False), ("人像 3", False), ("抽象 4", False), ("＋ 新建分组", False)]:
        bg = PRIMARY_CONTAINER if on else SURFACE_HIGH
        fg = ON_PRIMARY_CONTAINER if on else ON_SURFACE_VAR
        c2, w, _ = chip(c, (x, 320), t, 17, bg=bg, fg=fg, outline=None if on else None)
        c = c2
        x += w + 10

    # 网格 3 列 2 行
    c, bottom = grid(c, RAIL + 40, 388, W - 40, 4, 2)
    c = fab(c, W - 76, H - 76)
    return c


# ---------------------------------------------------------------- 竖屏
def portrait():
    W, H = 1000, 1500
    c = Image.new("RGBA", (W, H), SURFACE + (255,))
    c = statusbar(c)

    d = ImageDraw.Draw(c)
    d.text((40, 70), "壁纸轮播", font=F(34), fill=ON_SURFACE)
    d.text((42, 118), "每天 08:00 自动换一张", font=F(16, False), fill=ON_SURFACE_VAR)

    c = tonal_card(c, [24, 168, W - 24, 300], 1, "下次切换 · 明天 08:00",
                   "全部壁纸 · 顺序 · 还剩 23 小时", compact=True)

    d = ImageDraw.Draw(c)
    x = 24
    for t, on in [("全部 12", True), ("风景 5", False), ("人像 3", False), ("抽象 4", False)]:
        bg = PRIMARY_CONTAINER if on else SURFACE_HIGH
        fg = ON_PRIMARY_CONTAINER if on else ON_SURFACE_VAR
        c2, w, _ = chip(c, (x, 328), t, 16, bg=bg, fg=fg, outline=None)
        c = c2
        x += w + 10
    c, w, _ = chip(c, (x, 328), "＋", 16, bg=SURFACE_HIGH, fg=ON_SURFACE_VAR, outline=None)

    # 网格 2 列 3 行
    c, bottom = grid(c, 24, 392, W - 24, 2, 3)

    # 底部 NavigationBar
    BAR = 96
    c = rr(c, [0, H - BAR, W, H], 0, fill=SURFACE_CONT)
    d = ImageDraw.Draw(c)
    for i, (label, icon, active) in enumerate([("壁纸", ic_image, True), ("分组", ic_group, False), ("设置", ic_gear, False)]):
        cx = W / 2 - 220 + i * 220
        if active:
            c = rr(c, [cx - 34, H - BAR + 22, cx + 34, H - BAR + 62], 16, fill=PRIMARY_CONTAINER)
            d = ImageDraw.Draw(c)
        ic = icon
        ic(d, cx, H - BAR + 40, 24, PRIMARY if active else ON_SURFACE_VAR)
        d.text((cx, H - 18), label, font=F(12), fill=ON_SURFACE if active else ON_SURFACE_VAR, anchor="mm")

    c = fab(c, W - 70, H - BAR - 44)
    return c


land = landscape().convert("RGB")
port = portrait().convert("RGB")
land.save(os.path.join(OUT, "ui4_land.png"))
port.save(os.path.join(OUT, "ui4_port.png"))

# 组合图：横屏在上，竖屏在右
pad = 28
lw = 1160
lh = int(lw * 1000 / 1600)
ph = lh
pw = int(ph * 1000 / 1500)
sheet_w = pad * 2 + lw + pad + pw
sheet_h = pad * 2 + lh + 60
sheet = Image.new("RGB", (sheet_w, sheet_h), (232, 234, 238))
sheet.paste(land.resize((lw, lh), Image.LANCZOS), (pad, pad))
sheet.paste(port.resize((pw, ph), Image.LANCZOS), (pad + lw + pad, pad))
d = ImageDraw.Draw(sheet)
d.text((pad, pad + lh + 16), "横屏（≥ 900dp）：左侧 Navigation Rail + 四列网格 + 悬浮 FAB", font=F(17, False), fill=(60, 64, 72))
d.text((pad + lw + pad, pad + ph + 16), "竖屏：底部 Navigation Bar + 两列网格", font=F(15, False), fill=(60, 64, 72))
sheet.save(os.path.join(OUT, "ui4_adaptive.png"))
print("saved", sheet.size)
