#!/usr/bin/env python3
"""Cuts art/source/ sheets into the game's textures under packs/core/.

Run from the project root:  python3 tools/slice_art.py   (needs Pillow)
Coordinates below are pixels in the source sheets.
"""
import sys
from collections import deque
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "packs/core/textures"
TILE = 48            # pixels per tile in the output
CHAR_SCALE = 0.30
CANVAS = (48, 72)    # every character sprite; feet at bottom centre
OUTLINE = (12, 11, 20, 255)


def remove_background(image, tolerance=13):
    """Makes the background transparent by flood filling inward from the edges."""
    image = image.convert("RGBA")
    w, h = image.size
    px = image.load()
    corner = px[2, 2]
    near = lambda p: max(abs(p[i] - corner[i]) for i in range(3)) <= tolerance
    queue = deque([(x, y) for x in range(w) for y in (0, h - 1)]
                  + [(x, y) for y in range(h) for x in (0, w - 1)])
    seen = set()
    while queue:
        x, y = queue.popleft()
        if (x, y) in seen or not (0 <= x < w and 0 <= y < h):
            continue
        seen.add((x, y))
        if near(px[x, y]):
            px[x, y] = (0, 0, 0, 0)
            queue.extend(((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)))
    return image


def largest_part(image, minimum=250):
    """Drops specks left over after erasing."""
    px = image.load()
    w, h = image.size
    seen = set()
    for sy in range(h):
        for sx in range(w):
            if (sx, sy) in seen or px[sx, sy][3] == 0:
                continue
            part, stack = [], [(sx, sy)]
            seen.add((sx, sy))
            while stack:
                x, y = stack.pop()
                part.append((x, y))
                for n in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
                    if 0 <= n[0] < w and 0 <= n[1] < h and n not in seen and px[n][3]:
                        seen.add(n)
                        stack.append(n)
            if len(part) < minimum:
                for p in part:
                    px[p] = (0, 0, 0, 0)
    return image


def mirror(image, axis, top, from_left, bottom=None):
    """Copies one side of a symmetric pose over the other, to cover a held weapon."""
    bottom = bottom or image.height
    result = image.copy()
    for y in range(top, bottom):
        for x in range(image.width):
            if (x > axis) == from_left and x != axis:
                source = 2 * axis - x
                value = image.getpixel((source, y)) if 0 <= source < image.width else (0, 0, 0, 0)
                result.putpixel((x, y), value)
    return result


def erase(image, boxes):
    """Clears rectangles and redraws the outline where the cut went through the figure."""
    px = image.load()
    cleared = set()
    for x0, y0, x1, y1 in boxes:
        for y in range(max(0, y0), min(image.height, y1)):
            for x in range(max(0, x0), min(image.width, x1)):
                if px[x, y][3]:
                    cleared.add((x, y))
                px[x, y] = (0, 0, 0, 0)
    edge = set()
    for x, y in cleared:
        for dx in range(-3, 4):
            for dy in range(-3, 4):
                n = (x + dx, y + dy)
                if n not in cleared and 0 <= n[0] < image.width and 0 <= n[1] < image.height and px[n][3]:
                    edge.add(n)
    for p in edge:
        px[p] = OUTLINE
    return image


def cell(sheet, column, row):
    xs = (0, 255, 512, 767, 1024)
    ys = (0, 265, 515, 768, 1024)
    cut = remove_background(sheet.crop((xs[column], ys[row], xs[column + 1], ys[row + 1])))
    full = Image.new("RGBA", sheet.size)
    full.paste(cut, (xs[column], ys[row]))
    return full  # sheet coordinates, one figure


def knight_front(im, back):
    # The right half is clean down to the waist; the main blade hid both legs,
    # so those come from the unobstructed right leg of the back view.
    im = erase_colour(im, (150, 440, 200, 495), is_blade)
    im = mirror(im, 123, 398, from_left=False, bottom=466)
    erase_colour(im, (78, 436, 170, 466), lambda p: p[1] > p[0] + 10 and p[2] > p[0] + 10 and p[1] > 40)
    leg = erase_colour(back.crop((894, 466, 940, 512)), (0, 0, 46, 46), is_blade)
    im.paste((0, 0, 0, 0), (0, 466, im.width, 515))
    im.paste(leg, (123, 466), leg)
    flipped = leg.transpose(Image.FLIP_LEFT_RIGHT)
    im.paste(flipped, (123 - flipped.width + 1, 466), flipped)
    return im


