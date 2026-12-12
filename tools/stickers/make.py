"""Klik sticker pack "Своїх не кидаємо": original enamel-pin style stickers in Ukrainian.

Each sticker is an SVG (512x512): flat fills, a dark "metal" outline, a white die-cut border
and a soft shadow, rendered to PNG with rsvg-convert and saved as WebP for the keyboard.
"""
import math
import os
import subprocess
import sys

from PIL import Image

OUT = sys.argv[1] if len(sys.argv) > 1 else "/home/claude/stickers-out"
os.makedirs(OUT, exist_ok=True)

INK = "#2a2733"
BLUE = "#2f6fd6"
YELLOW = "#ffd23f"
CREAM = "#fff6e5"
GREEN = "#4caf6a"
DGREEN = "#2e7d4f"
PINK = "#ff8fab"
RED = "#e5484d"
BROWN = "#8a5a3c"
TERRA = "#e07a5f"
W = 'stroke="%s" stroke-width="7" stroke-linejoin="round" stroke-linecap="round"' % INK


def head():
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 512 512">
<defs>
  <filter id="die" x="-20%" y="-20%" width="140%" height="140%">
    <feMorphology in="SourceAlpha" operator="dilate" radius="11" result="fat"/>
    <feFlood flood-color="#ffffff"/>
    <feComposite in2="fat" operator="in" result="border"/>
    <feGaussianBlur in="fat" stdDeviation="6" result="blur"/>
    <feOffset in="blur" dy="6" result="drop"/>
    <feFlood flood-color="#000000" flood-opacity="0.22"/>
    <feComposite in2="drop" operator="in" result="shadow"/>
    <feMerge><feMergeNode in="shadow"/><feMergeNode in="border"/><feMergeNode in="SourceGraphic"/></feMerge>
  </filter>
