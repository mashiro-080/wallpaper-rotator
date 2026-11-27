"""生成 4 版界面设计稿（PIL 合成示意，非运行截图）。"""
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1600, 1000
BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
REG = r"C:\Windows\Fonts\msyh.ttc"
OUT = r"D:\bizhiruanjian\preview"
os.makedirs(OUT, exist_ok=True)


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


def img(i):
    p = SRCS[i % len(SRCS)]
    if p not in _cache:
        _cache[p] = Image.open(p).convert("RGB")
    return _cache[p]


def cover(i, w, h):
    src = img(i)
    sw, sh = src.size
    ratio = w / h
    if sw / sh > ratio:
        ch, cw = sh, int(sh * ratio)
    else:
        cw, ch = sw, int(sw / ratio)
    cx, cy = (sw - cw) // 2, (sh - ch) // 2
    return src.crop((cx, cy, cx + cw, cy + ch)).resize((w, h), Image.LANCZOS)


def rrect(canvas, box, r, fill=None, outline=None, width=1):
    layer = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)
    return Image.alpha_composite(canvas, layer)


def paste_round(canvas, im, xy, r):
    w, h = im.size
    mask = Image.new("L", (w * 4, h * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w * 4 - 1, h * 4 - 1], radius=r * 4, fill=255)
    mask = mask.resize((w, h), Image.LANCZOS)
    canvas.paste(im, xy, mask)
    return canvas


def statusbar(canvas, dark_text=True):
    d = ImageDraw.Draw(canvas)
    c = (32, 36, 44) if dark_text else (255, 255, 255)
    d.text((40, 26), "08:12", font=F(20), fill=c)
    # wifi
    d.arc([W - 190, 22, W - 150, 46], start=200, end=340, fill=c, width=3)
    d.arc([W - 182, 28, W - 158, 46], start=200, end=340, fill=c, width=3)
    d.ellipse([W - 174, 40, W - 166, 48], fill=c)
    # battery
    d.rounded_rectangle([W - 120, 26, W - 60, 46], radius=5, outline=c, width=2)
    d.rounded_rectangle([W - 116, 30, W - 84, 42], radius=2, fill=c)
    d.rectangle([W - 58, 32, W - 54, 40], fill=c)
    return canvas


