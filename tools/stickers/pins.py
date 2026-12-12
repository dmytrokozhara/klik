"""Klik sticker pack "Значки": ironic Ukrainian enamel-pin stickers.

Style after a market stand of enamel pin badges: a metal outline (black or gold), flat enamel
colours with a little gloss, round badges with text around the edge, die-cut lettering,
house plants, black cats, a potato with opinions. Each sticker is a 512x512 SVG rendered with
rsvg-convert and saved as WebP. Fonts: Montserrat, Caveat, Pangolin, Rubik Mono One (OFL).
"""
import math
import os
import subprocess
import sys
from xml.sax.saxutils import escape

from PIL import Image, ImageFont

OUT = sys.argv[1] if len(sys.argv) > 1 else "/home/claude/pins-out"
os.makedirs(OUT, exist_ok=True)

INK = "#1f1d26"     # black metal
GOLD = "#b48a32"    # gold metal
CREAM = "#fbf3dc"
WHITE = "#ffffff"
SAGE = "#a9cfa6"
MINT = "#cfe8d2"
LEAF = "#4f9a52"
LEAF2 = "#2f6e3c"
LEAF3 = "#7dbb5e"
PINK = "#f4a3b8"
HOT = "#e45a8a"
MUSTARD = "#efbd4a"
TERRA = "#cf6a45"
LILAC = "#b79be6"
SKY = "#93c6ec"
NAVY = "#2b2f4f"
GREY = "#b9bcc8"
POTATO = "#e3a95c"

FONTS = {
    "Montserrat": "/usr/share/fonts/truetype/google-fonts/ofl/montserrat/Montserrat[wght].ttf",
    "Caveat": "/root/.fonts/Caveat[wght].ttf",
    "Pangolin": "/root/.fonts/Pangolin-Regular.ttf",
    "Rubik Mono One": "/root/.fonts/RubikMonoOne-Regular.ttf",
}
_font_cache = {}


def _font(family, size, weight):
    key = (family, size, weight)
    if key not in _font_cache:
        f = ImageFont.truetype(FONTS[family], size)
        try:
            f.set_variation_by_axes([weight])
        except Exception:
            pass
        _font_cache[key] = f
    return _font_cache[key]


def width(s, family="Montserrat", size=40, weight=800, ls=0):
    return _font(family, size, weight).getlength(s) + ls * max(len(s) - 1, 0)


def M(color=INK, w=7):
    """A metal outline."""
    return f'stroke="{color}" stroke-width="{w}" stroke-linejoin="round" stroke-linecap="round"'


def T(x, y, s, size=40, fill=INK, family="Montserrat", weight=800, anchor="middle", ls=0, rot=None, extra=""):
    tr = f' transform="rotate({rot:.2f} {x:.1f} {y:.1f})"' if rot is not None else ""
    return (f'<text x="{x:.1f}" y="{y:.1f}" font-family="{family}" font-weight="{weight}" font-size="{size}" '
            f'text-anchor="{anchor}" fill="{fill}" letter-spacing="{ls}"{tr}{extra}>{escape(s)}</text>')


def fit(s, maxw, size, family="Montserrat", weight=800, ls=0):
    while size > 8 and width(s, family, size, weight, ls) > maxw:
        size -= 1
    return size


def arc(cx, cy, r, s, size, fill=INK, family="Montserrat", weight=800, top=True, ls=2):
    """Text along a circle: over the top (reads clockwise) or along the bottom (reads left to right).
    r is the radius of the middle of the letters."""
    f = _font(family, size, weight)
    ws = [f.getlength(ch) + ls for ch in s]
    total = sum(ws) - ls
    cap = size * 0.7
    out = ""
    acc = 0.0
    for ch, w in zip(s, ws):
        mid = acc + (w - ls) / 2
        if top:
            rb = r - cap / 2  # baseline inside, letters grow outward
            th = -math.pi / 2 - total / 2 / rb + mid / rb
            rot = math.degrees(th) + 90
        else:
            rb = r + cap / 2  # baseline outside, letters grow inward
            th = math.pi / 2 + total / 2 / rb - mid / rb
            rot = math.degrees(th) - 90
        x, y = cx + rb * math.cos(th), cy + rb * math.sin(th)
        out += T(x, y, ch, size, fill, family, weight, rot=rot)
        acc += w
    return out


def gloss(d, w=8, op=0.55):
    """A white highlight stroke, like light on enamel."""
    return f'<path d="{d}" fill="none" stroke="#fff" stroke-width="{w}" stroke-linecap="round" opacity="{op}"/>'


