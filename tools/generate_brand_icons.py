#!/usr/bin/env python3
"""Generate Android launcher assets from the retained 枢元 Pet character artwork."""

from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "art" / "branding" / "launcher_character_source.png"
RES = ROOT / "app" / "src" / "main" / "res"
PREVIEW = ROOT / "app" / "build" / "outputs" / "branding-review"
ADAPTIVE_CANVAS = 432
ADAPTIVE_ART = 400
DENSITIES = {
    "ldpi": 36,
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}


def render_background(size: int) -> Image.Image:
    top = (70, 145, 247)
    bottom = (32, 74, 160)
    image = Image.new("RGB", (size, size))
    pixels = image.load()
    for y in range(size):
        t = y / max(size - 1, 1)
        color = tuple(round(top[i] * (1 - t) + bottom[i] * t) for i in range(3))
        for x in range(size):
            pixels[x, y] = color
    return image


def superellipse_mask(size: int, exponent: float = 4.0) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    pixels = mask.load()
    half = (size - 1) / 2
    for y in range(size):
        ny = abs((y - half) / half) ** exponent
        for x in range(size):
            nx = abs((x - half) / half) ** exponent
            if nx + ny <= 1:
                pixels[x, y] = 255
    return mask


def main() -> None:
    if not SOURCE.is_file():
        raise SystemExit(f"Missing retained character artwork: {SOURCE}")
    source = Image.open(SOURCE).convert("RGB")
    if source.width < 1000 or source.height < 1000:
        raise SystemExit(f"Source artwork must remain high resolution, got {source.size}")

    # The supplied square contains black pixels outside its original rounded frame.
    # Keep the raw file untouched, but make those frame corners transparent in app icons.
    source_rgba = source.convert("RGBA")
    source_mask = Image.new("L", source.size, 0)
    ImageDraw.Draw(source_mask).rounded_rectangle(
        (0, 0, source.width - 1, source.height - 1),
        radius=round(source.width * 0.085),
        fill=255,
    )
    source_rgba.putalpha(source_mask)

    drawable_nodpi = RES / "drawable-nodpi"
    drawable_nodpi.mkdir(parents=True, exist_ok=True)
    foreground = Image.new("RGBA", (ADAPTIVE_CANVAS, ADAPTIVE_CANVAS), (0, 0, 0, 0))
    artwork = source_rgba.resize((ADAPTIVE_ART, ADAPTIVE_ART), Image.Resampling.LANCZOS)
    offset = (ADAPTIVE_CANVAS - ADAPTIVE_ART) // 2
    foreground.alpha_composite(artwork.convert("RGBA"), (offset, offset))
    foreground.save(drawable_nodpi / "launcher_character_foreground.png", optimize=True)

    # Legacy launcher resources use the full supplied illustration. Android applies
    # launcher masks to these square images too; the character face remains central.
    legacy = source_rgba.resize((512, 512), Image.Resampling.LANCZOS)
    for density, pixels in DENSITIES.items():
        directory = RES / f"mipmap-{density}"
        directory.mkdir(parents=True, exist_ok=True)
        icon = legacy.resize((pixels, pixels), Image.Resampling.LANCZOS)
        icon.save(directory / "ic_launcher.png", optimize=True)
        icon.save(directory / "ic_launcher_round.png", optimize=True)

    # Contact sheet: circle and two rounded-square masks used to check that the
    # face, ahoge, whale fins, bow and sweatshirt remain recognizable at small size.
    PREVIEW.mkdir(parents=True, exist_ok=True)
    layer = foreground.resize((512, 512), Image.Resampling.LANCZOS)
    bg = render_background(512).convert("RGBA")
    composed = Image.alpha_composite(bg, layer)
    masks = []
    circle = Image.new("L", (512, 512), 0)
    ImageDraw.Draw(circle).ellipse((0, 0, 511, 511), fill=255)
    masks.append(("circle", circle))
    rounded = Image.new("L", (512, 512), 0)
    ImageDraw.Draw(rounded).rounded_rectangle((0, 0, 511, 511), radius=118, fill=255)
    masks.append(("rounded-square", rounded))
    masks.append(("squircle", superellipse_mask(512)))

    sheet = Image.new("RGB", (512 * 3, 560), (238, 244, 255))
    draw = ImageDraw.Draw(sheet)
    safe_radius = round(512 * (2 / 3) / 2)
    for index, (label, mask) in enumerate(masks):
        icon = composed.copy()
        icon.putalpha(mask)
        x = index * 512
        sheet.paste(icon, (x, 0), icon.getchannel("A"))
        draw.ellipse(
            (x + 256 - safe_radius, 256 - safe_radius, x + 256 + safe_radius, 256 + safe_radius),
            outline=(255, 91, 49),
            width=3,
        )
        draw.text((x + 12, 526), label, fill=(20, 35, 58))
    sheet.save(PREVIEW / "launcher_mask_review.png", optimize=True)
    print(f"source={SOURCE} {source.size}")
    print(f"adaptive={drawable_nodpi / 'launcher_character_foreground.png'} {foreground.size}")
    print(f"legacy_densities={len(DENSITIES)} preview={PREVIEW / 'launcher_mask_review.png'}")


if __name__ == "__main__":
    main()
