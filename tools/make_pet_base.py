"""从三视图立绘里裁出「单只大肥鱼」并抠成透明背景，输出 assets/pet/base.png。

桌宠默认形象必须用它：character.png 是三视图（三只并排），直接当默认图会闪一下三个脑袋，
而且它没有 alpha 通道，铺在浮窗上会是一块白底。

用法：python tools/make_pet_base.py
"""
import os

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "app", "src", "main", "assets", "pet", "character.png")
OUT = os.path.join(ROOT, "app", "app", "src", "main", "assets", "pet", "base.png")

WHITE_THR = 244


def knock_out_white(im: Image.Image) -> Image.Image:
    im = im.convert("RGBA")
    px = im.load()
    w, h = im.size
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if r >= WHITE_THR and g >= WHITE_THR and b >= WHITE_THR:
                px[x, y] = (r, g, b, 0)
    return im


def main() -> None:
    src = Image.open(SRC)
    w, h = src.size
    # 正面视图在左边一栏，右侧是侧面/背面
    front = src.crop((0, 0, int(w * 0.36), h))
    front = knock_out_white(front)
    box = front.getbbox()
    if box:
        front = front.crop(box)
    # 统一到最长边 640，够 104dp 的浮窗和高分屏用
    long_side = max(front.size)
    if long_side > 640:
        scale = 640.0 / long_side
        front = front.resize(
            (max(1, int(front.width * scale)), max(1, int(front.height * scale))),
            Image.LANCZOS,
        )
    front.save(OUT)
    print("wrote", OUT, front.size)


if __name__ == "__main__":
    main()