def face(cx, cy, s=1.0, mood="smile", cheeks=True, eye=INK):
    e, dx = 7 * s, 20 * s
    out = ""
    if mood == "grumpy":
        out += f'<path d="M{cx-dx-9*s},{cy-12*s} L{cx-dx+8*s},{cy-6*s} M{cx+dx+9*s},{cy-12*s} L{cx+dx-8*s},{cy-6*s}" stroke="{eye}" stroke-width="{4.5*s}" stroke-linecap="round"/>'
    if mood == "content":
        out += f'<path d="M{cx-dx-8*s},{cy} Q{cx-dx},{cy+7*s} {cx-dx+8*s},{cy} M{cx+dx-8*s},{cy} Q{cx+dx},{cy+7*s} {cx+dx+8*s},{cy}" fill="none" stroke="{eye}" stroke-width="{4.5*s}" stroke-linecap="round"/>'
    else:
        out += f'<circle cx="{cx-dx}" cy="{cy}" r="{e}" fill="{eye}"/><circle cx="{cx+dx}" cy="{cy}" r="{e}" fill="{eye}"/>'
        out += f'<circle cx="{cx-dx+2.5*s}" cy="{cy-2.5*s}" r="{2.4*s}" fill="#fff"/><circle cx="{cx+dx+2.5*s}" cy="{cy-2.5*s}" r="{2.4*s}" fill="#fff"/>'
    if cheeks:
        out += f'<ellipse cx="{cx-dx-10*s}" cy="{cy+13*s}" rx="{8*s}" ry="{5*s}" fill="{PINK}" opacity="0.9"/>'
        out += f'<ellipse cx="{cx+dx+10*s}" cy="{cy+13*s}" rx="{8*s}" ry="{5*s}" fill="{PINK}" opacity="0.9"/>'
    if mood in ("smile", "content"):
        out += f'<path d="M{cx-8*s},{cy+11*s} Q{cx},{cy+19*s} {cx+8*s},{cy+11*s}" fill="none" stroke="{eye}" stroke-width="{4.5*s}" stroke-linecap="round"/>'
    elif mood in ("flat", "grumpy"):
        out += f'<path d="M{cx-8*s},{cy+15*s} L{cx+8*s},{cy+15*s}" stroke="{eye}" stroke-width="{4.5*s}" stroke-linecap="round"/>'
    elif mood == "o":
        out += f'<ellipse cx="{cx}" cy="{cy+15*s}" rx="{5*s}" ry="{6*s}" fill="{eye}"/>'
    return out


def star(cx, cy, r, fill, stroke=INK, sw=5, k=0.45):
    pts = []
    for i in range(10):
        a = -math.pi / 2 + i * math.pi / 5
        rr = r if i % 2 == 0 else r * k
        pts.append(f"{cx + rr * math.cos(a):.1f},{cy + rr * math.sin(a):.1f}")
    return f'<polygon points="{" ".join(pts)}" fill="{fill}" {M(stroke, sw)}/>'


def sparkle(cx, cy, r, fill=WHITE, stroke=INK, sw=4):
    d = f"M{cx},{cy-r} Q{cx+r*0.18},{cy-r*0.18} {cx+r},{cy} Q{cx+r*0.18},{cy+r*0.18} {cx},{cy+r} Q{cx-r*0.18},{cy+r*0.18} {cx-r},{cy} Q{cx-r*0.18},{cy-r*0.18} {cx},{cy-r} Z"
    return f'<path d="{d}" fill="{fill}" {M(stroke, sw)}/>'


def leaf(x, y, length, angle, fill=LEAF, stroke=INK, sw=5, wide=0.42, vein=True):
    """A pointed leaf from (x, y) at angle (degrees, 0 = up)."""
    L, W = length, length * wide
    d = f"M0,0 C{W},{-L*0.25} {W*0.8},{-L*0.8} 0,{-L} C{-W*0.8},{-L*0.8} {-W},{-L*0.25} 0,0 Z"
    v = f'<path d="M0,-4 L0,{-L*0.82}" stroke="{stroke}" stroke-width="{sw*0.6}" stroke-linecap="round" opacity="0.8"/>' if vein else ""
    return f'<g transform="translate({x},{y}) rotate({angle})"><path d="{d}" fill="{fill}" {M(stroke, sw)}/>{v}</g>'


def flower(cx, cy, r, petal=PINK, center=MUSTARD, n=5, stroke=INK):
    out = ""
    for i in range(n):
        a = 2 * math.pi * i / n
        out += f'<circle cx="{cx + r*0.62*math.cos(a):.1f}" cy="{cy + r*0.62*math.sin(a):.1f}" r="{r*0.5:.1f}" fill="{petal}" {M(stroke, 4)}/>'
    out += f'<circle cx="{cx}" cy="{cy}" r="{r*0.34:.1f}" fill="{center}" {M(stroke, 4)}/>'
    return out


def head():
    return """<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 512 512">
<defs>
  <filter id="die" x="-20%" y="-20%" width="140%" height="140%">
    <feMorphology in="SourceAlpha" operator="dilate" radius="10" result="fat"/>
    <feFlood flood-color="#ffffff"/>
    <feComposite in2="fat" operator="in" result="border"/>
    <feGaussianBlur in="fat" stdDeviation="5" result="blur"/>
    <feOffset in="blur" dy="5" result="drop"/>
    <feFlood flood-color="#000000" flood-opacity="0.25"/>
    <feComposite in2="drop" operator="in" result="shadow"/>
    <feMerge><feMergeNode in="shadow"/><feMergeNode in="border"/><feMergeNode in="SourceGraphic"/></feMerge>
  </filter>
</defs>
<g filter="url(#die)">
"""


