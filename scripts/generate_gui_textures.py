"""Draws the original Simple Infinite Storage terminal texture.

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

TRANSPARENT = (0, 0, 0, 0)
BG = (198, 198, 198, 255)
FILL = (139, 139, 139, 255)
WHITE = (255, 255, 255, 255)
SHADOW = (85, 85, 85, 255)
DARK = (55, 55, 55, 255)
BLACK = (0, 0, 0, 255)

W, H = 246, 294
BODY_X, BODY_W = 24, 222
CELL = 18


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

    # A shallow recessed crafting bay, original composition using only vanilla bevel colours.
    bay = (BODY_X + 6, 124, W - 6, 197)
    draw.line((bay[0], bay[1], bay[2], bay[1]), fill=SHADOW)
    draw.line((bay[0], bay[1], bay[0], bay[3]), fill=SHADOW)
    draw.line((bay[0], bay[3], bay[2], bay[3]), fill=WHITE)
    draw.line((bay[2], bay[1], bay[2], bay[3]), fill=WHITE)
    # Restore the light body inside the bay so only its one-pixel bevel remains visible.
    draw.rectangle((bay[0] + 1, bay[1] + 1, bay[2] - 1, bay[3] - 1), fill=BG)

    # Storage grid, 9 by 5.
    for row in range(5):
        for col in range(9):
            slot(draw, 55 + col * CELL, 31 + row * CELL)

    # Crafting 3x3 grid and result cell.
    for row in range(3):
        for col in range(3):
            slot(draw, 37 + col * CELL, 141 + row * CELL)
    slot(draw, 121, 159)

    # Simple right-pointing craft arrow, drawn as original pixels in the slot-interior grey.
    cx, cy = 94, 167
    for dx in range(12):
        for dy in (-1, 0, 1):
            draw.point((cx + dx, cy + dy), fill=FILL)
    for dy in range(-5, 6):
        for dx in range(11, 17 - abs(dy)):
            draw.point((cx + dx, cy + dy), fill=FILL)

    # Player inventory: three main rows, a four-pixel gap and the hotbar.
    for row in range(3):
        for col in range(9):
            slot(draw, 55 + col * CELL, 215 + row * CELL)
    for col in range(9):
        slot(draw, 55 + col * CELL, 273)

    OUT.parent.mkdir(parents=True, exist_ok=True)
    image.save(OUT)
    print(f"wrote {OUT} ({W}x{H})")


if __name__ == "__main__":
    main()
