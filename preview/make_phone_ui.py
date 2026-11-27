"""手机端界面预览（沿用平板竖屏版的版式，压缩到手机尺寸）。"""
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = r"D:\bizhiruanjian\preview"
BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
REG = r"C:\Windows\Fonts\msyh.ttc"

PW, PH = 480, 1040          # 单台手机画布（1080×2340 等比）
K = PW / 411.0              # 1dp ≈ 1.17px（411dp 宽的手机）

PRIMARY = (139, 92, 246)
ON_PRIMARY = (255, 255, 255)
PC = (237, 231, 255)
ON_PC = (46, 16, 101)
SURFACE = (255, 255, 255)
BG = (250, 249, 252)
CONT = (243, 241, 247)
CONT_HIGH = (236, 233, 243)
ON_SURF = (27, 27, 31)
ON_VAR = (71, 70, 79)
OUTLINE = (202, 201, 210)


def dp(v):
    return int(round(v * K))


def F(sz, bold=True):
    return ImageFont.truetype(BOLD if bold else REG, max(8, int(round(sz * K))))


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
    c.paste(im, xy, mask.resize((w, h), Image.LANCZOS))
    return c


def statusbar(c):
    d = ImageDraw.Draw(c)
    d.text((dp(16), dp(10)), "13:20", font=F(13), fill=(30, 34, 42))
    x = PW - dp(52)
    d.arc([x - dp(26), dp(9), x - dp(8), dp(24)], 200, 340, fill=(30, 34, 42), width=2)
    d.arc([x - dp(21), dp(13), x - dp(13), dp(24)], 200, 340, fill=(30, 34, 42), width=2)
    d.ellipse([x - dp(18), dp(21), x - dp(14), dp(25)], fill=(30, 34, 42))
    d.rounded_rectangle([PW - dp(40), dp(11), PW - dp(14), dp(24)], radius=3, outline=(30, 34, 42), width=2)
    return c


