"""Draws the icons, the line and the bar of the player list.

Run: python tab_art.py
"""
from math import cos, pi, sin
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw

OUT = Path(__file__).parent.parent / "src/main/pack/assets/factions/textures/font"
SIZE, FINE = 36, 16


def canvas():
    image = Image.new("L", (SIZE * FINE, SIZE * FINE))
    return image, ImageDraw.Draw(image)


def poly(pen, points, value=255):
    pen.polygon([(x * FINE, y * FINE) for x, y in points], value)


def shield_shape(grow):
    points = [(18 - 13 - grow, 3 - grow), (18, 6 - grow), (18 + 13 + grow, 3 - grow)]
    for i in range(41):
        t = i / 40 * pi / 2
        points.append((18 + (13 + grow) * cos(t) ** .8, 17 + (17 + grow) * sin(t)))
    for i in range(40, -1, -1):
        t = i / 40 * pi / 2
        points.append((18 - (13 + grow) * cos(t) ** .8, 17 + (17 + grow) * sin(t)))
    return points


def shield():
    image, pen = canvas()
    poly(pen, shield_shape(0))
    poly(pen, shield_shape(-3), 0)
    poly(pen, shield_shape(-5.5))
    poly(pen, [(16.6, 5), (19.4, 5), (19.4, 33), (16.6, 33)], 0)
    poly(pen, [(4, 14), (32, 14), (32, 16.8), (4, 16.8)], 0)
    return image


def swords():
    image, pen = canvas()
    poly(pen, [(18, 0), (20.6, 4), (20.6, 23), (15.4, 23), (15.4, 4)])
    poly(pen, [(10, 23), (26, 23), (26, 26.4), (10, 26.4)])
    poly(pen, [(16.2, 26), (19.8, 26), (19.8, 32), (16.2, 32)])
    pen.ellipse((15 * FINE, 31 * FINE, 21 * FINE, 36 * FINE), 255)
    one = image.rotate(45, center=(18 * FINE, 18 * FINE), resample=Image.BICUBIC)
    return ImageChops.lighter(one, one.transpose(Image.FLIP_LEFT_RIGHT))


def crown():
    image, pen = canvas()
    poly(pen, [(3, 9), (11, 17), (18, 4), (25, 17), (33, 9), (30, 27), (6, 27)])
    poly(pen, [(6, 29.5), (30, 29.5), (30, 33.5), (6, 33.5)])
    for x, y in ((3, 8), (18, 4), (33, 8)):
        pen.ellipse(((x - 2.8) * FINE, (y - 2.8) * FINE, (x + 2.8) * FINE, (y + 2.8) * FINE), 255)
    return image


def flame():
    image, pen = canvas()
    outer = [(18, 1), (22, 9), (28, 14), (31, 22), (29, 29), (24, 34), (18, 35.5), (12, 34), (7, 29), (5, 22), (8, 14), (11, 17), (14, 10)]
    poly(pen, outer)
    poly(pen, [(18, 18), (22, 24), (23, 29), (18, 32.5), (13, 29), (14, 24)], 0)
    return image


def skull():
    image, pen = canvas()
    pen.ellipse((4 * FINE, 2 * FINE, 32 * FINE, 27 * FINE), 255)
    poly(pen, [(10, 22), (26, 22), (26, 34), (10, 34)])
    for x in (12, 24):
        pen.ellipse(((x - 4) * FINE, 12 * FINE, (x + 4) * FINE, 20.5 * FINE), 0)
    poly(pen, [(18, 20), (20.4, 25), (15.6, 25)], 0)
    for x in (14.6, 21.4):
        poly(pen, [(x - .9, 28), (x + .9, 28), (x + .9, 35), (x - .9, 35)], 0)
    return image


def scroll():
    image, pen = canvas()
    poly(pen, [(8, 3), (28, 3), (28, 33), (8, 33)])
    for y in (2, 28):
        pen.rounded_rectangle((3 * FINE, y * FINE, 33 * FINE, (y + 6) * FINE), 3 * FINE, 255)
    for y, right in ((12.5, 24), (17.5, 24), (22.5, 20)):
        poly(pen, [(12, y), (right, y), (right, y + 2.4), (12, y + 2.4)], 0)
    return image