stickers = {}

# ---------------------------------------------------------------- 1. Щоденний треш: клуб тих, хто вижив
s = f'<circle cx="256" cy="256" r="214" fill="{NAVY}" {M(INK, 9)}/>'
s += f'<circle cx="256" cy="256" r="142" fill="{CREAM}" {M(INK, 7)}/>'
s += '<clipPath id="c1"><circle cx="256" cy="256" r="139"/></clipPath><g clip-path="url(#c1)">'
for i, c in enumerate([HOT, MUSTARD, LEAF3, SKY, LILAC]):
    r = 190 - i * 22
    s += f'<path d="M{256 - r + 40},{420} A{r},{r} 0 0 1 {256 + r + 40},{420}" fill="none" stroke="{c}" stroke-width="22"/>'
s += '</g>'
s += f'<path d="M168,270 C140,270 136,226 170,222 C168,186 214,176 230,198 C244,166 296,168 304,204 C338,196 360,236 334,262 C350,286 320,304 300,296 L190,296 C166,300 152,282 168,270 Z" fill="{GREY}" {M()}/>'
s += gloss("M186,214 C190,200 206,196 216,202", 7)
s += face(250, 248, 1.0, "grumpy", cheeks=False)
s += f'<path d="M236,300 L218,342 L244,338 L228,384 L270,326 L246,330 L262,300 Z" fill="{MUSTARD}" {M(INK, 5)}/>'
s += arc(256, 256, 179, "ЩОДЕННИЙ ТРЕШ", 34, WHITE, top=True, ls=3)
s += arc(256, 256, 179, "КЛУБ ТИХ, ХТО ВИЖИВ", 28, WHITE, top=False, ls=2)
s += star(48 + 3, 256, 11, MUSTARD, INK, 3) + star(464 - 3, 256, 11, MUSTARD, INK, 3)
stickers["01_shchodennyi_tresh"] = s

# ---------------------------------------------------------------- 2. Огірки емоційної підтримки
s = f'<rect x="150" y="66" width="212" height="58" rx="14" fill="#c99a52" {M()}/>'
s += ''.join(f'<path d="M{x},74 L{x},116" stroke="{INK}" stroke-width="3" opacity="0.35"/>' for x in range(170, 352, 16))
s += f'<path d="M150,124 L362,124 L376,150 C392,170 392,190 392,210 L392,410 C392,440 370,462 340,462 L172,462 C142,462 120,440 120,410 L120,210 C120,190 120,170 136,150 Z" fill="#e4f1d2" {M()}/>'
s += '<clipPath id="c2"><path d="M150,128 L362,128 L374,152 C388,170 388,190 388,210 L388,410 C388,437 368,458 340,458 L172,458 C144,458 124,437 124,410 L124,210 C124,190 124,170 138,152 Z"/></clipPath><g clip-path="url(#c2)">'
s += '<rect x="110" y="170" width="300" height="300" fill="#cfe3a2"/>'
for (x, y, a, c) in [(160, 300, -8, LEAF), (214, 290, 6, LEAF3), (270, 296, -4, LEAF), (330, 292, 8, LEAF3),
                     (176, 410, 5, LEAF3), (236, 404, -6, LEAF), (298, 410, 4, LEAF3), (356, 400, -8, LEAF)]:
    s += f'<g transform="rotate({a} {x} {y})"><rect x="{x-30}" y="{y-78}" width="60" height="156" rx="30" fill="{c}" {M(INK, 5)}/>'
    s += ''.join(f'<circle cx="{x + dx}" cy="{y + dy}" r="3.5" fill="{LEAF2}"/>' for dx, dy in [(-10, -40), (8, -10), (-6, 22), (10, 50), (-12, 60)])
    s += '</g>'
s += '</g>'
s += gloss("M140,200 L140,400", 10, 0.6) + gloss("M372,190 L372,240", 8, 0.5)
s += f'<rect x="146" y="214" width="220" height="140" rx="22" fill="{CREAM}" {M(INK, 6)}/>'
s += T(256, 262, "огірки", 50, LEAF2, "Caveat", 700)
s += T(256, 304, "емоційної", 44, LEAF2, "Caveat", 700)
s += T(256, 342, "підтримки", 44, LEAF2, "Caveat", 700)
stickers["02_ogirky"] = s

