"""把用户提供的图标裁到只剩中间图案，其余全部纯白，再输出自适应图标资产。"""
import os

from PIL import Image, ImageDraw

SRC = r"C:\Users\ROG\.dsh\attachments\v1\objects\56\563da4ba3743d350a3f620b505e707205c047210a1ba31c435c7d5e6103d0032"
RES = r"D:\bizhiruanjian\app\src\main\res"
DENS = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
SS = 4
CONTENT = 0.60   # 图案占画布比例，落在启动器 72dp 安全区内
PAD = 4          # 裁切时留的余量（源图像素）
BOX = (48, 58, 276, 254)   # 实测的图案范围，右下角的投影线被排除在外

src = Image.open(SRC).convert("RGB")
W, H = src.size
px = src.load()

# 1) 把接近白的像素压成纯白（去掉原图投影、边缘淡紫、顶部那块淡黄渍）
for y in range(H):
    for x in range(W):
        r, g, b = px[x, y]
        if (r * 299 + g * 587 + b * 114) // 1000 >= 210:
            px[x, y] = (255, 255, 255)

# 2) 找图案的包围盒（明显比背景暗的像素才算图案）
minx, miny, maxx, maxy = BOX

box = (
    max(0, minx - PAD),
    max(0, miny - PAD),
    min(W, maxx + 1 + PAD),
    min(H, maxy + 1 + PAD),
)
print("artwork box:", box, "size:", box[2] - box[0], box[3] - box[1])

art = src.crop(box)


def fitted(size, mode):
    """把图案等比缩放到 CONTENT 比例内，居中放在纯白画布上"""
    n = size * SS
    im = art.copy()
    if mode == "mono":
        pxm = im.load()
        for y in range(im.size[1]):
            for x in range(im.size[0]):
                r, g, b = pxm[x, y]
                lum = (r * 299 + g * 587 + b * 114) // 1000
                pxm[x, y] = (255, 255, 255) if lum >= 200 else (0, 0, 0)
        im = im.convert("L").convert("RGB")
        # 单色层：黑图案 + 白底，转成 alpha
        mask = Image.eval(im.convert("L"), lambda v: 255 - v)
    # 等比缩放到目标框内
    box_max = int(n * CONTENT)
    w, h = im.size
    scale = min(box_max / w, box_max / h)
    tw, th = max(1, int(w * scale)), max(1, int(h * scale))
    resized = im.resize((tw, th), Image.LANCZOS)

    canvas = Image.new("RGBA", (n, n), (255, 255, 255, 255))
    canvas.paste(resized, ((n - tw) // 2, (n - th) // 2))

    if mode == "mono":
        m2 = mask.resize((tw, th), Image.LANCZOS)
        alpha = Image.new("L", (n, n), 0)
        alpha.paste(m2, ((n - tw) // 2, (n - th) // 2))
        out = Image.new("RGBA", (n, n), (255, 255, 255, 255))
        out.putalpha(alpha)
        canvas = out

    return canvas.resize((size, size), Image.LANCZOS)


for dens, size in DENS.items():
    folder = os.path.join(RES, f"mipmap-{dens}")
    os.makedirs(folder, exist_ok=True)
    Image.new("RGBA", (size, size), (255, 255, 255, 255)).save(
        os.path.join(folder, "ic_launcher_background.png")
    )
    fitted(size, "color").save(os.path.join(folder, "ic_launcher_foreground.png"))
    fitted(size, "mono").save(os.path.join(folder, "ic_launcher_monochrome.png"))
    print("done", dens)

# 预览
prev = Image.new("RGB", (1000, 600), (236, 234, 240))
fg = fitted(432, "color")
bg = Image.new("RGBA", (432, 432), (255, 255, 255, 255))
full = Image.alpha_composite(bg, fg)
for i, mask in enumerate(["circle", "squircle"]):
    size = 320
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
    prev.paste(out, (80 + i * 400, 100), out)

# 放到深色壁纸上看看
bgp = Image.open(r"C:\Windows\Web\Wallpaper\Windows\img0.jpg").convert("RGB").resize((1000, 200))
prev.paste(bgp, (0, 400))
ic = full.resize((150, 150), Image.LANCZOS)
prev.paste(ic, (80, 425), ic)
prev.save(r"D:\bizhiruanjian\preview\icon_v3_preview.png")
print("preview ok")
