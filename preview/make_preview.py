"""生成小组件外观预览图（PIL 合成的示意图，不是运行截图）。"""
import math
import os
import random

from PIL import Image, ImageDraw, ImageFilter, ImageFont

random.seed(11)

OUT_DIR = r"D:\bizhiruanjian\preview"
os.makedirs(OUT_DIR, exist_ok=True)

FONT_BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
FONT_REG = r"C:\Windows\Fonts\msyh.ttc"


def font(size, bold=True):
    try:
        return ImageFont.truetype(FONT_BOLD if bold else FONT_REG, size)
    except Exception:
        return ImageFont.truetype(r"C:\Windows\Fonts\simhei.ttf", size)


def lerp(c1, c2, t):
    return tuple(int(c1[i] + (c2[i] - c1[i]) * t) for i in range(3))


def make_wallpaper(w, h):
    """黄昏山脉 + 湖面反光的合成壁纸。"""
    base = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(base)

    horizon = int(h * 0.62)
    sky_top = (10, 16, 44)
    sky_mid = (86, 62, 120)
    sky_low = (255, 156, 92)

    for y in range(horizon):
        t = y / horizon
        if t < 0.6:
            c = lerp(sky_top, sky_mid, t / 0.6)
        else:
            c = lerp(sky_mid, sky_low, (t - 0.6) / 0.4)
        d.line([(0, y), (w, y)], fill=c)

    # 太阳
    sun = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sun)
    cx, cy = int(w * 0.66), int(horizon * 0.92)
    for i in range(40, 0, -1):
        r = int(h * 0.02 * i)
        a = int(70 * (1 - i / 40) ** 2)
        sd.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(255, 238, 190, a))
    sd.ellipse([cx - int(h * 0.045), cy - int(h * 0.045), cx + int(h * 0.045), cy + int(h * 0.045)],
               fill=(255, 246, 214, 255))
    sun = sun.filter(ImageFilter.GaussianBlur(int(h * 0.012)))
    base = Image.alpha_composite(base.convert("RGBA"), sun).convert("RGB")
    d = ImageDraw.Draw(base)

    # 湖面（下半部分）
    water_top = (26, 22, 48)
    water_bottom = (10, 12, 26)
    for y in range(horizon, h):
        t = (y - horizon) / (h - horizon)
        d.line([(0, y), (w, y)], fill=lerp(water_top, water_bottom, t ** 0.7))

    # 远处山脉
    ridges = [
        (0.62, (74, 62, 108), 210, 70),
        (0.66, (42, 40, 78), 170, 55),
        (0.70, (20, 20, 46), 140, 40),
    ]
    for base_y, color, amp, step in ridges:
        pts = [(-10, h)]
        x = -10
        rnd = random.Random(int(base_y * 1000))
        while x < w + 10:
            x += rnd.randint(step, step * 2)
            pts.append((x, h * base_y + rnd.randint(-amp // 2, amp // 2)))
        pts.append((w + 10, h))
        layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        ImageDraw.Draw(layer).polygon(pts, fill=color + (235,))
        base = Image.alpha_composite(base.convert("RGBA"), layer).convert("RGB")

    # 湖面太阳倒影
    refl = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    rd = ImageDraw.Draw(refl)
    for i in range(26):
        y = horizon + int(i * h * 0.008)
        a = int(48 * (1 - i / 26))
        ww = int(w * (0.02 + i * 0.006))
        rd.ellipse([cx - ww, y - 3, cx + ww, y + 3], fill=(255, 210, 150, a))
    refl = refl.filter(ImageFilter.GaussianBlur(6))
    base = Image.alpha_composite(base.convert("RGBA"), refl).convert("RGB")

    base = base.filter(ImageFilter.GaussianBlur(0.5))
    return base


W, H = 1800, 2300


def cover(path, w, h):
    src = Image.open(path).convert("RGB")
    sw, sh = src.size
    ratio = w / h
    if sw / sh > ratio:
        ch, cw = sh, int(sh * ratio)
    else:
        cw, ch = sw, int(sw / ratio)
    cx, cy = (sw - cw) // 2, (sh - ch) // 2
    return src.crop((cx, cy, cx + cw, cy + ch)).resize((w, h), Image.LANCZOS)


REAL = r"C:\Windows\Web\Wallpaper\Windows\img0.jpg"
if os.path.exists(REAL):
    wall = cover(REAL, W, H)
else:
    wall = make_wallpaper(W, H)

# 桌面暗角
vig = Image.new("L", (W, H), 0)
ImageDraw.Draw(vig).ellipse(
    [-W * 0.25, -H * 0.25, W * 1.25, H * 1.25], fill=255
)
vig = vig.filter(ImageFilter.GaussianBlur(120))
dark = Image.new("RGB", (W, H), (0, 0, 0))
canvas = Image.composite(wall, Image.blend(wall, dark, 0.45), vig).convert("RGBA")

CARD_W, CARD_H = 1160, 372
RADIUS = 38


def rounded_mask(w, h, r, scale=4):
    m = Image.new("L", (w * scale, h * scale), 0)
    ImageDraw.Draw(m).rounded_rectangle(
        [0, 0, w * scale - 1, h * scale - 1], radius=r * scale, fill=255
    )
    return m.resize((w, h), Image.LANCZOS)


def crop_fill(src, w, h, zoom=1.0, ox=0.5, oy=0.5):
    sw, sh = src.size
    ratio = w / h
    if sw / sh > ratio:
        ch, cw = sh, int(sh * ratio)
    else:
        cw, ch = sw, int(sw / ratio)
    cw, ch = int(cw / zoom), int(ch / zoom)
    cx, cy = int((sw - cw) * ox), int((sh - ch) * oy)
    return src.crop((cx, cy, cx + cw, cy + ch)).resize((w, h), Image.LANCZOS)


def text_width(s, f):
    return ImageDraw.Draw(Image.new("RGBA", (8, 8))).textlength(s, font=f)


def build_card(variant):
    card = Image.new("RGBA", (CARD_W, CARD_H), (0, 0, 0, 0))
    crops = {
        "A": (1.18, 0.40, 0.50),
        "B": (1.32, 0.52, 0.58),
        "C": (1.12, 0.34, 0.44),
        "D": (1.45, 0.46, 0.52),
    }
    zoom, ox, oy = crops.get(variant, (1.2, 0.5, 0.5))
    bg = crop_fill(wall, CARD_W, CARD_H, zoom=zoom, ox=ox, oy=oy)
    card.paste(bg, (0, 0))

    if variant == "B":
        scrim = Image.new("RGBA", (CARD_W, CARD_H), (0, 0, 0, 0))
        sd = ImageDraw.Draw(scrim)
        span = int(CARD_H * 0.62)
        for i in range(span):
            y = CARD_H - i
            t = i / span
            sd.line([(0, y), (CARD_W, y)], fill=(4, 6, 12, int(135 * (1 - t) ** 1.5)))
        card = Image.alpha_composite(card, scrim)

    card.putalpha(rounded_mask(CARD_W, CARD_H, RADIUS))

    border = Image.new("RGBA", (CARD_W, CARD_H), (0, 0, 0, 0))
    ImageDraw.Draw(border).rounded_rectangle(
        [1, 1, CARD_W - 2, CARD_H - 2], radius=RADIUS, outline=(255, 255, 255, 90), width=2
    )
    card = Image.alpha_composite(card, border)

    label = "换一张"
    if variant == "A":
        f = font(33)
        bw, bh = int(text_width(label, f)) + 62, 72
        bx, by = CARD_W - bw - 30, CARD_H - bh - 26
        btn = Image.new("RGBA", (CARD_W, CARD_H), (0, 0, 0, 0))
        bd = ImageDraw.Draw(btn)
        bd.rounded_rectangle([bx + 2, by + 6, bx + bw + 2, by + bh + 6], radius=bh // 2, fill=(0, 0, 0, 120))
        btn = btn.filter(ImageFilter.GaussianBlur(10))
        card = Image.alpha_composite(card, btn)
        btn2 = Image.new("RGBA", (CARD_W, CARD_H), (0, 0, 0, 0))
        ImageDraw.Draw(btn2).rounded_rectangle([bx, by, bx + bw, by + bh], radius=bh // 2, fill=(14, 16, 22, 168))
        card = Image.alpha_composite(card, btn2)
        ImageDraw.Draw(card).text(
            (bx + bw / 2, by + bh / 2 - 1), label, font=f, fill=(255, 255, 255, 255), anchor="mm"
        )
    elif variant == "B":
        f = font(33)
        bw, bh = int(text_width(label, f)) + 62, 72
        bx, by = CARD_W - bw - 30, CARD_H - bh - 26
        btn = Image.new("RGBA", (CARD_W, CARD_H), (0, 0, 0, 0))
        ImageDraw.Draw(btn).rounded_rectangle([bx, by, bx + bw, by + bh], radius=bh // 2, fill=(255, 255, 255, 240))
        card = Image.alpha_composite(card, btn)
        ImageDraw.Draw(card).text(
            (bx + bw / 2, by + bh / 2 - 1), label, font=f, fill=(18, 20, 28, 255), anchor="mm"
        )
    elif variant == "C":
        f = font(31)
        bw, bh = int(text_width(label, f)) + 52, 68
        bx, by = CARD_W - bw - 28, (CARD_H - bh) // 2
        btn = Image.new("RGBA", (CARD_W, CARD_H), (0, 0, 0, 0))
        bd = ImageDraw.Draw(btn)
        bd.rounded_rectangle([bx, by, bx + bw, by + bh], radius=20, fill=(10, 12, 18, 150))
        bd.rounded_rectangle([bx, by, bx + bw, by + bh], radius=20, outline=(255, 255, 255, 130), width=2)
        card = Image.alpha_composite(card, btn)
        ImageDraw.Draw(card).text(
            (bx + bw / 2, by + bh / 2 - 1), label, font=f, fill=(255, 255, 255, 255), anchor="mm"
        )
    return card


def paste_card(canvas, card, y):
    x = (W - CARD_W) // 2
    shadow = Image.new("RGBA", (CARD_W + 160, CARD_H + 160), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        [80, 92, 80 + CARD_W, 92 + CARD_H], radius=RADIUS, fill=(0, 0, 0, 150)
    )
    shadow = shadow.filter(ImageFilter.GaussianBlur(26))
    canvas.alpha_composite(shadow, (x - 80, y - 80))
    canvas.alpha_composite(card, (x, y))


hd = ImageDraw.Draw(canvas)
hd.text((72, 58), "桌面小组件 · 外观方案", font=font(52), fill=(255, 255, 255, 250))
hd.text(
    (74, 136),
    "背景 = 当前壁纸（铺满整块），除「换一张」按钮外没有任何文字",
    font=font(29, bold=False),
    fill=(255, 255, 255, 200),
)

variants = [
    ("A", 236, "A · 右下角深色胶囊"),
    ("B", 728, "B · 底部压暗 + 白色胶囊"),
    ("C", 1220, "C · 右侧居中 · 带描边"),
    ("D", 1712, "D · 无按钮，点整块就换"),
]

for name, y, caption in variants:
    card = build_card(name)
    paste_card(canvas, card, y)
    chip_w = int(text_width(caption, font(23, bold=False))) + 40
    chip = Image.new("RGBA", (chip_w, 54), (0, 0, 0, 0))
    cd = ImageDraw.Draw(chip)
    cd.rounded_rectangle([0, 0, chip_w - 1, 53], radius=15, fill=(8, 10, 18, 165))
    cd.text((20, 27), caption, font=font(23, bold=False), fill=(255, 255, 255, 235), anchor="lm")
    canvas.alpha_composite(chip, (72, y + CARD_H // 2 - 27))

out = os.path.join(OUT_DIR, "widget_preview.png")
canvas.convert("RGB").save(out)
print("saved", out, canvas.size)