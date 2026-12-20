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
SAVE_ICON_OUT = ROOT / "src/main/resources/assets/simple_infinite_storage/textures/gui/save_icon.png"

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
IO_W, IO_H = 314, 232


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
    """I/O port editor: vanilla grey body, permanently visible face panel, ghost rows and inventory."""
    image = Image.new("RGBA", (IO_W, IO_H), TRANSPARENT)
    draw = ImageDraw.Draw(image)
    draw_container_body(draw, 0, IO_W, IO_H)
    # Recessed upright groove sits directly beside the six face buttons, leaving a narrow
    # left column for the compact Apply & save button and its wrapped notice.
    draw.line((75, 8, 75, 136), fill=SHADOW)
    draw.line((76, 8, 76, 136), fill=WHITE)
    # Two rows of nine ghost targets sit right of their square row controls.
    for y in (54, 76):
        for col in range(9):
            slot(draw, 142 + col * 18, y)
    # Coordinates match IoMenu's 36 real player-inventory slots exactly, centred in 314 px.
    for row in range(3):
        for col in range(9):
            slot(draw, 76 + col * 18, 146 + row * 18)
    for col in range(9):
        slot(draw, 76 + col * 18, 208)
    IO_OUT.parent.mkdir(parents=True, exist_ok=True)
    image.save(IO_OUT)
    print(f"wrote {IO_OUT} ({IO_W}x{IO_H})")


def generate_save_icon():
    """Original 16x16 floppy-disk glyph for the square I/O save button.

    It is drawn on a transparent field so the vanilla button face shows through around the
    rounded outline. Palette and shapes are original; no pixels are sampled from other assets.
    """
    image = Image.new("RGBA", (16, 16), TRANSPARENT)
    draw = ImageDraw.Draw(image)
    outline = (27, 39, 50, 255)
    blue_light = (103, 178, 207, 255)
    blue_mid = (63, 133, 168, 255)
    blue_dark = (41, 93, 122, 255)
    steel_light = (228, 238, 241, 255)
    steel_mid = (160, 183, 194, 255)
    steel_dark = (86, 108, 122, 255)
    cream = (248, 239, 214, 255)
    cream_shadow = (211, 195, 158, 255)
    coral = (216, 100, 74, 255)

    # Rounded blue cartridge with a lit upper-left rim and shaded lower-right rim.
    draw.rounded_rectangle((1, 1, 14, 14), radius=2, fill=outline)
    draw.rounded_rectangle((2, 2, 13, 13), radius=1, fill=blue_mid)
    draw.line((3, 2, 12, 2), fill=blue_light)
    draw.line((2, 3, 2, 11), fill=blue_light)
    draw.line((3, 13, 12, 13), fill=blue_dark)
    draw.line((13, 4, 13, 12), fill=blue_dark)
    draw.point((3, 3), fill=blue_light)

    # Metal shutter at the top with a real dark write-window slot.
    draw.rectangle((5, 1, 10, 5), fill=outline)
    draw.rectangle((6, 2, 9, 4), fill=steel_mid)
    draw.line((6, 2, 9, 2), fill=steel_light)
    draw.line((6, 2, 6, 3), fill=steel_light)
    draw.rectangle((7, 2, 8, 4), fill=steel_dark)
    draw.point((9, 4), fill=steel_dark)

    # Cream label plate, a coral title stroke and a shorter slate signature stroke.
    draw.rounded_rectangle((3, 8, 12, 12), radius=1, fill=cream)
    draw.line((4, 12, 11, 12), fill=cream_shadow)
    draw.line((5, 10, 10, 10), fill=coral)
    draw.line((5, 11, 7, 11), fill=steel_dark)
    draw.point((11, 11), fill=steel_mid)
    SAVE_ICON_OUT.parent.mkdir(parents=True, exist_ok=True)
    image.save(SAVE_ICON_OUT)
    print(f"wrote {SAVE_ICON_OUT} (16x16)")


def main():
    OUT.parent.mkdir(parents=True, exist_ok=True)
    # One original texture per allowed dynamic row count (1..12). Layout arithmetic mirrors
    # TerminalLayout: height = 162 + 18*rows, with six pixels of bottom bevel/padding.
    for rows in range(1, 13):
        width = 214
        height = 162 + rows * CELL
        image = Image.new("RGBA", (width, height), TRANSPARENT)
        draw = ImageDraw.Draw(image)
        draw.rounded_rectangle((BODY_X, 0, width - 1, height - 1), radius=2, fill=BG, outline=BLACK, width=1)
        draw.rectangle((BODY_X + 2, 1, width - 4, 3), fill=WHITE)
        draw.rectangle((BODY_X + 1, 3, BODY_X + 3, height - 4), fill=WHITE)
        draw.rectangle((BODY_X + 3, height - 3, width - 3, height - 2), fill=SHADOW)
        draw.rectangle((width - 3, 4, width - 2, height - 3), fill=SHADOW)
        for row in range(rows):
            for col in range(9):
                slot(draw, 39 + col * CELL, 23 + row * CELL)
        craft_y = 25 + rows * CELL
        for row in range(3):
            for col in range(3):
                slot(draw, 39 + col * CELL, craft_y + row * CELL)
        result_y = 43 + rows * CELL
        slot(draw, 120, result_y)
        cx, cy = 98, result_y + 8
        for dx in range(12):
            for dy in (-1, 0, 1):
                draw.point((cx + dx, cy + dy), fill=FILL)
        for dy in range(-5, 6):
            for dx in range(11, 17 - abs(dy)):
                draw.point((cx + dx, cy + dy), fill=FILL)
        main_y = 83 + rows * CELL
        for row in range(3):
            for col in range(9):
                slot(draw, 39 + col * CELL, main_y + row * CELL)
        for col in range(9):
            slot(draw, 39 + col * CELL, 141 + rows * CELL)
        target = OUT.parent / f"terminal_r{rows}.png"
        image.save(target)
        print(f"wrote {target.name} ({width}x{height})")
    # Backward-compatible default alias (seven rows).
    (OUT.parent / "terminal_r7.png").replace(OUT)
    # Regenerate r7 explicitly after moving it to terminal.png.
    rows = 7
    image = Image.open(OUT)
    image.save(OUT.parent / "terminal_r7.png")
    generate_io()
    generate_save_icon()


if __name__ == "__main__":
    main()
