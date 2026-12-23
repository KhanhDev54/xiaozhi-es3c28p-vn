#!/usr/bin/env python3
"""Sinh core/BubbleGlyphs.kt từ phông Roboto (OFL): make_glyphs.py r400.ttf r500.ttf r700.ttf > BubbleGlyphs.kt

Mỗi dòng: ký tự, tỉ lệ rộng/cao, rồi lưới 10x14 mức sáng 0..f."""
import sys
from PIL import Image, ImageDraw, ImageFont

print('package vn.hudbridge.core\n')
print('/** Mẫu chữ số để đọc bong bóng VietMap. Sinh tự động bằng tools/make_glyphs.py từ phông Roboto (OFL), đừng sửa tay. */')
print('internal val BUBBLE_GLYPHS = """')
for path in sys.argv[1:]:
    font = ImageFont.truetype(path, 280)
    for ch in '0123456789mk':
        im = Image.new('L', (600, 500))
        ImageDraw.Draw(im).text((100, 80), ch, 255, font=font)
        g = im.crop(im.getbbox())
        cells = g.resize((10, 14), Image.BOX).tobytes()
        print(ch, f'{g.width / g.height:.3f}', ''.join('%x' % round(v / 17) for v in cells))
print('""".trim()')