</defs>
<g filter="url(#die)">
"""


def tail():
    return "</g></svg>"


def text(x, y, s, size=40, fill=INK, weight=800, anchor="middle", stroke=None, sw=0, ls=0):
    st = f' stroke="{stroke}" stroke-width="{sw}" paint-order="stroke" stroke-linejoin="round"' if stroke else ""
    return (f'<text x="{x}" y="{y}" font-family="Montserrat" font-weight="{weight}" font-size="{size}" '
            f'text-anchor="{anchor}" fill="{fill}" letter-spacing="{ls}"{st}>{s}</text>')


def banner(cx, cy, w, h, color, lines, size=38, fg=INK):
    """A rounded plaque with one or two lines of text."""
    out = f'<rect x="{cx - w / 2}" y="{cy - h / 2}" width="{w}" height="{h}" rx="{h / 2 if len(lines) == 1 else 26}" fill="{color}" {W}/>'
    if len(lines) == 1:
        out += text(cx, cy + size * 0.36, lines[0], size, fg)
    else:
        out += text(cx, cy - size * 0.18, lines[0], size, fg)
        out += text(cx, cy + size * 0.92, lines[1], size, fg)
    return out


def face(cx, cy, s=1.0, mood="smile", cheeks=True):
    e = 9 * s
    dx = 26 * s
    out = f'<circle cx="{cx - dx}" cy="{cy}" r="{e}" fill="{INK}"/><circle cx="{cx + dx}" cy="{cy}" r="{e}" fill="{INK}"/>'
    out += f'<circle cx="{cx - dx + 3 * s}" cy="{cy - 3 * s}" r="{3 * s}" fill="#fff"/><circle cx="{cx + dx + 3 * s}" cy="{cy - 3 * s}" r="{3 * s}" fill="#fff"/>'
    if cheeks:
        out += f'<ellipse cx="{cx - dx - 12 * s}" cy="{cy + 18 * s}" rx="{10 * s}" ry="{6 * s}" fill="{PINK}" opacity="0.8"/>'
        out += f'<ellipse cx="{cx + dx + 12 * s}" cy="{cy + 18 * s}" rx="{10 * s}" ry="{6 * s}" fill="{PINK}" opacity="0.8"/>'
    if mood == "smile":
        out += f'<path d="M{cx - 12 * s},{cy + 14 * s} Q{cx},{cy + 28 * s} {cx + 12 * s},{cy + 14 * s}" fill="none" stroke="{INK}" stroke-width="{6 * s}" stroke-linecap="round"/>'
    elif mood == "flat":
        out += f'<path d="M{cx - 10 * s},{cy + 20 * s} L{cx + 10 * s},{cy + 20 * s}" stroke="{INK}" stroke-width="{6 * s}" stroke-linecap="round"/>'
    elif mood == "tired":
        out = (f'<path d="M{cx - dx - 10 * s},{cy} Q{cx - dx},{cy + 8 * s} {cx - dx + 10 * s},{cy}" fill="none" stroke="{INK}" stroke-width="{6 * s}" stroke-linecap="round"/>'
               f'<path d="M{cx + dx - 10 * s},{cy} Q{cx + dx},{cy + 8 * s} {cx + dx + 10 * s},{cy}" fill="none" stroke="{INK}" stroke-width="{6 * s}" stroke-linecap="round"/>'
               f'<path d="M{cx - 10 * s},{cy + 24 * s} Q{cx},{cy + 16 * s} {cx + 10 * s},{cy + 24 * s}" fill="none" stroke="{INK}" stroke-width="{6 * s}" stroke-linecap="round"/>')
    elif mood == "happy":
        out = (f'<path d="M{cx - dx - 10 * s},{cy + 4 * s} Q{cx - dx},{cy - 10 * s} {cx - dx + 10 * s},{cy + 4 * s}" fill="none" stroke="{INK}" stroke-width="{6 * s}" stroke-linecap="round"/>'
               f'<path d="M{cx + dx - 10 * s},{cy + 4 * s} Q{cx + dx},{cy - 10 * s} {cx + dx + 10 * s},{cy + 4 * s}" fill="none" stroke="{INK}" stroke-width="{6 * s}" stroke-linecap="round"/>'
               f'<path d="M{cx - 16 * s},{cy + 14 * s} Q{cx},{cy + 36 * s} {cx + 16 * s},{cy + 14 * s} Z" fill="{RED}" stroke="{INK}" stroke-width="{5 * s}" stroke-linejoin="round"/>')
        if cheeks:
            out += f'<ellipse cx="{cx - dx - 12 * s}" cy="{cy + 18 * s}" rx="{10 * s}" ry="{6 * s}" fill="{PINK}" opacity="0.8"/>'
            out += f'<ellipse cx="{cx + dx + 12 * s}" cy="{cy + 18 * s}" rx="{10 * s}" ry="{6 * s}" fill="{PINK}" opacity="0.8"/>'
    return out


def pot(cx, top, w=150, h=120, color=TERRA, dots=None):
    """A flower pot whose rim is at y=top."""
    b = w * 0.78
    out = f'<path d="M{cx - w / 2 + 8},{top + 26} L{cx - b / 2},{top + h} Q{cx},{top + h + 10} {cx + b / 2},{top + h} L{cx + w / 2 - 8},{top + 26} Z" fill="{color}" {W}/>'
    out += f'<rect x="{cx - w / 2}" y="{top}" width="{w}" height="30" rx="10" fill="{color}" {W}/>'
    if dots:
        for i, (dx, dy) in enumerate([(-35, 58), (0, 80), (35, 58), (-18, 100), (18, 100)]):
            out += f'<circle cx="{cx + dx}" cy="{top + dy}" r="7" fill="{dots}"/>'
    return out


# ------------------------------------------------------------------------------------------
stickers = {}

# 1. Все буде Україна: a smiling sunflower
s = ""
for i in range(14):
    a = i * 360 / 14
    s += f'<ellipse cx="256" cy="140" rx="30" ry="62" fill="{YELLOW}" {W} transform="rotate({a} 256 205)"/>'
s += f'<circle cx="256" cy="205" r="78" fill="{BROWN}" {W}/>'
for i in range(10):
    for j in range(10):
        x, y = 196 + i * 13, 145 + j * 13
        if (x - 256) ** 2 + (y - 205) ** 2 < 62 ** 2 and (i + j) % 2 == 0:
            s += f'<circle cx="{x}" cy="{y}" r="2.5" fill="#5c3a25"/>'
s += face(256, 200, 1.0, "smile")
s += banner(256, 400, 400, 74, BLUE, ["Все буде Україна"], 36, "#fff")
stickers["01_vse_bude_ukraina"] = s

# 2. Добрий вечір, ми з України: a two-colour plaque
s = f'<rect x="56" y="140" width="400" height="232" rx="44" fill="{BLUE}" {W}/>'
s += f'<path d="M56,256 L456,256 L456,328 Q456,372 412,372 L100,372 Q56,372 56,328 Z" fill="{YELLOW}" stroke="none"/>'
s += f'<rect x="56" y="140" width="400" height="232" rx="44" fill="none" {W}/>'
s += text(256, 214, "Добрий вечір,", 42, "#fff")
s += text(256, 330, "ми з України", 44, INK)
stickers["02_dobryi_vechir"] = s

# 3. Кава. Потім усе інше: a cup with a face and steam
s = ""
for dx in (-40, 0, 40):
    s += f'<path d="M{256 + dx},150 q-18,-25 0,-50 q18,-25 0,-50" fill="none" stroke="{INK}" stroke-width="9" stroke-linecap="round" opacity="0.85"/>'
s += f'<path d="M352,215 q60,0 60,48 q0,48 -66,48" fill="none" stroke="{INK}" stroke-width="26" stroke-linecap="round"/>'
s += f'<path d="M352,215 q60,0 60,48 q0,48 -66,48" fill="none" stroke="{CREAM}" stroke-width="12" stroke-linecap="round"/>'
s += f'<path d="M150,170 L362,170 L340,330 Q256,360 172,330 Z" fill="{CREAM}" {W}/>'
s += f'<path d="M156,200 L356,200 L352,226 L160,226 Z" fill="{TERRA}"/>'
s += face(256, 262, 0.95, "smile")
s += banner(256, 418, 420, 74, BROWN, ["Кава. Потім усе інше"], 30, "#fff")
stickers["03_kava"] = s

# 4. Я в ресурсі: an almost empty battery, tired
s = f'<rect x="110" y="120" width="270" height="170" rx="30" fill="{CREAM}" {W}/>'
s += f'<rect x="380" y="170" width="30" height="70" rx="10" fill="{CREAM}" {W}/>'
s += f'<rect x="128" y="138" width="34" height="134" rx="12" fill="{RED}"/>'
s += face(268, 192, 1.0, "tired", cheeks=False)
s += text(300, 268, "3%", 30, RED)
s += banner(256, 380, 330, 80, YELLOW, ["Я в ресурсі"], 42)
s += text(256, 452, "(ні)", 30, INK, 700)
stickers["04_ya_v_resursi"] = s

# 5. Не сьогодні: a black cat poured flat on the floor
s = f'<path d="M80,330 Q80,240 190,236 L330,236 Q440,236 440,330 Q440,350 420,352 L100,352 Q80,350 80,330 Z" fill="{INK}" {W}/>'
s += f'<path d="M120,250 L132,196 L168,238 Z" fill="{INK}" {W}/><path d="M232,238 L262,196 L276,250 Z" fill="{INK}" {W}/>'
s += f'<path d="M440,320 q50,-10 40,-60" fill="none" stroke="{INK}" stroke-width="22" stroke-linecap="round"/>'
s += f'<path d="M150,290 q14,10 28,0 M220,290 q14,10 28,0" fill="none" stroke="{YELLOW}" stroke-width="7" stroke-linecap="round"/>'
s += f'<path d="M190,310 q9,8 18,0" fill="none" stroke="{PINK}" stroke-width="5" stroke-linecap="round"/>'
s += text(330, 200, "z", 40, INK, 800) + text(366, 168, "z", 32, INK, 800) + text(396, 142, "z", 24, INK, 800)
s += banner(256, 420, 300, 74, PINK, ["Не сьогодні"], 40)
stickers["05_ne_sohodni"] = s


# 6. Тримаймося: two little plants leaning on each other
def sprout(cx, cy, lean, color=GREEN):
    o = f'<path d="M{cx},{cy} q{lean * 0.5},-60 {lean},-110" fill="none" stroke="{INK}" stroke-width="7" stroke-linecap="round"/>'
    o += f'<ellipse cx="{cx + lean - 26}" cy="{cy - 112}" rx="34" ry="20" fill="{color}" {W} transform="rotate(-30 {cx + lean - 26} {cy - 112})"/>'
    o += f'<ellipse cx="{cx + lean + 24}" cy="{cy - 122}" rx="34" ry="20" fill="{color}" {W} transform="rotate(25 {cx + lean + 24} {cy - 122})"/>'
    return o


s = sprout(180, 250, 30) + sprout(332, 250, -30, "#7cc47f")
s += f'<path d="M256,150 c-10,-22 -40,-16 -38,6 c2,18 24,28 38,40 c14,-12 36,-22 38,-40 c2,-22 -28,-28 -38,-6 z" fill="{RED}" {W}/>'
s += pot(180, 240, 120, 100, TERRA) + pot(332, 240, 120, 100, BLUE)
s += face(180, 300, 0.6, "smile") + face(332, 300, 0.6, "smile")
s += banner(256, 418, 320, 74, YELLOW, ["Тримаймося"], 42)
stickers["06_trymaimosia"] = s

# 7. Варенички лікують: three dumplings on a plate
s = f'<ellipse cx="256" cy="300" rx="200" ry="56" fill="#fff" {W}/>'
for cx, cy in ((170, 270), (342, 270), (256, 236)):
    crimp = " ".join(f"q{6},-14 12,0" for _ in range(12))
    s += f'<path d="M{cx - 72},{cy + 22} Q{cx},{cy - 100} {cx + 72},{cy + 22} Z" fill="{CREAM}" {W}/>'
    s += f'<path d="M{cx - 72},{cy + 22} {crimp}" fill="none" stroke="{INK}" stroke-width="5" stroke-linecap="round" transform="translate(0,0)"/>'
    s += face(cx, cy - 6, 0.55, "happy" if cx == 256 else "smile")
s += banner(256, 418, 400, 74, GREEN, ["Варенички лікують"], 34, "#fff")
stickers["07_varenychky"] = s

# 8. Дедлайн? Не чув: a relaxed snail
s = f'<path d="M90,330 Q90,300 130,300 L360,300 Q410,300 420,330 Z" fill="#c9e7b3" {W}/>'
s += f'<path d="M120,320 Q100,250 160,230 Q200,220 200,260 L200,320 Z" fill="#c9e7b3" {W}/>'
s += f'<path d="M150,230 L132,170 M175,225 L182,165" stroke="{INK}" stroke-width="7" stroke-linecap="round"/>'
s += f'<circle cx="132" cy="166" r="9" fill="{INK}"/><circle cx="182" cy="161" r="9" fill="{INK}"/>'
s += f'<path d="M150,272 q10,8 20,0" fill="none" stroke="{INK}" stroke-width="6" stroke-linecap="round"/>'
s += f'<circle cx="310" cy="230" r="90" fill="{TERRA}" {W}/>'
spiral = "M310,230 " + " ".join(f"L{310 + r * math.cos(t):.1f},{230 + r * math.sin(t):.1f}" for t, r in ((i / 8, 4 + i * 2.6) for i in range(0, 30)))
s += f'<path d="{spiral}" fill="none" stroke="{INK}" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"/>'
s += banner(256, 418, 400, 74, BLUE, ["Дедлайн? Не чув"], 36, "#fff")
stickers["08_dedlain"] = s

# 9. Паляниця: a round loaf
s = f'<path d="M86,300 Q86,140 256,140 Q426,140 426,300 Q426,340 386,340 L126,340 Q86,340 86,300 Z" fill="#e8a85a" {W}/>'
for x in (170, 230, 290, 350):
    s += f'<path d="M{x - 24},{205} q24,-34 48,0" fill="none" stroke="#b8732c" stroke-width="9" stroke-linecap="round"/>'
s += face(256, 272, 0.9, "smile")
s += banner(256, 420, 300, 74, YELLOW, ["Паляниця"], 42)
stickers["09_palianytsia"] = s

# 10. Мур: a black cat peeking up
s = f'<path d="M120,330 Q120,210 256,210 Q392,210 392,330 Z" fill="{INK}" {W}/>'
s += f'<path d="M138,262 L150,160 L222,222 Z" fill="{INK}" {W}/><path d="M290,222 L362,160 L374,262 Z" fill="{INK}" {W}/>'
s += f'<path d="M160,240 L162,190 L200,222 Z" fill="{PINK}"/><path d="M312,222 L350,190 L352,240 Z" fill="{PINK}"/>'
s += f'<circle cx="210" cy="278" r="26" fill="{YELLOW}"/><circle cx="302" cy="278" r="26" fill="{YELLOW}"/>'
s += f'<circle cx="212" cy="282" r="12" fill="{INK}"/><circle cx="304" cy="282" r="12" fill="{INK}"/>'
s += f'<path d="M100,330 L412,330" stroke="{INK}" stroke-width="7" stroke-linecap="round"/>'
s += f'<rect x="70" y="326" width="372" height="40" rx="18" fill="{BLUE}" {W}/>'
s += banner(256, 430, 200, 70, PINK, ["Мур"], 44)
stickers["10_mur"] = s

# 11. Дякую!: a happy heart
s = f'<path d="M256,360 C120,270 90,200 120,150 C150,100 225,105 256,165 C287,105 362,100 392,150 C422,200 392,270 256,360 Z" fill="{RED}" {W}/>'
s += face(256, 230, 1.0, "happy", cheeks=False)
s += f'<ellipse cx="170" cy="170" rx="18" ry="10" fill="#fff" opacity="0.6" transform="rotate(-35 170 170)"/>'
s += banner(256, 424, 240, 74, YELLOW, ["Дякую!"], 44)
stickers["11_diakuiu"] = s

# 12. Слава Україні!: a blue and yellow heart
s = '<clipPath id="hc"><path d="M256,350 C120,260 90,190 120,140 C150,90 225,95 256,155 C287,95 362,90 392,140 C422,190 392,260 256,350 Z"/></clipPath>'
s += f'<g clip-path="url(#hc)"><rect x="60" y="80" width="400" height="140" fill="{BLUE}"/><rect x="60" y="220" width="400" height="160" fill="{YELLOW}"/></g>'
s += f'<path d="M256,350 C120,260 90,190 120,140 C150,90 225,95 256,155 C287,95 362,90 392,140 C422,190 392,260 256,350 Z" fill="none" {W}/>'
s += f'<ellipse cx="170" cy="160" rx="18" ry="10" fill="#fff" opacity="0.6" transform="rotate(-35 170 160)"/>'
s += banner(256, 424, 360, 74, "#fff", ["Слава Україні!"], 40)
stickers["12_slava_ukraini"] = s

# 13. Зелений — мій улюблений: a monstera leaf in a pot
s = f'<path d="M256,250 Q252,190 260,140" fill="none" stroke="{DGREEN}" stroke-width="10"/>'
s += f'<path d="M260,140 C170,140 120,60 170,30 C210,10 250,60 260,80 C280,40 330,10 360,40 C400,80 340,150 260,140 Z" fill="{GREEN}" {W} transform="translate(0,40)"/>'
for (x1, y1, x2, y2) in ((200, 120, 240, 160), (320, 110, 282, 158), (190, 160, 236, 172)):
    s += f'<path d="M{x1},{y1} L{x2},{y2}" stroke="{CREAM}" stroke-width="10" stroke-linecap="round"/>'
s += f'<path d="M262,176 L262,96" stroke="{DGREEN}" stroke-width="6" stroke-linecap="round"/>'
s += pot(256, 240, 170, 110, CREAM, dots=GREEN)
s += face(256, 300, 0.75, "smile")
s += banner(256, 424, 440, 74, DGREEN, ["Зелений — мій улюблений"], 27, "#fff")
stickers["13_zelenyi"] = s

# 14. Обіймашки: two round friends hugging
s = f'<circle cx="190" cy="250" r="96" fill="{YELLOW}" {W}/><circle cx="322" cy="250" r="96" fill="{BLUE}" {W}/>'
s += f'<path d="M100,260 Q160,330 250,280" fill="none" stroke="{INK}" stroke-width="26" stroke-linecap="round"/>'
s += f'<path d="M100,260 Q160,330 250,280" fill="none" stroke="{YELLOW}" stroke-width="12" stroke-linecap="round"/>'
s += f'<path d="M412,260 Q352,330 262,280" fill="none" stroke="{INK}" stroke-width="26" stroke-linecap="round"/>'
s += f'<path d="M412,260 Q352,330 262,280" fill="none" stroke="{BLUE}" stroke-width="12" stroke-linecap="round"/>'
s += face(170, 230, 0.7, "happy") + face(342, 230, 0.7, "happy")
s += f'<path d="M256,150 c-8,-18 -32,-13 -30,5 c2,14 19,22 30,31 c11,-9 28,-17 30,-31 c2,-18 -22,-23 -30,-5 z" fill="{RED}" {W}/>'
s += banner(256, 424, 320, 74, PINK, ["Обіймашки"], 40)
stickers["14_obiimashky"] = s

# 15. Хай щастить: a four-leaf clover
s = ""
for a in (0, 90, 180, 270):
    s += f'<path d="M256,230 C220,200 190,150 220,125 C240,108 256,125 256,140 C256,125 272,108 292,125 C322,150 292,200 256,230 Z" fill="{GREEN}" {W} transform="rotate({a} 256 230) translate(0,-40)"/>'
s += f'<path d="M256,240 Q270,300 300,340" fill="none" stroke="{DGREEN}" stroke-width="12" stroke-linecap="round"/>'
s += f'<circle cx="256" cy="230" r="34" fill="#7cc47f" {W}/>'
s += face(256, 226, 0.5, "smile", cheeks=False)
s += banner(256, 428, 320, 74, YELLOW, ["Хай щастить"], 40)
stickers["15_khai_shchastyt"] = s

# 16. Ну шо, поїхали: a blue and yellow rocket
s = f'<path d="M180,300 Q140,320 130,370 Q170,350 200,340 Z" fill="{RED}" {W}/><path d="M332,300 Q372,320 382,370 Q342,350 312,340 Z" fill="{RED}" {W}/>'
s += f'<path d="M220,340 Q256,410 292,340 Z" fill="{YELLOW}" {W}/>'
s += f'<path d="M256,60 C320,110 330,220 312,340 L200,340 C182,220 192,110 256,60 Z" fill="#fff" {W}/>'
s += f'<path d="M256,60 C290,86 306,120 314,160 L198,160 C206,120 222,86 256,60 Z" fill="{BLUE}"/>'
s += f'<path d="M256,60 C320,110 330,220 312,340 L200,340 C182,220 192,110 256,60 Z" fill="none" {W}/>'
s += f'<circle cx="256" cy="230" r="34" fill="{YELLOW}" {W}/>'
s += face(256, 226, 0.45, "happy", cheeks=False)
s += banner(256, 432, 380, 74, BLUE, ["Ну шо, поїхали"], 36, "#fff")
stickers["16_poikhaly"] = s

# ------------------------------------------------------------------------------------------
pngs = []
for name, body in stickers.items():
    svg = os.path.join(OUT, name + ".svg")
    png = os.path.join(OUT, name + ".png")
    with open(svg, "w") as f:
        f.write(head() + body + tail())
    subprocess.run(["rsvg-convert", "-w", "512", "-h", "512", svg, "-o", png], check=True)
    img = Image.open(png).convert("RGBA")
    # Fill the canvas: crop to the drawing (with its white border and shadow) and fit it to 496 px.
    box = img.getchannel("A").point(lambda v: 255 if v > 8 else 0).getbbox()
    art = img.crop(box)
    k = 496 / max(art.size)
    art = art.resize((round(art.width * k), round(art.height * k)), Image.LANCZOS)
    img = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    img.alpha_composite(art, ((512 - art.width) // 2, (512 - art.height) // 2))
    img.save(png)
    img.save(os.path.join(OUT, name + ".webp"), "WEBP", quality=88, method=6)
    pngs.append(png)

# Preview sheet, 4 x 4 on a neutral background.
cell = 256
sheet = Image.new("RGBA", (cell * 4 + 40, cell * 4 + 40), (232, 236, 233, 255))
for i, p in enumerate(pngs):
    im = Image.open(p).resize((cell, cell), Image.LANCZOS)
    sheet.alpha_composite(im, (20 + (i % 4) * cell, 20 + (i // 4) * cell))
sheet.convert("RGB").save(os.path.join(OUT, "preview.png"))
print("ok", len(pngs))