def knight_back(back, front):
    """The sword crosses the whole back, so only the helmet is kept from the back view;
    the symmetric, already cleaned front body stands in for the back plate."""
    shift = 893 - 123
    body = front.crop((0, 398, 250, 515))
    plate = front.crop((100, 400, 147, 418))
    out = Image.new("RGBA", back.size)
    out.paste(body, (shift, 398), body)
    # Neck guard and upper shoulders: the front's rows, with the face plate covered.
    shoulders = front.crop((0, 362, 250, 398))
    out.paste(shoulders, (shift, 362), shoulders)
    out.paste(plate, (100 + shift, 380), plate)
    helmet = back.crop((840, 270, 933, 378))
    out.paste(helmet, (840, 270), helmet)
    return erase_colour(out, (780, 362, 1010, 515), is_teal)


def is_teal(p):
    return p[1] > p[0] + 9 and p[2] > p[0] + 9 and p[1] > 26


def is_blade(p):
    return p[1] > 110 and p[2] > 120 and p[0] < p[1] - 25


def erase_colour(image, box, matches):
    px = image.load()
    for y in range(box[1], box[3]):
        for x in range(box[0], box[2]):
            if px[x, y][3] and matches(px[x, y]):
                px[x, y] = (0, 0, 0, 0)
    return image


def knight_side(im, front):
    im = erase(im, [(411, 340, 512, 380), (401, 378, 512, 445), (255, 425, 317, 515),
                    (255, 440, 512, 515)])
    # Both swords hid the legs: borrow the cleaned legs from the front view, narrowed.
    legs = front.crop((78, 436, 170, 515))
    legs = legs.resize((70, legs.height), Image.NEAREST)
    behind = Image.new("RGBA", im.size)
    behind.paste(legs, (327, 432), legs)
    behind.alpha_composite(im)
    return behind


def recolour(image, box, matches, colour):
    px = image.load()
    for y in range(box[1], box[3]):
        for x in range(box[0], box[2]):
            if px[x, y][3] and matches(px[x, y]):
                px[x, y] = colour


def characters():
    sheet = Image.open(ROOT / "art/source/characters.jpg").convert("RGB")
    front = lambda row: cell(sheet, 0, row)
    side = lambda row: cell(sheet, 1, row)   # faces right
    back = lambda row: cell(sheet, 3, row)
    knight = knight_front(front(1), back(1))
    # skin: view -> (image, centre x or None, hand position in sheet pixels)
    for image in (knight,):
        recolour(image, (60, 428, 190, 480), is_teal, OUTLINE)
    knight_sideways = knight_side(side(1), knight)
    recolour(knight_sideways, (300, 420, 420, 480), is_teal, OUTLINE)
    # The crossbow slung behind the pack goes too; the pack itself stays.
    ranger_back = erase(back(3), [(951, 830, 1020, 950)])
    return {
        "explorer": {"front": (front(0), 123, (68, 190)),
                     "side": (side(0), None, (372, 190)),
                     "back": (back(0), 898, (940, 190))},
        "knight": {"front": (knight, 123, (60, 438)),
                   "side": (knight_sideways, None, (356, 440)),
                   "back": (knight_back(back(1), knight), 893, (950, 440))},
        "mage": {"front": (mirror(front(2), 122, 515, from_left=True), 122, (66, 697)),
                 "side": (erase(side(2), [(430, 515, 512, 625), (406, 625, 512, 768)]), None, (374, 700)),
                 "back": (mirror(back(2), 899, 515, from_left=True), 899, (955, 695))},
        "ranger": {"front": (mirror(front(3), 123, 897, from_left=False), 123, (68, 940)),
                   "side": (erase(side(3), [(385, 897, 512, 950), (403, 950, 512, 1024)]), None, (380, 946)),
                   "back": (ranger_back, 893, (945, 935))},
    }


def shrink(image, size):
    """Box downscale with hard alpha. Averaging also removes the JPEG noise."""
    # Premultiply so transparent pixels do not darken the edges.
    small = image.convert("RGBa").resize(size, Image.BOX).convert("RGBA")
    alpha = small.getchannel("A").point(lambda a: 255 if a >= 128 else 0)
    colour = small.convert("RGB").convert("RGBA")
    colour.putalpha(alpha)
    clear = Image.new("RGBA", size)
    clear.paste(colour, (0, 0), alpha)
    return clear


