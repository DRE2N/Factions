"""Paints the builder's depot menu. Run from the Factions folder: python tools/depot_art.py [preview.png]

The menu is a 6 row chest whose title draws a painted panel over the vanilla one. BuildersDepotGUI places
the glyphs. The brush tools come from the crafting menus in the Hephaestus repository next to this one.
"""
import json
import sys
from pathlib import Path

from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "Hephaestus/tools"))
import crafting_art as art  # noqa: E402

ASSETS = Path("src/main/pack/assets/factions")
ICONS = {"previous": "previous", "next": "next", "stock": "quantity"}


def panel():
    image = art.backdrop()
    art.header(image)
    for column in range(9):
        art.key(image, *art.at(column, 0))
    art.rows(image, art.at(0, 1)[1], 4, 1.18)
    art.key(image, *art.at(4, 5))
    art.player_slots(image)
    return image.convert("RGB")


def save(image, name):
    path = ASSETS / "textures" / name
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, optimize=True)


def write(name, data):
    path = ASSETS / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def main():
    image, height = panel(), art.H // art.ROWS
    # U+F900 + n moves n pixels left, U+FA00 + n moves n pixels right.
    advances = {chr(base + (1 << bit)): sign * (1 << bit) for bit in range(8) for base, sign in ((0xF900, -1), (0xFA00, 1))}
    providers = [{"type": "space", "advances": advances}]
    for row in range(art.ROWS):
        file = f"font/depot_{row}.png"
        save(image.crop((0, art.px(height * row), art.W * art.S, art.px(height * (row + 1)))), file)
        # The title's baseline is 13 pixels below the top of the window.
        providers.append({"type": "bitmap", "file": f"factions:{file}", "height": height, "ascent": 13 - height * row,
                          "chars": ["".join(chr(0xE000 + row * art.COLUMNS + column) for column in range(art.COLUMNS))]})
    providers.append({"type": "bitmap", "file": "factions:font/depot_selected.png", "height": 22,
                      "ascent": 13 - (art.at(0, 0)[1] - 3), "chars": [chr(0xE100)]})
    marker = art.marker()
    save(marker, "font/depot_selected.png")
    write("font/depot.json", {"providers": providers})
    write("font/depot_title.json", {"providers": [
        {"type": "ttf", "file": "factions:panel_title.ttf", "shift": [0, 0], "size": 12, "oversample": 4}]})
    icons = {name: art.icon(source) for name, source in ICONS.items()}
    for name, icon in icons.items():
        save(icon, f"item/depot/{name}.png")
        write(f"items/depot/{name}.json", {"model": {"type": "minecraft:model", "model": f"factions:item/depot/{name}"}})
        write(f"models/item/depot/{name}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"factions:item/depot/{name}"}})
    if len(sys.argv) > 1:
        preview = image.convert("RGBA")
        x, y = art.at(1, 0)
        preview.alpha_composite(marker, (art.px(x - 3), art.px(y - 3)))
        for column, name in ((0, "previous"), (4, "stock"), (8, "next")):
            preview.alpha_composite(icons[name], tuple(map(art.px, art.at(column, 5))))
        preview.save(sys.argv[1])


if __name__ == "__main__":
    main()
