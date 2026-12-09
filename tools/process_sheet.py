#!/usr/bin/env python3
"""Turns an AI-generated sprite sheet into clean, game-sized frames. Run it by hand, once per sheet.

The game never runs this: it only reads the PNG files this writes. Needs Pillow and numpy.

  python3 tools/process_sheet.py character art/source/hero.webp --cols 4 --rows 6 --out art/processed/hero
  python3 tools/process_sheet.py tools art/source/tools_v2.webp --cols 4 --rows 4 --out art/processed/tools

What it does to every cell:
  1. finds the grid lines (so uneven cells and a blank strip at the bottom do not matter),
  2. removes the flat background (flood fill from the cell edge) and drops specks,
  3. scales the whole sheet by ONE factor, so every frame keeps its size relative to the others,
  4. aligns frames: feet on the bottom line, torso on the middle line (characters),
  5. shrinks with area averaging, makes the edge hard (no half-transparent pixels),
  6. reduces all frames of the sheet to ONE shared palette, so they look like one set.

It also writes preview.png (frames on a checkerboard, enlarged) so you can check the result by eye.
"""
import argparse
import sys
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

OUTLINE = (12, 11, 20)

CHARACTER_VIEWS = ("front", "right", "left", "back")      # left is made by flipping right
CHARACTER_FRAMES = ("idle", "walk1", "walk2", "walk3", "walk4", "swing")
TOOL_NAMES = ("pickaxe", "sword", "axe", "shovel")
TOOL_COLUMNS = ("side", "side_flipped", "upright_small", "upright")   # which column is which


# ---------------------------------------------------------------- grid

def clusters(indices):
    """[3,4,5,9,10] -> [(3,5),(9,10)]"""
    result, start, last = [], None, None
    for i in indices:
        if start is None:
            start = last = i
        elif i == last + 1:
            last = i
        else:
            result.append((start, last))
            start = last = i
    if start is not None:
        result.append((start, last))
    return result


def find_cells(rgb, bg, cols, rows, tolerance=10):
    """Cell rectangles (x0, y0, x1, y1) in reading order, from the dark grid lines."""
    height, width, _ = rgb.shape
    differs = np.abs(rgb.astype(int) - bg).max(axis=2) > tolerance

    def spans(fraction, size, count):
        lines = clusters(np.nonzero(fraction > 0.8)[0].tolist())
        merged = []                                                        # a soft line can break into pieces
        for line in lines:
            if merged and line[0] - merged[-1][1] <= 6:
                merged[-1] = (merged[-1][0], line[1])
            else:
                merged.append(line)
        lines = merged
        lines = [l for l in lines if 6 < l[0] and l[1] < size - 6]       # the sheet's own border is not a line
        if len(lines) == count - 1:
            edges = [(-1, -1)] + lines + [(size, size)]
        elif len(lines) == count:                                          # last line closes the grid
            edges = [(-1, -1)] + lines
        else:
            # Too many or too few: take the line nearest each expected position, else cut evenly.
            edges = [(-1, -1)]
            for i in range(1, count):
                expected = size * i / count
                near = [l for l in lines if abs((l[0] + l[1]) / 2 - expected) < size / count / 4]
                edges.append(min(near, key=lambda l: abs((l[0] + l[1]) / 2 - expected)) if near
                             else (round(expected) - 1, round(expected) - 1))
            edges.append((size, size))
        return [(edges[i][1] + 1, edges[i + 1][0]) for i in range(count)]

    xs = spans(differs.mean(axis=0), width, cols)
    ys = spans(differs.mean(axis=1), height, rows)
    return [[(x0, y0, x1, y1) for x0, x1 in xs] for y0, y1 in ys]


# ---------------------------------------------------------------- cutting out