# ---------------------------------------------------------------- 3. Позитивна картопелька
s = f'<path d="M256,52 C352,52 410,130 418,240 C426,360 380,456 256,456 C132,456 86,360 94,240 C102,130 160,52 256,52 Z" fill="{POTATO}" {M()}/>'
s += ''.join(f'<ellipse cx="{x}" cy="{y}" rx="{rx}" ry="{rx*0.7}" fill="#c98a3e"/>' for x, y, rx in [(170, 120, 9), (350, 140, 7), (130, 400, 8), (380, 400, 10), (330, 90, 5)])
s += gloss("M150,110 C170,82 200,70 226,66", 9)
s += face(256, 150, 1.25, "flat")
s += f'<rect x="96" y="218" width="320" height="176" rx="16" fill="{WHITE}" {M(INK, 6)}/>'
s += T(256, 260, "Позитивна картопля", fit("Позитивна картопля", 290, 28), INK)
for i, line in enumerate(["Я лише маленька", "картопелька, але", "я в тебе вірю.", "Ти зможеш!"]):
    s += T(256, 294 + i * 26, line, 25, INK, "Pangolin", 400)
s += f'<ellipse cx="96" cy="300" rx="22" ry="26" fill="{POTATO}" {M()}/><ellipse cx="416" cy="300" rx="22" ry="26" fill="{POTATO}" {M()}/>'
s += f'<ellipse cx="200" cy="456" rx="34" ry="16" fill="{POTATO}" {M()}/><ellipse cx="312" cy="456" rx="34" ry="16" fill="{POTATO}" {M()}/>'
stickers["03_kartoplia"] = s

# ---------------------------------------------------------------- 4. На свій захист: мене лишили без нагляду
rows = [("НА СВІЙ", WHITE, INK), ("ЗАХИСТ", INK, WHITE), ("МЕНЕ ЛИШИЛИ", WHITE, INK), ("БЕЗ НАГЛЯДУ", INK, WHITE)]
s = f'<rect x="56" y="104" width="400" height="304" rx="10" fill="{INK}" {M("#8f929e", 8)}/>'
y = 112
for i, (txt, bg, fg) in enumerate(rows):
    h = 88 if i == 1 else 64
    s += f'<rect x="64" y="{y}" width="384" height="{h}" fill="{bg}"/>'
    size = fit(txt, 350, 64 if i == 1 else 40, "Rubik Mono One", 400)
    s += T(256, y + h / 2 + size * 0.36, txt, size, fg, "Rubik Mono One", 400)
    y += h + 8
stickers["04_bez_nagliadu"] = s

# ---------------------------------------------------------------- 5. Звучить як твоя проблема
s = '<g transform="rotate(-6 256 256)">'
s += f'<path d="M70,170 C70,150 84,140 104,140 L408,140 C428,140 442,150 442,170 L442,356 C442,376 428,386 408,386 L104,386 C84,386 70,376 70,356 Z" fill="{WHITE}" {M(INK, 8)}/>'
s += T(256, 214, "ЗВУЧИТЬ ЯК", fit("ЗВУЧИТЬ ЯК", 300, 52, "Montserrat", 900, 2), INK, "Montserrat", 900, ls=2)
s += T(256, 318, "твоя проблема", fit("твоя проблема", 350, 96, "Caveat", 700), INK, "Caveat", 700)
s += f'<path d="M120,336 Q256,356 392,330" fill="none" stroke="{HOT}" stroke-width="8" stroke-linecap="round"/>'
s += '</g>'
s += sparkle(440, 120, 26, MUSTARD) + sparkle(78, 396, 18, PINK)
stickers["05_tvoia_problema"] = s

# ---------------------------------------------------------------- 6. Нахабство
s = f'<rect x="58" y="70" width="396" height="300" rx="34" fill="{WHITE}" {M(INK, 8)}/>'
for i, line in enumerate(["НЕ ЗНАЮ, ДЕ ТИ", "ВЗЯВ СТІЛЬКИ", "НАХАБСТВА,", "АЛЕ ПОКЛАДИ", "НА МІСЦЕ"]):
    s += T(256, 128 + i * 50, line, fit(line, 340, 40), INK)
for x, y, a in [(150, 420, -60), (190, 430, -20), (330, 432, 20), (370, 420, 60), (256, 440, 0)]:
    s += leaf(x, y, 70, a, LEAF, INK, 5)
s += flower(196, 392, 46, PINK) + flower(316, 392, 46, HOT) + flower(256, 410, 40, "#f7d3df") + flower(130, 390, 28, MUSTARD, WHITE) + flower(384, 392, 28, LILAC)
stickers["06_nakhabstvo"] = s

