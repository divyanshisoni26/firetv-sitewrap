"""Draw icon.png (512x512) and banner.png (640x360, for res/drawable-xhdpi) for an app, and print its accent colour.

Usage: python3 make_icons.py "App Name" OUT_DIR [SITE_URL] [ICON_URL]

If ICON_URL is given it is used as the logo. Otherwise the site's own icon
(apple-touch-icon / icon links / favicon.ico) is fetched from SITE_URL. When no
usable image is found, a letter icon is drawn instead. Prints the accent colour
as a hex number (e.g. 0xFF3EA6FF) for the app's UI.
"""
import colorsys
import hashlib
import io
import os
import re
import sys
import urllib.parse
import urllib.request

from PIL import Image, ImageDraw, ImageFilter, ImageFont

FONTS = [
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf",
    "/Library/Fonts/Arial Bold.ttf",
    "/System/Library/Fonts/Supplemental/Arial Bold.ttf",
    "C:/Windows/Fonts/arialbd.ttf",
]
UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"


def log(msg):
    print("make_icons: " + msg, file=sys.stderr)


def font(size):
    for path in FONTS:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    try:
        return ImageFont.load_default(size=size)  # Pillow >= 10.1
    except TypeError:
        return ImageFont.load_default()


def fetch(url, limit=3_000_000):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "*/*"})
    with urllib.request.urlopen(req, timeout=10) as r:
        return r.read(limit), r.geturl()


def load_image(data):
    try:
        im = Image.open(io.BytesIO(data))
        if getattr(im, "format", "") == "ICO":
            # pick the largest frame in a .ico
            sizes = sorted(im.info.get("sizes", []) or [im.size])
            im.size = sizes[-1]
        im = im.convert("RGBA")
        return im if min(im.size) >= 32 else None
    except Exception:
        return None


def icon_candidates(site_url):
    """Icon URLs for a site, best first."""
    found = []
    try:
        html, final = fetch(site_url, 600_000)
        text = html.decode("utf-8", "replace")
        for tag in re.findall(r"<link\b[^>]*>", text, re.I):
            rel = re.search(r'rel\s*=\s*["\']?([^"\'>]+)', tag, re.I)
            href = re.search(r'href\s*=\s*["\']?([^"\'\s>]+)', tag, re.I)
            if not rel or not href:
                continue
            rel = rel.group(1).lower()
            if "icon" not in rel or "mask" in rel:
                continue
            sizes = re.search(r'sizes\s*=\s*["\']?(\d+)', tag, re.I)
            size = int(sizes.group(1)) if sizes else (180 if "apple" in rel else 32)
            url = urllib.parse.urljoin(final, href.group(1).replace("&amp;", "&"))
            if url.lower().split("?")[0].endswith(".svg"):
                continue
            found.append((size, url))
        site_url = final
    except Exception as e:
        log("could not read %s (%s)" % (site_url, e))
    found.sort(key=lambda x: -x[0])
    urls = [u for _, u in found]
    for path in ("/apple-touch-icon.png", "/apple-touch-icon-precomposed.png", "/favicon.ico"):
        urls.append(urllib.parse.urljoin(site_url, path))
    seen, out = set(), []
    for u in urls:
        if u not in seen:
            seen.add(u)
            out.append(u)
    return out


def find_logo(site_url, icon_url):
    if icon_url:
        try:
            data, _ = fetch(icon_url)
            im = load_image(data)
        except Exception as e:
            im, data = None, str(e)
        if im is not None:
            log("using icon %s (%dx%d)" % (icon_url, im.size[0], im.size[1]))
            return im
        # Shown as a warning on the GitHub Actions run page.
        print("::warning::Icon link did not give a usable image (%s): %s. Using the site's own icon instead."
              % (icon_url, data if isinstance(data, str) else "not a PNG/JPG/ICO, or smaller than 32 px"), file=sys.stderr)
    urls = icon_candidates(site_url) if site_url else []
    for u in urls:
        try:
            data, _ = fetch(u)
        except Exception:
            continue
        im = load_image(data)
        if im is not None:
            log("using icon %s (%dx%d)" % (u, im.size[0], im.size[1]))
            return im
    if urls:
        log("no usable icon found, drawing a letter icon")
    return None