def cut_out(rgb, tolerance=12, inset=4, minimum_share=0.04):
    """RGBA of the one figure in a cell, or None if the cell is empty."""
    rgb = rgb[inset:-inset, inset:-inset]
    height, width, _ = rgb.shape
    border = np.concatenate([rgb[0], rgb[-1], rgb[:, 0], rgb[:, -1]])
    bg = np.median(border, axis=0)
    near = np.abs(rgb.astype(int) - bg).max(axis=2) <= tolerance
    # Flood fill the background inward from the edge.
    seen = np.zeros((height, width), bool)
    queue = deque([(0, x) for x in range(width)] + [(height - 1, x) for x in range(width)]
                  + [(y, 0) for y in range(height)] + [(y, width - 1) for y in range(height)])
    while queue:
        y, x = queue.popleft()
        if not (0 <= y < height and 0 <= x < width) or seen[y, x] or not near[y, x]:
            continue
        seen[y, x] = True
        queue.extend(((y + 1, x), (y - 1, x), (y, x + 1), (y, x - 1)))
    solid = ~seen
    # Keep real parts, drop specks (a hand can float apart from the sleeve, a speck cannot).
    labels = np.zeros((height, width), int)
    sizes = [0]
    for sy in range(height):
        for sx in range(width):
            if solid[sy, sx] and labels[sy, sx] == 0:
                label = len(sizes)
                labels[sy, sx] = label
                stack, count = [(sy, sx)], 0
                while stack:
                    y, x = stack.pop()
                    count += 1
                    for ny, nx in ((y + 1, x), (y - 1, x), (y, x + 1), (y, x - 1)):
                        if 0 <= ny < height and 0 <= nx < width and solid[ny, nx] and labels[ny, nx] == 0:
                            labels[ny, nx] = label
                            stack.append((ny, nx))
                sizes.append(count)
    if len(sizes) == 1:
        return None
    keep = np.array([False] + [s >= max(30, max(sizes) * minimum_share) for s in sizes[1:]])
    # Anything touching the cell edge is a piece of the grid line, not of the figure.
    for label in set(labels[0]) | set(labels[-1]) | set(labels[:, 0]) | set(labels[:, -1]):
        if label and sizes[label] < max(sizes):
            keep[label] = False
    alpha = keep[labels]
    out = np.zeros((height, width, 4), np.uint8)
    out[..., :3] = rgb
    out[..., 3] = alpha * 255
    return out


def bbox(rgba):
    ys, xs = np.nonzero(rgba[..., 3])
    return xs.min(), ys.min(), xs.max() + 1, ys.max() + 1


# ---------------------------------------------------------------- shrinking and palette

def shrink(rgba, size):
    """Area-averaged shrink with a hard edge. Hidden pixels take the outline colour, so no pale halo."""
    image = Image.fromarray(rgba, "RGBA")
    solid = np.asarray(image.getchannel("A")) > 0
    filled = np.asarray(image).copy()
    filled[~solid, :3] = OUTLINE
    colour = Image.fromarray(filled[..., :3], "RGB").resize(size, Image.BOX)
    alpha = image.getchannel("A").resize(size, Image.BOX).point(lambda a: 255 if a >= 128 else 0)
    out = colour.convert("RGBA")
    out.putalpha(alpha)
    return out


def shared_palette(frames, colours):
    """Maps every frame onto the same few colours, taken from all of them together."""
    pixels = np.concatenate([np.asarray(f)[np.asarray(f)[..., 3] > 0][:, :3] for f in frames.values()])
    strip = Image.fromarray(pixels.reshape(1, -1, 3), "RGB")
    palette = strip.quantize(colours, Image.MEDIANCUT, dither=Image.NONE)
    result = {}
    for name, frame in frames.items():
        alpha = frame.getchannel("A")
        flat = Image.new("RGB", frame.size, OUTLINE)
        flat.paste(frame.convert("RGB"), mask=alpha)
        mapped = flat.quantize(palette=palette, dither=Image.NONE).convert("RGBA")
        mapped.putalpha(alpha)
        result[name] = mapped
    return result


# ---------------------------------------------------------------- previews

