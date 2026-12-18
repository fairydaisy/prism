#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把桌宠表情包的白底抠成透明（从边缘做洪水填充，人物内部的白色不会被误伤）。

用法：python tools/make_memes_alpha.py
输入：app/app/src/main/assets/pet/memes/*.png
输出：原地覆盖为 RGBA（透明度来自白底抠除）
"""
import os
import sys
from collections import deque

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MEME_DIR = os.path.join(ROOT, "app", "app", "src", "main", "assets", "pet", "memes")

WHITE_MIN = 238      # 三通道都 >= 这个值算“可能的白底”
EDGE_TOLERANCE = 6   # 边缘像素判定白底时更严格一点，防止吃进描边

def flood_white(img):
    w, h = img.size
    px = img.load()
    alpha = img.split()[3].load()
    seen = bytearray(w * h)
    q = deque()

    def is_white(x, y):
        r, g, b, a = px[x, y]
        return a > 0 and r >= WHITE_MIN and g >= WHITE_MIN and b >= WHITE_MIN

    # 只从四条边开始，这样人物内部的白色（裙摆、眼白）不会被挖掉
    for x in range(w):
        for y in (0, h - 1):
            if is_white(x, y):
                q.append((x, y))
                seen[y * w + x] = 1
    for y in range(h):
        for x in (0, w - 1):
            if not seen[y * w + x] and is_white(x, y):
                q.append((x, y))
                seen[y * w + x] = 1

    cleared = 0
    while q:
        x, y = q.popleft()
        px[x, y] = (px[x, y][0], px[x, y][1], px[x, y][2], 0)
        alpha[x, y] = 0
        cleared += 1
        for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
            if 0 <= nx < w and 0 <= ny < h and not seen[ny * w + nx]:
                seen[ny * w + nx] = 1
                if is_white(nx, ny):
                    q.append((nx, ny))
    return cleared


def main():
    if not os.path.isdir(MEME_DIR):
        print("找不到目录：%s" % MEME_DIR)
        return 1
    names = sorted(n for n in os.listdir(MEME_DIR) if n.lower().endswith(".png"))
    if not names:
        print("目录里没有 png")
        return 1
    for name in names:
        path = os.path.join(MEME_DIR, name)
        img = Image.open(path).convert("RGBA")
        before = img.size
        cleared = flood_white(img)
        img.save(path, "PNG", optimize=True)
        print("%-16s %sx%s 抠掉 %d 像素" % (name, before[0], before[1], cleared))
    print("完成：%d 张" % len(names))
    return 0


if __name__ == "__main__":
    sys.exit(main())
