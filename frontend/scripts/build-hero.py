#!/usr/bin/env python3
import colorsys
import json
import sys
from collections import Counter, deque
from pathlib import Path

from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / 'public' / 'products'
OUT = ROOT / 'public' / 'hero'
MAX = 1100
WHITE_MIN = 236
WHITE_CHROMA = 14
EDGE_BAND = 3
EDGE_CUT = 0


def find_source(slug):
    for ext in ('png', 'webp', 'jpg', 'jpeg'):
        p = SRC / f'{slug}.{ext}'
        if p.exists():
            return p
    raise SystemExit(f'no image for {slug} in {SRC}')


def has_white_background(img):
    w, h = img.size
    px = img.load()
    border = [px[x, y] for x in range(0, w, 7) for y in (0, h - 1)] + [px[x, y] for y in range(0, h, 7) for x in (0, w - 1)]
    if img.mode == 'RGBA':
        border = [p for p in border if p[3] > 10]
        if len(border) < 0.5 * (2 * w + 2 * h) / 7:
            return False
    white = sum(1 for p in border if min(p[:3]) >= WHITE_MIN)
    return white > 0.9 * len(border)


def cutout(img):
    rgb = img.convert('RGB')
    w, h = rgb.size
    data = rgb.tobytes()
    near = bytearray(w * h)
    for i in range(w * h):
        r, g, b = data[3 * i], data[3 * i + 1], data[3 * i + 2]
        lo, hi = min(r, g, b), max(r, g, b)
        near[i] = lo >= WHITE_MIN and hi - lo <= WHITE_CHROMA
    bg = bytearray(w * h)
    q = deque()
    for x in range(w):
        q.append(x); q.append((h - 1) * w + x)
    for y in range(h):
        q.append(y * w); q.append(y * w + w - 1)
    while q:
        i = q.pop()
        if bg[i] or not near[i]:
            continue
        bg[i] = 1
        x = i % w
        if x > 0: q.append(i - 1)
        if x < w - 1: q.append(i + 1)
        if i >= w: q.append(i - w)
        if i < w * (h - 1): q.append(i + w)

    bg_img = Image.frombytes('L', (w, h), bytes(v * 255 for v in bg))
    band = bg_img.filter(ImageFilter.MaxFilter(2 * EDGE_BAND + 1)).tobytes()
    out = bytearray(w * h * 4)
    for i in range(w * h):
        r, g, b = data[3 * i], data[3 * i + 1], data[3 * i + 2]
        if bg[i]:
            a = 0
        elif band[i]:
            a = max(0.0, min(1.0, (255 - min(r, g, b) - EDGE_CUT) / 70))
            if a > 0.02:
                r, g, b = (max(0, min(255, round((c - (1 - a) * 255) / a))) for c in (r, g, b))
            a = round(a * 255)
        else:
            a = 255
        out[4 * i:4 * i + 4] = bytes((r, g, b, a))
    return Image.frombytes('RGBA', (w, h), bytes(out))


def luminance(rgb):
    def lin(c):
        c /= 255
        return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = (lin(c) for c in rgb)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def contrast(l1, l2):
    hi, lo = max(l1, l2), min(l1, l2)
    return (hi + 0.05) / (lo + 0.05)


def hexc(rgb):
    return '#%02x%02x%02x' % tuple(max(0, min(255, round(c))) for c in rgb)


def hls(h, l, s):
    return tuple(c * 255 for c in colorsys.hls_to_rgb(h % 1, max(0, min(1, l)), max(0, min(1, s))))