def build_skins():
    anchors = []
    for skin, views in characters().items():
        folder = OUT / "skins" / skin
        folder.mkdir(parents=True, exist_ok=True)
        for view, (image, centre, hand) in views.items():
            image = largest_part(image)
            x0, y0, x1, y1 = image.getbbox()
            if centre is None:
                centre = (x0 + x1) // 2
            figure = image.crop((x0, y0, x1, y1))
            size = (round(figure.width * CHAR_SCALE), round(figure.height * CHAR_SCALE))
            small = shrink(figure, size)
            left = round(CANVAS[0] / 2 - (centre - x0) * CHAR_SCALE)
            canvas = Image.new("RGBA", CANVAS)
            canvas.paste(small, (left, CANVAS[1] - small.height))
            canvas.save(folder / f"{view}.png")
            hx = left + round((hand[0] - x0) * CHAR_SCALE)
            hy = round((y1 - hand[1]) * CHAR_SCALE)       # from the bottom
            anchors.append(f"{skin}.{view}={hx},{hy},{'behind' if view == 'back' else 'front'}")
    (ROOT / "packs/core/skins.properties").write_text(
        "# skin.view = hand x, hand y (pixels from bottom-left), item drawn in front or behind\n"
        + "skins=explorer,knight,mage,ranger\n" + "\n".join(anchors) + "\n")


def source(box):
    """A box measured on the 1932 px preview of the 2000 px tile sheet."""
    k = 2000 / 1932
    return tuple(round(v * k) for v in box)