# ---------------------------------------------------------------- 7. Побічні квести
s = f'<g transform="rotate(-35 256 256)"><rect x="244" y="20" width="24" height="330" rx="6" fill="#dfe3ea" {M()}/>'
s += f'<path d="M244,20 L256,0 L268,20 Z" fill="#dfe3ea" {M()}/>'
s += f'<rect x="196" y="350" width="120" height="22" rx="10" fill="{MUSTARD}" {M()}/><rect x="244" y="372" width="24" height="80" rx="8" fill="#8a5a3c" {M()}/>'
s += f'<circle cx="256" cy="464" r="16" fill="{MUSTARD}" {M()}/></g>'
s += f'<path d="M86,150 L426,150 L426,380 L86,380 Z" fill="#f3e2b5" {M()}/>'
s += f'<rect x="64" y="132" width="42" height="266" rx="21" fill="#e6cd92" {M()}/><rect x="406" y="132" width="42" height="266" rx="21" fill="#e6cd92" {M()}/>'
s += T(256, 200, "Я НЕ ПРОКРАСТИНУЮ —", fit("Я НЕ ПРОКРАСТИНУЮ —", 290, 30), INK)
s += T(256, 246, "я проходжу", 48, INK, "Caveat", 700)
s += T(256, 304, "ПОБІЧНІ", 50, "#9b2c3a", "Rubik Mono One", 400)
s += T(256, 356, "КВЕСТИ", 50, "#9b2c3a", "Rubik Mono One", 400)
s += star(390, 120, 20, MUSTARD) + star(120, 420, 16, MUSTARD)
stickers["07_pobichni_kvesty"] = s

# ---------------------------------------------------------------- 8. Не обіймаюсь (кактус)
s = f'<path d="M206,330 L206,120 C206,76 306,76 306,120 L306,330 Z" fill="{LEAF}" {M(GOLD, 8)}/>'
s += f'<path d="M206,250 L164,250 C140,250 132,232 132,212 L132,160 C132,140 164,140 164,160 L164,214 L206,214" fill="{LEAF}" {M(GOLD, 8)}/>'
s += f'<path d="M306,220 L350,220 C372,220 380,204 380,184 L380,130 C380,110 348,110 348,130 L348,186 L306,186" fill="{LEAF}" {M(GOLD, 8)}/>'
s += ''.join(f'<path d="M{x},{y} l-7,-5 M{x},{y} l7,-5" stroke="{CREAM}" stroke-width="3" stroke-linecap="round"/>' for x, y in [(230, 120), (282, 130), (240, 290), (290, 300), (148, 180), (364, 150), (230, 230), (284, 252)])
s += gloss("M222,120 C222,104 232,96 244,94", 8)
s += face(256, 170, 1.05, "grumpy", cheeks=True)
s += f'<path d="M156,330 L356,330 L336,452 L176,452 Z" fill="{TERRA}" {M(GOLD, 8)}/><rect x="144" y="316" width="224" height="36" rx="8" fill="#e0805c" {M(GOLD, 8)}/>'
s += f'<path d="M70,370 L112,370 L112,440 L70,440 L92,405 Z" fill="#7b2733" {M(GOLD, 6)}/><path d="M442,370 L400,370 L400,440 L442,440 L420,405 Z" fill="#7b2733" {M(GOLD, 6)}/>'
s += f'<path d="M96,362 L416,362 L416,428 L96,428 Z" fill="{INK}" {M(GOLD, 6)}/>'
s += T(256, 406, "НЕ ОБІЙМАЮСЬ", fit("НЕ ОБІЙМАЮСЬ", 290, 34), "#f2d27a")
stickers["08_ne_obiimaius"] = s

# ---------------------------------------------------------------- 9. Дорослість: 1 зірка
s = f'<rect x="60" y="120" width="392" height="272" rx="30" fill="{WHITE}" {M(INK, 8)}/>'
for i in range(5):
    s += star(116 + i * 70, 184, 30, MUSTARD if i == 0 else WHITE, INK, 5)
s += T(256, 290, "ДОРОСЛІСТЬ.", fit("ДОРОСЛІСТЬ.", 350, 56, "Montserrat", 900), INK, "Montserrat", 900)
s += T(256, 344, "1 зірка. Не рекомендую.", fit("1 зірка. Не рекомендую.", 340, 30, "Montserrat", 600), "#5b5866", "Montserrat", 600)
stickers["09_doroslist"] = s

# ---------------------------------------------------------------- 10. Хвилинку, дай себе накрутити
s = f'<ellipse cx="256" cy="256" rx="178" ry="226" fill="{WHITE}" {M(INK, 9)}/>'
s += f'<ellipse cx="256" cy="256" rx="160" ry="208" fill="none" stroke="{INK}" stroke-width="3"/>'
s += T(256, 118, "ХВИЛИНКУ,", fit("ХВИЛИНКУ,", 200, 34, "Montserrat", 900, 2), INK, "Montserrat", 900, ls=2)
import random
rnd = random.Random(7)
for k in range(34):
    a = rnd.uniform(0, 2 * math.pi)
    rr = rnd.uniform(0, 1) ** 0.6
    x = 256 + 92 * rr * math.cos(a)
    y = 236 + 74 * rr * math.sin(a)
    s += leaf(round(x), round(y), rnd.randint(46, 62), rnd.randint(0, 359), rnd.choice([LEAF2, LEAF, "#245a30"]), INK, 4, 0.5)
