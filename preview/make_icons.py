"""两个应用图标设计方案（PIL 超采样绘制）。"""
import math
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = r"D:\bizhiruanjian\preview"
BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
REG = r"C:\Windows\Fonts\msyh.ttc"
S = 4
N = 108 * S


def F(sz, bold=True):
    try:
        return ImageFont.truetype(BOLD if bold else REG, sz)
    except Exception:
        return ImageFont.truetype(r"C:\Windows\Fonts\simhei.ttf", sz)


def u(v):
    return int(round(v * S))


def gradient(size, c1, c2):
    w, h = size
    base = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(base)
    for i in range(h):
        t = i / h
        c = tuple(int(c1[k] + (c2[k] - c1[k]) * t) for k in range(3))
        d.line([(0, i), (w, i)], fill=c)
    return base


def rot(layer, deg):
    return layer.rotate(deg, resample=Image.BICUBIC, center=(N // 2, N // 2))


def arrowhead(d, cx, cy, r, theta_deg, size=u(9), color=(255, 255, 255, 255)):
    """在圆周 theta 处画一个沿顺时针方向的箭头"""
    th = math.radians(theta_deg)
    px, py = cx + r * math.cos(th), cy + r * math.sin(th)
    tx, ty = -math.sin(th), math.cos(th)
    nx, ny = math.cos(th), math.sin(th)
    tip = (px + tx * size * 0.9, py + ty * size * 0.9)
    b1 = (px - tx * size * 0.5 + nx * size * 0.75, py - ty * size * 0.5 + ny * size * 0.75)
    b2 = (px - tx * size * 0.5 - nx * size * 0.75, py - ty * size * 0.5 - ny * size * 0.75)
    d.polygon([tip, b1, b2], fill=color)


def icon_a():
    """白卡片 + 右下角循环徽标"""
    c = gradient((N, N), (150, 105, 255), (92, 40, 200)).convert("RGBA")

    card = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    cd = ImageDraw.Draw(card)
    cd.rounded_rectangle([u(22), u(26), u(82), u(78)], radius=u(11), fill=(255, 255, 255, 255))
    # 卡内：山 + 太阳
    cd.polygon(
        [(u(28), u(70)), (u(42), u(50)), (u(53), u(63)), (u(60), u(55)), (u(76), u(70))],
        fill=(124, 58, 237, 255),
    )
    cd.ellipse([u(58), u(36), u(70), u(48)], fill=(245, 158, 11, 255))
    c = Image.alpha_composite(c, card)

    # 徽标
    bx, by = u(84), u(82)
    badge = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    bd = ImageDraw.Draw(badge)
    bd.ellipse([bx - u(17), by - u(17), bx + u(17), by + u(17)], fill=(76, 29, 168, 255))
    bd.ellipse([bx - u(17), by - u(17), bx + u(17), by + u(17)], outline=(255, 255, 255, 90), width=u(1.5))
    bd.arc([bx - u(11), by - u(11), bx + u(11), by + u(11)], start=60, end=310,
           fill=(255, 255, 255, 255), width=u(4.2))
    arrowhead(bd, bx, by, u(11), 40, size=u(10), color=(255, 255, 255, 255))
    c = Image.alpha_composite(c, badge)
    return c


def icon_b():
    """取景圆框 + 缺口环"""
    c = gradient((N, N), (38, 50, 72), (12, 18, 32)).convert("RGBA")

    # 圆底
    disc = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    ImageDraw.Draw(disc).ellipse([u(22), u(22), u(86), u(86)], fill=(255, 255, 255, 26))
    c = Image.alpha_composite(c, disc)

    # 山（裁在圆内）
    inner = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    idr = ImageDraw.Draw(inner)
    idr.polygon(
        [(u(18), u(88)), (u(46), u(46)), (u(60), u(66)), (u(68), u(56)), (u(94), u(88))],
        fill=(255, 255, 255, 255),
    )
    idr.ellipse([u(56), u(36), u(70), u(50)], fill=(245, 158, 11, 255))
    mask = Image.new("L", (N, N), 0)
    ImageDraw.Draw(mask).ellipse([u(22), u(22), u(86), u(86)], fill=255)
    clipped = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    clipped.paste(inner, (0, 0), mask)
    c = Image.alpha_composite(c, clipped)

    # 缺口环
    ring = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    rd = ImageDraw.Draw(ring)
    box = [u(22), u(22), u(86), u(86)]
    rd.arc(box, start=340, end=300, fill=(255, 255, 255, 250), width=u(5.5))
    arrowhead(rd, u(54), u(54), u(32), 300, size=u(12), color=(255, 255, 255, 250))
    c = Image.alpha_composite(c, ring)
    return c


def squircle(im, size, radius_ratio=0.235):
    mask = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size * 4 - 1, size * 4 - 1], radius=int(size * 4 * radius_ratio), fill=255
    )
    mask = mask.resize((size, size), Image.LANCZOS)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(im.resize((size, size), Image.LANCZOS), (0, 0), mask)
    return out


