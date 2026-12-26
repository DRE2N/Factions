"""Draws the map of the war window: the border regions as shapes and the terrain below them.

Run it again only if the shape of a border region or the terrain changes:
    python tools/war_map.py <server folder>

The folder needs plugins/Factions/regions and plugins/Atlas/minimap.

It writes src/main/rhea/assets/war-map.json and war-map.png. Needs numpy and Pillow.
"""
import glob
import json
import os
import re
import sys

import numpy as np
from PIL import Image, ImageFilter

SCALE = 6  # pixels per chunk while the shapes are smoothed
MARGIN = 1  # chunks
WIDTH, HEIGHT = 300, 269  # size on the page
ASSETS = os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'rhea', 'assets')


def read_regions(server):
    regions = []
    for file in sorted(glob.glob(os.path.join(server, 'plugins/Factions/regions/*/*.yml'))):
        with open(file, encoding='utf8') as stream:
            text = stream.read()
        kind = re.search(r'^type: *(\w+)', text, re.M)
        if not kind or kind[1] not in ('WAR_ZONE', 'CAPITAL'):
            continue
        chunks = [tuple(map(int, chunk)) for chunk in re.findall(r'^- (-?\d+),(-?\d+)\s*$', text, re.M)]
        regions.append((int(re.search(r'(\d+)\.yml$', file)[1]), chunks))
    return sorted(regions)


def smooth(regions, left, top, columns, rows):
    """The index of the region at every pixel, -1 outside, with rounded borders and no gaps in between."""
    layers = []
    for _, chunks in regions:
        mask = np.zeros((rows, columns), np.uint8)
        for x, z in chunks:
            mask[z - top, x - left] = 255
        image = Image.fromarray(mask).resize((columns * SCALE, rows * SCALE), Image.BICUBIC)
        layers.append(np.asarray(image.filter(ImageFilter.GaussianBlur(5))).astype(float))
    layers = np.stack(layers)
    owner = layers.argmax(0)
    owner[layers.max(0) < 110] = -1
    return owner


def outline(mask):
    """Closed paths around a mask, along the pixel edges."""
    padded = np.pad(mask, 1)
    edges = {}
    buried = padded & np.roll(padded, 1, 0) & np.roll(padded, -1, 0) & np.roll(padded, 1, 1) & np.roll(padded, -1, 1)
    for y, x in np.argwhere(padded & ~buried):
        for inside, start, end in ((padded[y - 1, x], (x, y), (x + 1, y)), (padded[y, x + 1], (x + 1, y), (x + 1, y + 1)),
                                   (padded[y + 1, x], (x + 1, y + 1), (x, y + 1)), (padded[y, x - 1], (x, y + 1), (x, y))):
            if not inside:
                edges.setdefault(start, []).append(end)
    paths = []
    while edges:
        start = point = next(iter(edges))
        path = []
        while True:
            path.append((int(point[0]) - 1, int(point[1]) - 1))
            following = edges[point].pop()
            if not edges[point]:
                del edges[point]
            point = following
            if point == start:
                break
        paths.append(path)
    return paths


def simplify(path, step=6):
    """Every few edges are enough: the averages lie on a smooth line."""
    count = len(path)
    if count < 24:
        return None
    points = []
    for i in range(0, count, step):
        near = [path[(i + offset) % count] for offset in range(-3, 4)]
        points.append((sum(p[0] for p in near) / 7, sum(p[1] for p in near) / 7))
    return points


def centre(mask):
    """The spot with the most room around it, for a marker."""
    ys, xs = np.nonzero(mask)
    left_edge, top_edge = xs.min() - 1, ys.min() - 1
    mask = np.pad(mask[ys.min():ys.max() + 1, xs.min():xs.max() + 1], 1)
    room = np.zeros(mask.shape, int)
    left = Image.fromarray((mask * 255).astype(np.uint8))
    while True:
        array = np.asarray(left) > 0
        if not array.any():
            break
        room += array
        left = left.filter(ImageFilter.MinFilter(3))
    spots = np.argwhere(room == room.max())
    middle = np.argwhere(mask).mean(0)
    y, x = spots[((spots - middle) ** 2).sum(1).argmin()]
    return int(x + left_edge), int(y + top_edge)