def dominant(im):
    """A vivid colour from the logo, ignoring transparent, near-white and near-black pixels."""
    small = im.resize((48, 48))
    best, score = None, -1
    buckets = {}
    pixels = small.get_flattened_data() if hasattr(small, "get_flattened_data") else small.getdata()
    for r, g, b, a in pixels:
        if a < 128:
            continue
        h, l, s = colorsys.rgb_to_hls(r / 255, g / 255, b / 255)
        if l > 0.92 or l < 0.08:
            continue
        key = (int(h * 18), int(s * 4))
        buckets.setdefault(key, []).append((r, g, b, s))
    for px in buckets.values():
        sc = len(px) * (0.3 + sum(p[3] for p in px) / len(px))
        if sc > score:
            score = sc
            best = tuple(sum(p[i] for p in px) // len(px) for i in range(3))
    return best


def vivid(rgb):
    h, l, s = colorsys.rgb_to_hls(*(v / 255 for v in rgb))
    l = min(max(l, 0.45), 0.62)
    s = max(s, 0.55)
    return tuple(int(v * 255) for v in colorsys.hls_to_rgb(h, l, s))


def main():
    if len(sys.argv) < 3:
        sys.exit('usage: make_icons.py "App Name" OUT_DIR [SITE_URL] [ICON_URL]')
    name, out = sys.argv[1].strip(), sys.argv[2]
    site = sys.argv[3] if len(sys.argv) > 3 else ""
    icon_url = sys.argv[4] if len(sys.argv) > 4 else ""
    if not name:
        sys.exit("make_icons.py: app name is empty")
    os.makedirs(out, exist_ok=True)

    logo = find_logo(site, icon_url) if (site or icon_url) else None
    if logo is not None and dominant(logo):
        accent = vivid(dominant(logo))
    else:
        h = hashlib.md5(name.encode("utf-8")).digest()
        accent = vivid((40 + h[0] % 160, 40 + h[1] % 160, 90 + h[2] % 160))

    # Background: deep gradient tinted by the accent colour.
    hh, ll, ss = colorsys.rgb_to_hls(*(v / 255 for v in accent))
    top = tuple(int(v * 255) for v in colorsys.hls_to_rgb(hh, 0.24, min(1, ss * 0.9)))
    bottom = tuple(int(v * 255) for v in colorsys.hls_to_rgb(hh, 0.07, min(1, ss * 0.7)))

    def bg(w, ht):
        im = Image.new("RGB", (w, ht))
        d = ImageDraw.Draw(im)
        for y in range(ht):
            t = y / max(1, ht - 1)
            d.line([(0, y), (w, y)], fill=tuple(int(top[i] * (1 - t) + bottom[i] * t) for i in range(3)))
        # soft glow in the upper left
        glow = Image.new("L", (w, ht), 0)
        ImageDraw.Draw(glow).ellipse((-w * 0.3, -ht * 0.6, w * 0.8, ht * 0.7), fill=70)
        glow = glow.filter(ImageFilter.GaussianBlur(max(w, ht) / 6))
        im.paste(Image.new("RGB", (w, ht), accent), (0, 0), glow)
        return im

    def place_logo(canvas, box_size, center):
        lg = logo.copy()
        lg.thumbnail((box_size, box_size), Image.LANCZOS)
        if max(lg.size) < box_size:  # small favicons: scale up crisply
            f = box_size / max(lg.size)
            lg = lg.resize((max(1, int(lg.size[0] * f)), max(1, int(lg.size[1] * f))),
                           Image.NEAREST if max(logo.size) <= 64 else Image.LANCZOS)
        # white rounded plate behind logos that are mostly dark or transparent
        plate = Image.new("RGBA", (int(box_size * 1.28),) * 2, (0, 0, 0, 0))
        r = int(box_size * 0.26)
        ImageDraw.Draw(plate).rounded_rectangle((0, 0, plate.size[0] - 1, plate.size[1] - 1), r, fill=(255, 255, 255, 255))
        shadow = Image.new("RGBA", (plate.size[0] + 40, plate.size[1] + 40), (0, 0, 0, 0))
        ImageDraw.Draw(shadow).rounded_rectangle((20, 26, 20 + plate.size[0], 26 + plate.size[1]), r, fill=(0, 0, 0, 110))
        shadow = shadow.filter(ImageFilter.GaussianBlur(12))
        cx, cy = center
        canvas.paste(shadow, (int(cx - shadow.size[0] / 2), int(cy - shadow.size[1] / 2)), shadow)
        w, ht = logo.size
        corners = [logo.getpixel(p)[3] for p in ((0, 0), (w - 1, 0), (0, ht - 1), (w - 1, ht - 1))]
        if min(corners) > 200 and 0.9 < w / ht < 1.1:
            # Opaque square logo: fill the rounded tile with it instead of framing it.
            full = logo.resize(plate.size, Image.LANCZOS)
            mask = Image.new("L", plate.size, 0)
            ImageDraw.Draw(mask).rounded_rectangle((0, 0, plate.size[0] - 1, plate.size[1] - 1), r, fill=255)
            canvas.paste(full, (int(cx - plate.size[0] / 2), int(cy - plate.size[1] / 2)), mask)
            return
        canvas.paste(plate, (int(cx - plate.size[0] / 2), int(cy - plate.size[1] / 2)), plate)
        canvas.paste(lg, (int(cx - lg.size[0] / 2), int(cy - lg.size[1] / 2)), lg)

    def text_c(d, xy, w, ht, text, f, fill="white"):
        b = d.textbbox((0, 0), text, font=f)
        d.text((xy[0] + (w - (b[2] - b[0])) / 2 - b[0], xy[1] + (ht - (b[3] - b[1])) / 2 - b[1]), text, font=f, fill=fill)

    # Icon
    ic = bg(512, 512)
    if logo is not None:
        place_logo(ic, 300, (256, 256))
    else:
        d = ImageDraw.Draw(ic)
        text_c(d, (0, 0), 512, 512, name[0].upper(), font(300))
    ic.save(os.path.join(out, "icon.png"))

    # Banner (shown in the Fire TV apps row)
    bn = bg(640, 360).convert("RGBA")
    d = ImageDraw.Draw(bn)
    if logo is not None:
        place_logo(bn, 150, (150, 180))
        area_x, area_w = 270, 340
    else:
        area_x, area_w = 30, 580
    sz = 76
    f = font(sz)
    while d.textlength(name, font=f) > area_w and sz > 28:
        sz -= 2
        f = font(sz)
    text_c(d, (area_x, 0), area_w, 360, name, f)
    d.rectangle((0, 352, 640, 360), fill=accent)
    bn.convert("RGB").save(os.path.join(out, "banner.png"))  # 320x180 dp at xhdpi

    print("0xFF%02X%02X%02X" % accent)


if __name__ == "__main__":
    main()
