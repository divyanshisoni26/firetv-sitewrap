import sys, hashlib
from PIL import Image, ImageDraw, ImageFont
name, out = sys.argv[1], sys.argv[2]
h = hashlib.md5(name.encode()).digest()
c1 = (40 + h[0] % 120, 40 + h[1] % 120, 90 + h[2] % 140)
c2 = (c1[0] // 2, c1[1] // 2, c1[2] // 2)
F = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
def grad(w, h_):
    im = Image.new("RGB", (w, h_)); d = ImageDraw.Draw(im)
    for y in range(h_):
        t = y / h_
        d.line([(0, y), (w, y)], fill=tuple(int(c1[i] * (1 - t) + c2[i] * t) for i in range(3)))
    return im
ic = grad(512, 512); d = ImageDraw.Draw(ic)
f = ImageFont.truetype(F, 300); L = name[0].upper()
b = d.textbbox((0, 0), L, font=f); d.text(((512 - (b[2]-b[0])) / 2 - b[0], (512 - (b[3]-b[1])) / 2 - b[1]), L, font=f, fill="white")
ic.save(out + "/icon.png")
bn = grad(320, 180); d = ImageDraw.Draw(bn)
sz = 44
f = ImageFont.truetype(F, sz)
while d.textlength(name, font=f) > 280 and sz > 14:
    sz -= 2; f = ImageFont.truetype(F, sz)
b = d.textbbox((0, 0), name, font=f)
d.text(((320 - (b[2]-b[0])) / 2 - b[0], (180 - (b[3]-b[1])) / 2 - b[1]), name, font=f, fill="white")
bn.save(out + "/banner.png")