def chip(c, xy, text, size=12, bg=(255, 255, 255), fg=ON_VAR, outline=OUTLINE, pad=(12, 6)):
    d = ImageDraw.Draw(c)
    tw = d.textlength(text, font=F(size))
    w = int(tw) + dp(pad[0]) * 2
    h = dp(size) + dp(pad[1] * 2)
    c = rr(c, [xy[0], xy[1], xy[0] + w, xy[1] + h], h // 2, fill=bg, outline=outline, width=1)
    ImageDraw.Draw(c).text((xy[0] + w / 2, xy[1] + h / 2), text, font=F(size), fill=fg, anchor="mm")
    return c, w, h


def bottom_nav(c, active):
    bar_h = dp(76)
    y0 = PH - bar_h
    c = rr(c, [0, y0, PW, PH], 0, fill=CONT)
    d = ImageDraw.Draw(c)
    for i, t in enumerate(["壁纸", "分组", "设置"]):
        cx = PW / 2 - dp(110) + i * dp(110)
        on = (i == active)
        if on:
            c = rr(c, [cx - dp(26), y0 + dp(14), cx + dp(26), y0 + dp(46)], 14, fill=(232, 222, 248))
            d = ImageDraw.Draw(c)
        ink = PRIMARY if on else ON_VAR
        cy = y0 + dp(30)
        if t == "壁纸":
            d.rounded_rectangle([cx - dp(9), cy - dp(9), cx + dp(9), cy + dp(9)], radius=2, outline=ink, width=2)
        elif t == "分组":
            d.rounded_rectangle([cx - dp(10), cy - dp(9), cx + dp(1), cy - dp(1)], radius=2, outline=ink, width=2)
            d.rounded_rectangle([cx - dp(5), cy - dp(4), cx + dp(10), cy + dp(7)], radius=2, outline=ink, width=2)
        else:
            d.ellipse([cx - dp(9), cy - dp(9), cx + dp(9), cy + dp(9)], outline=ink, width=2)
        d.text((cx, PH - dp(14)), t, font=F(10), fill=ON_SURF if on else ON_VAR, anchor="mm")
    return c


def screen_wallpapers():
    c = Image.new("RGBA", (PW, PH), BG + (255,))
    c = statusbar(c)
    d = ImageDraw.Draw(c)
    d.text((dp(16), dp(38)), "壁纸轮播", font=F(26), fill=ON_SURF)
    d.text((dp(16), dp(72)), "顺序切换 · 每 24 小时 · 桌面 + 锁屏", font=F(11, False), fill=ON_VAR)

    # 状态卡
    top = dp(96)
    card_h = dp(72)
    c = rr(c, [dp(12), top, PW - dp(12), top + card_h], dp(20), fill=PC)
    thumb = dp(54)
    c = pr(c, cover(0, thumb, thumb), (dp(22), top + dp(9)), dp(12))
    d = ImageDraw.Draw(c)
    d.text((dp(84), top + dp(13)), "下次切换 · 明天 08:00", font=F(13), fill=ON_PC)
    d.text((dp(84), top + dp(33)), "全部壁纸 · 5 张 · 还剩 23 小时", font=F(9, False), fill=(90, 70, 130))
    bw, bh = dp(56), dp(30)
    bx, by = PW - dp(12) - dp(12) - bw, top + (card_h - bh) // 2
    c = rr(c, [bx, by, bx + bw, by + bh], bh // 2, fill=PRIMARY)
    ImageDraw.Draw(c).text((bx + bw / 2, by + bh / 2), "换一张", font=F(10), fill=ON_PRIMARY, anchor="mm")

    # 分组 chips
    x = dp(12)
    for t, on in [("全部 5", True), ("1", False), ("管理分组", False)]:
        c2, w, _ = chip(c, (x, top + card_h + dp(12)), t, 11,
                        bg=(232, 222, 248) if on else CONT_HIGH,
                        fg=ON_PC if on else ON_VAR, outline=None)
        c = c2
        x += w + dp(8)

    d = ImageDraw.Draw(c)
    d.text((dp(16), top + card_h + dp(46)), "共 5 张 · 点一下换成这张 · 长按移动分组", font=F(9, False), fill=ON_VAR)

    # 网格 2 列 4:3
    gx, gy = dp(12), top + card_h + dp(62)
    gap = dp(10)
    cw = (PW - gx * 2 - gap) // 2
    chh = int(cw * 0.75)
    for i in range(6):
        col, row = i % 2, i // 2
        x0 = gx + col * (cw + gap)
        y0 = gy + row * (chh + gap)
        c = pr(c, cover(i, cw, chh), (x0, y0), dp(14))
        d = ImageDraw.Draw(c)
        if i == 2:
            c = rr(c, [x0 + dp(6), y0 + chh - dp(22), x0 + dp(6) + dp(30), y0 + chh - dp(6)], dp(6), fill=PRIMARY)
            d = ImageDraw.Draw(c)
            d.text((x0 + dp(21), y0 + chh - dp(14)), "当前", font=F(8), fill=ON_PRIMARY, anchor="mm")
        # 删除 ×
        bx2, by2 = x0 + cw - dp(20), y0 + dp(5)
        c = rr(c, [bx2, by2, bx2 + dp(15), by2 + dp(15)], dp(8), fill=(0, 0, 0, 110))
        d = ImageDraw.Draw(c)
        d.line([bx2 + dp(5), by2 + dp(5), bx2 + dp(10), by2 + dp(10)], fill=(255, 255, 255), width=1)
        d.line([bx2 + dp(10), by2 + dp(5), bx2 + dp(5), by2 + dp(10)], fill=(255, 255, 255), width=1)

    # FAB
    fy = PH - dp(76) - dp(52)
    fx1 = PW - dp(14)
    fw = dp(112)
    c = rr(c, [fx1 - fw, fy, fx1, fy + dp(40)], dp(14), fill=PC)
    d = ImageDraw.Draw(c)
    d.text((fx1 - fw + dp(14), fy + dp(20)), "＋", font=F(16), fill=ON_PC, anchor="lm")
    d.text((fx1 - fw + dp(34), fy + dp(20)), "添加壁纸", font=F(11), fill=ON_PC, anchor="lm")

    return bottom_nav(c, 0)


def screen_groups():
    c = Image.new("RGBA", (PW, PH), BG + (255,))
    c = statusbar(c)
    d = ImageDraw.Draw(c)
    d.text((dp(16), dp(38)), "分组", font=F(26), fill=ON_SURF)
    d.text((dp(16), dp(72)), "5 个分组 · 未分组 2 张", font=F(11, False), fill=ON_VAR)

    # 新建输入框
    c = rr(c, [dp(12), dp(96), PW - dp(12) - dp(58), dp(96) + dp(40)], dp(10), fill=SURFACE, outline=OUTLINE, width=1)
    d = ImageDraw.Draw(c)
    d.text((dp(22), dp(116)), "新分组名称", font=F(11, False), fill=(130, 126, 138), anchor="lm")
    c = rr(c, [PW - dp(64), dp(96), PW - dp(12), dp(96) + dp(40)], dp(20), fill=PRIMARY)
    ImageDraw.Draw(c).text((PW - dp(38), dp(116)), "添加", font=F(11), fill=ON_PRIMARY, anchor="mm")

    # 封面卡 2 列 3:2
    gx, gy = dp(12), dp(150)
    gap = dp(10)
    cw = (PW - gx * 2 - gap) // 2
    chh = int(cw / 1.5)
    names = [("风景", 12), ("人物", 8), ("机甲", 5), ("游戏", 9), ("插画", 3), ("未分组", 2)]
    for i in range(6):
        col, row = i % 2, i // 2
        x0 = gx + col * (cw + gap)
        y0 = gy + row * (chh + gap)
        c = pr(c, cover(i, cw, chh), (x0, y0), dp(14))
        grad = Image.new("RGBA", (cw, chh), (0, 0, 0, 0))
        gd = ImageDraw.Draw(grad)
        span = int(chh * 0.6)
        for k in range(span):
            yy = chh - k
            t = k / span
            gd.line([(0, yy), (cw, yy)], fill=(6, 6, 10, int(170 * (1 - t) ** 1.5)))
        c = pr(c, Image.alpha_composite(cover(i, cw, chh).convert("RGBA"), grad), (x0, y0), dp(14))
        d = ImageDraw.Draw(c)
        d.text((x0 + dp(8), y0 + chh - dp(26)), names[i][0], font=F(12), fill=(255, 255, 255))
        d.text((x0 + dp(8), y0 + chh - dp(13)), f"{names[i][1]} 张", font=F(8, False), fill=(236, 236, 240))
        bx2, by2 = x0 + cw - dp(20), y0 + dp(5)
        c = rr(c, [bx2, by2, bx2 + dp(15), by2 + dp(15)], dp(8), fill=(0, 0, 0, 110))
        d = ImageDraw.Draw(c)
        d.line([bx2 + dp(5), by2 + dp(5), bx2 + dp(10), by2 + dp(10)], fill=(255, 255, 255), width=1)
        d.line([bx2 + dp(10), by2 + dp(5), bx2 + dp(5), by2 + dp(10)], fill=(255, 255, 255), width=1)

    return bottom_nav(c, 1)


def screen_settings():
    c = Image.new("RGBA", (PW, PH), BG + (255,))
    c = statusbar(c)
    d = ImageDraw.Draw(c)
    d.text((dp(16), dp(38)), "设置", font=F(26), fill=ON_SURF)

    y = dp(80)
    # 主题
    c = rr(c, [dp(12), y, PW - dp(12), y + dp(150)], dp(18), fill=CONT)
    d = ImageDraw.Draw(c)
    d.text((dp(24), y + dp(12)), "主题", font=F(10), fill=PRIMARY)
    cols = [(139, 92, 246), (59, 130, 246), (14, 165, 164), (16, 185, 129), (132, 204, 22),
            (245, 158, 11), (249, 115, 22), (236, 72, 153), (239, 68, 68), (100, 116, 139)]
    for i, col in enumerate(cols):
        cx = dp(28) + (i % 5) * dp(46)
        cy = y + dp(40) + (i // 5) * dp(34)
        d.ellipse([cx, cy, cx + dp(26), cy + dp(26)], fill=col)
        if i == 0:
            d.ellipse([cx, cy, cx + dp(26), cy + dp(26)], outline=ON_SURF, width=2)
            d.line([cx + dp(8), cy + dp(13), cx + dp(12), cy + dp(18)], fill=(255, 255, 255), width=2)
            d.line([cx + dp(12), cy + dp(18), cx + dp(19), cy + dp(9)], fill=(255, 255, 255), width=2)
    for i, (t, on) in enumerate([("跟随系统", True), ("浅色", False), ("深色", False)]):
        w = dp(62)
        x0 = dp(24) + i * (w + dp(8))
        c = rr(c, [x0, y + dp(112), x0 + w, y + dp(138)], dp(13),
               fill=(232, 222, 248) if on else CONT_HIGH, outline=None)
        ImageDraw.Draw(c).text((x0 + w / 2, y + dp(125)), t, font=F(9),
                               fill=ON_PC if on else ON_VAR, anchor="mm")

    y += dp(162)
    # 轮播范围
    c = rr(c, [dp(12), y, PW - dp(12), y + dp(86)], dp(18), fill=CONT)
    d = ImageDraw.Draw(c)
    d.text((dp(24), y + dp(12)), "轮播范围", font=F(10), fill=PRIMARY)
    for i, (t, on) in enumerate([("全部壁纸", True), ("指定分组", False)]):
        w = dp(76)
        x0 = dp(24) + i * (w + dp(8))
        c = rr(c, [x0, y + dp(34), x0 + w, y + dp(62)], dp(14),
               fill=(232, 222, 248) if on else CONT_HIGH, outline=None)
        ImageDraw.Draw(c).text((x0 + w / 2, y + dp(48)), t, font=F(10),
                               fill=ON_PC if on else ON_VAR, anchor="mm")

    y += dp(98)
    # 切换方式
    c = rr(c, [dp(12), y, PW - dp(12), y + dp(96)], dp(18), fill=CONT)
    d = ImageDraw.Draw(c)
    d.text((dp(24), y + dp(12)), "切换方式", font=F(10), fill=PRIMARY)
    for i, (t, on) in enumerate([("按间隔", False), ("每天定时", True)]):
        w = dp(70)
        x0 = dp(24) + i * (w + dp(8))
        c = rr(c, [x0, y + dp(34), x0 + w, y + dp(62)], dp(14),
               fill=(232, 222, 248) if on else CONT_HIGH, outline=None)
        ImageDraw.Draw(c).text((x0 + w / 2, y + dp(48)), t, font=F(10),
                               fill=ON_PC if on else ON_VAR, anchor="mm")
    d = ImageDraw.Draw(c)
    d.text((dp(24), y + dp(74)), "每天 08:00", font=F(13), fill=ON_SURF)
    d.text((PW - dp(60), y + dp(74)), "修改", font=F(10), fill=PRIMARY)

    y += dp(108)
    c = rr(c, [dp(12), y, PW - dp(12), y + dp(96)], dp(18), fill=CONT)
    d = ImageDraw.Draw(c)
    d.text((dp(24), y + dp(12)), "后台与诊断", font=F(10), fill=PRIMARY)
    d.text((dp(24), y + dp(34)), "后台保活", font=F(11), fill=ON_SURF)
    d.text((dp(24), y + dp(50)), "电池优化与精确闹钟都已开启", font=F(8, False), fill=(46, 125, 50))
    d.text((dp(24), y + dp(70)), "运行日志", font=F(11), fill=ON_SURF)
    d.text((dp(24), y + dp(86)), "查看闹钟与切换记录", font=F(8, False), fill=ON_VAR)

    return bottom_nav(c, 2)


shots = [screen_wallpapers(), screen_groups(), screen_settings()]
labels = ["壁纸", "分组", "设置"]

pad = 40
top = 110
W = pad * 2 + PW * 3 + pad * 2
H = top + PH + pad * 2 + 30
sheet = Image.new("RGB", (W, H), (232, 230, 238))
d = ImageDraw.Draw(sheet)
d.text((pad, 34), "手机端界面 · 沿用平板竖屏版式", font=ImageFont.truetype(BOLD, 34), fill=(32, 30, 38))
d.text((pad, 78), "1080×2340（411dp 宽）· 底部导航 · 两列网格 · 状态卡紧凑化", font=ImageFont.truetype(REG, 18), fill=(96, 92, 104))

for i, (shot, label) in enumerate(zip(shots, labels)):
    x = pad + i * (PW + pad)
    # 机身圆角
    frame = Image.new("RGBA", (PW + 16, PH + 16), (0, 0, 0, 0))
    ImageDraw.Draw(frame).rounded_rectangle([0, 0, PW + 15, PH + 15], radius=34, fill=(20, 20, 24, 60))
    frame = frame.filter(ImageFilter.GaussianBlur(10))
    sheet.paste(frame, (x - 8, top - 8 + 6), frame)
    body = Image.new("RGBA", (PW + 12, PH + 12), (255, 255, 255, 255))
    body.paste(shot, (6, 6))
    mask = Image.new("L", ((PW + 12) * 4, (PH + 12) * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, (PW + 12) * 4 - 1, (PH + 12) * 4 - 1], radius=120, fill=255)
    sheet.paste(body, (x - 6, top - 6), mask.resize((PW + 12, PH + 12), Image.LANCZOS))
    ImageDraw.Draw(sheet).text((x + PW // 2, H - 26), label, font=ImageFont.truetype(BOLD, 20),
                               fill=(70, 66, 78), anchor="mm")

sheet.save(os.path.join(OUT, "phone_preview.png"))
print("saved", sheet.size)