def checker(size, step=8):
    image = Image.new("RGBA", size, (92, 100, 92, 255))
    draw = ImageDraw.Draw(image)
    for y in range(0, size[1], step):
        for x in range(0, size[0], step):
            if (x // step + y // step) % 2:
                draw.rectangle((x, y, x + step - 1, y + step - 1), fill=(120, 128, 120, 255))
    return image


def preview(grid, path, zoom):
    """grid: rows of (label, image)."""
    cell_w = max(i.width for row in grid for _, i in row) * zoom + 8
    cell_h = max(i.height for row in grid for _, i in row) * zoom + 8
    sheet = checker((cell_w * max(len(r) for r in grid), cell_h * len(grid)))
    for r, row in enumerate(grid):
        for c, (_, image) in enumerate(row):
            big = image.resize((image.width * zoom, image.height * zoom), Image.NEAREST)
            sheet.alpha_composite(big, (c * cell_w + (cell_w - big.width) // 2, r * cell_h + cell_h - big.height - 4))
    sheet.convert("RGB").save(path)


# ---------------------------------------------------------------- characters

def torso_x(rgba):
    """Where the body is, left to right: the middle of the silhouette in the torso band."""
    x0, y0, x1, y1 = bbox(rgba)
    band = rgba[y0 + (y1 - y0) * 45 // 100: y0 + (y1 - y0) * 65 // 100, :, 3]
    xs = np.nonzero(band.any(axis=0))[0]
    return (xs.min() + xs.max()) / 2


def process_character(cells, args, out):
    cutouts = {}
    for r, row in enumerate(cells):
        for c, rect in enumerate(row):
            if r >= len(CHARACTER_FRAMES) or c >= len(CHARACTER_VIEWS):
                continue
            cut = cut_out(rect)
            if cut is not None:
                cutouts[(CHARACTER_VIEWS[c], CHARACTER_FRAMES[r])] = cut
    # One scale for the whole sheet, set by the standing front view.
    reference = bbox(cutouts[("front", "idle")])
    scale = args.height / (reference[3] - reference[1])
    width, height = args.canvas_width, args.canvas_height
    frames = {}
    for (view, frame), cut in cutouts.items():
        x0, y0, x1, y1 = bbox(cut)
        # Cut tight to the figure, then place it: feet on the bottom line, torso on the middle line.
        tight = np.ascontiguousarray(cut[y0:y1, x0:x1])
        size = (max(1, round(tight.shape[1] * scale)), max(1, round(tight.shape[0] * scale)))
        small = shrink(tight, size)
        middle = (torso_x(cut) - x0) * scale
        canvas = Image.new("RGBA", (width, height))
        canvas.alpha_composite(small, (round(width / 2 - middle), height - small.height))
        frames[(view, frame)] = canvas
    # The left view is the right view turned round, so the two can never disagree.
    for (view, frame), image in list(frames.items()):
        if view == "right":
            frames[("left", frame)] = image.transpose(Image.FLIP_LEFT_RIGHT)
    named = shared_palette({f"{v}_{f}": im for (v, f), im in frames.items()}, args.colours)
    out.mkdir(parents=True, exist_ok=True)
    for name, image in named.items():
        image.save(out / f"{name}.png")
    grid = [[(f"{v}_{f}", named[f"{v}_{f}"]) for v in CHARACTER_VIEWS if f"{v}_{f}" in named]
            for f in CHARACTER_FRAMES]
    preview(grid, out / "preview.png", args.zoom)
    print(f"{len(named)} frames, scale {scale:.3f}, canvas {width}x{height}, "
          f"{args.colours} colours -> {out}")


# ---------------------------------------------------------------- tools

def far_end(mask, toward):
    """The pixel of a tool furthest in one direction, e.g. toward=(-1, 1) is the bottom-left end."""
    ys, xs = np.nonzero(mask)
    score = xs * toward[0] + ys * toward[1]
    i = score.argmax()
    return np.array([xs[i], ys[i]], float)


def process_tools(cells, args, out):
    names = args.names.split(",")
    views = {"side": 0, "upright": 3}            # which column becomes which game view
    longest = {"side": args.side_size, "upright": args.upright_size}
    cutouts = {}
    for r, name in enumerate(names):
        for view, column in views.items():
            cut = cut_out(cells[r][column])
            if cut is not None:
                x0, y0, x1, y1 = bbox(cut)
                cutouts[(name, view)] = np.ascontiguousarray(cut[y0:y1, x0:x1])
    # One scale per view for all tools, so a shovel stays smaller than a pickaxe.
    scales = {view: longest[view] / max(max(c.shape[:2]) for (n, v), c in cutouts.items() if v == view)
              for view in views}
    frames, grips = {}, {}
    for (name, view), cut in cutouts.items():
        scale = scales[view]
        size = (max(1, round(cut.shape[1] * scale)), max(1, round(cut.shape[0] * scale)))
        frames[f"{name}_{view}"] = shrink(cut, size)
    named = shared_palette(frames, args.colours)
    out.mkdir(parents=True, exist_ok=True)
    lines = ["# tool.view = grip x, grip y (pixels from bottom-left)", "tools=" + ",".join(names)]
    for (name, view) in cutouts:
        image = named[f"{name}_{view}"]
        image.save(out / f"{name}_{view}.png")
        mask = np.asarray(image.getchannel("A")) > 0
        # The grip is the pommel end of the handle, moved a little way toward the head. For the
        # slanted view the pommel is the bottom-left extreme; for the upright view, the bottom.
        toward = (-1, 1) if view == "side" else (0, 1)
        end = far_end(mask, toward)
        ys, xs = np.nonzero(mask)
        head = np.array([xs[((xs - end[0]) ** 2 + (ys - end[1]) ** 2).argmax()],
                         ys[((xs - end[0]) ** 2 + (ys - end[1]) ** 2).argmax()]], float)
        grip = end + (head - end) * args.grip_share
        lines.append(f"{name}.{view}={round(grip[0])},{round(image.height - grip[1])}")
        frames[f"{name}_{view}"] = image
    (out / "tools.properties").write_text("\n".join(lines) + "\n")
    grid = [[(f"{n}_{v}", named[f"{n}_{v}"]) for v in views if f"{n}_{v}" in named] for n in names]
    # Mark each grip on the preview.
    marked = []
    for row in grid:
        new = []
        for label, image in row:
            copy = image.copy()
            name, view = label.rsplit("_", 1)
            for line in lines:
                if line.startswith(f"{name}.{view}="):
                    gx, gy = (int(v) for v in line.split("=")[1].split(","))
                    copy.putpixel((min(copy.width - 1, gx), min(copy.height - 1, copy.height - 1 - gy)), (255, 40, 40, 255))
            new.append((label, copy))
        marked.append(new)
    preview(marked, out / "preview.png", args.zoom)
    print(f"{len(cutouts)} tool views, side scale {scales['side']:.3f}, upright scale {scales['upright']:.3f} -> {out}")


# ---------------------------------------------------------------- items

ITEM_NAMES = ("leaves,wheat,apple,bread,raw_meat,cooked_meat,broth,bottle,dirty_water,clean_water,"
              "pure_water,hide,slime_gel,bone,wood")


def process_items(cells, args, out):
    """Icons in reading order, one name each (--names). All share one scale and palette."""
    names = args.names.split(",") if args.names != ",".join(TOOL_NAMES) else ITEM_NAMES.split(",")
    cutouts = {}
    for index, name in enumerate(names):
        cut = cut_out(cells[index // args.cols][index % args.cols])
        if cut is None:
            print(f"  note: no icon found for {name}", file=sys.stderr)
            continue
        x0, y0, x1, y1 = bbox(cut)
        cutouts[name] = np.ascontiguousarray(cut[y0:y1, x0:x1])
    scale = args.fill / max(max(c.shape[:2]) for c in cutouts.values())
    frames = {}
    for name, cut in cutouts.items():
        size = (max(1, round(cut.shape[1] * scale)), max(1, round(cut.shape[0] * scale)))
        canvas = Image.new("RGBA", (args.icon_size, args.icon_size))
        small = shrink(cut, size)
        canvas.alpha_composite(small, ((args.icon_size - size[0]) // 2, (args.icon_size - size[1]) // 2))
        frames[name] = canvas
    named = shared_palette(frames, args.colours)
    out.mkdir(parents=True, exist_ok=True)
    for name, image in named.items():
        image.save(out / f"{name}.png")
    per_row = args.cols
    grid = [[(n, named[n]) for n in list(named)[i:i + per_row]] for i in range(0, len(named), per_row)]
    preview(grid, out / "preview.png", args.zoom)
    print(f"{len(named)} icons, scale {scale:.3f}, {args.icon_size}x{args.icon_size}, {args.colours} colours -> {out}")


# ---------------------------------------------------------------- main

def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("kind", choices=("character", "tools", "items"))
    parser.add_argument("sheet", type=Path)
    parser.add_argument("--cols", type=int, required=True)
    parser.add_argument("--rows", type=int, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--colours", type=int, default=0, help="size of the shared palette (default 24, items 128)")
    parser.add_argument("--zoom", type=int, default=5, help="enlargement of preview.png")
    parser.add_argument("--height", type=int, default=64, help="character: height of the standing front view")
    parser.add_argument("--canvas-width", type=int, default=64)
    parser.add_argument("--canvas-height", type=int, default=72)
    parser.add_argument("--names", default=",".join(TOOL_NAMES), help="tools: one per row, top to bottom")
    parser.add_argument("--side-size", type=int, default=24, help="tools: longest side of the slanted view")
    parser.add_argument("--upright-size", type=int, default=28, help="tools: longest side of the upright view")
    parser.add_argument("--icon-size", type=int, default=32, help="items: square size of each icon")
    parser.add_argument("--fill", type=int, default=28, help="items: longest side of the biggest icon")
    parser.add_argument("--grip-share", type=float, default=0.12, help="tools: grip distance from the pommel")
    args = parser.parse_args()

    args.colours = args.colours or (128 if args.kind == "items" else 24)
    rgb = np.asarray(Image.open(args.sheet).convert("RGB"))
    bg = np.median(rgb[6:16, 6:16].reshape(-1, 3), axis=0)
    cells = find_cells(rgb, bg, args.cols, args.rows)
    cells = [[rgb[y0:y1, x0:x1] for x0, y0, x1, y1 in row] for row in cells]
    sizes = sorted({(c.shape[1], c.shape[0]) for row in cells for c in row})
    print(f"{args.sheet.name}: {rgb.shape[1]}x{rgb.shape[0]}, cells {sizes[:3]}{'...' if len(sizes) > 3 else ''}")
    {"character": process_character, "tools": process_tools, "items": process_items}[args.kind](cells, args, args.out)


if __name__ == "__main__":
    main()