s += f'<rect x="240" y="312" width="9" height="40" fill="{INK}"/><rect x="263" y="312" width="9" height="40" fill="{INK}"/>'
s += f'<ellipse cx="240" cy="354" rx="13" ry="6" fill="{INK}"/><ellipse cx="272" cy="354" rx="13" ry="6" fill="{INK}"/>'
s += T(256, 394, "ДАЙ СЕБЕ", fit("ДАЙ СЕБЕ", 210, 30, "Montserrat", 900, 2), INK, "Montserrat", 900, ls=2)
s += T(256, 428, "НАКРУТИТИ", fit("НАКРУТИТИ", 180, 28, "Montserrat", 900, 2), INK, "Montserrat", 900, ls=2)
stickers["10_nakrutyty"] = s

# ---------------------------------------------------------------- 11. Ще один вазон — і все
s = ""
for x, y, l, a, c in [(256, 300, 200, -40, LEAF2), (256, 300, 210, 38, LEAF), (256, 300, 170, -78, LEAF), (256, 300, 170, 80, LEAF2), (256, 300, 150, 0, LEAF3)]:
    s += f'<g transform="translate({x},{y}) rotate({a})"><path d="M0,0 C{l*0.62},{-l*0.2} {l*0.55},{-l*0.95} 0,{-l} C{-l*0.55},{-l*0.95} {-l*0.62},{-l*0.2} 0,0 Z" fill="{c}" {M()}/>'
    s += f'<path d="M{l*0.06},{-l*0.5} L{l*0.42},{-l*0.62} M{-l*0.06},{-l*0.62} L{-l*0.4},{-l*0.74} M{l*0.05},{-l*0.78} L{l*0.3},{-l*0.86}" stroke="{WHITE}" stroke-width="9" stroke-linecap="round"/>'
    s += f'<path d="M0,-6 L0,{-l*0.92}" stroke="{INK}" stroke-width="3" opacity="0.6"/></g>'
s += f'<path d="M196,250 L206,206 L232,232 C246,226 266,226 280,232 L306,206 L316,250 C330,280 316,312 256,312 C196,312 182,280 196,250 Z" fill="{INK}" {M()}/>'
s += f'<ellipse cx="236" cy="268" rx="13" ry="14" fill="{MUSTARD}"/><ellipse cx="276" cy="268" rx="13" ry="14" fill="{MUSTARD}"/>'
s += f'<ellipse cx="238" cy="270" rx="5" ry="9" fill="{INK}"/><ellipse cx="278" cy="270" rx="5" ry="9" fill="{INK}"/>'
s += f'<path d="M150,306 L362,306 L340,460 L172,460 Z" fill="{TERRA}" {M()}/><rect x="138" y="290" width="236" height="40" rx="8" fill="#e0805c" {M()}/>'
s += T(256, 380, "ще один вазон", fit("ще один вазон", 186, 40, "Caveat", 700), CREAM, "Caveat", 700)
s += T(256, 422, "і все", 42, CREAM, "Caveat", 700)
stickers["11_shche_odyn_vazon"] = s

# ---------------------------------------------------------------- 12. Можна погладити песика? (ведмідь)
s = (f'<path d="M70,250 C80,190 140,150 210,150 C250,150 270,120 310,128 C340,134 352,150 366,150 '
     f'C368,130 392,128 396,148 C420,152 440,168 458,178 C474,186 472,206 456,208 C440,212 424,216 410,224 '
     f'C400,240 392,260 390,280 L392,380 C392,394 382,402 368,402 L344,402 C334,402 330,394 332,384 L334,320 '
     f'C290,334 220,334 176,322 L170,384 C170,396 160,402 148,402 L124,402 C112,402 106,394 110,382 L108,318 '
     f'C80,306 64,286 70,250 Z" fill="{INK}" {M("#55535e", 6)}/>')
s += f'<circle cx="462" cy="192" r="7" fill="#55535e"/>'
s += f'<circle cx="420" cy="172" r="6" fill="{WHITE}"/>'
s += gloss("M110,200 C140,182 170,178 200,178", 7, 0.35)
s += T(236, 222, "МОЖНА", 38, WHITE, "Montserrat", 900, ls=1)
s += T(236, 264, "ПОГЛАДИТИ", fit("ПОГЛАДИТИ", 250, 36, "Montserrat", 900, 1), WHITE, "Montserrat", 900, ls=1)
s += T(236, 306, "ПЕСИКА?", 38, MUSTARD, "Montserrat", 900, ls=1)
stickers["12_pesyk"] = s

# ---------------------------------------------------------------- 13. Клуб тицяння в носик
s = ""
for i in range(28):
    a = 2 * math.pi * i / 28
    s += f'<circle cx="{256 + 204*math.cos(a):.1f}" cy="{256 + 204*math.sin(a):.1f}" r="20" fill="{WHITE}" {M(INK, 7)}/>'
