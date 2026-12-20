"""Draws the original Simple Infinite Storage GUI textures.

The palette and bevel rules are the standard vanilla container ones: a light grey body,
white top/left highlights, dark top/left slot walls, grey bottom/right shadows and medium
grey slot interiors. No pixels are sampled from another mod or from vanilla textures.

Run with a Python that has Pillow installed:
    python scripts/generate_gui_textures.py
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "src/main/resources/assets/simple_infinite_storage/textures/gui/terminal.png"
IO_OUT = ROOT / "src/main/resources/assets/simple_infinite_storage/textures/gui/io_settings.png"

TRANSPARENT = (0, 0, 0, 0)
BG = (198, 198, 198, 255)
FILL = (139, 139, 139, 255)
WHITE = (255, 255, 255, 255)
SHADOW = (85, 85, 85, 255)
DARK = (55, 55, 55, 255)
BLACK = (0, 0, 0, 255)

W, H = 214, 286
BODY_X, BODY_W = 24, 190
CELL = 18
STORAGE_ROWS = 7
IO_W, IO_H = 320, 210


def slot(draw, item_x, item_y):
    """Vanilla-style 18x18 inset frame; item origin is item_x-1, item_y-1 background."""
    x, y = item_x - 1, item_y - 1
    # Top wall runs through the second-to-last column; the very corner is interior grey.
    for dx in range(17):
        draw.point((x + dx, y), fill=DARK)
    draw.point((x + 17, y), fill=FILL)
    # The right wall is white; the left wall is dark.
    for dy in range(1, 17):
        draw.point((x, y + dy), fill=DARK)
        draw.point((x + 17, y + dy), fill=WHITE)
        for dx in range(1, 17):
            draw.point((x + dx, y + dy), fill=FILL)
    # Bottom wall is white, with an interior-grey pixel at its left corner.
    draw.point((x, y + 17), fill=FILL)
    for dx in range(1, 18):
        draw.point((x + dx, y + 17), fill=WHITE)


def draw_container_body(draw, x0, width, height):
    """Rounded vanilla container body drawn in the standard six-colour GUI palette."""
    draw.rounded_rectangle((x0, 0, x0 + width - 1, height - 1), radius=2, fill=BG, outline=BLACK, width=1)
    draw.rectangle((x0 + 2, 1, x0 + width - 4, 3), fill=WHITE)
    draw.rectangle((x0 + 1, 3, x0 + 3, height - 4), fill=WHITE)
    draw.rectangle((x0 + 3, height - 3, x0 + width - 3, height - 2), fill=SHADOW)
    draw.rectangle((x0 + width - 3, 4, x0 + width - 2, height - 3), fill=SHADOW)


def generate_io():
    """Plain light container behind the I/O port editor; widgets are vanilla controls."""
    image = Image.new("RGBA", (IO_W, IO_H), TRANSPARENT)
    draw = ImageDraw.Draw(image)
    draw_container_body(draw, 0, IO_W, IO_H)
    # A subtle recessed groove separates the action buttons from the read-only limits.
    draw.line((12, 174, IO_W - 13, 174), fill=SHADOW)
    draw.line((12, 175, IO_W - 13, 175), fill=WHITE)
    IO_OUT.parent.mkdir(parents=True, exist_ok=True)
    image.save(IO_OUT)
    print(f"wrote {IO_OUT} ({IO_W}x{IO_H})")


def main():
    image = Image.new("RGBA", (W, H), TRANSPARENT)
    draw = ImageDraw.Draw(image)

    # Rounded vanilla container body with a black outline, white top/left bevel and
    # grey bottom/right shadow. The area left of BODY_X stays transparent for the rail.
    draw.rounded_rectangle((BODY_X, 0, W - 1, H - 1), radius=2, fill=BG, outline=BLACK, width=1)
    # Top and left highlight bands.
    draw.rectangle((BODY_X + 2, 1, W - 4, 3), fill=WHITE)
    draw.rectangle((BODY_X + 1, 3, BODY_X + 3, H - 4), fill=WHITE)
    # Bottom and right shadow bands.
    draw.rectangle((BODY_X + 3, H - 3, W - 3, H - 2), fill=SHADOW)
    draw.rectangle((W - 3, 4, W - 2, H - 3), fill=SHADOW)

    # Compact composition: no captions and no separate crafting bay. The storage grid uses
    # seven visible rows (63 slots); scrollbar and text are drawn at runtime.
    for row in range(STORAGE_ROWS):
        for col in range(9):
            slot(draw, 39 + col * CELL, 23 + row * CELL)

    # Real vanilla crafting 3x3 grid and result cell, aligned with the storage grid's left edge.
    for row in range(3):
        for col in range(3):
            slot(draw, 39 + col * CELL, 151 + row * CELL)
    slot(draw, 120, 169)

    # Simple right-pointing craft arrow, drawn as original pixels in the slot-interior grey.
    cx, cy = 98, 177
    for dx in range(12):
        for dy in (-1, 0, 1):
            draw.point((cx + dx, cy + dy), fill=FILL)
    for dy in range(-5, 6):
        for dx in range(11, 17 - abs(dy)):
            draw.point((cx + dx, cy + dy), fill=FILL)

    # Player inventory keeps the unchanged nine-column structure: three main rows and hotbar.
    for row in range(3):
        for col in range(9):
            slot(draw, 39 + col * CELL, 209 + row * CELL)
    for col in range(9):
        slot(draw, 39 + col * CELL, 267)

    OUT.parent.mkdir(parents=True, exist_ok=True)
    image.save(OUT)
    print(f"wrote {OUT} ({W}x{H})")
    generate_io()


if __name__ == "__main__":
    main()