def shadowed(im, pad=24, blur=14, alpha=95):
    w, h = im.size
    canvas = Image.new("RGBA", (w + pad * 2, h + pad * 2), (0, 0, 0, 0))
    sh = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle(
        [pad + 2, pad + 9, pad + w + 2, pad + h + 9], radius=int(w * 0.235), fill=(0, 0, 0, alpha)
    )
    canvas = Image.alpha_composite(canvas, sh.filter(ImageFilter.GaussianBlur(blur)))
    canvas.alpha_composite(im, (pad, pad))
    return canvas


a = icon_a()
b = icon_b()
a.save(os.path.join(OUT, "icon_a.png"))
b.save(os.path.join(OUT, "icon_b.png"))

W, H = 1500, 980
board = Image.new("RGBA", (W, H), (247, 246, 250, 255))
d = ImageDraw.Draw(board)
d.text((60, 40), "应用图标 · 两个方案", font=F(38), fill=(28, 26, 32))
d.text((62, 94), "自适应图标：108×108 画布，内容都在中心 66dp 安全区内，可做圆角/圆形遮罩", font=F(16, False), fill=(96, 92, 104))

for i, (name, im, desc) in enumerate([
    ("方案 A · 卡片 + 循环徽标", a, "一张壁纸卡片，右下角一枚循环徽标，直白表达「换壁纸」"),
    ("方案 B · 取景圆框", b, "圆形取景框里的山与日出，外圈缺口环表示在轮换"),
]):
    cx = 70 + i * 720
    big = squircle(im, 250)
    board.alpha_composite(shadowed(big), (cx - 24, 150 - 24))
    d = ImageDraw.Draw(board)
    d.text((cx, 440), name, font=F(23), fill=(28, 26, 32))
    d.text((cx, 472), desc, font=F(15, False), fill=(96, 92, 104))

    for j, size in enumerate([96, 72, 48]):
        board.alpha_composite(squircle(im, size), (cx + j * 118, 540))
        d.text((cx + j * 118, 540 + size + 8), f"{size}px", font=F(12, False), fill=(120, 116, 128))

    strip = Image.new("RGBA", (600, 190), (0, 0, 0, 0))
    bg = Image.open(r"C:\Windows\Web\Wallpaper\Windows\img0.jpg").convert("RGB").resize((600, 190), Image.LANCZOS)
    bg = bg.filter(ImageFilter.GaussianBlur(22))
    dark = Image.new("RGBA", (600, 190), (0, 0, 0, 90))
    strip = Image.alpha_composite(bg.convert("RGBA"), dark)
    board.paste(strip, (cx - 20, 690))
    board.alpha_composite(squircle(im, 104), (cx + 18, 700))
    d = ImageDraw.Draw(board)
    d.text((cx + 70, 830), "壁纸轮播", font=F(14), fill=(255, 255, 255), anchor="mm")

board.convert("RGB").save(os.path.join(OUT, "icons_preview.png"))
print("done")