def shade(mask):
    """White that gets a little darker towards the bottom, so that the text colour tints it."""
    light = Image.new("L", (1, SIZE))
    for y in range(SIZE):
        light.putpixel((0, y), round(255 - 75 * y / SIZE))
    light = light.resize((SIZE, SIZE))
    return Image.merge("RGBA", (light, light, light, mask.resize((SIZE, SIZE), Image.LANCZOS)))


ICONS = (shield(), swords(), crown(), flame(), skull(), scroll())
icons = Image.new("RGBA", (SIZE * len(ICONS), SIZE))
for i, icon in enumerate(ICONS):
    cell = shade(icon)
    if cell.crop((SIZE - 1, 0, SIZE, SIZE)).getbbox() is None:
        # Keeps all icons equally wide.
        cell.putpixel((SIZE - 1, SIZE // 2), (0, 0, 0, 1))
    icons.paste(cell, (i * SIZE, 0))
icons.save(OUT / "tab_icons.png")


def rule(width, reach):
    """A line that fades out to both sides, with a diamond in the middle."""
    s = 4
    image = Image.new("RGBA", (width * s, 9 * s))
    middle = width * s / 2
    for x in range(width * s):
        strength = max(0, 1 - abs(x + .5 - middle) / (reach * s)) ** .7
        if abs(x + .5 - middle) < 7 * s:
            continue
        for y, color, alpha in ((17, (255, 232, 178), 235), (18, (214, 160, 84), 235), (19, (120, 76, 34), 170)):
            image.putpixel((x, y), color + (round(alpha * strength),))
    big = Image.new("RGBA", (14 * s * 4, 9 * s * 4))
    pen = ImageDraw.Draw(big)
    cx, cy = big.width / 2, big.height / 2 + 2
    for dx, r, color in ((-17, 6, (214, 160, 84)), (17, 6, (214, 160, 84)), (0, 14, (150, 100, 46)), (0, 12, (255, 232, 178)), (0, 7.5, (150, 60, 38)), (0, 5, (240, 120, 70))):
        r, dx = r * 4 * .9, dx * 4
        pen.polygon([(cx + dx - r, cy), (cx + dx, cy - r), (cx + dx + r, cy), (cx + dx, cy + r)], color + (255,))
    image.alpha_composite(big.resize((14 * s, 9 * s), Image.LANCZOS), (int(middle) - 7 * s, 0))
    for x in (width * s // 2 - 1, width * s - 1):
        if image.crop((x, 0, x + 1, 9 * s)).getbbox() is None:
            image.putpixel((x, 18), (0, 0, 0, 1))
    return image


rule(120, 58).save(OUT / "tab_rule.png")

# The bar: pieces of 1, 2, 4 ... 64 pixels and its two round ends, all tinted by the text colour.
TONES = [60, 90, 255, 250, 238, 225, 210, 195, 180, 165, 150, 135, 90, 60]


def piece(width):
    image = Image.new("RGBA", (width, len(TONES)))
    for y, tone in enumerate(TONES):
        for x in range(width):
            image.putpixel((x, y), (tone, tone, tone, 255))
    return image


for bit in range(7):
    piece(2 << bit).save(OUT / f"tab_bar_{bit}.png")
ends = Image.new("RGBA", (12, len(TONES)))
for x in range(6):
    inset = [5, 3, 2, 1, 0, 0][x]
    for y in range(inset, len(TONES) - inset):
        edge = y - inset < 2 or len(TONES) - inset - y <= 2 or x < 2
        tone = 75 if edge else TONES[y]
        ends.putpixel((x, y), (tone, tone, tone, 255))
        ends.putpixel((11 - x, y), (tone, tone, tone, 255))
ends.save(OUT / "tab_bar_ends.png")
