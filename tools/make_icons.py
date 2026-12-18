"""生成 App 图标：从角色立绘裁出正面头像，铺在黑底圆角上，输出各档 mipmap。

用法：python tools/make_icons.py
"""
import os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "app", "src", "main", "assets", "pet", "character.png")
RES = os.path.join(ROOT, "app", "app", "src", "main", "res")

ICON_BG = (17, 17, 20, 255)


def to_rgba_white_transparent(im: Image.Image, thr: int = 244) -> Image.Image:
    im = im.convert("RGBA")
    px = im.load()
    w, h = im.size
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if r >= thr and g >= thr and b >= thr:
                px[x, y] = (r, g, b, 0)
    return im


def front_view(im: Image.Image) -> Image.Image:
    """右侧两张是侧/背面，正面那张在左三分之一里。"""
    w, h = im.size
    left = im.crop((0, 0, int(w * 0.36), h))
    left = to_rgba_white_transparent(left)
    box = left.getbbox()
    if box:
        left = left.crop(box)
    return left


def square_with_head(im: Image.Image) -> Image.Image:
    """取正面上半身（头 + 肩），裁成正方形。"""
    w, h = im.size
    head = im.crop((0, 0, w, int(h * 0.62)))
    side = max(head.size)
    canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    canvas.paste(head, ((side - head.width) // 2, (side - head.height) // 2), head)
    box = canvas.getbbox()
    return canvas.crop(box) if box else canvas


def rounded(size: int, radius_ratio: float = 0.22) -> Image.Image:
    bg = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(bg)
    r = int(size * radius_ratio)
    d.rounded_rectangle([0, 0, size - 1, size - 1], radius=r, fill=ICON_BG)
    return bg


def compose(head: Image.Image, size: int, pad_ratio: float) -> Image.Image:
    bg = rounded(size)
    inner = int(size * (1 - pad_ratio * 2))
    h2 = head.copy()
    h2.thumbnail((inner, inner), Image.LANCZOS)
    bg.alpha_composite(h2, ((size - h2.width) // 2, (size - h2.height) // 2))
    return bg


def main():
    src = Image.open(SRC)
    head = square_with_head(front_view(src))

    buckets = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for name, size in buckets.items():
        d = os.path.join(RES, "mipmap-" + name)
        os.makedirs(d, exist_ok=True)
        icon = compose(head, size, 0.10)
        icon.save(os.path.join(d, "ic_launcher.png"))
        icon.save(os.path.join(d, "ic_launcher_round.png"))
        print("wrote", d, size)

    # 自适应图标前景：432 见方，留 18% 安全边距
    drawable = os.path.join(RES, "drawable-nodpi")
    os.makedirs(drawable, exist_ok=True)
    fg = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
    h = head.copy()
    h.thumbnail((int(432 * 0.66), int(432 * 0.66)), Image.LANCZOS)
    fg.alpha_composite(h, ((432 - h.width) // 2, (432 - h.height) // 2))
    fg.save(os.path.join(drawable, "ic_launcher_foreground.png"))
    print("wrote adaptive foreground")

    # 顺手出一张 512 的商店预览图
    dist = os.path.join(ROOT, "dist")
    os.makedirs(dist, exist_ok=True)
    compose(head, 512, 0.10).save(os.path.join(dist, "icon-512.png"))
    print("wrote dist/icon-512.png")


if __name__ == "__main__":
    main()
