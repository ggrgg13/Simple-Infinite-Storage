"""Draws original, plain wooden block textures (16x16) for Simple Infinite Storage.

The art direction is ordinary workshop furniture: warm oak cabinetry for the main storage
block, a plainer spruce crate for Extenders and a wooden I/O housing with a small iron port.
All pixels are generated from the palettes and patterns below; no external textures are used.
"""

from pathlib import Path
import hashlib

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
TEX = ROOT / "src/main/resources/assets/simple_infinite_storage/textures/block"

OAK = [(92, 67, 38), (126, 93, 56), (159, 124, 78), (181, 146, 94), (200, 168, 115), (219, 190, 139)]
SPRUCE = [(55, 38, 22), (80, 56, 33), (108, 77, 46), (128, 93, 57), (146, 109, 69), (164, 126, 84)]
IRON = [(49, 53, 58), (88, 95, 102), (134, 142, 149), (177, 186, 192), (218, 225, 229)]


def grain(x, y, salt):
    """Deterministic small variation, like hand-placed wood pixels."""
    digest = hashlib.sha256(f"{salt}:{x}:{y}".encode()).digest()[0]
    return digest % 7


def wood(width, height, palette, salt, seam_every=4, vertical=False):
    image = Image.new("RGBA", (width, height), palette[3] + (255,))
    px = image.load()
    for y in range(height):
        for x in range(width):
            a, b = (y, x) if vertical else (x, y)
            index = 2 + (grain(a, b, salt) + (b // 3) % 3 - 1) // 2
            index = max(1, min(4, index))
            px[x, y] = palette[index] + (255,)
            across = x if vertical else y
            if seam_every and across % seam_every == 0 and y not in (0, height - 1):
                px[x, y] = palette[1] + (255,)
            elif seam_every and across % seam_every == 1 and y not in (0, 1, height - 1):
                px[x, y] = palette[4] + (255,)
    return image


def frame(image, palette, inset=0, light=True):
    px = image.load()
    w, h = image.size
    for i in range(inset + 1):
        col_dark = palette[0] if i == inset else palette[1]
        col_light = palette[5] if light and i == inset else palette[4]
        for x in range(i, w - i):
            px[x, i] = col_dark + (255,)
            px[x, h - 1 - i] = (palette[1] if i == inset else palette[2]) + (255,)
        for y in range(i, h - i):
            px[i, y] = col_dark + (255,)
            px[w - 1 - i, y] = (palette[1] if i == inset else palette[2]) + (255,)
        if i == inset:
            for x in range(i + 1, w - i - 1):
                px[x, i] = col_dark + (255,)
            for y in range(i + 1, h - i - 1):
                px[i, y] = col_light + (255,)
    # Rounded dark corners, simple pixel-art cabinet silhouette.
    for x, y in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
        px[x, y] = palette[0] + (255,)


def save(image, name):
    TEX.mkdir(parents=True, exist_ok=True)
    path = TEX / name
    image.save(path)
    print(f"wrote {path.relative_to(ROOT)}")


def oak_top():
    image = wood(16, 16, OAK, "storage-top", seam_every=4, vertical=True)
    frame(image, OAK)
    px = image.load()
    # A restrained cross-grain inset, like the top of a plain joined cabinet.
    for i in range(3, 13):
        px[i, 7] = OAK[1] + (255,)
        px[i, 8] = OAK[4] + (255,)
        px[7, i] = OAK[1] + (255,)
        px[8, i] = OAK[4] + (255,)
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        px[x, y] = OAK[5] + (255,)
    return image


def storage_front():
    image = wood(16, 16, OAK, "storage-front", seam_every=4)
    frame(image, OAK)
    px = image.load()
    # Chest-like horizontal division between lid and cupboard body.
    for x in range(2, 14):
        px[x, 6] = OAK[0] + (255,)
        px[x, 7] = OAK[4] + (255,)
    # Small iron latch: enough metal to read as hardware, not a glowing technological core.
    for y in range(5, 10):
        for x in range(7, 10):
            px[x, y] = IRON[1] + (255,)
    px[7, 5] = IRON[4] + (255,)
    px[8, 5] = IRON[3] + (255,)
    px[8, 6] = IRON[4] + (255,)
    px[8, 7] = IRON[2] + (255,)
    px[8, 8] = IRON[0] + (255,)
    px[7, 9] = IRON[0] + (255,)
    px[9, 9] = IRON[0] + (255,)
    px[9, 5] = IRON[0] + (255,)
    return image


def storage_side():
    image = wood(16, 16, OAK, "storage-side", seam_every=4)
    frame(image, OAK)
    px = image.load()
    # Subtle vertical corner posts over horizontal planks.
    for y in range(2, 14):
        px[2, y] = OAK[4] + (255,)
        px[3, y] = OAK[2] + (255,)
        px[12, y] = OAK[2] + (255,)
        px[13, y] = OAK[1] + (255,)
    return image


def extender_texture():
    image = wood(16, 16, SPRUCE, "extender", seam_every=4)
    frame(image, SPRUCE)
    px = image.load()
    # Four plain wooden pegs and a dark joiner's cross mark the crate as an extension piece.
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        px[x, y] = SPRUCE[0] + (255,)
        px[x + (1 if x < 8 else -1), y] = SPRUCE[4] + (255,)
        px[x, y + (1 if y < 8 else -1)] = SPRUCE[2] + (255,)
    for i in range(6, 10):
        px[i, 8] = SPRUCE[1] + (255,)
        px[8, i] = SPRUCE[1] + (255,)
    px[8, 8] = SPRUCE[4] + (255,)
    return image


def io_front():
    image = wood(16, 16, OAK, "io-front", seam_every=4)
    frame(image, OAK)
    px = image.load()
    # Recessed oak mounting panel behind a small square iron port.
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        px[x, y] = OAK[1] + (255,)
        px[x + 1, y] = OAK[4] + (255,)
    for y in range(4, 12):
        for x in range(4, 12):
            px[x, y] = IRON[2] + (255,)
    for x in range(4, 12):
        px[x, 4] = IRON[3] + (255,)
        px[x, 11] = IRON[0] + (255,)
    for y in range(4, 12):
        px[4, y] = IRON[3] + (255,)
        px[11, y] = IRON[0] + (255,)
    # Dark square opening with a warm rim inside; reads as a plain item chute.
    for y in range(6, 10):
        for x in range(6, 10):
            px[x, y] = IRON[0] + (255,)
    px[6, 6] = OAK[5] + (255,)
    px[7, 6] = OAK[3] + (255,)
    px[6, 7] = OAK[3] + (255,)
    px[7, 7] = OAK[1] + (255,)
    px[8, 8] = IRON[1] + (255,)
    px[9, 9] = IRON[1] + (255,)
    return image


def io_side():
    image = wood(16, 16, OAK, "io-side", seam_every=4)
    frame(image, OAK)
    px = image.load()
    # Restrained iron banding at the back/top edge of the wooden housing.
    for x in range(2, 14):
        px[x, 2] = IRON[2] + (255,)
        px[x, 3] = IRON[1] + (255,)
    for x in range(3, 15, 4):
        px[x, 2] = IRON[4] + (255,)
        px[x, 4] = IRON[0] + (255,)
    return image


def main():
    save(oak_top(), "storage_block_top.png")
    save(oak_top(), "storage_block_bottom.png")
    save(storage_front(), "storage_block_front.png")
    save(storage_side(), "storage_block_side.png")
    save(extender_texture(), "extender_block.png")
    save(oak_top(), "io_block_top.png")
    save(oak_top(), "io_block_bottom.png")
    save(io_front(), "io_block_front.png")
    save(io_side(), "io_block_side.png")


if __name__ == "__main__":
    main()
