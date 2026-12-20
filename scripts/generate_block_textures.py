"""Draws the original 16x16 block textures for Simple Infinite Storage.

Art direction (maintainer-approved draft, ADR-029): a shared dark chest-style frame around
three workshop materials. The main block's top is an original 3x3 oak crafting lattice drawn
inside that frame; every other main-block face is a honey-oak grain vortex winding into a
near-black core. Extenders are clad in staggered horizontal oak boards, and the I/O port is a
cold riveted iron funnel mouth. Nothing is sampled from Minecraft or any other mod: every
pixel comes from the palettes and patterns below.

Run with a Python that has Pillow installed:
    python scripts/generate_block_textures.py
"""

from __future__ import annotations

import math
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
TEX = ROOT / "src/main/resources/assets/simple_infinite_storage/textures/block"


def hx(s: str) -> tuple[int, int, int, int]:
    s = s.lstrip("#")
    return (int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16), 255)


def mix(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(4))


# ---------------------------------------------------------------------------
# Shared dark chest-style frame
# ---------------------------------------------------------------------------

OUTER_TOP = hx("2d1b13")
OUTER_TOP_GLINT = hx("372117")
OUTER_LEFT = hx("3b2418")
OUTER_RIGHT = hx("21140e")
OUTER_BOTTOM = hx("1b110c")
OUTER_CORNER = hx("160e0a")

INNER_TOP = hx("774a2b")
INNER_TOP_HI = hx("8a5732")
INNER_LEFT = hx("6a4127")
INNER_RIGHT = hx("352117")
INNER_BOTTOM = hx("3d2619")


def chest_frame():
    """Two-pixel walnut border: dark silhouette, warm lit lip, shadowed lower-right."""
    im = Image.new("RGBA", (16, 16), hx("00000000"))
    p = im.load()
    for x in range(1, 15):
        p[x, 0] = OUTER_TOP_GLINT if x in (3, 4, 9, 10) else OUTER_TOP
        p[x, 15] = OUTER_BOTTOM
    for y in range(1, 15):
        p[0, y] = OUTER_LEFT
        p[15, y] = OUTER_RIGHT
    for x, y in ((0, 0), (15, 0), (0, 15), (15, 15)):
        p[x, y] = OUTER_CORNER

    for x in range(1, 15):
        p[x, 1] = INNER_TOP_HI if x in (1, 2, 6, 7, 8) else INNER_TOP
        p[x, 14] = INNER_BOTTOM
    for y in range(1, 15):
        p[1, y] = INNER_TOP_HI if y in (1, 6, 7) else INNER_LEFT
        p[14, y] = INNER_RIGHT
    p[1, 1] = hx("94603a")
    p[14, 1] = hx("5f3b23")
    p[1, 14] = hx("4a2e1d")
    p[14, 14] = hx("2b1a12")
    return im


# ---------------------------------------------------------------------------
# Infinite Storage Block, top: original oak 3x3 crafting lattice in the frame
# ---------------------------------------------------------------------------