def analyse(img):
    small = img.copy()
    small.thumbnail((200, 200))
    flat = small.get_flattened_data() if hasattr(small, 'get_flattened_data') else small.getdata()
    px = [p for p in flat if p[3] > 200]
    lum = sum(luminance(p[:3]) for p in px) / len(px)
    def bucket(p):
        return tuple((c // 24) * 24 + 12 for c in p[:3])
    sat = [p for p in px if colorsys.rgb_to_hls(*(c / 255 for c in p[:3]))[2] > 0.3 and 0.12 < colorsys.rgb_to_hls(*(c / 255 for c in p[:3]))[1] < 0.9]
    share = len(sat) / len(px)
    pool = sat if share > 0.12 else px
    dom = Counter(bucket(p) for p in pool).most_common(1)[0][0]
    members = [p for p in pool if bucket(p) == dom]
    dom = tuple(sum(p[i] for p in members) / len(members) for i in range(3))
    h, l, s = colorsys.rgb_to_hls(*(c / 255 for c in dom))
    if share > 0.12 and s > 0.3:
        kind = 'colour'
    elif lum > 0.35:
        kind = 'light'
    else:
        kind = 'dark'
    return dict(lum=lum, dominant=dom, hue=h, sat=s, light=l, share=share, kind=kind)


def palette(a):
    h, s = a['hue'], a['sat']
    if a['kind'] == 'light':
        sat = max(0.45, s)
        stops = [hls(h, 0.24, sat), hls(h + 0.02, 0.15, sat), hls(h + 0.05, 0.08, sat * 0.9)]
        dark_bg = True
    elif a['kind'] == 'dark':
        sat = 0.28 if s < 0.15 else min(0.5, s)
        stops = [hls(h, 0.95, sat), hls(h + 0.02, 0.89, sat), hls(h + 0.05, 0.81, sat * 0.9)]
        dark_bg = False
    else:
        sat = min(0.75, s)
        stops = [hls(h - 0.02, 0.96, sat), hls(h, 0.9, sat), hls(h + 0.03, 0.82, sat * 0.9)]
        dark_bg = False
    for _ in range(40):
        mid = luminance(stops[1])
        if contrast(mid, a['lum']) >= (3.2 if a['kind'] != 'light' else 4.5):
            break
        f = -0.015 if dark_bg else 0.012
        stops = [hls(*(lambda c: (c[0], min(0.975, c[1] + f), c[2]))(colorsys.rgb_to_hls(*(x / 255 for x in st)))) for st in stops]
    cr = contrast(luminance(stops[1]), a['lum'])
    glow = hls(h, 0.55, 0.9) if dark_bg else hls(h, 0.99, 0.5)
    ring = (255, 255, 255) if dark_bg else hls(h, 0.3, min(0.6, sat + 0.1))
    shadow = hls(h, 0.04, 0.6) if dark_bg else hls(h + 0.03, 0.22, min(0.7, sat + 0.1))
    return dict(
        bg=f'linear-gradient(115deg, {hexc(stops[0])} 0%, {hexc(stops[1])} 52%, {hexc(stops[2])} 100%)',
        glow=f'rgba({",".join(str(round(c)) for c in glow)}, {0.38 if dark_bg else 0.85})',
        ring=f'rgba({",".join(str(round(c)) for c in ring)}, {0.22 if dark_bg else 0.32})',
        shadow=f'rgba({",".join(str(round(c)) for c in shadow)}, {0.75 if dark_bg else 0.42})',
        theme='dark' if dark_bg else 'light',
    ), cr


def main(slugs):
    OUT.mkdir(parents=True, exist_ok=True)
    slides = []
    for slug in slugs:
        src = find_source(slug)
        img = Image.open(src)
        img = img.convert('RGBA') if img.mode in ('RGBA', 'LA', 'P') else img.convert('RGB')
        white = has_white_background(img)
        if img.width < 500:
            print(f'WARNING: {slug} source is only {img.width}px wide', file=sys.stderr)
        img.thumbnail((1600, 1600), Image.LANCZOS)
        cut = cutout(img) if white else img.convert('RGBA')
        bbox = cut.getchannel('A').point(lambda v: 255 if v > 8 else 0).getbbox()
        cut = cut.crop(bbox)
        cut.thumbnail((MAX, MAX), Image.LANCZOS)
        if cut.width < 500:
            print(f'WARNING: {slug} cutout is only {cut.width}px wide', file=sys.stderr)
        cut.save(OUT / f'{slug}.webp', 'WEBP', quality=88, method=6)
        a = analyse(cut)
        pal, cr = palette(a)
        ratio = round(cut.width / cut.height, 3)
        print(f'{slug}: {src.name} white_bg={white} out={cut.width}x{cut.height} kind={a["kind"]} '
              f'dominant={hexc(a["dominant"])} lum={a["lum"]:.3f} contrast={cr:.2f}', file=sys.stderr)
        slides.append(dict(slug=slug, image=f'/hero/{slug}.webp', ratio=ratio, **pal,
                           size=0.78, x=0, y=0, rotate=0))
    print(json.dumps(slides, indent=2))


if __name__ == '__main__':
    args = sys.argv[1:]
    while args and args[0].startswith('--'):
        flag, value = args.pop(0), int(args.pop(0))
        if flag == '--white-min':
            WHITE_MIN = value
        elif flag == '--chroma':
            WHITE_CHROMA = value
        elif flag == '--edge-cut':
            EDGE_CUT = value
        else:
            raise SystemExit(f'unknown option {flag}')
    main(args)