def chip(canvas, xy, text, size=18, bg=(255, 255, 255), fg=(60, 66, 78), pad=(18, 9), outline=None):
    d = ImageDraw.Draw(canvas)
    tw = d.textlength(text, font=F(size))
    w = int(tw) + pad[0] * 2
    h = size + pad[1] * 2
    box = [xy[0], xy[1], xy[0] + w, xy[1] + h]
    canvas = rrect(canvas, box, h // 2, fill=bg, outline=outline, width=1)
    ImageDraw.Draw(canvas).text((xy[0] + w / 2, xy[1] + h / 2), text, font=F(size), fill=fg, anchor="mm")
    return canvas, w


# ---------------------------------------------------------------- 版 1
def design1():
    c = Image.new("RGBA", (W, H), (246, 247, 249, 255))
    c = statusbar(c)
    # 左侧导航
    c = rrect(c, [0, 0, 240, H], 0, fill=(255, 255, 255, 255))
    d = ImageDraw.Draw(c)
    d.text((32, 74), "壁纸", font=F(26), fill=(31, 111, 235))
    d.text((32, 110), "轮播", font=F(26), fill=(31, 111, 235))
    items = [("壁纸库", True), ("分组", False), ("设置", False), ("日志", False)]
    y = 210
    for label, active in items:
        if active:
            c = rrect(c, [16, y - 12, 224, y + 40], 14, fill=(220, 232, 255, 255))
        d = ImageDraw.Draw(c)
        box = [34, y - 2, 58, y + 22]
        d.rounded_rectangle(box, radius=6, outline=(31, 111, 235) if active else (150, 158, 172), width=2)
        d.text((72, y + 10), label, font=F(19), fill=(31, 111, 235) if active else (90, 100, 114), anchor="lm")
        y += 62
    # 主区标题
    d.text((280, 78), "壁纸库", font=F(38), fill=(16, 20, 24))
    d.text((280, 128), "12 张 · 轮播范围：全部壁纸", font=F(19, False), fill=(120, 128, 142))
    # chips
    x = 280
    for i, (t, on) in enumerate([("全部 12", True), ("风景 5", False), ("人像 3", False), ("抽象 4", False), ("＋ 分组", False)]):
        c, w = chip(c, (x, 176), t, 17,
                    bg=(31, 111, 235) if on else (255, 255, 255),
                    fg=(255, 255, 255) if on else (70, 78, 92),
                    outline=None if on else (228, 231, 236))
        x += w + 12
    # 网格
    gx, gy = 280, 240
    tw_, th_ = 280, 187
    n = 0
    for r in range(2):
        for col in range(3):
            c = paste_round(c, cover(n, tw_, th_), (gx + col * (tw_ + 20), gy + r * (th_ + 20)), 16)
            n += 1
    # 右侧面板
    c = rrect(c, [1200, 60, W - 24, H - 40], 24, fill=(255, 255, 255, 255))
    c = paste_round(c, cover(0, 344, 216), (1224, 86), 16)
    d = ImageDraw.Draw(c)
    d.text((1224, 320), "当前壁纸", font=F(17, False), fill=(130, 138, 152))
    d.text((1224, 348), "抽象 · 第 3 张", font=F(22), fill=(26, 30, 38))
    d.line([1224, 396, W - 48, 396], fill=(235, 238, 243), width=2)
    d.text((1224, 418), "下次切换", font=F(17, False), fill=(130, 138, 152))
    d.text((1224, 448), "明天 08:12", font=F(26), fill=(16, 20, 24))
    d.text((1224, 492), "顺序 · 每 24 小时", font=F(18, False), fill=(110, 118, 132))
    c = rrect(c, [1224, 560, W - 48, 620], 30, fill=(31, 111, 235, 255))
    ImageDraw.Draw(c).text(((1224 + W - 48) / 2, 590), "换一张", font=F(21), fill=(255, 255, 255), anchor="mm")
    c = rrect(c, [1224, 636, W - 48, 692], 30, fill=(238, 242, 248, 255))
    ImageDraw.Draw(c).text(((1224 + W - 48) / 2, 664), "设为当前", font=F(20), fill=(52, 60, 74), anchor="mm")
    return c


# ---------------------------------------------------------------- 版 2
def design2():
    bg = cover(2, W, H).filter(ImageFilter.GaussianBlur(26))
    dark = Image.new("RGBA", (W, H), (8, 10, 16, 150))
    c = Image.alpha_composite(bg.convert("RGBA"), dark)
    c = statusbar(c, dark_text=False)
    # 顶部 chips
    x = 60
    for t in ["全部 12", "风景 5", "人像 3", "抽象 4"]:
        c, w = chip(c, (x, 78), t, 17, bg=(255, 255, 255, 46), fg=(255, 255, 255, 235))
        x += w + 12
    # 主卡片
    c = rrect(c, [60, 150, W - 60, 692], 28, fill=(22, 26, 34, 205))
    c = paste_round(c, cover(1, 440, 460), (92, 186), 20)
    d = ImageDraw.Draw(c)
    d.text((560, 208), "下次切换", font=F(20, False), fill=(170, 180, 196))
    d.text((560, 244), "明天 08:12", font=F(40), fill=(255, 255, 255))
    d.text((560, 306), "还剩 17 小时 58 分", font=F(20, False), fill=(150, 160, 178))
    d.text((560, 372), "轮播范围", font=F(20, False), fill=(170, 180, 196))
    c, w = chip(c, (560, 404), "全部壁纸 · 12 张", 18, bg=(255, 255, 255, 36), fg=(255, 255, 255, 235))
    d = ImageDraw.Draw(c)
    d.text((560, 476), "顺序切换 · 每 24 小时 · 桌面+锁屏", font=F(19, False), fill=(160, 170, 188))
    c = rrect(c, [560, 528, 880, 598], 35, fill=(31, 111, 235, 255))
    ImageDraw.Draw(c).text((720, 563), "换一张", font=F(23), fill=(255, 255, 255), anchor="mm")
    c = rrect(c, [904, 528, 1120, 598], 35, fill=(255, 255, 255, 40))
    ImageDraw.Draw(c).text((1012, 563), "设置", font=F(21), fill=(255, 255, 255), anchor="mm")
    # 底部缩略图带
    x = 60
    for i in range(6):
        c = paste_round(c, cover(i, 232, 152), (x, 724), 16)
        x += 248
    d = ImageDraw.Draw(c)
    d.text((60, 900), "长按缩略图可移动分组 · 上下滑动查看更多", font=F(17, False), fill=(200, 208, 222))
    return c


# ---------------------------------------------------------------- 版 3
def design3():
    c = Image.new("RGBA", (W, H), (250, 250, 252, 255))
    c = statusbar(c)
    d = ImageDraw.Draw(c)
    d.text((56, 84), "壁纸轮播", font=F(36), fill=(18, 22, 30))
    # 状态胶囊
    c, w = chip(c, (56, 144), "下次切换 明天 08:12 · 还剩 17 小时", 18,
                bg=(232, 238, 250), fg=(38, 76, 148))
    # 齿轮
    d = ImageDraw.Draw(c)
    d.ellipse([W - 108, 84, W - 60, 132], outline=(120, 128, 142), width=3)
    d.ellipse([W - 92, 100, W - 76, 116], outline=(120, 128, 142), width=3)
    # 两列卡片
    cw_, ch_ = 720, 330
    for idx in range(4):
        col, row = idx % 2, idx // 2
        x = 56 + col * (cw_ + 24)
        y = 208 + row * (ch_ + 20)
        c = paste_round(c, cover(idx, cw_, ch_), (x, y), 22)
        # 底部渐变
        grad = Image.new("RGBA", (cw_, ch_), (0, 0, 0, 0))
        gd = ImageDraw.Draw(grad)
        for i in range(120):
            gd.line([(0, ch_ - i), (cw_, ch_ - i)], fill=(0, 0, 0, int(120 * (1 - i / 120))))
        c.paste(Image.new("RGBA", (cw_, ch_), (0, 0, 0, 0)), (x, y))
        c = paste_round(c, Image.alpha_composite(cover(idx, cw_, ch_).convert("RGBA"), grad), (x, y), 22)
        d = ImageDraw.Draw(c)
        d.text((x + 24, y + ch_ - 62), ["风景", "人像", "抽象", "风景"][idx], font=F(22), fill=(255, 255, 255))
        d.text((x + 24, y + ch_ - 34), "2026-11-16 添加", font=F(15, False), fill=(235, 240, 248))
    # 底部导航
    c = rrect(c, [0, H - 96, W, H], 0, fill=(255, 255, 255, 255))
    d = ImageDraw.Draw(c)
    for i, (t, on) in enumerate([("壁纸", True), ("分组", False), ("设置", False)]):
        cx = 200 + i * 190
        if on:
            c = rrect(c, [cx - 44, H - 78, cx + 44, H - 40], 16, fill=(226, 235, 250, 255))
            d = ImageDraw.Draw(c)
        d.ellipse([cx - 10, H - 70, cx + 10, H - 50], outline=(31, 111, 235) if on else (150, 158, 172), width=2)
        d.text((cx, H - 30), t, font=F(15), fill=(31, 111, 235) if on else (110, 118, 132), anchor="mm")
    c = rrect(c, [W - 160, H - 190, W - 60, H - 110], 26, fill=(31, 111, 235, 255))
    ImageDraw.Draw(c).text((W - 110, H - 150), "＋", font=F(40), fill=(255, 255, 255), anchor="mm")
    return c


# ---------------------------------------------------------------- 版 4（Google M3）
def design4():
    c = Image.new("RGBA", (W, H), (252, 247, 252, 255))
    c = statusbar(c)
    d = ImageDraw.Draw(c)
    # Large top app bar
    d.text((56, 70), "壁纸轮播", font=F(42), fill=(28, 27, 31))
    d.text((56, 128), "每天 08:00 自动换一张", font=F(19, False), fill=(73, 69, 79))
    # tonal 卡片
    c = rrect(c, [40, 180, W - 40, 300], 28, fill=(232, 222, 248, 255))
    c = paste_round(c, cover(3, 180, 120), (60, 190), 16)
    d = ImageDraw.Draw(c)
    d.text((262, 208), "下次切换 · 明天 08:00", font=F(24), fill=(29, 27, 32))
    d.text((262, 246), "全部壁纸 · 顺序 · 还剩 23 小时 48 分", font=F(17, False), fill=(73, 69, 79))
    c = rrect(c, [W - 330, 212, W - 70, 268], 24, fill=(103, 80, 164, 255))
    ImageDraw.Draw(c).text((W - 200, 240), "换一张", font=F(19), fill=(255, 255, 255), anchor="mm")
    # chips
    x = 44
    for t, on in [("全部 12", True), ("风景 5", False), ("人像 3", False), ("抽象 4", False), ("＋ 新建分组", False)]:
        bg = (226, 215, 246, 255) if on else (255, 255, 255, 255)
        fg = (33, 26, 52) if on else (73, 69, 79)
        c, w = chip(c, (x, 330), t, 18, bg=bg, fg=fg, outline=None if on else (201, 196, 208))
        x += w + 10
    # 网格
    gx, gy, tw_, th_ = 40, 392, 496, 232
    for i in range(6):
        col, row = i % 3, i // 3
        x = gx + col * (tw_ + 16)
        y = gy + row * (th_ + 16)
        c = paste_round(c, cover(i, tw_, th_), (x, y), 22)
    # FAB
    c = rrect(c, [W - 190, H - 300, W - 70, H - 180], 32, fill=(103, 80, 164, 255))
    ImageDraw.Draw(c).text((W - 130, H - 240), "＋", font=F(46), fill=(255, 255, 255), anchor="mm")
    # Navigation bar
    c = rrect(c, [0, H - 110, W, H], 0, fill=(242, 236, 244, 255))
    d = ImageDraw.Draw(c)
    for i, (t, on) in enumerate([("壁纸", True), ("分组", False), ("设置", False)]):
        cx = W // 2 - 220 + i * 220
        if on:
            c = rrect(c, [cx - 52, H - 92, cx + 52, H - 50], 16, fill=(226, 215, 246, 255))
            d = ImageDraw.Draw(c)
        d.ellipse([cx - 9, H - 74, cx + 9, H - 56],
                  fill=(103, 80, 164) if on else (120, 116, 128))
        d.text((cx, H - 24), t, font=F(15), fill=(33, 26, 52) if on else (73, 69, 79), anchor="mm")
    return c


imgs = []
for name, fn in [("ui1", design1), ("ui2", design2), ("ui3", design3), ("ui4", design4)]:
    im = fn().convert("RGB")
    p = os.path.join(OUT, f"{name}.png")
    im.save(p)
    imgs.append((name, im))
    print("saved", p)

# 拼成 2x2 总览
pad = 30
SW, SH = W // 2, H // 2
sheet = Image.new("RGB", (SW * 2 + pad * 3, SH * 2 + pad * 3), (236, 238, 242))
for i, (name, im) in enumerate(imgs):
    col, row = i % 2, i // 2
    sheet.paste(im.resize((SW, SH), Image.LANCZOS), (pad + col * (SW + pad), pad + row * (SH + pad)))
sheet.save(os.path.join(OUT, "ui_all.png"))
print("saved sheet", sheet.size)
