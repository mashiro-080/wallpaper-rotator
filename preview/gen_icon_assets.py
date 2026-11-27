"""生成自适应图标资产（前景/背景/单色），输出到 res/mipmap-*。"""
import math
import os

from PIL import Image, ImageDraw

RES = r"D:\bizhiruanjian\app\src\main\res"
DENS = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
SS = 4  # 超采样


def render(size, layer):
    n = size * SS
    u = n / 108.0
    img = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    def U(v):
        return int(round(v * u))

    if layer == "background":
        # 紫色渐变铺满
        for y in range(n):
            t = y / n
            c = (
                int(150 + (92 - 150) * t),
                int(105 + (40 - 105) * t),
                int(255 + (200 - 255) * t),
                255,
            )
            d.line([(0, y), (n, y)], fill=c)
        return img.resize((size, size), Image.LANCZOS)

    white = (255, 255, 255, 255)
    mono = (255, 255, 255, 255) if layer == "monochrome" else None

    # 卡片
    d.rounded_rectangle([U(24), U(28), U(78), U(74)], radius=U(10),
                        fill=mono or white, outline=None)
    if layer == "foreground":
        # 山
        d.polygon([(U(30), U(68)), (U(42), U(50)), (U(52), U(62)), (U(58), U(55)), (U(72), U(68))],
                  fill=(124, 58, 237, 255))
        # 太阳
        d.ellipse([U(52.5), U(34.5), U(63.5), U(45.5)], fill=(245, 158, 11, 255))

    # 徽标底
    bx, by, br = U(75), U(71), U(14)
    d.ellipse([bx - br, by - br, bx + br, by + br],
              fill=mono or (76, 29, 168, 255))
    if layer == "foreground":
        d.ellipse([bx - br, by - br, bx + br, by + br], outline=(255, 255, 255, 80), width=max(1, U(1.2)))

    # 循环箭头
    r = br * 0.64
    d.arc([bx - r, by - r, bx + r, by + r], start=60, end=310,
          fill=white, width=max(2, int(r * 0.42)))
    th = math.radians(40)
    px, py = bx + r * math.cos(th), by + r * math.sin(th)
    tx, ty = -math.sin(th), math.cos(th)
    nx, ny = math.cos(th), math.sin(th)
    s = r * 0.72
    d.polygon([
        (px + tx * s, py + ty * s),
        (px - tx * s * 0.5 + nx * s * 0.85, py - ty * s * 0.5 + ny * s * 0.85),
        (px - tx * s * 0.5 - nx * s * 0.85, py - ty * s * 0.5 - ny * s * 0.85),
    ], fill=white)

    return img.resize((size, size), Image.LANCZOS)


for dens, size in DENS.items():
    folder = os.path.join(RES, f"mipmap-{dens}")
    os.makedirs(folder, exist_ok=True)
    for layer, name in [("background", "ic_launcher_background"),
                        ("foreground", "ic_launcher_foreground"),
                        ("monochrome", "ic_launcher_monochrome")]:
        render(size, layer).save(os.path.join(folder, f"{name}.png"))
    print("done", dens, size)

# 预览合成图（圆形 + 圆角两种遮罩下的效果）
prev = Image.new("RGB", (1100, 520), (247, 246, 250))
fg = render(432, "foreground")
bg = render(432, "background")
full = Image.alpha_composite(bg, fg)
for i, (label, mask) in enumerate([("圆形遮罩", "circle"), ("圆角遮罩", "squircle")]):
    size = 300
    im = full.resize((size, size), Image.LANCZOS)
    m = Image.new("L", (size * 4, size * 4), 0)
    md = ImageDraw.Draw(m)
    if mask == "circle":
        md.ellipse([0, 0, size * 4 - 1, size * 4 - 1], fill=255)
    else:
        md.rounded_rectangle([0, 0, size * 4 - 1, size * 4 - 1], radius=int(size * 4 * 0.235), fill=255)
    m = m.resize((size, size), Image.LANCZOS)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(im, (0, 0), m)
    prev.paste(out, (90 + i * 380, 90), out)
    ImageDraw.Draw(prev).text((90 + i * 380, 410), label, font=None, fill=(60, 58, 66))

prev.save(r"D:\bizhiruanjian\preview\icon_applied.png")
print("preview saved")
