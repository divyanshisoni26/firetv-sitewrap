"""Draw icon.png (512x512) and banner.png (320x180) for an app name.

Usage: python3 make_icons.py "App Name" OUT_DIR
"""
import hashlib
import os
import sys

from PIL import Image, ImageDraw, ImageFont

FONTS = [
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf",
    "/Library/Fonts/Arial Bold.ttf",
    "/System/Library/Fonts/Supplemental/Arial Bold.ttf",
    "C:/Windows/Fonts/arialbd.ttf",
]


def font(size):
    for path in FONTS:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    try:
        return ImageFont.load_default(size=size)  # Pillow >= 10.1
    except TypeError:
        return ImageFont.load_default()


def main():
    if len(sys.argv) != 3:
        sys.exit('usage: make_icons.py "App Name" OUT_DIR')
    name, out = sys.argv[1].strip(), sys.argv[2]
    if not name:
        sys.exit("make_icons.py: app name is empty")

    h = hashlib.md5(name.encode("utf-8")).digest()
    c1 = (40 + h[0] % 120, 40 + h[1] % 120, 90 + h[2] % 140)
    c2 = tuple(v // 2 for v in c1)

    def grad(w, ht):
        im = Image.new("RGB", (w, ht))
        d = ImageDraw.Draw(im)
        for y in range(ht):
            t = y / ht
            d.line([(0, y), (w, y)], fill=tuple(int(c1[i] * (1 - t) + c2[i] * t) for i in range(3)))
        return im

    def centred(d, w, ht, text, f):
        b = d.textbbox((0, 0), text, font=f)
        d.text(((w - (b[2] - b[0])) / 2 - b[0], (ht - (b[3] - b[1])) / 2 - b[1]), text, font=f, fill="white")

    os.makedirs(out, exist_ok=True)

    ic = grad(512, 512)
    centred(ImageDraw.Draw(ic), 512, 512, name[0].upper(), font(300))
    ic.save(os.path.join(out, "icon.png"))

    bn = grad(320, 180)
    d = ImageDraw.Draw(bn)
    sz = 44
    f = font(sz)
    while d.textlength(name, font=f) > 280 and sz > 14:
        sz -= 2
        f = font(sz)
    centred(d, 320, 180, name, f)
    bn.save(os.path.join(out, "banner.png"))


if __name__ == "__main__":
    main()
