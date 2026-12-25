#!/usr/bin/env python3
"""Vẽ ảnh thử cho VietMapBubbleTest: make_bubble_frames.py r400.ttf r700.ttf ../app/src/test/resources/bubble

Bong bóng tự vẽ theo bố cục của VietMap Live (đục 80 %) trên nền giả bản đồ nhiều màu.
Mỗi tệp là gzip của: rộng, cao (2 byte mỗi số), rồi các điểm ảnh RGB."""
import gzip
import os
import random
import struct
import sys
from PIL import Image, ImageDraw, ImageFont

REGULAR, BOLD, OUT = sys.argv[1:4]
SS = 3


def street_map(w, h, seed):
    rnd = random.Random(seed)
    im = Image.new('RGB', (w, h), (242, 243, 245))
    d = ImageDraw.Draw(im)
    for _ in range(14):
        x, y = rnd.randrange(w), rnd.randrange(h)
        d.rectangle([x, y, x + rnd.randrange(40, 200), y + rnd.randrange(40, 200)],
                    fill=rnd.choice([(200, 230, 201), (156, 192, 249), (232, 234, 237), (255, 240, 200)]))
    for _ in range(16):
        d.line([rnd.randrange(w), rnd.randrange(h), rnd.randrange(w), rnd.randrange(h)],
               fill=rnd.choice([(255, 255, 255), (253, 214, 99), (66, 133, 244), (120, 120, 130)]), width=rnd.randrange(3, 16))
    return im


def draw(name, size, at, scale=1.0, limit='60', ahead=((None, '--'), (None, '--')), over=False, bubble=True, seed=1, lone_sign=False):
    im = street_map(*size, seed)
    layer = im.resize((size[0] * SS, size[1] * SS))
    d = ImageDraw.Draw(layer)
    k = scale * SS
    ox, oy = at[0] * SS, at[1] * SS
    font = lambda path, px: ImageFont.truetype(path, round(px * k))
    text = lambda x, y, t, f, c: d.text((ox + x * k, oy + y * k), t, fill=c, font=f, anchor='mm')

    def sign(x, y, r, number, px):
        d.ellipse([ox + (x - r) * k, oy + (y - r) * k, ox + (x + r) * k, oy + (y + r) * k], fill=(235, 50, 40))
        q = r * 0.81
        d.ellipse([ox + (x - q) * k, oy + (y - q) * k, ox + (x + q) * k, oy + (y + q) * k], fill=(255, 255, 255))
        text(x, y, number, font(BOLD, px), (0, 0, 0))

    if bubble:
        d.rounded_rectangle([ox, oy, ox + 357 * k, oy + 391 * k], 60 * k, outline=(60, 70, 100), width=round(3 * k),
                            fill=(180, 45, 40) if over else (21, 25, 36))
        d.line([ox, oy + 194 * k, ox + 357 * k, oy + 194 * k], fill=(160, 165, 180), width=round(3 * k))
        if limit:
            sign(94, 96, 68, limit, 54)
        else:
            d.ellipse([ox + 26 * k, oy + 28 * k, ox + 162 * k, oy + 164 * k], fill=(125, 125, 128))
        text(255, 76, '78' if over else '42', font(BOLD, 60), (255, 255, 255))
        text(255, 130, 'km/h', font(REGULAR, 34), (255, 255, 255))
        for x, (number, dist) in zip((95, 261), ahead):
            if number:
                sign(x, 272, 42, number, 33)
            else:
                d.ellipse([ox + (x - 42) * k, oy + 230 * k, ox + (x + 42) * k, oy + 314 * k], fill=(125, 125, 128))
            text(x, 338, dist, font(REGULAR, 32), (255, 255, 255))
    if lone_sign:
        sign(94, 96, 68, '80', 54)
    top = layer.resize(size, Image.LANCZOS)
    im = Image.blend(im, top, 0.8)
    with open(os.path.join(OUT, name + '.gz'), 'wb') as f:
        f.write(gzip.compress(struct.pack('>HH', *size) + im.tobytes(), 9, mtime=0))


os.makedirs(OUT, exist_ok=True)
draw('normal', (540, 640), (70, 120), ahead=(('50', '134m'), (None, '--')))
draw('over', (540, 640), (90, 100), limit='80', over=True, ahead=(('70', '96m'), ('40', '1.2km')), seed=2)
draw('no-limit', (540, 640), (70, 120), limit=None, ahead=(('50', '85m'), (None, '--')), seed=3)
draw('big-cut-off', (800, 900), (320, 90), scale=1.5, limit='120', ahead=(('90', '203m'), (None, '--')), seed=4)
draw('small', (540, 640), (200, 260), scale=0.7, limit='50', ahead=(('30', '47m'), (None, '--')), seed=5)
draw('map-only', (540, 640), (70, 120), bubble=False, lone_sign=True, seed=6)