def storage_top():
    im = chest_frame()
    p = im.load()

    # Oiled oak margin between the dark chest frame and the inset lattice.
    warm = [hx(c) for c in ("d6a468", "dfb075", "e8bd82", "edd0a0", "f1d39b", "c6935d")]
    for y in range(2, 14):
        for x in range(2, 14):
            p[x, y] = warm[2]
    for x in range(2, 14):
        p[x, 2] = warm[3] if x in (2, 3, 6, 7, 10, 13) else warm[2]
        p[x, 13] = hx("a16f43") if x in (4, 5, 8, 9, 12) else hx("aa7748")
    for y in range(2, 14):
        p[2, y] = hx("d2a065") if y in (3, 4, 8, 9) else hx("c4925c")
        p[13, y] = hx("a06e42") if y in (3, 4, 8, 9, 12) else hx("9b693f")
    p[2, 2] = hx("f4d79f")
    p[3, 2] = hx("ecc68c")
    p[2, 3] = hx("e3b67c")
    p[13, 2] = hx("c79a68")
    p[13, 13] = hx("855a38")
    p[2, 13] = hx("b38454")

    # Raised 3x3 lattice: cherry-oak highlights on a lighter rim.
    line_h = hx("eac087")
    line_h_glint = hx("f5d7a1")
    line_v = hx("d7a66a")
    for pos in (3, 6, 9, 12):
        for i in range(3, 13):
            if pos == 12:
                col_h = hx("a36f43")
                col_v = hx("99673e")
            elif pos == 3:
                col_h = hx("f0cb91")
                col_v = hx("e2b57b")
            else:
                col_h = line_h
                col_v = line_v
            p[i, pos] = col_h
            p[pos, i] = col_v
    for yy in (6, 9):
        for xx in (3, 6, 9, 12):
            p[xx, yy] = line_h_glint if xx != 12 and yy != 12 else hx("c1905c")
    for xx in (6, 9):
        for yy in (6, 9):
            p[xx, yy] = hx("f5d7a1")
    for xx in (3, 12):
        p[xx, 3] = hx("f3d39c") if xx == 3 else hx("ad7b4b")
        p[xx, 12] = hx("c08d59") if xx == 3 else hx("8e603c")
    for yy in (3, 12):
        p[3, yy] = hx("efc88e")
        p[12, yy] = hx("a57447")
    p[3, 3] = hx("fbe2ae")
    p[12, 3] = hx("c49865")
    p[3, 12] = hx("d5a56c")
    p[12, 12] = hx("8e603c")

    # Nine recessed square wells. Top-left walls fall into shadow; lower-right walls
    # catch warm bounce light, so each 2x2 well reads as carved depth.
    for cell_y in (4, 7, 10):
        for cell_x in (4, 7, 10):
            shift = ((cell_x + cell_y) // 3) % 2
            p[cell_x, cell_y] = hx("2a1710") if shift == 0 else hx("2e1910")
            p[cell_x + 1, cell_y] = hx("3d2216")
            p[cell_x, cell_y + 1] = hx("412518")
            p[cell_x + 1, cell_y + 1] = hx("5a3621") if shift == 0 else hx("623c25")
    return im


# ---------------------------------------------------------------------------
# Infinite Storage Block, sides/bottom: oak grain vortex around a dark core
# ---------------------------------------------------------------------------

SWIRL = [hx(c) for c in (
    "0f0c0d",  # event-horizon black
    "1c1515",
    "2f211b",
    "49301f",
    "684323",
    "88602f",
    "aa7d3f",
    "cc9f59",
    "eac481",
    "f7dba0",  # honey-grain glint
)]


def storage_side():
    im = chest_frame()
    p = im.load()
    for iy in range(12):
        for ix in range(12):
            dx = ix - 5.5
            dy = iy - 5.5
            r = math.hypot(dx, dy)
            theta = math.atan2(dy, dx)
            # Two broad honey-coloured grain arms wind around the dark core. A linear
            # twist keeps the arms open and legible at 16 px; the radial falloff pulls
            # both highlights down into the dark centre.
            phase = 2.0 * theta + 1.46 * r + 0.32
            arm = 0.5 + 0.5 * math.cos(phase)
            arm = arm ** 1.35
            rim = max(0.0, min(1.0, (r - 1.1) / 5.9))
            base = 0.9 + 6.35 * rim
            swing = (arm - 0.38) * (2.1 + 2.8 * rim)
            idx = base + swing
            if r < 1.05:
                idx = 0.15 + 0.75 * arm
            lo = max(0, min(len(SWIRL) - 1, int(idx)))
            col = mix(SWIRL[lo], SWIRL[min(len(SWIRL) - 1, lo + 1)], idx - lo)
            p[ix + 2, iy + 2] = col
    return im


# ---------------------------------------------------------------------------
# Infinite Storage Extender: staggered honey-oak boards on every face
# ---------------------------------------------------------------------------

OAK = dict(zip("0123456", [hx(c) for c in (
    "4d2f1c", "653f27", "83552f", "a37145", "b88955", "cf9f68", "e2b67d",
)]))


def extender():
    im = chest_frame()
    p = im.load()
    rows = [
        "555455655445",
        "443434433443",
        "011101011120",
        "455556655455",
        "434443543443",
        "101110121101",
        "555455554455",
        "443443434443",
        "012101112120",
        "455565545555",
        "434443443443",
        "111012101111",
    ]
    grid = [list(r) for r in rows]
    # Staggered end joints: dark one-pixel seams with a lit neighbour on the right.
    for board, joint in enumerate((5, 10, 3, 8)):
        top = board * 3
        grid[top][joint] = "2"
        grid[top + 1][joint] = "0"
        if joint + 1 < 12:
            grid[top][joint + 1] = "6" if grid[top][joint + 1] in "45" else grid[top][joint + 1]
    # A few hand-placed grain flecks break mechanical regularity.
    for yy, xx, ch in ((1, 8, "2"), (1, 9, "2"), (4, 2, "2"), (7, 6, "3"),
                       (7, 7, "2"), (10, 4, "2"), (10, 5, "2"), (0, 9, "6"),
                       (3, 6, "6"), (6, 1, "6"), (9, 2, "6")):
        grid[yy][xx] = ch
    for iy in range(12):
        for ix in range(12):
            p[ix + 2, iy + 2] = OAK[grid[iy][ix]]
    return im


# ---------------------------------------------------------------------------
# Infinite Storage IO Port: cold riveted iron funnel mouth on every face
# ---------------------------------------------------------------------------

STEEL = [hx(c) for c in (
    "12171c",  # throat
    "202830",
    "303b45",
    "43505c",
    "5b6a77",
    "788793",
    "9aa8b1",
    "bec9cd",
    "dde4e3",
)]


def io_port():
    im = chest_frame()
    p = im.load()
    for iy in range(12):
        for ix in range(12):
            dx = ix - 5.5
            dy = iy - 5.5
            r = math.hypot(dx, dy)
            facing = (-dx - dy) / (r * math.sqrt(2.0)) if r else 0.0
            light = 0.5 + 0.5 * max(-1.0, min(1.0, facing))
            if r < 1.05:
                idx = 0.0 + light * 0.15
            elif r < 2.05:
                idx = 0.35 + light * 1.15
            elif r < 3.05:
                idx = 0.9 + light * 1.65
            elif r < 4.05:
                # A faint machined step gives the cone a readable turned edge.
                idx = 1.55 + light * 2.3 + 0.25
            elif r < 5.05:
                idx = 2.15 + light * 2.9
            elif r < 6.05:
                # Single bright rolled lip, lit from the upper-left.
                idx = 4.15 + light * 3.75
            else:
                idx = 2.05 + light * 1.55
            lo = int(idx)
            col = mix(STEEL[lo], STEEL[min(len(STEEL) - 1, lo + 1)], idx - lo)
            p[ix + 2, iy + 2] = col
    # Four domed rivets on the flange corners: a tiny light-to-shadow ramp,
    # not a checkerboard, so they stay hardware rather than decoration.
    dome = ((4, 5, 3), (5, 7, 4), (2, 3, 1))
    for rvx, rvy in ((3, 3), (12, 3), (3, 12), (12, 12)):
        for oy in range(-1, 2):
            for ox in range(-1, 2):
                p[rvx + ox, rvy + oy] = STEEL[dome[oy + 1][ox + 1]]
    return im


def save(image, name):
    TEX.mkdir(parents=True, exist_ok=True)
    path = TEX / name
    image.save(path, optimize=True)
    print(f"wrote {path.relative_to(ROOT)}")


def main():
    # The main block has a distinct crafted top; its four sides and underside share the
    # vortex. Extender and I/O each map this single texture to all six faces.
    save(storage_top(), "storage_block_top.png")
    save(storage_side(), "storage_block_side.png")
    save(extender(), "extender_block.png")
    save(io_port(), "io_block.png")


if __name__ == "__main__":
    main()