def build_tiles():
    sheet = Image.open(ROOT / "art/source/tiles.webp").convert("RGB")
    square = lambda x, y, side: sheet.crop(source((x, y, x + side, y + side)))
    inset = lambda x0, y0, x1, y1: sheet.crop(source((x0 + 5, y0 + 5, x1 - 5, y1 - 5)))

    def strip(name, crops):
        out = Image.new("RGBA", (TILE * len(crops), TILE))
        for i, crop in enumerate(crops):
            out.paste(crop.resize((TILE, TILE), Image.BOX), (i * TILE, 0))
        out.save(OUT / "tiles" / f"{name}.png")

    (OUT / "tiles").mkdir(parents=True, exist_ok=True)
    (OUT / "objects").mkdir(parents=True, exist_ok=True)
    (OUT / "items").mkdir(parents=True, exist_ok=True)
    # Mostly plain grass, so the flowers do not repeat too often.
    plain = [square(160, 62, 160), square(150, 220, 160), square(155, 300, 160)]
    strip("grass", plain * 3 + [square(70, 390, 160)])
    strip("dirt", [square(480, 130, 150), square(555, 250, 150), square(490, 340, 150)])
    plain = [square(1225, 215, 95), square(1225, 310, 95), square(1228, 400, 95),
             square(1315, 405, 95), square(1325, 135, 95)]
    strip("stone", plain * 2 + [square(1340, 230, 130)])   # one in eleven is cracked
    strip("water", [square(1560, 100, 125), square(1732, 100, 125), square(1560, 445, 115)])
    strip("cobble", [inset(795, 58, 958, 237), inset(972, 58, 1137, 237),
                     inset(795, 247, 958, 408), inset(972, 247, 1137, 408)])
    strip("planks", [inset(55, 792, 215, 960), inset(55, 972, 215, 1140), inset(228, 972, 388, 1140)])
    strip("wall", [inset(427, 612, 590, 778), inset(598, 612, 760, 778),
                   inset(427, 792, 590, 960), inset(598, 792, 760, 960)])
    strip("stone_brick", [inset(427, 972, 590, 1140), inset(598, 972, 760, 1140)])
    strip("metal", [inset(797, 612, 958, 778), inset(973, 612, 1135, 778),
                    inset(797, 792, 958, 960), inset(973, 792, 1135, 960)])
    strip("rune", [square(x, y, 150) for y in (620, 800) for x in (1549, 1719)])

    def cut(box):
        piece = remove_background(sheet.crop(source(box)), 14)
        return piece.crop(piece.getbbox())

    def thing(name, image, width, height):
        """Scales to fit and places on a canvas at bottom centre."""
        k = min(width / image.width, height / image.height)
        small = shrink(image, (max(1, round(image.width * k)), max(1, round(image.height * k))))
        out = Image.new("RGBA", (width, height))
        out.paste(small, ((width - small.width) // 2, height - small.height))
        out.save(OUT / "objects" / f"{name}.png")

    thing("mana_crystal", cut((55, 1165, 212, 1335)), 48, 48)
    thing("copper_ore", cut((418, 1170, 590, 1332)), 48, 44)
    thing("iron_ore", cut((418, 1350, 590, 1508)), 48, 44)
    coal = cut((602, 1360, 765, 1500))   # plain grey rock, darkened: the sheet has no coal
    alpha = coal.getchannel("A")
    coal = coal.convert("RGB").point(lambda v: v * 4 // 10).convert("RGBA")
    coal.putalpha(alpha)
    thing("coal_ore", coal, 48, 44)
    thing("gear_block", cut((790, 1170, 962, 1340)), 48, 48)
    thing("tree", cut((968, 1525, 1160, 1880)), 64, 104)
    thing("mushroom", cut((1570, 1560, 1695, 1692)), 36, 36)
    thing("workbench", cut((1160, 1185, 1512, 1508)), 48, 46)
    thing("chest", cut((55, 1645, 228, 1828)), 46, 44)
    # Becomes the advanced purifier below.
    thing("mana_furnace", cut((1540, 1168, 1880, 1518)), 64, 68)

    # A cut log for the wood item, in the sheet's browns.
    log = Image.new("RGBA", (16, 16))
    d = ImageDraw.Draw(log)
    for x, y in ((0, 8), (7, 8), (4, 1)):     # three stacked logs, seen end on
        d.ellipse((x, y, x + 8, y + 7), fill=(214, 170, 110, 255), outline=(92, 57, 32, 255))
        d.ellipse((x + 2, y + 2, x + 6, y + 5), outline=(150, 105, 62, 255))
        d.point((x + 4, y + 3), fill=(150, 105, 62, 255))
    log.resize((32, 32), Image.NEAREST).save(OUT / "items/wood.png")

    wood, light, dark = (150, 98, 55, 255), (205, 158, 92, 255), (27, 21, 18, 255)
    ladder = Image.new("RGBA", (16, 16))
    d = ImageDraw.Draw(ladder)
    d.rectangle((1, 0, 14, 15), fill=dark)
    for y in (2, 6, 10, 14):
        d.line((4, y, 11, y), fill=light)
        d.line((4, y + 1, 11, y + 1), fill=wood)
    for x in (3, 11):
        d.rectangle((x, 0, x + 1, 15), fill=wood)
        d.line((x, 0, x, 15), fill=light)
    ladder.resize((48, 48), Image.NEAREST).save(OUT / "objects/ladder.png")


# name -> (cell column, cell row, grip point) on the tool sheet, all pointing up and to the right
TOOLS = {
    "pickaxe": (1, 0, (668, 340)),
    "sword": (1, 1, (655, 846)),
    "axe": (1, 2, (660, 1296)),
    "shovel": (3, 3, (1652, 1753)),
}
TOOL_SIDE = 24      # longest side of the held tool, in game pixels


def biggest_only(image):
    """Keeps the largest connected shape; drops the generator's sparkle mark."""
    px = image.load()
    w, h = image.size
    seen, best = set(), []
    for sy in range(h):
        for sx in range(w):
            if (sx, sy) in seen or not px[sx, sy][3]:
                continue
            part, stack = [], [(sx, sy)]
            seen.add((sx, sy))
            while stack:
                x, y = stack.pop()
                part.append((x, y))
                for dx in (-1, 0, 1):
                    for dy in (-1, 0, 1):
                        n = (x + dx, y + dy)
                        if 0 <= n[0] < w and 0 <= n[1] < h and n not in seen and px[n][3]:
                            seen.add(n)
                            stack.append(n)
            if len(part) > len(best):
                best = part
    out = Image.new("RGBA", image.size)
    for p in best:
        out.putpixel(p, px[p])
    return out


def build_tools():
    sheet = Image.open(ROOT / "art/source/tools.webp").convert("RGB")
    (OUT / "items").mkdir(parents=True, exist_ok=True)
    starts = (6, 489, 972, 1455)      # grid cells on the 1932 px preview
    lines = ["# tool.view = grip x, grip y (pixels from bottom-left)", "tools=" + ",".join(TOOLS)]
    for name, (column, row, grip) in TOOLS.items():
        x0, y0 = starts[column], starts[row]
        box = source((x0 + 20, y0 + 20, x0 + 452, y0 + 452))
        tool = biggest_only(remove_background(sheet.crop(box), 14))
        mark = Image.new("L", tool.size)
        gx, gy = (round(v * 2000 / 1932) for v in grip)
        ImageDraw.Draw(mark).ellipse((gx - box[0] - 8, gy - box[1] - 8, gx - box[0] + 8, gy - box[1] + 8), fill=255)

        bounds = tool.getbbox()
        scale = TOOL_SIDE / max(bounds[2] - bounds[0], bounds[3] - bounds[1])

        def save(view, image, marker, squeeze=1.0):
            bounds = image.getbbox()
            image, marker = image.crop(bounds), marker.crop(bounds)
            size = (max(1, round(image.width * scale * squeeze)), max(1, round(image.height * scale)))
            small = shrink(image, size)
            small.save(OUT / "items" / f"{name}_{view}.png")
            points = [(x, y) for y in range(marker.height) for x in range(marker.width)
                      if marker.getpixel((x, y)) > 128]
            mx = sum(p[0] for p in points) / len(points) * size[0] / image.width
            my = sum(p[1] for p in points) / len(points) * size[1] / image.height
            lines.append(f"{name}.{view}={round(mx)},{round(size[1] - my)}")

        save("side", tool, mark)
        # Front view, made from the side one: upright, leaning slightly away from the body (to
        # the left), rotated at source resolution. Heads seen from the front look narrower.
        angle = 45 + 14
        upright = tool.rotate(angle, Image.BICUBIC, expand=True)
        upright.putalpha(upright.getchannel("A").point(lambda a: 255 if a >= 128 else 0))
        turned = mark.rotate(angle, Image.BICUBIC, expand=True)
        save("front", upright, turned, squeeze=1.0 if name == "sword" else 0.78)
    (ROOT / "packs/core/tools.properties").write_text("\n".join(lines) + "\n")


def tool_preview(path):
    """Every tool view with its grip, then the tools placed in each skin's hand."""
    def load(file):
        return dict(l.split("=") for l in (ROOT / file).read_text().splitlines()
                    if "=" in l and not l.startswith("#"))
    tools, skins = load("packs/core/tools.properties"), load("packs/core/skins.properties")
    k, cw, ch = 5, 72, 84
    names = list(TOOLS)
    sheet = Image.new("RGBA", (cw * k * 4, ch * k * 3), (110, 140, 90, 255))
    for column, name in enumerate(names):
        for row, (view, flip) in enumerate((("front", False), ("side", False), ("side", True))):
            skin = names.index(name)
            skin = skins["skins"].split(",")[skin]
            body = Image.open(OUT / "skins" / skin / f"{view}.png")
            item = Image.open(OUT / "items" / f"{name}_{view}.png")
            hx, hy, _ = skins[f"{skin}.{view}"].split(",")
            gx, gy = (int(v) for v in tools[f"{name}.{view}"].split(","))
            hx, hy = int(hx), int(hy)
            if flip:
                body, item = (im.transpose(Image.FLIP_LEFT_RIGHT) for im in (body, item))
                hx, gx = body.width - hx, item.width - gx
            canvas = Image.new("RGBA", (cw, ch))
            canvas.alpha_composite(body, (12, ch - 4 - body.height))
            canvas.alpha_composite(item, (12 + hx - gx, ch - 4 - hy - (item.height - gy)))
            sheet.alpha_composite(canvas.resize((cw * k, ch * k), Image.NEAREST),
                                  (column * cw * k, row * ch * k))
    sheet.save(path)


def build_effects():
    """Cracks that spread over a block while it is mined: a strip of five frames."""
    (OUT / "effects").mkdir(parents=True, exist_ok=True)
    lines = [((8, 8), (6, 5), (5, 2)), ((8, 8), (11, 10), (14, 11)), ((8, 8), (5, 11), (2, 12)),
             ((8, 8), (11, 5), (13, 2)), ((8, 8), (9, 12), (8, 15)), ((5, 11), (6, 15)),
             ((6, 5), (2, 6), (0, 4)), ((11, 10), (12, 14)), ((11, 5), (15, 7))]
    strip = Image.new("RGBA", (16 * 5, 16))
    for frame in range(5):
        d = ImageDraw.Draw(strip)
        for line in lines[:(frame + 1) * 9 // 5 + 0]:
            shifted = [(x + frame * 16, y) for x, y in line]
            d.line(shifted, fill=(10, 8, 12, 215), width=1)
    strip.resize((TILE * 5, TILE), Image.NEAREST).save(OUT / "effects/crack.png")


def build_survival():
    """Placeholder food, drink and station art in the sheet's colours, until a sheet exists."""
    def canvas():
        image = Image.new("RGBA", (16, 16))
        return image, ImageDraw.Draw(image)

    def save(name, image, size=32, folder="items"):
        image.resize((size, size), Image.NEAREST).save(OUT / folder / f"{name}.png")

    o = OUTLINE
    leaf, leaf_light = (62, 120, 56, 255), (104, 168, 74, 255)
    wood, wood_light = (122, 78, 44, 255), (170, 118, 68, 255)
    gold, gold_dark = (232, 190, 90, 255), (176, 128, 52, 255)

    im, d = canvas()
    for x, y in ((1, 6), (6, 2), (8, 8)):
        d.ellipse((x, y, x + 7, y + 6), fill=leaf, outline=o)
        d.line((x + 2, y + 4, x + 5, y + 2), fill=leaf_light)
    save("leaves", im)

    im, d = canvas()
    for x in (4, 8, 12):
        d.line((x, 15, x - 1, 6), fill=gold_dark)
        d.ellipse((x - 3, 1, x + 1, 8), fill=gold, outline=o)
    d.line((2, 12, 13, 12), fill=wood)
    save("wheat", im)

    im, d = canvas()
    d.ellipse((2, 4, 13, 15), fill=(200, 52, 52, 255), outline=o)
    d.line((8, 4, 9, 1), fill=wood)
    d.ellipse((9, 1, 13, 4), fill=leaf_light)
    d.point((5, 7), fill=(255, 170, 160, 255))
    save("apple", im)

    im, d = canvas()
    d.ellipse((1, 4, 14, 13), fill=(196, 132, 66, 255), outline=o)
    for x in (4, 7, 10):
        d.line((x, 6, x + 2, 9), fill=(240, 200, 130, 255))
    save("bread", im)

    for name, flesh, edge in (("raw_meat", (214, 86, 96, 255), (245, 200, 190, 255)),
                              ("cooked_meat", (140, 82, 48, 255), (196, 132, 76, 255))):
        im, d = canvas()
        d.ellipse((2, 2, 12, 11), fill=flesh, outline=o)
        d.arc((4, 4, 10, 9), 180, 300, fill=edge)
        d.line((10, 10, 13, 13), fill=(236, 228, 208, 255), width=2)
        d.ellipse((12, 12, 15, 15), fill=(236, 228, 208, 255), outline=o)
        save(name, im)

    for name, liquid in (("bottle", None), ("dirty_water", (126, 118, 70, 255)),
                         ("clean_water", (60, 150, 222, 255)), ("pure_water", (88, 236, 240, 255)),
                         ("broth", (206, 140, 70, 255))):
        im, d = canvas()
        d.rectangle((6, 1, 9, 5), fill=(150, 170, 184, 255), outline=o)
        d.rectangle((6, 0, 9, 2), fill=wood_light, outline=o)
        d.ellipse((3, 4, 12, 15), fill=(188, 214, 224, 120), outline=o)
        if liquid:
            d.chord((4, 5, 11, 14), 0, 180, fill=liquid)
            d.rectangle((5, 8, 10, 10), fill=liquid)
        d.line((5, 7, 5, 10), fill=(240, 250, 255, 255))
        save(name, im)

    im, d = canvas()
    d.polygon([(3, 2), (6, 4), (10, 4), (13, 2), (12, 7), (14, 13), (10, 12), (8, 14), (6, 12),
               (2, 13), (4, 7)], fill=(158, 108, 66, 255), outline=o)
    d.line((8, 6, 8, 11), fill=(190, 140, 94, 255))
    save("hide", im)

    im, d = canvas()
    d.ellipse((2, 5, 13, 14), fill=(104, 208, 96, 255), outline=o)
    d.ellipse((5, 2, 10, 8), fill=(104, 208, 96, 255))
    d.point((5, 8), fill=(220, 255, 214, 255))
    save("slime_gel", im)

    im, d = canvas()
    d.line((4, 12, 11, 5), fill=o, width=4)
    for x, y in ((1, 11), (3, 13), (10, 1), (12, 3)):
        d.ellipse((x - 1, y - 1, x + 3, y + 3), fill=(232, 226, 206, 255), outline=o)
    d.line((4, 12, 11, 5), fill=(232, 226, 206, 255), width=2)
    save("bone", im)

    # stations and the wheat plant, drawn on a tile
    im, d = canvas()
    for x in (2, 5, 8, 11, 13):
        d.line((x, 15, x, 6 + x % 3), fill=gold_dark)
        d.rectangle((x - 1, 3 + x % 3, x, 7 + x % 3), fill=gold)
    im.resize((48, 48), Image.NEAREST).save(OUT / "objects/wheat.png")

    im, d = canvas()
    for x, y in ((1, 11), (5, 13), (10, 13), (13, 11)):
        d.ellipse((x - 1, y - 1, x + 3, y + 2), fill=(120, 118, 128, 255), outline=o)
    d.line((3, 13, 12, 9), fill=wood, width=2)
    d.line((3, 9, 12, 13), fill=wood_light, width=2)
    d.polygon([(8, 1), (12, 8), (9, 11), (5, 10), (4, 7), (6, 5), (6, 8)], fill=(240, 120, 40, 255), outline=o)
    d.polygon([(8, 5), (10, 8), (8, 10), (6, 8)], fill=(255, 220, 90, 255))
    im.resize((48, 48), Image.NEAREST).save(OUT / "objects/campfire.png")

    im, d = canvas()
    d.rectangle((3, 8, 12, 15), fill=wood, outline=o)
    d.line((3, 11, 12, 11), fill=gold_dark)
    d.polygon([(2, 3), (13, 3), (10, 8), (5, 8)], fill=leaf, outline=o)
    for x in (4, 7, 10):
        d.line((x, 4, x + 2, 6), fill=leaf_light)
    d.rectangle((6, 12, 9, 14), fill=(60, 150, 222, 255))
    im.resize((48, 48), Image.NEAREST).save(OUT / "objects/leaf_purifier.png")

    # The sheet's mana furnace serves as the advanced purifier.
    furnace = Image.open(OUT / "objects/mana_furnace.png")
    furnace.resize((48, 51), Image.NEAREST).save(OUT / "objects/advanced_purifier.png")
    (OUT / "objects/mana_furnace.png").unlink()


def build_mobs():
    """Placeholder creatures, three views each (side faces right), until a sheet exists."""
    (OUT / "mobs").mkdir(parents=True, exist_ok=True)
    o = OUTLINE
    white = (244, 244, 236, 255)

    def save(name, view, image):
        image.resize((image.width * 2, image.height * 2), Image.NEAREST).save(OUT / "mobs" / f"{name}_{view}.png")

    for view in ("front", "side", "back"):
        fur, dark, snout = (140, 94, 62, 255), (96, 62, 42, 255), (214, 150, 128, 255)
        im = Image.new("RGBA", (24, 20))
        d = ImageDraw.Draw(im)
        if view == "side":
            for x in (4, 7, 14, 17):
                d.rectangle((x, 14, x + 2, 19), fill=dark, outline=o)
            d.ellipse((1, 4, 19, 17), fill=fur, outline=o)
            d.line((4, 5, 13, 4), fill=dark, width=2)
            d.ellipse((13, 5, 22, 15), fill=fur, outline=o)
            d.rectangle((20, 9, 23, 13), fill=snout, outline=o)
            d.polygon([(15, 6), (16, 2), (19, 5)], fill=dark, outline=o)
            d.point((18, 8), fill=o)
            d.line((20, 14, 22, 12), fill=white)
        else:
            for x in (6, 15):
                d.rectangle((x, 14, x + 3, 19), fill=dark, outline=o)
            d.ellipse((4, 3, 20, 17), fill=fur, outline=o)
            for x in (5, 16):
                d.polygon([(x, 7), (x + 1, 1), (x + 4, 5)], fill=dark, outline=o)
            if view == "front":
                d.ellipse((8, 9, 16, 15), fill=snout, outline=o)
                for x in (10, 13):
                    d.point((x, 12), fill=o)
                for x in (8, 16):
                    d.point((x, 8), fill=o)
                d.line((7, 15, 8, 12), fill=white)
                d.line((17, 15, 16, 12), fill=white)
            else:
                d.line((12, 4, 12, 12), fill=dark, width=2)
        save("boar", view, im)

        body, shine = (92, 196, 92, 235), (206, 250, 196, 255)
        im = Image.new("RGBA", (20, 16))
        d = ImageDraw.Draw(im)
        d.chord((1, 1, 18, 28), 180, 360, fill=body, outline=o)
        d.line((5, 5, 7, 3), fill=shine, width=2)
        if view != "back":
            for x in ((7, 12) if view == "front" else (13,)):
                d.rectangle((x, 8, x + 1, 10), fill=o)
        save("slime", view, im)

        bone, shade = (226, 220, 198, 255), (166, 158, 138, 255)
        im = Image.new("RGBA", (18, 32))
        d = ImageDraw.Draw(im)
        for x in (5, 11):
            d.rectangle((x, 22, x + 1, 31), fill=bone, outline=o)
        d.rectangle((4, 20, 13, 23), fill=shade, outline=o)
        d.line((9, 12, 9, 21), fill=bone, width=2)
        for y in (13, 16):
            d.rectangle((4, y, 13, y + 1), fill=bone, outline=o)
        for x in (2, 14):
            d.rectangle((x, 12, x + 1, 22), fill=bone, outline=o)
        d.ellipse((3, 0, 14, 11), fill=bone, outline=o)
        if view != "back":
            for x in ((5, 10) if view == "front" else (10,)):
                d.rectangle((x, 4, x + 2, 6), fill=(60, 20, 30, 255))
            d.line((7, 9, 11, 9), fill=o)
        save("skeleton", view, im)


def tile_preview(path):
    names = sorted(p.stem for p in (OUT / "tiles").glob("*.png"))
    objects = sorted(p.stem for p in (OUT / "objects").glob("*.png"))
    sheet = Image.new("RGBA", (5 * 160, ((len(names) + 4) // 5) * 160 + 240), (40, 44, 49, 255))
    for i, name in enumerate(names):
        strip = Image.open(OUT / "tiles" / f"{name}.png")
        n = strip.width // TILE
        for y in range(3):
            for x in range(3):
                v = (x * 7 + y * 3 + x * y) % n
                sheet.paste(strip.crop((v * TILE, 0, (v + 1) * TILE, TILE)),
                            (i % 5 * 160 + 8 + x * TILE, i // 5 * 160 + 8 + y * TILE))
    x, y = 8, ((len(names) + 4) // 5) * 160
    for name in objects:
        im = Image.open(OUT / "objects" / f"{name}.png")
        if x + im.width > sheet.width:
            x, y = 8, y + 120
        sheet.alpha_composite(im, (x, y + 108 - im.height))
        x += im.width + 12
    sheet.save(path)


def contact_sheet(path):
    lines = (ROOT / "packs/core/skins.properties").read_text().splitlines()
    anchors = dict(l.split("=") for l in lines if "." in l.split("=")[0] and not l.startswith("#"))
    k = 4
    sheet = Image.new("RGBA", (CANVAS[0] * k * 4, CANVAS[1] * k * 4), (110, 140, 90, 255))
    draw = ImageDraw.Draw(sheet)
    for row, skin in enumerate(("explorer", "knight", "mage", "ranger")):
        for column, view in enumerate(("front", "side", "left", "back")):
            name = "side" if view == "left" else view
            im = Image.open(OUT / "skins" / skin / f"{name}.png")
            hx, hy, _ = anchors[f"{skin}.{name}"].split(",")
            hx, hy = int(hx), CANVAS[1] - int(hy)
            if view == "left":
                im, hx = im.transpose(Image.FLIP_LEFT_RIGHT), CANVAS[0] - hx
            big = im.resize((CANVAS[0] * k, CANVAS[1] * k), Image.NEAREST)
            ox, oy = column * CANVAS[0] * k, row * CANVAS[1] * k
            sheet.alpha_composite(big, (ox, oy))
            draw.rectangle((ox + hx * k - 4, oy + hy * k - 4, ox + hx * k + 4, oy + hy * k + 4),
                           outline=(255, 0, 255, 255), width=2)
    sheet.save(path)


if __name__ == "__main__":
    build_skins()
    build_tiles()
    build_tools()
    build_survival()
    build_mobs()
    build_effects()
    if len(sys.argv) > 1:
        contact_sheet(sys.argv[1] + "/skins.png")
        tile_preview(sys.argv[1] + "/tiles.png")
        tool_preview(sys.argv[1] + "/tools.png")
    print("textures written to", OUT)