s += f'<circle cx="256" cy="256" r="204" fill="{WHITE}"/>'
s += f'<circle cx="256" cy="256" r="134" fill="none" stroke="{INK}" stroke-width="5"/>'
s += arc(256, 256, 170, "КЛУБ ТИЦЯННЯ", 36, INK, top=True, ls=3)
s += arc(256, 256, 170, "В НОСИК", 36, INK, top=False, ls=4)
s += star(76, 256, 10, INK, INK, 2) + star(436, 256, 10, INK, INK, 2)
s += f'<path d="M256,330 C230,330 222,310 216,300 C190,300 164,288 162,250 C160,206 200,184 256,184 C312,184 352,206 350,250 C348,288 322,300 296,300 C290,310 282,330 256,330 Z" fill="#5d6675" {M()}/>'
s += f'<path d="M196,244 C206,226 230,230 232,250 C230,264 206,268 196,244 Z" fill="{INK}"/><path d="M316,244 C306,226 282,230 280,250 C282,264 306,268 316,244 Z" fill="{INK}"/>'
s += f'<path d="M256,270 L256,328" stroke="{INK}" stroke-width="5"/>'
s += gloss("M206,206 C226,196 250,194 270,196", 9, 0.6)
stickers["13_nosyk"] = s

# ---------------------------------------------------------------- 14. Жабка: легко розклеююсь
s = f'<circle cx="256" cy="256" r="212" fill="{SAGE}" {M(INK, 8)}/>'
s += arc(256, 256, 178, "клич мене біорозкладною,", 40, LEAF2, "Caveat", 700, top=True, ls=1)
s += arc(256, 256, 178, "бо я легко розклеююсь", 40, LEAF2, "Caveat", 700, top=False, ls=1)
s += f'<path d="M150,330 C150,250 190,214 256,214 C322,214 362,250 362,330 C362,370 320,378 256,378 C192,378 150,370 150,330 Z" fill="{LEAF3}" {M()}/>'
s += f'<circle cx="208" cy="208" r="34" fill="{LEAF3}" {M()}/><circle cx="304" cy="208" r="34" fill="{LEAF3}" {M()}/>'
s += f'<circle cx="208" cy="206" r="16" fill="{INK}"/><circle cx="304" cy="206" r="16" fill="{INK}"/><circle cx="213" cy="200" r="5" fill="#fff"/><circle cx="309" cy="200" r="5" fill="#fff"/>'
s += f'<path d="M232,270 Q256,286 280,270" fill="none" stroke="{INK}" stroke-width="5" stroke-linecap="round"/>'
s += f'<ellipse cx="200" cy="262" rx="14" ry="8" fill="{PINK}"/><ellipse cx="312" cy="262" rx="14" ry="8" fill="{PINK}"/>'
s += f'<ellipse cx="256" cy="330" rx="62" ry="40" fill="#cfe7a8" {M(INK, 4)}/>'
s += f'<ellipse cx="190" cy="376" rx="34" ry="14" fill="{LEAF3}" {M()}/><ellipse cx="322" cy="376" rx="34" ry="14" fill="{LEAF3}" {M()}/>'
s += flower(130, 330, 22, MUSTARD, WHITE) + flower(382, 330, 22, MUSTARD, WHITE) + flower(150, 380, 14, WHITE, MUSTARD)
stickers["14_zhabka"] = s

# ---------------------------------------------------------------- 15. ХАОС (єнот)
RAC = "#a8a3b4"
s = f'<path d="M318,380 C380,380 410,330 400,280 C396,262 380,262 378,280 C376,320 350,344 318,344 Z" fill="{RAC}" {M()}/>'
s += ''.join(f'<path d="M{x1},{y1} L{x2},{y2}" stroke="{INK}" stroke-width="14" stroke-linecap="round"/>' for x1, y1, x2, y2 in [(382, 300, 400, 296), (372, 334, 392, 340), (346, 360, 360, 374)])
s += f'<path d="M190,250 C170,250 162,280 166,330 C170,400 196,440 256,440 C316,440 342,400 346,330 C350,280 342,250 322,250 Z" fill="{RAC}" {M()}/>'
s += f'<path d="M210,300 C210,276 302,276 302,300 L302,380 C302,420 210,420 210,380 Z" fill="#f2dde6" {M(INK, 5)}/>'
s += f'<path d="M190,264 C160,240 140,200 142,160 C144,140 168,136 174,156 C180,190 196,214 216,232 Z" fill="{RAC}" {M()}/>'
s += f'<path d="M322,264 C352,240 372,200 370,160 C368,140 344,136 338,156 C332,190 316,214 296,232 Z" fill="{RAC}" {M()}/>'
s += f'<path d="M176,150 l-14,-20 M168,154 l-20,-12 M184,148 l-4,-22" stroke="{INK}" stroke-width="6" stroke-linecap="round"/>'
s += f'<path d="M336,150 l14,-20 M344,154 l20,-12 M328,148 l4,-22" stroke="{INK}" stroke-width="6" stroke-linecap="round"/>'
s += f'<path d="M196,214 L186,164 L224,188 Z M316,214 L326,164 L288,188 Z" fill="{RAC}" {M()}/>'
s += f'<ellipse cx="256" cy="230" rx="78" ry="60" fill="{RAC}" {M()}/>'
s += f'<path d="M184,232 C200,204 236,212 256,226 C276,212 312,204 328,232 C312,252 280,250 256,240 C232,250 200,252 184,232 Z" fill="{INK}"/>'
s += f'<circle cx="222" cy="230" r="8" fill="#fff"/><circle cx="290" cy="230" r="8" fill="#fff"/>'
s += f'<ellipse cx="256" cy="260" rx="12" ry="8" fill="{INK}"/><path d="M244,272 Q256,282 268,272" fill="none" stroke="{INK}" stroke-width="4" stroke-linecap="round"/>'
s += T(256, 120, "ХАОС", 92, LILAC, "Rubik Mono One", 400, extra=f' stroke="{INK}" stroke-width="7" paint-order="stroke" stroke-linejoin="round"')
s += sparkle(76, 80, 22, MUSTARD) + sparkle(440, 84, 22, MUSTARD) + sparkle(110, 150, 12, WHITE) + sparkle(406, 150, 12, WHITE)
stickers["15_khaos"] = s

