"""Draws the original 512x512 mod icon for Simple Infinite Storage.

Art direction: a flat, muted blue-green square (no gradients or glow), the existing
honey-oak Infinite Storage Block enlarged with nearest-neighbour pixels as the single
subject, and one warm-cream infinity mark drawn as a clean foreground stroke. A hard
offset shadow and one dark outline keep the mark legible at mod-list sizes. Every pixel
comes from the existing generated block texture and the fixed palette/geometry below.

Run with a Python that has Pillow installed:
    python scripts/generate_mod_icon.py
"""

from __future__ import annotations

import math
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
BLOCK = ROOT / "src/main/resources/assets/simple_infinite_storage/textures/block/storage_block_side.png"
OUTPUT = ROOT / "src/main/resources/icon.png"

SIZE = 512
BACKGROUND = "#244048"
SHADOW = "#192b2f"
INK = "#1b110d"
CREAM = "#f5dfae"

# Scale the 16x16 block by 24 so its pixels remain intentionally square and crisp.
BLOCK_SIZE = 384
BLOCK_ORIGIN = 64
SHADOW_OFFSET = 14


def draw_infinity() -> Image.Image:
    """Returns an antialiased RGBA foreground layer for the infinity mark.

    Stamping filled circles along the lemniscate gives a solid, even stroke; drawing a
    closed self-intersecting polyline directly can leave seams at high widths. The layer
    is rendered at 3x and reduced so the product is crisp without looking glossy.
    """
    supersample = 3
    large = Image.new("RGBA", (SIZE * supersample, SIZE * supersample), (0, 0, 0, 0))
    draw = ImageDraw.Draw(large)
    center_x = SIZE / 2.0
    center_y = 232.0
    amplitude = 144.0
    points = []
    steps = 1440
    for index in range(steps + 1):
        angle = 2.0 * math.pi * index / steps
        sine = math.sin(angle)
        x = center_x + amplitude * math.cos(angle) / (1.0 + sine * sine)
        y = center_y + amplitude * 0.74 * sine * math.cos(angle) / (1.0 + sine * sine) + 24
        points.append((x * supersample, y * supersample))

    # Outline first, then the cream core, both as unions of round stamps.
    for diameter, color in ((54, INK), (35, CREAM)):
        radius = diameter * supersample / 2.0
        for x, y in points:
            draw.ellipse((x - radius, y - radius, x + radius, y + radius), fill=color)
    return large.resize((SIZE, SIZE), Image.Resampling.LANCZOS)


def main() -> None:
    image = Image.new("RGBA", (SIZE, SIZE), BACKGROUND)
    draw = ImageDraw.Draw(image)
    draw.rectangle(
        (
            BLOCK_ORIGIN + SHADOW_OFFSET,
            BLOCK_ORIGIN + SHADOW_OFFSET,
            BLOCK_ORIGIN + BLOCK_SIZE - 1 + SHADOW_OFFSET,
            BLOCK_ORIGIN + BLOCK_SIZE - 1 + SHADOW_OFFSET,
        ),
        fill=SHADOW,
    )

    block = Image.open(BLOCK).convert("RGBA").resize(
        (BLOCK_SIZE, BLOCK_SIZE), Image.Resampling.NEAREST
    )
    image.alpha_composite(block, (BLOCK_ORIGIN, BLOCK_ORIGIN))
    image.alpha_composite(draw_infinity())

    # Opaque RGB avoids dark or light theme fringes around the square icon.
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    image.convert("RGB").save(OUTPUT, format="PNG", optimize=True)


if __name__ == "__main__":
    main()
