"""把用户提供的图标转成自适应图标资产（背景/前景/单色）。"""
import os

from PIL import Image, ImageDraw

SRC = r"C:\Users\ROG\.dsh\attachments\v1\objects\56\563da4ba3743d350a3f620b505e707205c047210a1ba31c435c7d5e6103d0032"
RES = r"D:\bizhiruanjian\app\src\main\res"
DENS = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
SS = 4

src = Image.open(SRC).convert("RGBA")
W, H = src.size
px = src.load()

# 把接近白的背景压成纯白，去掉原图的淡紫边缘/阴影
for y in range(H):
    for x in range(W):
        r, g, b, a = px[x, y]
        if (r * 299 + g * 587 + b * 114) // 1000 >= 234:
            px[x, y] = (255, 255, 255, 255)

# 图案在整张图里的占比（留一点边，避免贴边）
CONTENT = 1.0  # 图案按画布 86% 缩放，落在 72dp 安全区内


def make_foreground(size):
    n = size * SS
    canvas = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    target = int(n * CONTENT)
    im = src.resize((target, target), Image.LANCZOS)
    canvas.paste(im, ((n - target) // 2, (n - target) // 2), im)
    return canvas.resize((size, size), Image.LANCZOS)


def make_monochrome(size):
    """按亮度做 alpha，得到单色剪影（主题图标用）"""
    n = size * SS
    big = src.resize((int(n * CONTENT), int(n * CONTENT)), Image.LANCZOS).convert("RGB")
    w, h = big.size
    mask = Image.new("L", (w, h), 0)
    mp = mask.load()
    bp = big.load()
    for y in range(h):
        for x in range(w):
            r, g, b = bp[x, y]
            lum = (r * 299 + g * 587 + b * 114) // 1000
            # 越暗越不透明；纯白背景 → 0
            alpha = max(0, min(255, int((250 - lum) * 1.6)))
            mp[x, y] = alpha
    out = Image.new("RGBA", (w, h), (255, 255, 255, 255))
    out.putalpha(mask)
    canvas = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    canvas.paste(out, ((n - w) // 2, (n - h) // 2), out)
    return canvas.resize((size, size), Image.LANCZOS)


def make_background(size):
    return Image.new("RGBA", (size, size), (255, 255, 255, 255))


for dens, size in DENS.items():
    folder = os.path.join(RES, f"mipmap-{dens}")
    os.makedirs(folder, exist_ok=True)
    make_background(size).save(os.path.join(folder, "ic_launcher_background.png"))
    make_foreground(size).save(os.path.join(folder, "ic_launcher_foreground.png"))
    make_monochrome(size).save(os.path.join(folder, "ic_launcher_monochrome.png"))
    print("done", dens)

# 预览：两种遮罩 + 深浅壁纸上的效果
prev = Image.new("RGB", (1000, 560), (238, 236, 242))
fg = make_foreground(432)
bg = make_background(432)
full = Image.alpha_composite(bg, fg)
for i, mask in enumerate(["circle", "squircle"]):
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
    prev.paste(out, (90 + i * 420, 80), out)

# 放在深色壁纸上看一眼
bgp = Image.open(r"C:\Windows\Web\Wallpaper\Windows\img0.jpg").convert("RGB").resize((1000, 560))
prev.paste(bgp.crop((0, 0, 220, 220)), (700, 330))
prev.paste(out if False else full.resize((180, 180), Image.LANCZOS), (720, 350),
           full.resize((180, 180), Image.LANCZOS))
prev.save(r"D:\bizhiruanjian\preview\icon_v2_preview.png")
print("preview ok")