# ---------------------------------------------------------------- 16. Живу мрію: по одному жахіттю за раз
s = f'<circle cx="256" cy="256" r="214" fill="{WHITE}" {M(INK, 8)}/>'
s += f'<circle cx="256" cy="256" r="146" fill="{NAVY}" {M(INK, 6)}/>'
s += arc(256, 256, 181, "ЖИВУ МРІЮ!", 34, INK, top=True, ls=3)
s += arc(256, 256, 181, "ПО ОДНОМУ ЖАХІТТЮ ЗА РАЗ", 24, INK, top=False, ls=2)
s += f'<path d="M66,250 C62,230 82,226 86,240 C90,226 110,230 106,250 C102,264 86,272 86,272 C86,272 70,264 66,250 Z" fill="{HOT}" {M(INK, 3)}/>'
s += f'<path d="M406,250 C402,230 422,226 426,240 C430,226 450,230 446,250 C442,264 426,272 426,272 C426,272 410,264 406,250 Z" fill="{HOT}" {M(INK, 3)}/>'
s += f'<path d="M206,150 C178,160 172,196 194,212 C176,212 164,196 168,176 C172,160 188,150 206,150 Z" fill="{MUSTARD}" {M(INK, 4)}/>'
for x, y, r in [(316, 160, 9), (340, 200, 6), (178, 250, 6), (300, 130, 5), (350, 260, 7)]:
    s += sparkle(x, y, r * 1.6, WHITE, WHITE, 1)
s += f'<path d="M206,340 L206,250 C206,212 228,190 256,190 C284,190 306,212 306,250 L306,340 L290,326 L274,342 L256,326 L238,342 L222,326 Z" fill="{WHITE}" {M()}/>'
s += f'<path d="M206,264 C188,270 182,286 190,294 M306,264 C324,270 330,286 322,294" fill="none" stroke="{INK}" stroke-width="6" stroke-linecap="round"/>'
s += face(256, 254, 0.9, "o")
s += flower(196, 360, 18, WHITE, MUSTARD) + flower(316, 362, 18, WHITE, MUSTARD) + flower(256, 376, 14, PINK, MUSTARD)
stickers["16_zhyvu_mriiu"] = s


# ------------------------------------------------------------------------------------------
pngs = []
for name, body in stickers.items():
    svg = os.path.join(OUT, name + ".svg")
    png = os.path.join(OUT, name + ".png")
    with open(svg, "w") as f:
        f.write(head() + body + "</g></svg>")
    subprocess.run(["rsvg-convert", "-w", "512", "-h", "512", svg, "-o", png], check=True)
    img = Image.open(png).convert("RGBA")
    box = img.getchannel("A").point(lambda v: 255 if v > 8 else 0).getbbox()
    art = img.crop(box)
    k = 496 / max(art.size)
    art = art.resize((round(art.width * k), round(art.height * k)), Image.LANCZOS)
    img = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    img.alpha_composite(art, ((512 - art.width) // 2, (512 - art.height) // 2))
    img.save(png)
    img.save(os.path.join(OUT, name + ".webp"), "WEBP", quality=88, method=6)
    pngs.append(png)

cell = 256
sheet = Image.new("RGBA", (cell * 4 + 40, cell * 4 + 40), (156, 196, 178, 255))
for i, p in enumerate(pngs):
    im = Image.open(p).resize((cell, cell), Image.LANCZOS)
    sheet.alpha_composite(im, (20 + (i % 4) * cell, 20 + (i // 4) * cell))
sheet.convert("RGB").save(os.path.join(OUT, "preview.png"))
print("ok", len(pngs))
