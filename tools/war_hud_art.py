"""Draws the bars and icons that the war shows on the screen, and writes their font.

Run: python war_hud_art.py [preview.png]
"""
import json
import sys
from math import cos, pi, sin
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

ASSETS = Path(__file__).parent.parent / "src/main/pack/assets/factions"
OUT = ASSETS / "textures/font"
SCALE, FINE, HEIGHT = 4, 4, 16
# WarHudStyle uses the same numbers.
FRAME, TILES, LEFT, FILL, TOP, BOTTOM = 72, 2, 6, 60, 5, 11
ICON = 44
SMOOTH = 12
# The sixteen named colours of the chat, which alliances use.
COLOURS = (0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
           0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF)


def close(art, tiles, width):
    """The client cuts off empty columns at the end of a glyph, so every tile ends with a visible one."""
    for tile in range(tiles):
        x = (tile + 1) * width - 1
        if art.crop((x, 0, x + 1, art.height)).getbbox() is None:
            art.putpixel((x, art.height // 2), (0, 0, 0, 1))


def frame():
    u = SCALE * FINE
    big = Image.new("RGBA", (FRAME * u, HEIGHT * u))
    pen = ImageDraw.Draw(big)
    middle, half = (TOP + BOTTOM) / 2, (BOTTOM - TOP) / 2

    def plate(grow, colour):
        h = half + grow
        cut = h * .6
        a, b = LEFT - grow * .5 - cut, LEFT + FILL + grow * .5 + cut
        pen.polygon([(x * u, y * u) for x, y in ((a, middle), (a + cut, middle - h), (b - cut, middle - h), (b, middle), (b - cut, middle + h), (a + cut, middle + h))], colour)

    plate(2.4, (10, 9, 13, 110))
    plate(1.7, (62, 46, 30, 255))
    plate(1.35, (206, 172, 112, 255))
    plate(.95, (112, 82, 46, 255))
    plate(.6, (17, 14, 20, 255))
    art = big.resize((FRAME * SCALE, HEIGHT * SCALE), Image.LANCZOS)
    close(art, TILES, FRAME * SCALE // TILES)
    art.save(OUT / "war_hud_frame.png")
    # Marks above the fill at every quarter
    marks = Image.new("RGBA", (FRAME * SCALE, HEIGHT * SCALE))
    pen = ImageDraw.Draw(marks)
    for quarter in (1, 2, 3):
        x = round((LEFT + FILL * quarter / 4) * SCALE)
        pen.line((x, TOP * SCALE + 2, x, BOTTOM * SCALE - 3), (12, 10, 16, 130), 1)
    close(marks, TILES, FRAME * SCALE // TILES)
    marks.save(OUT / "war_hud_marks.png")


def fill():
    column = Image.new("RGBA", (1, HEIGHT * SCALE))
    top, bottom = TOP * SCALE, BOTTOM * SCALE
    for y in range(top, bottom):
        t = (y - top) / (bottom - 1 - top)
        tone = 255 if t < .14 else round(236 - 40 * t) if t < .5 else round(196 - 90 * (t - .5))
        column.putpixel((0, y), (tone, tone, tone, 255))
    for bit in range(6):
        column.resize(((1 << bit) * SCALE, HEIGHT * SCALE), Image.NEAREST).save(OUT / f"war_hud_fill_{bit}.png")


def canvas():
    image = Image.new("L", (ICON * SMOOTH, ICON * SMOOTH))
    pen = ImageDraw.Draw(image)
    k = ICON / 40 * SMOOTH

    def poly(points, value=255): pen.polygon([(x * k, y * k) for x, y in points], value)
    def disc(x, y, r, value=255): pen.ellipse([v * k for v in (x - r, y - r, x + r, y + r)], value)
    return image, poly, disc


def shield_points(grow):
    points = [(20 - 13 - grow, 5 - grow), (20, 8 - grow), (20 + 13 + grow, 5 - grow)]
    points += [(20 + (13 + grow) * cos(i / 40 * pi / 2) ** .8, 19 + (17 + grow) * sin(i / 40 * pi / 2)) for i in range(41)]
    return points + [(20 - (13 + grow) * cos(i / 40 * pi / 2) ** .8, 19 + (17 + grow) * sin(i / 40 * pi / 2)) for i in range(40, -1, -1)]


def swords():
    image, poly, disc = canvas()
    poly([(20, 1), (23, 6), (23, 26), (17, 26), (17, 6)]); poly([(11, 26), (29, 26), (29, 29.6), (11, 29.6)]); poly([(18, 29), (22, 29), (22, 35), (18, 35)]); disc(20, 36.5, 2.8)
    middle = image.width // 2
    one = image.rotate(45, center=(middle, middle), resample=Image.BICUBIC)
    return ImageChops.lighter(one, one.transpose(Image.FLIP_LEFT_RIGHT))


def shield():
    image, poly, disc = canvas()
    poly(shield_points(0)); poly(shield_points(-3.4), 0); poly(shield_points(-6)); poly([(18.4, 6), (21.6, 6), (21.6, 36), (18.4, 36)], 0)
    return image


def gate():
    image, poly, disc = canvas()
    poly([(4, 37), (4, 16), (8, 8), (14, 4), (20, 2.6), (26, 4), (32, 8), (36, 16), (36, 37)])
    poly([(8, 37), (8, 17), (11.5, 10.5), (16, 7.4), (20, 6.6), (24, 7.4), (28.5, 10.5), (32, 17), (32, 37)], 0)
    for x in (11, 17, 23, 29): poly([(x - 1.5, 8), (x + 1.5, 8), (x + 1.5, 34), (x, 38), (x - 1.5, 34)])
    for y in (17, 26): poly([(8, y - 1.5), (32, y - 1.5), (32, y + 1.5), (8, y + 1.5)])
    return image


def crystal():
    image, poly, disc = canvas()
    poly([(20, 1), (31, 21), (20, 39), (9, 21)]); poly([(19, 5), (19, 19.4), (11.4, 20)], 150); poly([(21, 23), (28.4, 22), (21, 35)], 150)
    for s in (-1, 1): poly([(20 + s * 16, 8), (20 + s * 19, 14), (20 + s * 16, 20), (20 + s * 13, 14)])
    return image


def flag():
    image, poly, disc = canvas()
    poly([(8, 3), (11.4, 3), (11.4, 38), (8, 38)]); poly([(12.6, 5), (34, 5), (28, 13), (34, 21), (12.6, 21)]); disc(9.7, 3, 2.6)
    return image


def hammer():
    image, poly, disc = canvas()
    poly([(17.8, 12), (22.2, 12), (22.2, 39), (17.8, 39)]); poly([(7, 3), (30, 3), (35, 9), (30, 15), (7, 15)])
    middle = image.width // 2
    return image.rotate(-32, center=(middle, middle), resample=Image.BICUBIC)


def crown():
    image, poly, disc = canvas()
    poly([(4, 11), (12, 20), (20, 6), (28, 20), (36, 11), (33, 30), (7, 30)]); poly([(7, 32), (33, 32), (33, 36), (7, 36)])
    for x, y in ((4, 10), (20, 5), (36, 10)): disc(x, y, 3)
    return image


def cart():
    image, poly, disc = canvas()
    poly([(3, 12), (33, 12), (30, 26), (6, 26)]); poly([(32, 11), (39, 7), (39, 10.4), (33, 14)]); poly([(9, 4), (18, 4), (18, 10.6), (9, 10.6)]); poly([(20, 6), (28, 6), (28, 10.6), (20, 10.6)])
    for x in (11, 25): disc(x, 31, 6.4); disc(x, 31, 3, 0); disc(x, 31, 1.4)
    return image


def skull():
    image, poly, disc = canvas()
    disc(20, 17, 14.5); poly([(11, 25), (29, 25), (29, 37), (11, 37)])
    for x in (14, 26): disc(x, 18, 4, 0)
    poly([(20, 22), (22.4, 27), (17.6, 27)], 0)
    for x in (16.6, 20, 23.4): poly([(x - .7, 31), (x + .7, 31), (x + .7, 37), (x - .7, 37)], 0)
    return image


def star():
    image, poly, disc = canvas()
    poly([(20 + (19 if i % 2 == 0 else 8) * sin(i * pi / 5), 21 - (19 if i % 2 == 0 else 8) * cos(i * pi / 5)) for i in range(10)])
    return image


ICONS = (swords, shield, gate, crystal, flag, hammer, crown, cart, skull, star)


def outlined(mask, colour):
    """A dark rim keeps the icon readable in front of anything."""
    small = mask.resize((ICON, ICON), Image.LANCZOS)
    art = Image.new("RGBA", (ICON + 4, ICON + 4))
    placed = Image.new("L", art.size); placed.paste(small, (2, 2))
    rim = placed.filter(ImageFilter.MaxFilter(5)).filter(ImageFilter.GaussianBlur(.6))
    art.paste((12, 10, 15, 255), (0, 0), rim.point(lambda v: round(v * .85)))
    shade = Image.new("RGBA", art.size)
    for y in range(art.height):
        light = 1.08 - .3 * y / art.height
        for x in range(art.width): shade.putpixel((x, y), tuple(min(255, round(c * light)) for c in colour) + (255,))
    art.paste(shade, (0, 0), placed)
    return art


def icons():
    size = ICON + 4
    sheet = Image.new("RGBA", (size * len(ICONS), size))
    for i, draw in enumerate(ICONS): sheet.paste(outlined(draw(), (244, 240, 232)), (i * size, 0))
    close(sheet, len(ICONS), size); sheet.save(OUT / "war_hud_icons.png")
    crests = Image.new("RGBA", (size * 8, size * 2))
    for i, colour in enumerate(COLOURS):
        rgb = tuple(max(28, v) for v in ((colour >> 16) & 255, (colour >> 8) & 255, colour & 255))
        body, poly, disc = canvas(); poly(shield_points(0))
        art = outlined(body, tuple(round(v * .55) for v in rgb))
        inner, poly, disc = canvas(); poly(shield_points(-3))
        placed = Image.new("L", art.size); placed.paste(inner.resize((ICON, ICON), Image.LANCZOS), (2, 2)); art.paste(rgb + (255,), (0, 0), placed)
        half, poly, disc = canvas(); poly([(x, y) for x, y in shield_points(-3) if x >= 20] + [(20, 33), (20, 11)])
        placed = Image.new("L", art.size); placed.paste(half.resize((ICON, ICON), Image.LANCZOS), (2, 2)); art.paste(tuple(round(v * .78) for v in rgb) + (255,), (0, 0), placed)
        crests.paste(art, (i % 8 * size, i // 8 * size))
    for row in range(2):
        part = crests.crop((0, row * size, crests.width, (row + 1) * size)); close(part, 8, size); crests.paste(part, (0, row * size))
    crests.save(OUT / "war_hud_crests.png")


def font():
    advances = {chr(0xE600 + bit): 1 << bit for bit in range(9)} | {chr(0xE610 + bit): -(1 << bit) for bit in range(9)}
    bitmap = lambda file, ascent, height, *rows: {"type": "bitmap", "file": f"factions:font/war_hud_{file}.png", "ascent": ascent, "height": height, "chars": list(rows)}
    run = lambda start, count: "".join(chr(start + i) for i in range(count))
    providers = [{"type": "space", "advances": advances}, bitmap("frame", 12, HEIGHT, run(0xE640, TILES)), bitmap("marks", 12, HEIGHT, run(0xE644, TILES))]
    providers += [bitmap(f"fill_{bit}", 12, HEIGHT, chr(0xE650 + bit)) for bit in range(6)]
    providers += [bitmap("icons", 9, 11, run(0xE660, len(ICONS))), bitmap("crests", 9, 11, run(0xE670, 8), run(0xE678, 8))]
    providers.append({"type": "ttf", "file": "factions_ui:body.ttf", "shift": [0, 0], "size": 10, "oversample": 4})
    (ASSETS / "font/war_hud.json").write_text(json.dumps({"providers": providers}, indent=2) + "\n", encoding="utf-8")


def preview(path):
    image = Image.new("RGBA", (1100, 200), (92, 112, 84, 255))
    sheet, crests = Image.open(OUT / "war_hud_icons.png"), Image.open(OUT / "war_hud_crests.png")
    size = ICON + 4
    for i, (icon, share, colour) in enumerate(((2, .43, (201, 160, 99)), (3, .8, (85, 85, 255)), (4, .25, (255, 85, 85)))):
        x = 20 + i * 340
        image.alpha_composite(sheet.crop((icon * size, 0, (icon + 1) * size, size)), (x, 28)); x += 56
        image.alpha_composite(Image.open(OUT / "war_hud_frame.png"), (x, 20))
        bar = Image.open(OUT / "war_hud_fill_0.png").resize((round(FILL * share) * SCALE, HEIGHT * SCALE), Image.NEAREST)
        image.alpha_composite(ImageChops.multiply(bar, Image.new("RGBA", bar.size, colour + (255,))), (x + LEFT * SCALE, 20))
        image.alpha_composite(Image.open(OUT / "war_hud_marks.png"), (x, 20))
    image.alpha_composite(sheet, (20, 100)); image.alpha_composite(crests, (540, 95))
    image.save(path)


frame(); fill(); icons(); font()
if len(sys.argv) > 1: preview(sys.argv[1])