def main(server):
    regions = read_regions(server)
    xs = [x for _, chunks in regions for x, _ in chunks]
    zs = [z for _, chunks in regions for _, z in chunks]
    left, top = min(xs) - MARGIN, min(zs) - MARGIN
    columns, rows = max(xs) + MARGIN + 1 - left, max(zs) + MARGIN + 1 - top
    owner = smooth(regions, left, top, columns, rows)

    fx, fy = WIDTH / (columns * SCALE), HEIGHT / (rows * SCALE)
    shapes = []
    for index, (region, _) in enumerate(regions):
        mask = owner == index
        paths = [points for points in map(simplify, outline(mask)) if points]
        x, y = centre(mask)
        shapes.append({'id': str(region), 'marker': [round(x * fx, 1), round(y * fy, 1)], 'path': ''.join(
            'M' + 'L'.join(f'{px * fx:.1f} {py * fy:.1f}' for px, py in points) + 'Z' for points in paths)})
    with open(os.path.join(ASSETS, 'war-map.json'), 'w', encoding='utf8', newline='\n') as stream:
        stream.write('{"width": %d, "height": %d, "shapes": [\n' % (WIDTH, HEIGHT))
        stream.write(',\n'.join('  ' + json.dumps(shape) for shape in shapes))
        stream.write('\n]}\n')

    # The terrain is named after its first map tile. A tile is 32 chunks wide and a chunk is two pixels.
    terrain, tile_x, tile_z = max(((file, int(m[1]), int(m[2])) for file in glob.glob(os.path.join(server, 'plugins/Atlas/minimap/world_*.png'))
                                   if (m := re.search(r'world_(-?\d+)_(-?\d+)_\d+x\d+\.png$', file))), key=lambda entry: os.path.getsize(entry[0]))
    image = Image.open(terrain).convert('RGB')
    x, y = (left - tile_x * 32) * 2, (top - tile_z * 32) * 2
    image = image.crop((x, y, x + columns * 2, y + rows * 2)).resize((columns * SCALE, rows * SCALE), Image.BICUBIC)
    image = image.filter(ImageFilter.MedianFilter(9)).filter(ImageFilter.GaussianBlur(2))
    light = np.clip((np.asarray(image).astype(float).max(2) - 20) / 170, 0, 1) ** .7
    # Inside, the terrain is light and neutral, because the colour of the alliance lies on top of it.
    colour = np.stack([70 + light * 120, 74 + light * 118, 74 + light * 110], 2)
    outside = np.stack([21 + light * 52, 25 + light * 50, 25 + light * 43], 2)
    colour[owner < 0] = outside[owner < 0]
    around = np.pad(owner, 3, mode='edge')
    border = np.zeros(owner.shape, bool)
    for dx, dy in ((3, 0), (-3, 0), (0, 3), (0, -3)):
        border |= np.roll(around, (dy, dx), (0, 1))[3:-3, 3:-3] != owner
    colour[border] = (18, 24, 26)
    alpha = np.where(owner >= 0, 255, 150).astype(float)
    ys, xs = np.mgrid[0:rows * SCALE, 0:columns * SCALE]
    edge = np.minimum(np.minimum(xs, columns * SCALE - 1 - xs), np.minimum(ys, rows * SCALE - 1 - ys))
    alpha *= np.clip(edge / 40, 0, 1)
    result = Image.fromarray(np.dstack([colour, alpha]).clip(0, 255).astype(np.uint8))
    result.resize((WIDTH * 4, HEIGHT * 4), Image.LANCZOS).save(os.path.join(ASSETS, 'war-map.png'), optimize=True)
    print(f'{len(shapes)} regions, chunks {left},{top} to {left + columns - 1},{top + rows - 1}')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
